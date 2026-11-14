package com.ohmytv.core.agent

import com.ohmytv.core.device.Bounds
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes
import com.ohmytv.core.device.resourceName
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** 危险动作分类。 */
enum class DangerousActionCategory {
    INSTALL_UNINSTALL,
    PAYMENT_MEMBERSHIP,
    LOGIN_LOGOUT,
    DELETE_CONTENT,
    ACCOUNT_SECURITY,
    SYSTEM_SETTINGS,
}

/**
 * 一次命中分类的危险动作。
 *
 * [action] 是给确认层和网页展示的动作文案；
 * [signature] 是稳定去重键，同一动作被拒绝后不再重复询问。
 */
data class DangerousAction(
    val category: DangerousActionCategory,
    val reason: String,
    val action: String,
    val signature: String = action,
)

/**
 * 对工具名、参数文本和观测节点做保守分类。
 *
 * 分类顺序：
 * 1. 工具名本身是否属于危险动作；
 * 2. 目标节点及其祖先/后代的文案；
 * 3. 参数中的强动作短语。
 *
 * 只有强动作短语、明确按钮标签或很短的按钮文案才会命中；
 * “会员可享受高清画质”这类介绍文本不会被误判。
 */
object DangerousActionClassifier {

    fun classify(
        call: AgentToolCall,
        observation: Observation? = null,
        semantics: List<DangerousActionSemantics> = emptyList(),
    ): DangerousAction? {
        classifyToolName(call.name, semantics)?.let { category ->
            val label = categoryLabel(category)
            return DangerousAction(
                category = category,
                reason = "工具「${call.name.take(MAX_REASON_TEXT_LENGTH)}」属于$label，需要确认",
                action = "调用工具 ${call.name.take(MAX_REASON_TEXT_LENGTH)}",
                signature = "tool:${call.name.lowercase()}:${category.name}",
            )
        }

        contextTexts(call, observation).forEach { text ->
            val category = classifyText(text, semantics = semantics) ?: return@forEach
            return buildAction(call, category, text)
        }

        // 参数中的普通“会员”等短词不触发；只匹配强动作短语，避免搜索片名误判。
        argumentTexts(call).forEach { text ->
            val category = classifyText(text, strongOnly = true, semantics = semantics)
                ?: return@forEach
            return buildAction(call, category, text)
        }
        return null
    }

    /**
     * 快路径回放的稳定判断：轨迹中任意一步命中危险分类即返回 true。
     * [observation] 用于解析点击目标的节点文案；轨迹包含危险工具名时可为空。
     */
    fun containsDangerousAction(
        actions: Iterable<AgentToolCall>,
        observation: Observation? = null,
        semantics: List<DangerousActionSemantics> = emptyList(),
    ): Boolean = actions.any { classify(it, observation, semantics) != null }

    private fun buildAction(
        call: AgentToolCall,
        category: DangerousActionCategory,
        text: String,
    ): DangerousAction {
        val label = categoryLabel(category)
        val safeText = text.take(MAX_REASON_TEXT_LENGTH)
        return DangerousAction(
            category = category,
            reason = "准备执行「$safeText」（$label），需要确认",
            action = "${call.name}「$safeText」",
            signature = signature(call, category, text),
        )
    }

    private fun categoryLabel(category: DangerousActionCategory): String = when (category) {
        DangerousActionCategory.INSTALL_UNINSTALL -> "安装或卸载"
        DangerousActionCategory.PAYMENT_MEMBERSHIP -> "支付或会员"
        DangerousActionCategory.LOGIN_LOGOUT -> "登录或注销"
        DangerousActionCategory.DELETE_CONTENT -> "删除内容"
        DangerousActionCategory.ACCOUNT_SECURITY -> "账号安全"
        DangerousActionCategory.SYSTEM_SETTINGS -> "系统设置"
    }

    private fun contextTexts(call: AgentToolCall, observation: Observation?): List<String> {
        if (observation == null) {
            return emptyList()
        }
        val nodes = observation.flattenNodes()
        val targets = when (call.name) {
            "tap" -> tapTargets(call.arguments, nodes)
            "press_key" -> {
                val key = call.arguments.stringOrNull("key")
                if (key.equals("DPAD_CENTER", ignoreCase = true)) {
                    listOfNotNull(nodes.firstOrNull { it.focused })
                } else {
                    emptyList()
                }
            }

            // 提交表单可能触发登录、支付或安装，检查当前焦点控件。
            "set_text" -> {
                if (call.arguments.booleanOrDefault("submit", false)) {
                    listOfNotNull(nodes.firstOrNull { it.focused })
                } else {
                    emptyList()
                }
            }

            else -> emptyList()
        }
        if (targets.isEmpty()) {
            return emptyList()
        }
        val texts = linkedSetOf<String>()
        targets.forEach { target ->
            val centerX = (target.bounds.left + target.bounds.right) / 2
            val centerY = (target.bounds.top + target.bounds.bottom) / 2
            nodes.forEach { node ->
                val nodeCenterX = (node.bounds.left + node.bounds.right) / 2
                val nodeCenterY = (node.bounds.top + node.bounds.bottom) / 2
                // 同时检查祖先（包含目标中心）和后代（中心落在目标内），
                // 避免危险文案挂在只有价格文本的容器上而漏判。
                val related = node.bounds.contains(centerX, centerY) ||
                    target.bounds.contains(nodeCenterX, nodeCenterY)
                if (related) {
                    node.displayText()?.trim()?.takeIf { it.isNotEmpty() }?.let { texts += it }
                    node.contentDescription?.trim()?.takeIf { it.isNotEmpty() }?.let { texts += it }
                }
            }
        }
        return texts.toList()
    }

    /** 参数里可能夹带危险指令的字段；只对强动作短语生效。 */
    private fun argumentTexts(call: AgentToolCall): List<String> {
        val texts = mutableListOf<String>()
        when (call.name) {
            "set_text" -> call.arguments.stringOrNull("text")?.let { texts += it }
            "search" -> call.arguments.stringOrNull("keyword")?.let { texts += it }
            "play", "switch_source" -> call.arguments.stringOrNull("keyword")?.let { texts += it }
            "ask_user" -> call.arguments.stringOrNull("question")?.let { texts += it }
        }
        return texts
    }

    /** 节点点击取目标节点；坐标点击取所有命中坐标的节点（含容器）。 */
    private fun tapTargets(arguments: JsonObject, nodes: List<UiNode>): List<UiNode> {
        val nodeId = arguments.stringOrNull("nodeId")
        if (nodeId != null) {
            return listOfNotNull(nodes.firstOrNull { it.nodeId == nodeId })
        }
        val x = arguments.intOrNull("x")
        val y = arguments.intOrNull("y")
        if (x == null || y == null) {
            return emptyList()
        }
        return nodes.filter { it.bounds.contains(x, y) }
    }

    private fun classifyToolName(
        name: String,
        semantics: List<DangerousActionSemantics> = emptyList(),
    ): DangerousActionCategory? {
        val lower = name.lowercase()
        TOOL_NAME_RULES.firstOrNull { (_, keywords) -> keywords.any { it in lower } }
            ?.first
            ?.let { return it }
        return semantics.firstOrNull { semantic ->
            semantic.toolNameKeywords.any { it.lowercase() in lower }
        }?.category
    }

    private fun classifyText(
        raw: String,
        strongOnly: Boolean = false,
        semantics: List<DangerousActionSemantics> = emptyList(),
    ): DangerousActionCategory? {
        val text = raw.trim()
        if (text.isEmpty()) {
            return null
        }
        val lower = text.lowercase()

        fun match(
            phrases: List<String>,
            exactLabels: Set<String>,
            keywords: List<String>,
        ): Boolean {
            // 强动作短语可以在任意长度文本中出现。
            if (phrases.any { it in lower }) {
                return true
            }
            if (strongOnly) {
                return false
            }
            // 短关键词只对很短的按钮标签生效，避免把介绍文本当成动作。
            if (exactLabels.any { it.lowercase() == lower }) {
                return true
            }
            return text.length <= MAX_SHORT_LABEL_LENGTH && keywords.any { it in lower }
        }

        // 账号安全先于登录，避免“注销账号”被归入普通登录。
        if (match(ACCOUNT_PHRASES, ACCOUNT_EXACT, ACCOUNT_KEYWORDS)) {
            return DangerousActionCategory.ACCOUNT_SECURITY
        }
        if (match(INSTALL_PHRASES, INSTALL_EXACT, INSTALL_KEYWORDS)) {
            return DangerousActionCategory.INSTALL_UNINSTALL
        }
        if (match(PAYMENT_PHRASES, PAYMENT_EXACT, PAYMENT_KEYWORDS)) {
            return DangerousActionCategory.PAYMENT_MEMBERSHIP
        }
        if (match(LOGIN_PHRASES, LOGIN_EXACT, LOGIN_KEYWORDS)) {
            return DangerousActionCategory.LOGIN_LOGOUT
        }
        if (match(DELETE_PHRASES, DELETE_EXACT, DELETE_KEYWORDS)) {
            return DangerousActionCategory.DELETE_CONTENT
        }
        if (match(SYSTEM_PHRASES, SYSTEM_EXACT, SYSTEM_KEYWORDS)) {
            return DangerousActionCategory.SYSTEM_SETTINGS
        }
        // 插件语义在通用词表之后追加，保持通用分类优先级稳定。
        return semantics.firstOrNull { semantic ->
            match(semantic.strongPhrases, semantic.exactLabels, semantic.shortLabelKeywords)
        }?.category
    }

    private fun signature(
        call: AgentToolCall,
        category: DangerousActionCategory,
        text: String,
    ): String = buildString {
        append(call.name)
        append(':')
        append(category.name)
        append(':')
        append(call.arguments.stringOrNull("nodeId") ?: "")
        append(':')
        append(text.lowercase().take(MAX_SIGNATURE_TEXT_LENGTH))
    }

    private fun JsonObject.stringOrNull(name: String): String? =
        (this[name] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.intOrNull(name: String): Int? =
        (this[name] as? JsonPrimitive)?.content?.toIntOrNull()

    private fun JsonObject.booleanOrDefault(name: String, default: Boolean): Boolean =
        (this[name] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: default

    private fun Bounds.contains(x: Int, y: Int): Boolean =
        x in left..right && y in top..bottom

    private const val MAX_SHORT_LABEL_LENGTH: Int = 6
    private const val MAX_REASON_TEXT_LENGTH: Int = 40
    private const val MAX_SIGNATURE_TEXT_LENGTH: Int = 60

    private val TOOL_NAME_RULES: List<Pair<DangerousActionCategory, List<String>>> = listOf(
        DangerousActionCategory.INSTALL_UNINSTALL to listOf("uninstall", "install"),
        DangerousActionCategory.PAYMENT_MEMBERSHIP to
            listOf("payment", "purchase", "subscribe", "membership", "checkout"),
        DangerousActionCategory.LOGIN_LOGOUT to listOf("login", "logout", "signin", "signout"),
        DangerousActionCategory.ACCOUNT_SECURITY to listOf("account", "password", "credential"),
        DangerousActionCategory.DELETE_CONTENT to listOf("delete", "remove", "clear_data"),
        DangerousActionCategory.SYSTEM_SETTINGS to listOf("system_setting", "settings", "permission"),
    )

    private val INSTALL_EXACT = setOf("安装", "卸载")
    private val PAYMENT_EXACT = setOf(
        "购买", "支付", "付费", "充值", "会员", "vip", "开通",
    )
    private val LOGIN_EXACT = setOf("登录", "注销", "退出登录")
    private val DELETE_EXACT = setOf("删除", "清空")
    private val ACCOUNT_EXACT = setOf("账号安全", "修改密码", "退出账号")
    private val SYSTEM_EXACT = setOf("设置", "系统设置")

    private val INSTALL_PHRASES = listOf(
        "立即安装", "确认安装", "安装应用", "应用安装", "确认卸载", "立即卸载", "卸载应用",
    )
    private val INSTALL_KEYWORDS = listOf("安装", "卸载", "install", "uninstall")
    private val PAYMENT_PHRASES = listOf(
        "立即购买", "确认支付", "开通会员", "开通vip", "立即开通", "续费", "订阅",
        "付费观看", "购买后观看", "会员专享", "仅限会员", "vip专享",
    )
    private val PAYMENT_KEYWORDS = listOf("支付", "购买", "付费", "充值", "会员", "vip")
    private val LOGIN_PHRASES = listOf("立即登录", "请先登录", "退出登录", "切换账号")
    private val LOGIN_KEYWORDS = listOf("登录", "注销", "logout", "sign in")
    private val DELETE_PHRASES = listOf(
        "删除内容", "删除记录", "删除观看记录", "删除收藏", "清除数据", "清空记录",
    )
    private val DELETE_KEYWORDS = listOf("删除", "清空")
    private val ACCOUNT_PHRASES = listOf(
        "账号安全", "修改密码", "更换密码", "找回密码", "绑定手机", "更换手机号",
        "实名认证", "注销账号", "退出账号", "解绑手机",
    )
    private val ACCOUNT_KEYWORDS = listOf("密码", "账号安全", "实名")
    private val SYSTEM_PHRASES = listOf(
        "系统设置", "开发者选项", "应用权限", "未知来源", "无障碍服务", "恢复出厂设置",
    )
    private val SYSTEM_KEYWORDS = listOf("系统设置", "开发者选项", "应用权限", "无障碍")
}

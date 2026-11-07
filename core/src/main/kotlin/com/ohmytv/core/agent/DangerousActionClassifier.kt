package com.ohmytv.core.agent

import com.ohmytv.core.device.Observation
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
    SYSTEM_SETTINGS,
}

/** 一次命中分类的危险动作。 */
data class DangerousAction(
    val category: DangerousActionCategory,
    val reason: String,
    /** 用于去重：同一危险动作被拒绝后不再重复询问。 */
    val signature: String,
)

/**
 * 对工具名和参数文本做保守分类。
 *
 * 只有目标节点/焦点节点的短标签，或明确的动作短语，才会命中；
 * “会员可享受高清画质”这类介绍文本不会被误判。
 */
object DangerousActionClassifier {

    fun classify(call: AgentToolCall, observation: Observation? = null): DangerousAction? {
        val texts = contextTexts(call, observation)
        if (texts.isEmpty()) {
            return null
        }
        texts.forEach { text ->
            val category = classifyText(text) ?: return@forEach
            val label = when (category) {
                DangerousActionCategory.INSTALL_UNINSTALL -> "安装或卸载"
                DangerousActionCategory.PAYMENT_MEMBERSHIP -> "支付或会员"
                DangerousActionCategory.LOGIN_LOGOUT -> "登录或注销"
                DangerousActionCategory.DELETE_CONTENT -> "删除内容"
                DangerousActionCategory.SYSTEM_SETTINGS -> "系统设置"
            }
            return DangerousAction(
                category = category,
                reason = "准备执行「${text.take(MAX_REASON_TEXT_LENGTH)}」（$label），需要确认",
                signature = signature(call, category, text),
            )
        }
        return null
    }

    private fun contextTexts(call: AgentToolCall, observation: Observation?): List<String> {
        if (observation == null) {
            return emptyList()
        }
        val nodes = observation.flattenNodes()
        val target = when (call.name) {
            "tap" -> {
                val nodeId = call.arguments.stringOrNull("nodeId")
                if (nodeId != null) {
                    nodes.firstOrNull { it.nodeId == nodeId }
                } else {
                    nodes.firstOrNull { it.focused }
                }
            }

            "press_key" -> {
                val key = call.arguments.stringOrNull("key")
                if (key.equals("DPAD_CENTER", ignoreCase = true)) {
                    nodes.firstOrNull { it.focused }
                } else {
                    null
                }
            }

            else -> null
        } ?: return emptyList()
        return listOfNotNull(
            target.displayText(),
            target.contentDescription?.trim()?.takeIf { it.isNotEmpty() },
        ).distinct()
    }

    private fun classifyText(raw: String): DangerousActionCategory? {
        val text = raw.trim()
        if (text.isEmpty()) {
            return null
        }
        val lower = text.lowercase()
        // 强动作短语可以在任意长度文本中出现；短关键词只对很短的按钮标签生效。
        fun match(
            phrases: List<String>,
            exactLabels: Set<String>,
            keywords: List<String>,
        ): Boolean {
            if (phrases.any { it in lower }) {
                return true
            }
            if (lower in exactLabels) {
                return true
            }
            return text.length <= MAX_SHORT_LABEL_LENGTH && keywords.any { it in lower }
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
        return null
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

    private const val MAX_SHORT_LABEL_LENGTH: Int = 6
    private const val MAX_REASON_TEXT_LENGTH: Int = 40
    private const val MAX_SIGNATURE_TEXT_LENGTH: Int = 60

    private val INSTALL_EXACT = setOf("安装", "卸载")
    private val PAYMENT_EXACT = setOf(
        "购买", "支付", "付费", "充值", "会员", "vip", "开通",
    )
    private val LOGIN_EXACT = setOf("登录", "注销", "退出登录")
    private val DELETE_EXACT = setOf("删除", "清空")
    private val SYSTEM_EXACT = setOf("设置", "系统设置")

    private val INSTALL_PHRASES = listOf("立即安装", "确认安装", "确认卸载", "立即卸载", "卸载应用")
    private val INSTALL_KEYWORDS = listOf("安装", "卸载", "install", "uninstall")
    private val PAYMENT_PHRASES = listOf(
        "立即购买", "确认支付", "开通会员", "开通vip", "立即开通", "续费", "订阅",
        "付费观看", "购买后观看", "会员专享", "仅限会员", "vip专享",
    )
    private val PAYMENT_KEYWORDS = listOf("支付", "购买", "付费", "充值", "会员", "vip")
    private val LOGIN_PHRASES = listOf("立即登录", "请先登录", "退出登录", "切换账号", "注销账号")
    private val LOGIN_KEYWORDS = listOf("登录", "注销", "logout", "sign in")
    private val DELETE_PHRASES = listOf("删除内容", "清除数据", "恢复出厂", "清空记录")
    private val DELETE_KEYWORDS = listOf("删除", "清空", "清除数据")
    private val SYSTEM_PHRASES = listOf("系统设置", "开发者选项", "应用权限", "未知来源", "无障碍服务")
    private val SYSTEM_KEYWORDS = listOf("系统设置", "开发者选项", "应用权限", "无障碍")
}

package com.ohmytv.core.agent

import com.ohmytv.core.device.Key
import com.ohmytv.core.device.SwipeDirection
import com.ohmytv.core.llm.LlmTool
import com.ohmytv.protocol.PlaybackActionNames
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Agent 可用的固定工具集合。不包含通用 shell 或任意 HTTP 工具。 */
object AgentToolSchema {

    val tools: List<LlmTool> = listOf(
        tool("observe", "读取当前电视界面 UI 树。") { },
        tool(
            "tap",
            "点击节点或屏幕坐标；优先使用 nodeId。",
            required = emptyList(),
        ) {
            putString("nodeId", "上一次观测中的节点路径")
            putInteger("x", "屏幕横坐标，与 nodeId 二选一")
            putInteger("y", "屏幕纵坐标，与 nodeId 二选一")
        },
        tool(
            "set_text",
            "向输入框写入文本，最多 200 字。",
            required = listOf("nodeId", "text"),
        ) {
            putString("nodeId", "输入框节点路径")
            putString("text", "要写入的文本，最多 200 字")
            putBoolean("submit", "写入后是否提交")
        },
        tool(
            "press_key",
            "发送固定按键。",
            required = listOf("key"),
        ) {
            putEnum("key", Key.values().map { it.name })
            putInteger("count", "按键次数，1..10")
        },
        tool(
            "swipe",
            "按固定方向滑动列表。",
            required = listOf("direction"),
        ) {
            putEnum("direction", SwipeDirection.values().map { it.name })
            putInteger("durationMs", "滑动时长，100..2000 毫秒")
        },
        tool(
            "launch_app",
            "启动白名单内的应用。",
            required = listOf("packageName"),
        ) {
            putString("packageName", "目标应用包名")
        },
        tool(
            "wait",
            "等待指定时间，最多 10000 毫秒。",
            required = listOf("ms"),
        ) {
            putInteger("ms", "等待毫秒数，1..10000")
        },
        tool("screenshot", "截图并返回是否黑屏；不返回图片内容。") {
            putString("reason", "截图原因")
        },
        tool("media_state", "读取当前播放状态。") { },
        tool(
            "ask_user",
            "任务需要用户补充信息时结束本轮并提示用户。",
            required = listOf("question"),
        ) {
            putString("question", "需要用户回答的问题")
        },
        tool("finish", "任务完成。") {
            putBoolean("success", "是否成功")
            putString("summary", "完成摘要")
            putString("title", "片名")
            putString("source", "来源")
            putInteger("episode", "剧集序号")
        },
        tool("fail", "任务无法继续。", required = listOf("reason")) {
            putString("reason", "失败原因")
        },
        tool("search", "调用影视仓远程搜索。", required = listOf("keyword")) {
            putString("keyword", "中文片名，最多 100 字")
        },
        tool("play", "搜索并起播；自动跳过黑屏、VIP、登录和购买来源。") {
            putString("keyword", "中文片名")
            putString("cardNodeId", "已选搜索结果节点路径")
            putInteger("episode", "剧集序号，从 1 开始")
            putBoolean("fullscreen", "是否进入全屏")
        },
        tool(
            "playback_action",
            "播放控制。",
            required = listOf("action"),
        ) {
            putEnum("action", PlaybackActionNames.ALL.toList())
        },
        tool(
            "switch_source",
            "重新起播并触发自动换源；当前来源仍可用时可能仍选择同一来源。",
            required = listOf("keyword"),
        ) {
            putString("keyword", "中文片名")
            putInteger("episode", "剧集序号，从 1 开始")
        },
    )

    val names: Set<String> = tools.map { it.name }.toSet()

    private fun tool(
        name: String,
        description: String,
        required: List<String> = emptyList(),
        properties: JsonObjectBuilder.() -> Unit,
    ): LlmTool = LlmTool(
        name = name,
        description = description,
        parametersJson = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject(properties))
            put(
                "required",
                buildJsonArray { required.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } },
            )
        }.toString(),
    )

    private fun JsonObjectBuilder.putString(name: String, description: String) {
        put(name, buildJsonObject {
            put("type", "string")
            put("description", description)
        })
    }

    private fun JsonObjectBuilder.putInteger(name: String, description: String) {
        put(name, buildJsonObject {
            put("type", "integer")
            put("description", description)
        })
    }

    private fun JsonObjectBuilder.putBoolean(name: String, description: String) {
        put(name, buildJsonObject {
            put("type", "boolean")
            put("description", description)
        })
    }

    private fun JsonObjectBuilder.putEnum(name: String, values: List<String>) {
        put(name, buildJsonObject {
            put("type", "string")
            put(
                "enum",
                buildJsonArray { values.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } },
            )
        })
    }
}

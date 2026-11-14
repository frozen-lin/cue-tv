package com.ohmytv.core.cache

import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.ScreenSize
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes
import java.security.MessageDigest

/**
 * 根据首帧观测计算 UI 指纹。
 *
 * 只取带 resource-id 的节点、焦点节点和屏幕尺寸，避免把整棵动态 UI 树
 * 都纳入哈希；文本只对焦点节点和纯文本节点取样，降低动态文本导致的误失效。
 */
object UiFingerprint {
    private const val MAX_KEY_NODES: Int = 200
    private const val MAX_TEXT_LENGTH: Int = 80

    fun compute(observation: Observation, screenSize: ScreenSize?): String {
        val keyNodes = observation.flattenNodes()
            .asSequence()
            .filter { it.resourceId != null || it.focused }
            .map { node ->
                val text = when {
                    node.focused -> node.displayText()
                    node.resourceId == null -> node.displayText()
                    else -> null
                }
                listOf(
                    node.resourceId.orEmpty(),
                    text.orEmpty().take(MAX_TEXT_LENGTH),
                    node.focused.toString(),
                ).joinToString("|")
            }
            .sorted()
            .take(MAX_KEY_NODES)
            .toList()

        val canonical = buildString {
            append(screenSize?.width ?: 0)
            append('x')
            append(screenSize?.height ?: 0)
            append('\n')
            keyNodes.forEach {
                append(it)
                append('\n')
            }
        }
        return sha256(canonical)
    }

    fun environment(
        observation: Observation,
        screenSize: ScreenSize?,
        targetPackageName: String?,
        targetAppVersion: String?,
        pluginId: String? = null,
    ): TaskCacheEnvironment = TaskCacheEnvironment(
        pluginId = pluginId,
        targetPackageName = targetPackageName ?: observation.packageName,
        targetAppVersion = targetAppVersion,
        uiFingerprint = compute(observation, screenSize),
        screenWidth = screenSize?.width,
        screenHeight = screenSize?.height,
    )

    private fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
    }
}

package com.ohmytv.core.apps.history

import com.ohmytv.core.device.DeviceGateway
import com.ohmytv.core.device.Key
import com.ohmytv.core.device.Observation
import com.ohmytv.core.device.UiNode
import com.ohmytv.core.device.displayText
import com.ohmytv.core.device.flattenNodes

/** 三个插件共用的历史页导航；插件只提供入口文案与按键序列。 */
class AppHistoryOpener(private val device: DeviceGateway) {
    suspend fun open(
        initial: Observation,
        packageName: String,
        appName: String,
        navigation: AppHistoryNavigation,
    ): AppHistoryOpenResult {
        var current = initial
        if (current.packageName != packageName) {
            val launch = device.launchApp(packageName)
            if (!launch.success) {
                return AppHistoryOpenResult(
                    success = false,
                    message = "打开${appName}失败：${launch.error ?: "设备拒绝启动"}",
                    observation = current,
                )
            }
            repeat(LAUNCH_SETTLE_ATTEMPTS) {
                current = device.observe()
                if (current.packageName == packageName) {
                    return@repeat
                }
                device.waitFor(LAUNCH_SETTLE_DELAY_MS)
            }
            if (current.packageName != packageName) {
                return AppHistoryOpenResult(
                    success = false,
                    message = "已启动${appName}，但界面尚未切换到该应用，请稍后再试",
                    observation = current,
                )
            }
            repeat(ENTRY_SETTLE_ATTEMPTS) {
                if (findFocused(current, navigation.entryLabels) != null) {
                    return@repeat
                }
                device.waitFor(ENTRY_SETTLE_DELAY_MS)
                current = device.observe()
            }
        }

        findFocused(current, navigation.entryLabels)?.let { entry ->
            return activate(entry, current, appName)
        }
        for (key in navigation.menuKeys) {
            val pressed = device.pressKey(key)
            if (!pressed.success) {
                return AppHistoryOpenResult(
                    success = false,
                    message = "导航到${appName}历史记录失败：${pressed.error ?: "按键未生效"}",
                    observation = current,
                )
            }
            current = device.observe()
            findFocused(current, navigation.entryLabels)?.let { entry ->
                return activate(entry, current, appName)
            }
        }
        findClickable(current, navigation.entryLabels)?.let { entry ->
            return activate(entry, current, appName)
        }
        return AppHistoryOpenResult(
            success = false,
            message = "没有找到${appName}的历史入口，请先回到应用首页再试",
            observation = current,
        )
    }

    private suspend fun activate(
        entry: UiNode,
        current: Observation,
        appName: String,
    ): AppHistoryOpenResult {
        val activated = if (entry.focused) {
            device.pressKey(Key.DPAD_CENTER)
        } else {
            device.tap(
                nodeId = entry.nodeId,
                expectedText = entry.text,
                expectedResourceId = entry.resourceId,
                expectedBounds = entry.bounds,
                expectedObservation = current,
            )
        }
        if (!activated.success) {
            return AppHistoryOpenResult(
                success = false,
                message = "打开${appName}历史记录失败：${activated.error ?: "入口点击未生效"}",
                observation = current,
            )
        }
        return AppHistoryOpenResult(
            success = true,
            message = "已打开${appName}历史记录",
            observation = device.observe(),
        )
    }

    private fun findFocused(observation: Observation, labels: List<String>): UiNode? =
        observation.flattenNodes().firstOrNull { it.focused && it.matches(labels) }

    private fun findClickable(observation: Observation, labels: List<String>): UiNode? =
        observation.flattenNodes().firstOrNull { it.clickable && it.matches(labels) }

    private fun UiNode.matches(labels: List<String>): Boolean {
        val label = displayText()?.trim().orEmpty()
        return labels.any { target ->
            val value = target.trim()
            label == value || (label.startsWith(value) && label.length <= value.length + 4)
        }
    }

    private companion object {
        const val LAUNCH_SETTLE_ATTEMPTS = 10
        const val LAUNCH_SETTLE_DELAY_MS = 500L
        const val ENTRY_SETTLE_ATTEMPTS = 6
        const val ENTRY_SETTLE_DELAY_MS = 300L
    }
}

package com.ohmytv.core.device

import com.ohmytv.protocol.DeviceLimits
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 解析 `uiautomator dump` 生成的 XML。
 *
 * nodeId 使用从根节点出发的子节点下标路径，与无障碍通道的路径格式一致。
 * 解析器禁用 DOCTYPE 和外部实体，并限制输入大小，避免 XXE 和内存耗尽。
 */
object UiAutomatorDumpParser {
    const val MAX_XML_BYTES: Int = 4 * 1024 * 1024
    const val MAX_NODES: Int = DeviceLimits.MAX_OBSERVATION_NODES
    const val MAX_DEPTH: Int = DeviceLimits.MAX_NODE_PATH_SEGMENTS - 1
    const val MAX_FIELD_LENGTH: Int = DeviceLimits.MAX_EXPECTED_FIELD_LENGTH

    private val BOUNDS_PATTERN = Regex("\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]")

    fun parse(xml: ByteArray, timestampMs: Long = 0L): Observation {
        if (xml.isEmpty()) {
            return errorObservation(timestampMs, "UI XML 为空")
        }
        if (xml.size > MAX_XML_BYTES) {
            return errorObservation(timestampMs, "UI XML 过大：${xml.size} 字节")
        }
        if (containsForbiddenDeclarations(xml)) {
            return errorObservation(timestampMs, "UI XML 包含不允许的声明")
        }
        return runCatching {
            val document = secureFactory().newDocumentBuilder()
                .parse(ByteArrayInputStream(xml))
            val hierarchy = document.documentElement
                ?: return errorObservation(timestampMs, "UI XML 缺少根节点")
            val state = WalkState()
            val nodes = mutableListOf<UiNode>()
            childElements(hierarchy).forEachIndexed { index, element ->
                walk(element, index.toString(), depth = 0, state = state, target = nodes)
            }
            val packageName = childElements(hierarchy)
                .asSequence()
                .mapNotNull { attribute(it, "package") }
                .firstOrNull()
            Observation(
                packageName = packageName,
                nodes = nodes,
                timestampMs = timestampMs,
                truncated = state.truncated,
                error = if (nodes.isEmpty()) UiObservationErrors.NO_ACCESSIBLE_NODES else null,
            )
        }.getOrElse {
            errorObservation(timestampMs, "UI XML 解析失败")
        }
    }

    private fun walk(
        element: Element,
        path: String,
        depth: Int,
        state: WalkState,
        target: MutableList<UiNode>,
    ) {
        if (state.count >= MAX_NODES) {
            state.truncated = true
            return
        }
        val resourceId = attribute(element, "resource-id")
        val isPassword = attribute(element, "password") == "true"
        val text = if (isPassword) {
            null
        } else {
            normalize(attribute(element, "text"))?.let { SensitiveTextRedactor.redactNodeText(it, resourceId) }
        }
        val description = if (isPassword) {
            null
        } else {
            normalize(attribute(element, "content-desc"))?.let(SensitiveTextRedactor::redact)
        }
        val className = normalize(attribute(element, "class"))
        val clickable = attribute(element, "clickable") == "true"
        val focusable = attribute(element, "focusable") == "true"
        val focused = attribute(element, "focused") == "true"

        if (text != null || description != null || resourceId != null || clickable || focusable) {
            target += UiNode(
                nodeId = path,
                text = text,
                contentDescription = description,
                resourceId = resourceId,
                className = className,
                bounds = parseBounds(attribute(element, "bounds")),
                clickable = clickable,
                focused = focused,
            )
            state.count += 1
        }

        if (depth >= MAX_DEPTH) {
            if (childElements(element).isNotEmpty()) {
                state.truncated = true
            }
            return
        }
        childElements(element).forEachIndexed { index, child ->
            walk(child, "$path.$index", depth + 1, state, target)
        }
    }

    private fun parseBounds(value: String?): Bounds {
        val match = value?.let(BOUNDS_PATTERN::matchEntire) ?: return Bounds(0, 0, 0, 0)
        return Bounds(
            left = match.groupValues[1].toIntOrNull() ?: 0,
            top = match.groupValues[2].toIntOrNull() ?: 0,
            right = match.groupValues[3].toIntOrNull() ?: 0,
            bottom = match.groupValues[4].toIntOrNull() ?: 0,
        )
    }

    private fun attribute(element: Element, name: String): String? =
        element.getAttribute(name).trim().takeIf { it.isNotEmpty() }

    private fun normalize(value: String?): String? {
        val trimmed = value?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return null
        }
        if (trimmed.length <= MAX_FIELD_LENGTH) {
            return trimmed
        }
        var end = MAX_FIELD_LENGTH
        if (Character.isHighSurrogate(trimmed[end - 1]) && Character.isLowSurrogate(trimmed[end])) {
            end += 1
        }
        return trimmed.take(end)
    }

    private fun childElements(element: Element): List<Element> {
        val children = mutableListOf<Element>()
        val nodes = element.childNodes
        for (index in 0 until nodes.length) {
            val child = nodes.item(index)
            if (child is Element) {
                children += child
            }
        }
        return children
    }

    /**
     * Android 的 XML 实现并不支持全部 JAXP 安全特性，因此逐项尝试设置；
     * 同时用 [containsForbiddenDeclarations] 做 DOCTYPE/ENTITY 兜底。
     */
    private fun secureFactory(): DocumentBuilderFactory {
        val factory = DocumentBuilderFactory.newInstance()
        // Android 的部分 JAXP 实现不支持 XInclude/外部实体开关，逐项尝试以免整体失败。
        runCatching { factory.isNamespaceAware = false }
        runCatching { factory.isXIncludeAware = false }
        runCatching { factory.isExpandEntityReferences = false }
        applyFeature(factory, XMLConstants.FEATURE_SECURE_PROCESSING, true)
        applyFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl", true)
        applyFeature(factory, "http://xml.org/sax/features/external-general-entities", false)
        applyFeature(factory, "http://xml.org/sax/features/external-parameter-entities", false)
        applyAttribute(factory, XMLConstants.ACCESS_EXTERNAL_DTD, "")
        applyAttribute(factory, XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        return factory
    }

    private fun applyFeature(factory: DocumentBuilderFactory, name: String, value: Boolean) {
        runCatching { factory.setFeature(name, value) }
    }

    private fun applyAttribute(factory: DocumentBuilderFactory, name: String, value: String) {
        runCatching { factory.setAttribute(name, value) }
    }

    private fun containsForbiddenDeclarations(xml: ByteArray): Boolean {
        val text = xml.toString(Charsets.UTF_8)
        return text.contains("<!DOCTYPE", ignoreCase = true) ||
            text.contains("<!ENTITY", ignoreCase = true)
    }

    private fun errorObservation(timestampMs: Long, message: String): Observation =
        Observation(timestampMs = timestampMs, error = message)

    private class WalkState {
        var count: Int = 0
        var truncated: Boolean = false
    }
}

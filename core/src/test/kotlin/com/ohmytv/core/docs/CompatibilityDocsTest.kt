package com.ohmytv.core.docs

import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 校验多品牌兼容相关文档与当前实现口径一致。
 *
 * 文档本身不是代码分支依据，但术语、兼容矩阵与交付说明需要和 `core/status`、
 * `app/accessibility` 的实际行为保持同一套说法，否则会误导真机补验与后续品牌适配。
 */
class CompatibilityDocsTest {

    private val glossary: String by lazy { read("GLOSSARY.md") }
    private val matrix: String by lazy { read(".scratch/multi-brand-compat/compatibility-matrix.md") }
    private val delivery: String by lazy { read("docs/DELIVERY.md") }
    private val followupSpec: String by lazy { read(".scratch/tv-real-device-followup/spec.md") }
    private val followupIssue: String by lazy {
        read(".scratch/tv-real-device-followup/issues/01-deferred-real-device-verification.md")
    }

    @Test
    fun `术语表包含保活策略词条并说明默认画中画`() {
        val definition = termDefinition(glossary, "保活策略")

        assertNotNull(definition, "GLOSSARY.md 缺少「保活策略」词条")
        assertTrue(
            definition.contains("画中画") || definition.contains("PiP"),
            "「保活策略」应说明默认画中画，实际：$definition",
        )
    }

    @Test
    fun `术语表包含无障碍启用词条并说明三段回退`() {
        val definition = termDefinition(glossary, "无障碍启用")

        assertNotNull(definition, "GLOSSARY.md 缺少「无障碍启用」词条")
        assertTrue(
            definition.contains("Shizuku") && definition.contains("手动"),
            "「无障碍启用」应说明 Shizuku 与手动回退，实际：$definition",
        )
    }

    @Test
    fun `兼容矩阵含品牌列与小米实测行`() {
        assertTrue(
            matrix.contains("品牌/型号") && matrix.contains("Android 版本") &&
                matrix.contains("无障碍入口") && matrix.contains("Shizuku"),
            "兼容矩阵应保留品牌/型号、Android 版本、无障碍入口、Shizuku 列",
        )

        val xiaomiRow = matrix.lineSequence().firstOrNull { it.contains("MiTV-MTEQ0") }
        assertNotNull(xiaomiRow, "兼容矩阵缺少小米 MiTV-MTEQ0 实测行")
        assertTrue(xiaomiRow.contains("10 (API 29)"), "小米行应记录 Android 10 (API 29)")
        assertTrue(xiaomiRow.contains("画中画"), "小米行应记录画中画保活")
        assertTrue(xiaomiRow.contains("Shizuku"), "小米行应记录 Shizuku 可用")
    }

    @Test
    fun `兼容矩阵说明保活默认画中画与无障碍三段回退`() {
        assertTrue(
            matrix.contains("默认") && matrix.contains("画中画"),
            "兼容矩阵应说明保活默认画中画",
        )
        assertTrue(
            matrix.contains("canWrite") && matrix.contains("Shizuku") && matrix.contains("Manual"),
            "兼容矩阵应记录 canWrite → Shizuku → Manual 三段回退",
        )
        assertTrue(
            matrix.contains("不改代码分支") || matrix.contains("不驱动代码分支"),
            "兼容矩阵应声明只记录事实、不驱动代码分支",
        )
    }

    @Test
    fun `兼容矩阵保留新增条目模板`() {
        assertTrue(matrix.contains("新增条目模板"), "兼容矩阵缺少新增条目模板")
        listOf("品牌/型号", "保活", "无障碍入口", "Shizuku", "来源").forEach { field ->
            assertTrue(matrix.contains(field), "新增条目模板缺少字段：$field")
        }
    }

    @Test
    fun `交付说明含多品牌兼容小节与能力探测`() {
        assertTrue(
            delivery.lineSequence().any { it.trimStart().startsWith("#") && it.contains("多品牌/型号兼容") },
            "docs/DELIVERY.md 缺少「多品牌/型号兼容」小节",
        )
        assertTrue(
            delivery.contains("能力探测") || delivery.contains("运行时探测"),
            "「多品牌/型号兼容」应说明能力探测",
        )
    }

    @Test
    fun `交付说明含画中画保活与无障碍三段回退`() {
        assertTrue(delivery.contains("画中画"), "「多品牌/型号兼容」应说明画中画保活")
        assertTrue(
            delivery.contains("canWrite") && delivery.contains("Shizuku") && delivery.contains("Manual"),
            "「多品牌/型号兼容」应说明 canWrite → Shizuku → Manual 三段回退",
        )
    }

    @Test
    fun `交付说明声明未按厂商硬编码分支`() {
        assertTrue(
            delivery.contains("硬编码"),
            "「多品牌/型号兼容」应说明未按厂商硬编码分支",
        )
    }

    @Test
    fun `真机补验规格与工单引用多品牌兼容 feature`() {
        assertTrue(
            followupSpec.contains(".scratch/multi-brand-compat"),
            "真机补验规格应引用多品牌兼容 feature",
        )
        assertTrue(
            followupIssue.contains(".scratch/multi-brand-compat"),
            "真机补验工单应引用多品牌兼容 feature",
        )
    }

    /** 取出 `**词条**：` 开头的一段定义，直到空行或下一个标题。 */
    private fun termDefinition(text: String, term: String): String? {
        val lines = text.lines()
        val start = lines.indexOfFirst { it.startsWith("**$term") }
        if (start < 0) return null
        val body = StringBuilder(lines[start])
        for (index in start + 1 until lines.size) {
            val line = lines[index]
            if (line.isBlank() || line.startsWith("#") || line.startsWith("**")) break
            body.appendLine(line)
        }
        return body.toString().trim()
    }

    private fun read(relativePath: String): String = File(repoRoot(), relativePath).readText()

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile && File(dir, "GLOSSARY.md").isFile) {
                return dir
            }
            dir = dir.parentFile
        }
        error("找不到仓库根目录（应同时包含 settings.gradle.kts 与 GLOSSARY.md）")
    }
}

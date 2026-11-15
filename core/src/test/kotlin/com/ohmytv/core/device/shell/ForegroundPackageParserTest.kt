package com.ohmytv.core.device.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ForegroundPackageParserTest {

    @Test
    fun `从 mResumedActivity 提取包名`() {
        val output = """
            ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)
              mResumedActivity: ActivityRecord{40ce47d u0 com.ktcp.video/.activity.onepage.HomeSingleTaskActivity t9968}
        """.trimIndent()

        assertEquals("com.ktcp.video", ForegroundPackageParser.parse(output))
    }

    @Test
    fun `从 mCurrentFocus 提取包名`() {
        val output = "  mCurrentFocus=Window{d2f1b u0 com.huawei.himovceie/com.github.tvbox.osc.ui.activity.HomeActivity}"

        assertEquals("com.huawei.himovceie", ForegroundPackageParser.parse(output))
    }

    @Test
    fun `从 mFocusedApp 提取包名`() {
        val output = "  mFocusedApp=AppWindowToken{1a2b3 t9960 token=Token{abc ActivityRecord{1 u0 com.cibn.tv/.MainActivity}}}"

        assertEquals("com.cibn.tv", ForegroundPackageParser.parse(output))
    }

    @Test
    fun `无法识别时返回 null`() {
        assertNull(ForegroundPackageParser.parse("no activity info here"))
    }
}

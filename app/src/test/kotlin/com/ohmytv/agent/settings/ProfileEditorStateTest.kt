package com.ohmytv.agent.settings

import com.ohmytv.core.settings.LlmProfileSummary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileEditorStateTest {

    @Test
    fun `没有档案时提示保存会创建默认配置`() {
        val state = ProfileEditorStateResolver.resolve(null)

        assertNull(state.profileName)
        assertTrue(state.createsDefaultOnSave)
    }

    @Test
    fun `存在生效档案时展示档案名`() {
        val state = ProfileEditorStateResolver.resolve(summary(name = "家里 Key"))

        assertEquals("家里 Key", state.profileName)
        assertFalse(state.createsDefaultOnSave)
    }

    @Test
    fun `首次保存后报告已创建默认配置`() {
        val before = ProfileEditorStateResolver.resolve(null)

        assertEquals(ProfileSaveOutcome.CREATED_DEFAULT, ProfileEditorStateResolver.saveOutcome(before))
    }

    @Test
    fun `编辑已有档案后报告已更新生效档案`() {
        val before = ProfileEditorStateResolver.resolve(summary(name = "家里 Key"))

        assertEquals(ProfileSaveOutcome.UPDATED_ACTIVE, ProfileEditorStateResolver.saveOutcome(before))
    }

    private fun summary(name: String): LlmProfileSummary = LlmProfileSummary(
        id = "p1",
        name = name,
        endpoint = "https://api.example.test/v1",
        model = "qwen-plus",
        maskedApiKey = "tes****1234",
        hasApiKey = true,
        active = true,
        configured = true,
    )
}

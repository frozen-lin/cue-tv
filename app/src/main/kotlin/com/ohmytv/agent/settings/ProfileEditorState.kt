package com.ohmytv.agent.settings

import com.ohmytv.core.settings.LlmProfileSummary

/** 设置页档案区的展示状态，不包含 API Key 明文。 */
data class ProfileEditorState(
    val profileName: String?,
    val createsDefaultOnSave: Boolean,
)

/** 保存成功后需要展示的提示类型。 */
enum class ProfileSaveOutcome {
    UPDATED_ACTIVE,
    CREATED_DEFAULT,
}

/**
 * 设置页档案状态的纯逻辑。
 *
 * 设置页只编辑当前生效档案；没有档案时保存会创建「默认配置」。
 */
object ProfileEditorStateResolver {

    fun resolve(active: LlmProfileSummary?): ProfileEditorState = ProfileEditorState(
        profileName = active?.name,
        createsDefaultOnSave = active == null,
    )

    fun saveOutcome(before: ProfileEditorState): ProfileSaveOutcome =
        if (before.createsDefaultOnSave) {
            ProfileSaveOutcome.CREATED_DEFAULT
        } else {
            ProfileSaveOutcome.UPDATED_ACTIVE
        }
}

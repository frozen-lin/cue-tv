package com.ohmytv.core.settings

/** 多份配置档案的读写接口。 */
interface ProfileRepository {
    /** 全部档案，按保存顺序返回；仅运行时内部使用，包含解密后的 Key。 */
    fun listProfiles(): List<LlmProfile>

    /** 全部档案摘要，不包含 API Key 明文。 */
    fun listSummaries(): List<LlmProfileSummary>

    /** 当前生效档案；没有档案时返回 null。 */
    fun activeProfile(): LlmProfile?

    /** 当前生效档案 ID；没有档案时返回 null。 */
    fun activeProfileId(): String?

    /** 新增或更新档案，并把该档案设为生效。 */
    fun saveProfile(profile: LlmProfile): LlmProfile

    /** 切换生效档案；档案不存在时返回 false。 */
    fun activateProfile(id: String): Boolean

    /** 删除档案；删除生效档案后回退到列表第一份，删完则回到未配置。 */
    fun deleteProfile(id: String): Boolean
}

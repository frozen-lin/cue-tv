package com.ohmytv.core.status

/**
 * 安全设置读写抽象。
 *
 * Android 层用 WRITE_SECURE_SETTINGS 权限实现；未授权时由调用方回退到其他通道。
 */
interface SecureSettings {
    /** 是否已授予写入安全设置的权限。 */
    fun canWrite(): Boolean

    /** 读取指定安全设置项；读取失败返回 null。 */
    fun read(key: String): String?

    /** 写入指定安全设置项；返回是否写入成功。 */
    fun write(key: String, value: String): Boolean
}

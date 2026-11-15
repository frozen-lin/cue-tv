package com.ohmytv.agent.accessibility

import com.ohmytv.core.device.shell.ShellCommand
import com.ohmytv.core.device.shell.ShellResult
import com.ohmytv.core.device.shell.ShellRunner
import com.ohmytv.core.status.SecureSettings

/** 记录写入内容的安全设置假实现。 */
class FakeSecureSettings(
    private val canWrite: Boolean = false,
    private val writeSucceeds: Boolean = true,
) : SecureSettings {

    var existing: String? = null
    val writes = mutableMapOf<String, String>()

    override fun canWrite(): Boolean = canWrite

    override fun read(key: String): String? = existing

    override fun write(key: String, value: String): Boolean {
        if (!writeSucceeds) {
            return false
        }
        writes[key] = value
        return true
    }
}

/** 记录命令的 shell 假实现。 */
class RecordingShellRunner(
    private val handler: (ShellCommand) -> ShellResult = { textResult("") },
) : ShellRunner {

    val commands = mutableListOf<ShellCommand>()

    override suspend fun run(
        command: ShellCommand,
        timeoutMs: Long,
        maxOutputBytes: Int,
    ): ShellResult {
        commands += command
        return handler(command)
    }
}

/** 成功的 shell 结果。 */
fun textResult(text: String): ShellResult = ShellResult(
    stdout = text.toByteArray(),
    stderr = "",
    exitCode = 0,
)

/** 失败的 shell 结果。 */
fun failedResult(message: String): ShellResult = ShellResult(
    stdout = ByteArray(0),
    stderr = message,
    exitCode = 1,
    message = message,
)

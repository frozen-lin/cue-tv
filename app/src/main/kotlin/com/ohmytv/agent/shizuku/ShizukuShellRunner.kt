package com.ohmytv.agent.shizuku

import com.ohmytv.core.device.shell.ShellCommand
import com.ohmytv.core.device.shell.ShellExecutor
import com.ohmytv.core.device.shell.ShellProcessHandle
import com.ohmytv.core.device.shell.ShellResult
import com.ohmytv.core.device.shell.ShellRunner
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * 把固定 argv 模板交给 Shizuku 执行。
 *
 * [ShellExecutor] 负责串行化、并发读取和超时；本类只做平台进程适配。
 * 不提供 `sh -c` 或任何拼接入口。
 */
class ShizukuShellRunner : ShellRunner {
    private val executor = ShellExecutor { argv ->
        val process = Shizuku.newProcess(argv.toTypedArray(), null, null)
        ShizukuProcessHandle(process)
    }

    override suspend fun run(
        command: ShellCommand,
        timeoutMs: Long,
        maxOutputBytes: Int,
    ): ShellResult = executor.run(command, timeoutMs, maxOutputBytes)
}

private class ShizukuProcessHandle(
    private val process: ShizukuRemoteProcess,
) : ShellProcessHandle {
    override fun stdout(): InputStream = process.inputStream

    override fun stderr(): InputStream = process.errorStream

    override fun waitFor(timeoutMs: Long): Boolean =
        process.waitForTimeout(timeoutMs, TimeUnit.MILLISECONDS)

    override fun destroy() {
        runCatching { process.destroy() }
    }

    override fun exitValue(): Int = process.exitValue()
}

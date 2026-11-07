package com.ohmytv.core.device.shell

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/** 允许执行的固定命令：argv 直接传给进程，不经过 shell 解析。 */
data class ShellCommand(val argv: List<String>) {
    init {
        require(argv.isNotEmpty()) { "命令不能为空" }
    }

    /** 仅用于日志的名称，不包含参数，避免凭证泄漏。 */
    val name: String
        get() = argv.first().substringAfterLast('/')
}

/** 结构化失败原因，便于网关映射为面向用户的提示。 */
enum class ShellFailure {
    NOT_RUNNING,
    UNAUTHORIZED,
    BINDER_DEAD,
    TIMEOUT,
    OUTPUT_LIMIT,
    IO,
    UNKNOWN,
}

/** 一次 shell 执行的结果。stdout 可能是二进制（截图）。 */
class ShellResult(
    val stdout: ByteArray,
    val stderr: String,
    val exitCode: Int,
    val failure: ShellFailure? = null,
    val message: String? = null,
) {
    val success: Boolean
        get() = failure == null && exitCode == 0

    fun stdoutText(): String = stdout.toString(Charsets.UTF_8)
}

/** 命令执行器抽象，Shizuku 与测试夹具都实现它。 */
interface ShellRunner {
    suspend fun run(
        command: ShellCommand,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        maxOutputBytes: Int = DEFAULT_MAX_OUTPUT_BYTES,
    ): ShellResult

    companion object {
        const val DEFAULT_TIMEOUT_MS: Long = 10_000L
        const val DEFAULT_MAX_OUTPUT_BYTES: Int = 4 * 1024 * 1024
    }
}

/**
 * 平台无关的远程进程句柄。Android 侧用 ShizukuRemoteProcess 适配，
 * JVM 测试使用假的管道进程。
 */
interface ShellProcessHandle {
    fun stdout(): InputStream

    fun stderr(): InputStream

    /** 等待进程结束，返回是否在超时前结束。 */
    fun waitFor(timeoutMs: Long): Boolean

    fun destroy()

    /** 只能在进程结束后调用。 */
    fun exitValue(): Int
}

/**
 * 串行执行 shell 命令，并发读取 stdout/stderr，避免大输出把管道写满。
 */
class ShellExecutor(
    private val startProcess: (List<String>) -> ShellProcessHandle,
) : ShellRunner {
    private val mutex = Mutex()

    override suspend fun run(
        command: ShellCommand,
        timeoutMs: Long,
        maxOutputBytes: Int,
    ): ShellResult = coroutineScope {
        mutex.withLock {
            executeLocked(command, timeoutMs, maxOutputBytes)
        }
    }

    private suspend fun executeLocked(
        command: ShellCommand,
        timeoutMs: Long,
        maxOutputBytes: Int,
    ): ShellResult = coroutineScope {
        require(timeoutMs > 0) { "超时时间必须大于 0" }
        require(maxOutputBytes > 0) { "输出上限必须大于 0" }
        val process = try {
            startProcess(command.argv)
        } catch (error: CancellationException) {
            throw error
        } catch (error: SecurityException) {
            return@coroutineScope failed(ShellFailure.UNAUTHORIZED, "Shizuku 未授权")
        } catch (error: IllegalStateException) {
            return@coroutineScope failed(ShellFailure.NOT_RUNNING, "Shizuku 未运行")
        } catch (error: IOException) {
            return@coroutineScope failed(ShellFailure.IO, "无法启动命令进程")
        } catch (error: RuntimeException) {
            return@coroutineScope failed(ShellFailure.BINDER_DEAD, "Shizuku 连接已断开")
        } catch (error: Exception) {
            return@coroutineScope failed(ShellFailure.UNKNOWN, "命令启动失败")
        }

        val limited = AtomicBoolean(false)
        val stdoutJob = async(Dispatchers.IO) {
            readLimited(process.stdout(), maxOutputBytes) { limited.set(true) }
        }
        val stderrJob = async(Dispatchers.IO) {
            readLimited(process.stderr(), maxOutputBytes) { limited.set(true) }
        }

        val finished = try {
            withContext(Dispatchers.IO) { process.waitFor(timeoutMs) }
        } catch (error: CancellationException) {
            process.destroy()
            throw error
        } catch (error: SecurityException) {
            process.destroy()
            return@coroutineScope failed(ShellFailure.UNAUTHORIZED, "Shizuku 未授权")
        } catch (error: IllegalStateException) {
            process.destroy()
            return@coroutineScope failed(ShellFailure.NOT_RUNNING, "Shizuku 未运行")
        } catch (error: RuntimeException) {
            process.destroy()
            return@coroutineScope failed(ShellFailure.BINDER_DEAD, "Shizuku 连接已断开")
        }
        if (!finished) {
            process.destroy()
        }
        val stdoutResult = runCatching {
            withTimeoutOrNull(READ_DRAIN_TIMEOUT_MS) { stdoutJob.await() }
        }.getOrNull()
        if (stdoutResult == null) {
            stdoutJob.cancel()
        }
        val stderrResult = runCatching {
            withTimeoutOrNull(READ_DRAIN_TIMEOUT_MS) { stderrJob.await() }
        }.getOrNull()
        if (stderrResult == null) {
            stderrJob.cancel()
        }
        val stdout = stdoutResult ?: ByteArray(0)
        val stderrText = (stderrResult ?: ByteArray(0)).toString(Charsets.UTF_8)

        if (!finished) {
            val failure = if (limited.get()) ShellFailure.OUTPUT_LIMIT else ShellFailure.TIMEOUT
            return@coroutineScope ShellResult(
                stdout = stdout,
                stderr = stderrText,
                exitCode = -1,
                failure = failure,
                message = if (failure == ShellFailure.OUTPUT_LIMIT) "命令输出过大" else "命令执行超时",
            )
        }
        if (limited.get()) {
            process.destroy()
            return@coroutineScope ShellResult(
                stdout = stdout,
                stderr = stderrText,
                exitCode = -1,
                failure = ShellFailure.OUTPUT_LIMIT,
                message = "命令输出过大",
            )
        }
        val exitCode = runCatching { process.exitValue() }.getOrDefault(-1)
        ShellResult(stdout = stdout, stderr = stderrText, exitCode = exitCode)
    }

    private suspend fun readLimited(
        stream: InputStream,
        limit: Int,
        onLimit: () -> Unit,
    ): ByteArray = withContext(Dispatchers.IO) {
        try {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) {
                    break
                }
                val remaining = limit - output.size()
                if (remaining <= 0) {
                    onLimit()
                    break
                }
                if (read > remaining) {
                    output.write(buffer, 0, remaining)
                    onLimit()
                    break
                }
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        } catch (error: CancellationException) {
            throw error
        } catch (_: IOException) {
            ByteArray(0)
        } finally {
            runCatching { stream.close() }
        }
    }

    private fun failed(failure: ShellFailure, message: String): ShellResult = ShellResult(
        stdout = ByteArray(0),
        stderr = "",
        exitCode = -1,
        failure = failure,
        message = message,
    )

    private companion object {
        const val READ_DRAIN_TIMEOUT_MS: Long = 1_000L
    }
}

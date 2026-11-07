package com.ohmytv.core.device.shell

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShellExecutorTest {

    private val echo = ShellCommand(listOf("/system/bin/echo", "hi"))

    @Test
    fun `并发读取 stdout 和 stderr 避免管道阻塞`() = runBlocking {
        val stdoutPayload = ByteArray(64 * 1024) { 'a'.code.toByte() }
        val stderrPayload = ByteArray(64 * 1024) { 'b'.code.toByte() }
        val stdoutPipe = PipedInputStream(8 * 1024)
        val stderrPipe = PipedInputStream(8 * 1024)
        val stdoutWriter = PipedOutputStream(stdoutPipe)
        val stderrWriter = PipedOutputStream(stderrPipe)
        val stdoutDone = CountDownLatch(1)
        val stderrDone = CountDownLatch(1)
        Thread {
            stdoutWriter.write(stdoutPayload)
            stdoutWriter.close()
            stdoutDone.countDown()
        }.start()
        Thread {
            stderrWriter.write(stderrPayload)
            stderrWriter.close()
            stderrDone.countDown()
        }.start()
        val handle = FakeProcess(
            stdout = stdoutPipe,
            stderr = stderrPipe,
            wait = {
                // 只有两个管道都被读完，写入线程才会结束；顺序读取会在这里超时。
                stdoutDone.await(2, TimeUnit.SECONDS) &&
                    stderrDone.await(2, TimeUnit.SECONDS)
            },
            onDestroy = {
                runCatching { stdoutPipe.close() }
                runCatching { stderrPipe.close() }
            },
        )

        val result = ShellExecutor { handle }.run(echo, timeoutMs = 5_000L)

        assertTrue(result.success)
        assertEquals(stdoutPayload.size, result.stdout.size)
        assertEquals(stderrPayload.size, result.stderr.length)
    }

    @Test
    fun `超时后销毁进程并返回结构化超时`() = runBlocking {
        val handle = FakeProcess(
            stdout = ByteArrayInputStream(ByteArray(0)),
            stderr = ByteArrayInputStream(ByteArray(0)),
            wait = { false },
        )

        val result = ShellExecutor { handle }.run(echo, timeoutMs = 100L)

        assertEquals(ShellFailure.TIMEOUT, result.failure)
        assertFalse(result.success)
        assertTrue(handle.destroyed)
    }

    @Test
    fun `命令串行执行`() = runBlocking {
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        val executor = ShellExecutor {
            val current = active.incrementAndGet()
            maxActive.accumulateAndGet(current) { left, right -> maxOf(left, right) }
            FakeProcess(
                stdout = ByteArrayInputStream("ok".toByteArray()),
                stderr = ByteArrayInputStream(ByteArray(0)),
                wait = {
                    Thread.sleep(30)
                    active.decrementAndGet()
                    true
                },
            )
        }

        coroutineScope {
            (1..5).map { async { executor.run(echo) } }.awaitAll()
        }

        assertEquals(1, maxActive.get())
    }

    @Test
    fun `输出超过上限时返回结构化错误并销毁进程`() = runBlocking {
        val payload = ByteArray(10_000) { 'x'.code.toByte() }
        val handle = FakeProcess(
            stdout = ByteArrayInputStream(payload),
            stderr = ByteArrayInputStream(ByteArray(0)),
            wait = { true },
        )

        val result = ShellExecutor { handle }.run(echo, maxOutputBytes = 1_024)

        assertEquals(ShellFailure.OUTPUT_LIMIT, result.failure)
        assertEquals(1_024, result.stdout.size)
        assertTrue(handle.destroyed)
    }

    @Test
    fun `非零退出码保留输出但不标记为成功`() = runBlocking {
        val handle = FakeProcess(
            stdout = ByteArrayInputStream("partial".toByteArray()),
            stderr = ByteArrayInputStream("boom".toByteArray()),
            wait = { true },
            exitCode = 7,
        )

        val result = ShellExecutor { handle }.run(echo)

        assertFalse(result.success)
        assertNull(result.failure)
        assertEquals(7, result.exitCode)
        assertEquals("boom", result.stderr)
        assertEquals("partial", result.stdoutText())
    }

    @Test
    fun `启动进程异常映射到结构化失败`() = runBlocking {
        assertEquals(
            ShellFailure.NOT_RUNNING,
            ShellExecutor { throw IllegalStateException("binder haven't been received") }.run(echo).failure,
        )
        assertEquals(
            ShellFailure.UNAUTHORIZED,
            ShellExecutor { throw SecurityException("denied") }.run(echo).failure,
        )
        assertEquals(
            ShellFailure.BINDER_DEAD,
            ShellExecutor { throw RuntimeException("remote dead") }.run(echo).failure,
        )
        assertEquals(
            ShellFailure.IO,
            ShellExecutor { throw IOException("broken pipe") }.run(echo).failure,
        )
    }

    private class FakeProcess(
        private val stdout: InputStream,
        private val stderr: InputStream,
        private val wait: (Long) -> Boolean,
        private val exitCode: Int = 0,
        private val onDestroy: () -> Unit = {},
    ) : ShellProcessHandle {
        @Volatile
        var destroyed: Boolean = false
            private set

        override fun stdout(): InputStream = stdout

        override fun stderr(): InputStream = stderr

        override fun waitFor(timeoutMs: Long): Boolean = wait(timeoutMs)

        override fun destroy() {
            destroyed = true
            onDestroy()
        }

        override fun exitValue(): Int = exitCode
    }
}

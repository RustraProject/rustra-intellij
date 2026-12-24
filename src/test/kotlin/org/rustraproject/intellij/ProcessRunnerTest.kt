package org.rustraproject.intellij

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@Timeout(20)
class ProcessRunnerTest {
    @TempDir lateinit var root: Path

    private fun args(vararg params: String): List<String> {
        val klass = CommandFixture::class.java
        val classes = Path.of(System.getProperty("rustra.fixture.path"))
        return listOf("-cp", classes.toString(), klass.name) + params
    }

    @Test fun preservesUtf8OutputAndLiteralShellCharacters() {
        val literal = "test & echo x > injected"
        val output = ProcessRunner().run(javaExecutable(), root, args("echo", literal))
        assertEquals(Output(1, "فروشگاه $literal"), output)
        assertFalse(Files.exists(root.resolve("injected")))
    }

    @Test fun handlesMissingProgram() {
        assertThrows(CliProblem::class.java) {
            ProcessRunner().run(root.resolve("no-such-cli"), root, emptyList())
        }
    }

    @Test fun capsOutput() {
        val failure = assertThrows(CliProblem::class.java) {
            ProcessRunner(limit = 100).run(javaExecutable(), root, args("flood"))
        }
        assertTrue(failure.message.orEmpty().contains("limit"))
    }

    @Test fun timesOut() {
        val failure = assertThrows(CliProblem::class.java) {
            ProcessRunner(Duration.ofMillis(600)).run(javaExecutable(), root, args("block"))
        }
        assertTrue(failure.message.orEmpty().contains("timed out"))
    }

    @Test fun cancellationReapsTheProcess() {
        val failure = AtomicReference<Throwable>()
        val started = root.resolve("started")
        val worker = Thread.ofPlatform().start {
            try {
                ProcessRunner().run(javaExecutable(), root, args("block"))
            } catch (e: Exception) {
                failure.set(e)
            }
        }
        try {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while ((!Files.exists(started) || Files.size(started) == 0L) && worker.isAlive && System.nanoTime() < deadline) {
                java.util.concurrent.locks.LockSupport.parkNanos(10_000_000L)
            }
            val pid = Files.readString(started).toLong()
            val handle = ProcessHandle.of(pid).orElseThrow()
            worker.interrupt()
            worker.join(3000)
            assertInstanceOf(InterruptedException::class.java, failure.get())
            handle.onExit().get(5, TimeUnit.SECONDS)
            assertFalse(handle.isAlive)
        } finally {
            worker.interrupt()
        }
    }
}

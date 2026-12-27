package org.rustraproject.intellij

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

internal class CliProblem(message: String) : Exception(message)

internal data class Output(val exit: Int, val json: String)

/** Called from an interruptible background job. Never sends commands to a shell. */
internal class ProcessRunner(
    private val timeout: Duration = Duration.ofSeconds(45),
    private val limit: Int = 2 * 1024 * 1024,
) {
    fun run(binary: Path, directory: Path, args: List<String>): Output {
        require(binary.isAbsolute && directory.isAbsolute)
        val process = try {
            ProcessBuilder(listOf(binary.toString()) + args)
                .directory(directory.toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
        } catch (_: IOException) {
            throw CliProblem("Could not start Rustra. Check the executable, permissions and working directory.")
        }

        val deadline = System.nanoTime() + timeout.toNanos()
        val reader = FutureTask { readOutput(process.inputStream) }
        try {
            process.outputStream.close()
            Thread.ofVirtual().name("Rustra CLI output").start(reader)
            val json = reader.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
            if (!process.waitFor(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)) throw TimeoutException()
            return Output(process.exitValue(), json)
        } catch (_: TimeoutException) {
            throw CliProblem("Rustra timed out. Check the CLI and Cargo installation.")
        } catch (e: ExecutionException) {
            throw e.cause as? CliProblem ?: CliProblem("Could not read the CLI response.")
        } catch (_: IOException) {
            throw CliProblem("Could not communicate with Rustra.")
        } finally {
            if (process.isAlive) {
                val children = process.descendants().use { it.toList() }
                children.asReversed().forEach { it.destroyForcibly() }
                process.destroyForcibly()
                // Windows keeps the working directory locked until the process has actually exited.
                process.waitFor(2, TimeUnit.SECONDS)
            }
            reader.cancel(true)
        }
    }

    private fun readOutput(input: InputStream): String = input.use {
        val bytes = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val count = it.read(buf)
            if (count < 0) break
            if (bytes.size() + count > limit) throw CliProblem("The Rustra response exceeds the output limit.")
            bytes.write(buf, 0, count)
        }
        bytes.toByteArray().decodeToString(throwOnInvalidSequence = true)
    }
}

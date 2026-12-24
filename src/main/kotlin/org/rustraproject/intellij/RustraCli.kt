package org.rustraproject.intellij

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

internal val isWindows = File.separatorChar == '\\'
internal val executableName = if (isWindows) "rustra.exe" else "rustra"

private fun absolute(text: String): Path? = try {
    Path.of(text).takeIf { it.isAbsolute }?.normalize()
} catch (_: InvalidPathException) {
    null
}

private fun Path.canRun(): Boolean =
    (!isWindows || fileName.toString().endsWith(".exe", ignoreCase = true)) &&
        Files.isRegularFile(this) && Files.isExecutable(this)

internal data class CliSettings(val binary: String = "", val framework: String = "") {
    fun executable(path: String = System.getenv("PATH").orEmpty()): Path {
        val candidate = if (binary.isBlank()) {
            path.splitToSequence(File.pathSeparatorChar)
                .mapNotNull { absolute(it.trim('"')) }
                .map { it.resolve(executableName) }
                .firstOrNull { it.canRun() }
        } else {
            absolute(binary)?.takeIf { it.canRun() }
        } ?: throw CliProblem("Cannot find an executable Rustra CLI. Set an absolute path in Settings > Tools > Rustra.")
        return try {
            candidate.toRealPath()
        } catch (_: IOException) {
            throw CliProblem("Cannot resolve the Rustra CLI path.")
        }
    }

    fun workspace(): Path? {
        if (framework.isBlank()) return null
        return absolute(framework)?.takeIf { Files.isRegularFile(it.resolve("crates/rustra/Cargo.toml")) }
            ?: throw CliProblem("Select the Rustra source directory containing crates/rustra/Cargo.toml.")
    }
}

internal fun serviceRoot(project: Path, selection: Path?): Path? {
    val boundary = project.toAbsolutePath().normalize()
    val start = selection?.toAbsolutePath()?.normalize() ?: boundary
    if (!start.startsWith(boundary)) return null
    return generateSequence(start) { it.parent }.takeWhile { it.startsWith(boundary) }.firstOrNull {
        Files.isRegularFile(it.resolve("rustra.json")) && Files.isRegularFile(it.resolve("Cargo.toml"))
    }
}

internal enum class Query(val label: String, vararg val args: String) {
    DOCTOR("Doctor", "doctor"),
    INSPECT("Inspect Project", "inspect"),
    ROUTES("Show Routes", "routes"),
    ARCHITECTURE("Check Architecture", "architecture", "check"),
}

internal data class Connection(val binary: Path, val version: String, val files: Int)

internal class RustraCli(private val settings: CliSettings, private val runner: ProcessRunner = ProcessRunner()) {
    fun check(): Connection {
        val binary = settings.executable()
        val workspace = settings.workspace()
        val directory = try {
            Files.createTempDirectory("rustra-check-")
        } catch (_: IOException) {
            throw CliProblem("A temporary directory is required to test the CLI.")
        }
        try {
            val version = Protocol.version(runner.run(binary, directory, listOf("--version", "--json")))
            val args = buildList {
                addAll(listOf("new", "rustra-probe", "--dry-run", "--json"))
                if (workspace != null) addAll(listOf("--framework", workspace.toString()))
            }
            val files = Protocol.preview(runner.run(binary, directory, args))
            return Connection(binary, version, files)
        } finally {
            // Only remove the empty directory created by this invocation.
            try { Files.deleteIfExists(directory) } catch (_: IOException) { /* Never delete unexpected files. */ }
        }
    }

    fun query(root: Path, query: Query): Report {
        val binary = settings.executable()
        if (serviceRoot(root, null) == null) throw CliProblem("Open a generated Rustra service containing rustra.json and Cargo.toml.")
        val output = runner.run(binary, root, query.args.toList() + "--json")
        return Protocol.report(query, output)
    }
}

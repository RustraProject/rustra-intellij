package org.rustraproject.intellij

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class CliTest {
    @TempDir lateinit var root: Path

    @Test fun explicitPathsOverridePathAndNeverFallBack() {
        val system = Files.createDirectory(root.resolve("bin with spaces"))
        val binary = Files.copy(javaExecutable(), system.resolve(executableName))
        binary.toFile().setExecutable(true)
        val valid = CliSettings(binary.toString())
        assertEquals(binary.toRealPath(), valid.executable(""))
        assertEquals(binary.toRealPath(), CliSettings().executable(system.toString()))
        assertThrows(CliProblem::class.java) { CliSettings("relative").executable(system.toString()) }
        assertThrows(CliProblem::class.java) {
            CliSettings(root.resolve("missing").toString()).executable(system.toString())
        }
        assertThrows(CliProblem::class.java) { CliSettings().executable(".") }
        assertThrows(CliProblem::class.java) { CliSettings(system.toString()).executable("") }
    }

    @Test fun versionRequiresRustraAndValidJson() {
        assertEquals("0.1.0-dev", Protocol.version(Output(0, """{"help":"rustra 0.1.0-dev\n"}""")))
        for (text in listOf("{}", "not JSON", """{"help":"cargo 1.0.0"}""", """{"help":"rustra nonsense"}""")) {
            assertThrows(CliProblem::class.java) { Protocol.version(Output(0, text)) }
        }
    }

    @Test fun diagnosticsPreserveExitOneAndWarnings() {
        val source = """{"errors":["Missing environment variable DATABASE_URL"],"warnings":["check"],"project":{"name":"api"},"modules":[],"dependencies":[]}"""
        val report = Protocol.report(Query.DOCTOR, Output(1, source))
        assertEquals(listOf("Missing environment variable DATABASE_URL"), report.errors)
        assertEquals(listOf("check"), report.warnings)
        assertEquals("api", report.name)
        assertThrows(CliProblem::class.java) { Protocol.report(Query.DOCTOR, Output(0, source)) }
        assertThrows(CliProblem::class.java) { Protocol.report(Query.ROUTES, Output(0, "{}")) }
    }

    @Test fun rejectsMalformedResultsAndKeepsCliFailurePrivate() {
        for (body in listOf("[]", """{"errors":[],"warnings":{},"routes":[]}""",
            """{"errors":[],"warnings":[],"routes":[{}]}""", """{"errors":[],"warnings":[],"routes":[]} trailing""")) {
            assertThrows(CliProblem::class.java) { Protocol.report(Query.ROUTES, Output(0, body)) }
        }
        for (code in listOf(2, 55)) {
            val failure = assertThrows(CliProblem::class.java) {
                Protocol.report(Query.INSPECT, Output(code, """{"error":"password=PRIVATE"}"""))
            }
            assertFalse(failure.message.orEmpty().contains("PRIVATE"))
        }
    }

    @Test fun recognizesServiceRootAndNestedFiles() {
        val child = Files.createDirectories(root.resolve("src/feature"))
        assertNull(serviceRoot(root, child))
        Files.createFile(root.resolve("rustra.json"))
        assertNull(serviceRoot(root, child))
        Files.createFile(root.resolve("Cargo.toml"))
        assertEquals(root, serviceRoot(root, child))
        assertNull(serviceRoot(child, root))
    }

    @Test fun previewRequiresAnActualDryRun() {
        for (text in listOf("""{"preview":false,"files":[]}""", """{"preview":true,"files":[]}""")) {
            assertThrows(CliProblem::class.java) { Protocol.preview(Output(0, text)) }
        }
    }
}

internal fun javaExecutable(): Path = Path.of(System.getProperty("java.home"), "bin", if (isWindows) "java.exe" else "java")

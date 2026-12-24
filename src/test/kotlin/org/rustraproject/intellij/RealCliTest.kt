package org.rustraproject.intellij

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class RealCliTest {
    @TempDir lateinit var root: Path

    @Test fun checkAgainstRustra() {
        val binary = System.getenv("RUSTRA_CLI").orEmpty()
        val workspace = System.getenv("RUSTRA_WORKSPACE").orEmpty()
        assumeTrue(binary.isNotEmpty() && workspace.isNotEmpty(), "Set RUSTRA_CLI and RUSTRA_WORKSPACE")
        val cli = RustraCli(CliSettings(binary, workspace))
        val probe = cli.check()
        assertTrue(probe.version.startsWith("0.1."))
        assertTrue(probe.files > 0)

        val service = root.resolve("فروشگاه test")
        val execution = ProcessRunner()
        fun create(target: Path, vararg flags: String) {
            val result = execution.run(Path.of(binary), root, listOf("new", target.toString(), "--name",
                "demo-service", "--framework", workspace, "--json") + flags)
            assertEquals(0, result.exit)
            assertTrue(Files.isRegularFile(target.resolve("rustra.json")))
        }

        create(service)
        assertEquals("demo-service", cli.query(service, Query.INSPECT).name)
        assertEquals(emptyList<String>(), cli.query(service, Query.DOCTOR).errors)
        assertTrue("GET /hello" in cli.query(service, Query.ROUTES).routes)
        assertTrue(cli.query(service, Query.ARCHITECTURE).errors.isEmpty())
        val enterprise = root.resolve("enterprise")
        create(enterprise, "--template", "enterprise", "--database", "postgres", "--openapi")
        assertTrue("GET /openapi.json" in cli.query(enterprise, Query.ROUTES).routes)
        val manifest = service.resolve("Cargo.toml")
        Files.writeString(manifest, Files.readString(manifest).replaceFirst("demo-service", "another-name"))
        assertTrue(cli.query(service, Query.DOCTOR).errors.any { it.contains("Package name") })
        Files.writeString(service.resolve("rustra.json"), "{")
        assertThrows(CliProblem::class.java) { cli.query(service, Query.INSPECT) }
    }
}

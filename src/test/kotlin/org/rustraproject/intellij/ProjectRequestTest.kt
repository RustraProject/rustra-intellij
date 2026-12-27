package org.rustraproject.intellij

import com.google.gson.Gson
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class ProjectRequestTest {
    @TempDir lateinit var root: Path

    private fun paths(): CliSettings {
        val binary = System.getenv("RUSTRA_CLI").orEmpty()
        val workspace = System.getenv("RUSTRA_WORKSPACE").orEmpty()
        assumeTrue(binary.isNotEmpty() && workspace.isNotEmpty(), "Requires a local Rustra CLI")
        return CliSettings(binary, workspace)
    }

    @Test fun validatesCargoNameAndLocation() {
        val request = ProjectRequest(root.resolve("new"), "hello-api", CliSettings())
        assertNull(request.problem())
        for (invalid in listOf("", "MyApp", "2api", "a;rm", "../outside", "my app", "--help")) {
            assertNotNull(request.copy(name = invalid).problem())
        }
        assertNotNull(request.copy(target = Path.of("relative")).problem())
        assertNotNull(request.copy(target = root.resolve("../new")).problem())
    }

    @Test fun rejectsUnexpectedPlanPathsAndModes() {
        val valid = listOf("rustra.json", "Cargo.toml", "src/main.rs")
        fun output(names: List<String>) = Output(0, Gson().toJson(mapOf("preview" to true,
            "files" to names.map { mapOf("path" to root.resolve(it).toString(), "action" to "create") })))
        assertEquals(3, Protocol.projectFiles(output(valid), root, true).size)
        for (invalid in listOf(valid + "../foreign", valid + "Cargo.toml", valid.drop(1))) {
            assertThrows(CliProblem::class.java) { Protocol.projectFiles(output(invalid), root, true) }
        }
        assertThrows(CliProblem::class.java) { Protocol.projectFiles(output(valid), root, false) }
    }

    @Test fun allTemplatesPreviewThenCreateUsingRealCli() {
        val paths = paths()
        for (template in Template.entries) {
            val target = root.resolve("فروشگاه " + template.label)
            val full = template == Template.ENTERPRISE
            val request = ProjectRequest(target, "example-api", paths, template, postgres = full,
                redis = full, oidc = full, openApi = full, docker = full)
            val plan = request.preview()
            assertFalse(Files.exists(target))
            assertTrue(Path.of("Cargo.toml") in plan.files)
            assertTrue(Path.of(".env") in plan.files)
            assertTrue(Path.of(".env.example") in plan.files)
            assertEquals(full, Path.of("compose.yaml") in plan.files)
            assertEquals(full, Path.of("dev/rustra-realm.json") in plan.files)
            request.create(plan)
            val actual = Files.walk(target).use { it.filter(Files::isRegularFile).map(target::relativize).sorted().toList() }
            assertEquals(plan.files, actual)
            val metadata = Files.readString(target.resolve("rustra.json"))
            assertTrue(metadata.contains(template.name.lowercase()))
            assertEquals("example-api", RustraCli(paths).query(target, Query.INSPECT).name)
            if (full) {
                for (value in listOf("postgres", "oidc", "redis")) assertTrue(metadata.contains(value))
                assertTrue(Files.isRegularFile(target.resolve("Dockerfile")))
                assertTrue("GET /openapi.json" in RustraCli(paths).query(target, Query.ROUTES).routes)
            }
        }
    }

    @Test fun manualRedisSetupUsesOnlyRedis() {
        val target = root.resolve("cache")
        val request = ProjectRequest(target, "cache-api", paths(), redis = true, autoStart = false)
        val plan = request.preview()
        assertFalse(Files.exists(target))
        request.create(plan)
        val config = Files.readString(target.resolve(".env"))
        assertTrue(config.contains("RUSTRA_DEV_COMPOSE=0"))
        assertTrue(config.contains("REDIS_URL="))
        assertFalse(config.contains("DATABASE_URL="))
        assertFalse(config.contains("RUSTRA_OIDC_"))
        assertTrue(Files.exists(target.resolve("compose.yaml")))
        assertFalse(Files.exists(target.resolve("Dockerfile")))
    }

    @Test fun neverOverwritesOrUsesAStalePreview() {
        val target = Files.createDirectory(root.resolve("api"))
        val request = ProjectRequest(target, "my-api", paths())
        val plan = request.preview()
        assertThrows(CliProblem::class.java) { request.copy(docker = true).create(plan) }
        assertThrows(CliProblem::class.java) { request.create(plan.copy(files = emptyList())) }
        val original = Files.writeString(target.resolve("rustra.json"), "keep this file")
        assertThrows(CliProblem::class.java) { request.create(plan) }
        assertThrows(CliProblem::class.java) { request.preview() }
        assertEquals("keep this file", Files.readString(original))
        assertFalse(Files.exists(target.resolve("Cargo.toml")))
    }
}

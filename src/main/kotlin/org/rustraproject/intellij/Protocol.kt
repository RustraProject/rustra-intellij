package org.rustraproject.intellij

import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.Strictness
import java.nio.file.InvalidPathException
import java.nio.file.Path

internal data class Report(
    val name: String?,
    val errors: List<String>,
    val warnings: List<String>,
    val routes: List<String>,
    val modules: List<String>,
    val dependencies: List<String>,
) {
    fun render(query: Query): String = buildString {
        name?.let { appendLine(it) }
        appendLine("${errors.size} errors, ${warnings.size} warnings")
        fun section(title: String, rows: List<String>) {
            appendLine()
            appendLine("$title (${rows.size})")
            rows.forEach { appendLine(it) }
        }
        if (errors.isNotEmpty()) section("Errors", errors)
        if (warnings.isNotEmpty()) section("Warnings", warnings)
        if (query == Query.ROUTES || query == Query.INSPECT) section("Routes", routes)
        if (query != Query.ROUTES) section("Modules", modules)
        if (query == Query.INSPECT || query == Query.ARCHITECTURE) section("Dependencies", dependencies)
    }.trimEnd()
}

/** Only display fields from the diagnostic contract. Do not echo raw process output. */
internal object Protocol {
    private val gson = GsonBuilder().setStrictness(Strictness.STRICT).create()
    private val versionLine = Regex("""rustra (\d+\.\d+\.\d+(?:[-+][0-9A-Za-z.+-]+)?)""")

    private fun malformed(): Nothing = throw CliProblem("Unexpected Rustra response. Check the CLI version.")
    private fun JsonElement?.obj() = this?.takeIf { it.isJsonObject }?.asJsonObject ?: malformed()
    private fun JsonElement?.text() = this?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
        ?.asString?.takeIf { it.isNotBlank() } ?: malformed()
    private fun JsonObject.rows(key: String) = get(key)?.takeIf { it.isJsonArray }?.asJsonArray ?: malformed()

    private fun decode(output: Output, diagnostic: Boolean = false): JsonObject {
        if (output.exit != 0 && !(diagnostic && output.exit == 1)) {
            throw CliProblem(
                if (output.exit == 2) "Rustra rejected the request. Check the workspace, manifests and Cargo on PATH (exit 2)."
                else "Rustra exited unexpectedly (exit ${output.exit})."
            )
        }
        return try {
            gson.fromJson(output.json, JsonElement::class.java).obj()
        } catch (_: JsonParseException) {
            malformed()
        }
    }

    fun version(output: Output): String =
        versionLine.matchEntire(decode(output)["help"].text().trim())?.groupValues?.get(1) ?: malformed()

    fun preview(output: Output): Int {
        val data = decode(output)
        if (data["preview"]?.let { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean && it.asBoolean } != true) malformed()
        val files = data.rows("files")
        val names = files.map {
            if (it.obj()["action"].text() != "create") malformed()
            it.obj()["path"].text().substringAfterLast('/').substringAfterLast('\\')
        }
        if ("Cargo.toml" !in names || "rustra.json" !in names) malformed()
        return files.size()
    }

    fun projectFiles(output: Output, target: Path, preview: Boolean, request: ProjectRequest? = null): List<Path> {
        if (output.exit == 2) {
            throw CliProblem("Rustra rejected the project. Check the package name, template and framework path.")
        }
        val data = decode(output)
        if (data["preview"]?.let { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean && it.asBoolean == preview } != true) {
            malformed()
        }
        if (request != null) {
            val setup = data["development"]?.obj()
                ?: throw CliProblem("Update the Rustra CLI to generate .env and Docker Compose files.")
            val automatic = setup["auto_start"]?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }
                ?.asBoolean ?: malformed()
            if (setup.rows("services").map { it.text() } != request.services ||
                automatic != request.startsServices) malformed()
        }
        val files = data.rows("files").map {
            val item = it.obj()
            if (item["action"].text() != "create") malformed()
            val path = try {
                Path.of(item["path"].text())
            } catch (_: InvalidPathException) {
                malformed()
            }
            if (!path.startsWith(target) || path == target || path.normalize() != path) malformed()
            val relative = target.relativize(path)
            if (relative == Path.of(".env") && (item.has("content") ||
                item["private"]?.let { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean && it.asBoolean } != true)) malformed()
            relative
        }
        if (files.distinct().size != files.size || Path.of("Cargo.toml") !in files ||
            Path.of("rustra.json") !in files || Path.of("src/main.rs") !in files) malformed()
        if (request != null) {
            if (Path.of(".env") !in files || Path.of(".env.example") !in files ||
                (Path.of("compose.yaml") in files) != (request.docker || request.services.isNotEmpty()) ||
                (Path.of("dev/rustra-realm.json") in files) != request.oidc ||
                (Path.of("src/local.rs") in files) != request.services.isNotEmpty() ||
                (Path.of("Dockerfile") in files) != request.docker) malformed()
        }
        return files.sorted()
    }

    fun report(query: Query, output: Output): Report {
        val data = decode(output, diagnostic = true)
        val errors = data.rows("errors").map { it.text() }
        val warnings = data.rows("warnings").map { it.text() }
        if ((output.exit == 1) != errors.isNotEmpty()) malformed()
        val name = if (query == Query.INSPECT || query == Query.DOCTOR) data["project"].obj()["name"].text() else null
        val routes = if (query == Query.ROUTES || query == Query.INSPECT) data.rows("routes").map {
            val route = it.obj()
            "${route["method"].text()} ${route["path"].text()}"
        } else emptyList()
        val modules = if (query == Query.ROUTES) emptyList() else data.rows("modules").map {
            it.obj()["name"].text()
        }
        val dependencies = if (query == Query.ROUTES) emptyList() else data.rows("dependencies").map {
            val edge = it.obj()
            "${edge["from"].text()} → ${edge["to"].text()}"
        }
        return Report(name, errors, warnings, routes, modules, dependencies)
    }
}

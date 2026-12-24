package org.rustraproject.intellij

import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.Strictness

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

package org.rustraproject.intellij

import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

internal enum class Template(val label: String) {
    MINIMAL("Minimal"), MODULAR("Modular"), ENTERPRISE("Enterprise");

    override fun toString() = label
}

internal data class ProjectRequest(
    val target: Path,
    val name: String,
    val paths: CliSettings,
    val template: Template = Template.MINIMAL,
    val postgres: Boolean = false,
    val redis: Boolean = false,
    val oidc: Boolean = false,
    val openApi: Boolean = false,
    val docker: Boolean = false,
    val autoStart: Boolean = true,
) {
    val services: List<String> get() = buildList {
        if (postgres) add("postgres")
        if (redis) add("redis")
        if (oidc) add("keycloak")
    }

    val startsServices get() = services.isNotEmpty() && autoStart

    fun problem(): String? = when {
        !target.isAbsolute || target.parent == null || target.normalize() != target ->
            "Choose an absolute project location below a directory."
        !name.matches(Regex("[a-z][a-z0-9_-]*")) ->
            "Start the package name with a lowercase letter. Use a–z, 0–9, - or _."
        else -> null
    }

    private fun arguments(preview: Boolean) = buildList {
        addAll(listOf("new", target.toString(), "--name", name, "--template", template.name.lowercase(), "--json"))
        paths.workspace()?.let { addAll(listOf("--framework", it.toString())) }
        if (postgres) addAll(listOf("--database", "postgres"))
        if (redis) addAll(listOf("--cache", "redis"))
        if (oidc) addAll(listOf("--auth", "oidc"))
        if (openApi) add("--openapi")
        if (docker) add("--docker")
        if (!autoStart && services.isNotEmpty()) add("--no-auto-start")
        if (preview) add("--dry-run")
    }

    private fun ensureEmpty() {
        problem()?.let { throw CliProblem(it) }
        try {
            if (Files.notExists(target, NOFOLLOW_LINKS)) return
            if (!Files.isDirectory(target, NOFOLLOW_LINKS) ||
                Files.newDirectoryStream(target).use { it.iterator().hasNext() }) {
                throw CliProblem("Choose a new or empty project directory. Existing files will not be overwritten.")
            }
        } catch (_: IOException) {
            throw CliProblem("Cannot inspect the project directory. Check its permissions.")
        }
    }

    private fun execute(binary: Path, preview: Boolean): List<Path> {
        ensureEmpty()
        val args = arguments(preview)
        val output = ProcessRunner().run(binary, binary.parent, args)
        return Protocol.projectFiles(output, target, preview, this)
    }

    fun preview(): ProjectPlan {
        val binary = paths.executable()
        return ProjectPlan(this, binary, execute(binary, true))
    }

    fun create(plan: ProjectPlan) {
        if (plan.request != this || plan.binary != paths.executable()) {
            throw CliProblem("Settings changed. Preview the project again.")
        }
        if (execute(plan.binary, true) != plan.files) {
            throw CliProblem("The file list changed. Preview the project again.")
        }
        val created = execute(plan.binary, false)
        if (created != plan.files || created.any { !Files.isRegularFile(target.resolve(it), NOFOLLOW_LINKS) }) {
            throw CliProblem("The generated files differ from the preview. Inspect the project directory.")
        }
    }
}

internal data class ProjectPlan(val request: ProjectRequest, val binary: Path, val files: List<Path>)

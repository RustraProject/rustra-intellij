package org.rustraproject.intellij

import com.intellij.ide.trustedProjects.TrustedProjects
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.application.EDT
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.platform.ide.progress.withBackgroundProgress
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import java.awt.Font
import java.nio.file.Path

internal class SettingsAction : DumbAwareAction() {
    override fun actionPerformed(event: AnActionEvent) {
        ShowSettingsUtil.getInstance().showSettingsDialog(event.project, RustraConfigurable::class.java)
    }
}

internal class CheckAction : CliAction(null)
internal class DoctorAction : CliAction(Query.DOCTOR)
internal class InspectAction : CliAction(Query.INSPECT)
internal class RoutesAction : CliAction(Query.ROUTES)
internal class ArchitectureAction : CliAction(Query.ARCHITECTURE)

internal abstract class CliAction(private val query: Query?) : DumbAwareAction() {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun update(event: AnActionEvent) {
        event.presentation.isEnabled = event.project != null
    }

    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: return
        val selection = event.getData(CommonDataKeys.VIRTUAL_FILE)?.takeIf { it.isInLocalFileSystem }?.toNioPath()
        project.service<RustraTasks>().execute(query, selection)
    }
}

@Service(Service.Level.PROJECT)
internal class RustraTasks(private val project: Project, private val scope: CoroutineScope) {
    fun execute(query: Query?, selection: Path?) {
        val title = "Rustra — ${query?.label ?: "Test Connection"}"
        if (!TrustedProjects.isProjectTrusted(project)) {
            ResultDialog(project, title, "Rustra commands require a trusted project.").show()
            return
        }
        val paths = service<RustraSettings>().snapshot()
        val projectPath = project.basePath
        scope.launch(Dispatchers.EDT) {
            val text = try {
                withBackgroundProgress(project, title) {
                    runInterruptible(Dispatchers.IO) {
                        val cli = RustraCli(paths)
                        if (query == null) return@runInterruptible cli.check().summary()
                        val root = projectPath?.let { serviceRoot(Path.of(it), selection) }
                            ?: throw CliProblem("Select a Rustra service with rustra.json and Cargo.toml inside this project.")
                        cli.query(root, query).render(query)
                    }
                }
            } catch (problem: CliProblem) {
                problem.message.orEmpty()
            }
            if (!project.isDisposed) ResultDialog(project, title, text).show()
        }
    }
}

private class ResultDialog(project: Project, caption: String, text: String) : DialogWrapper(project) {
    private val details = JBTextArea(text, 15, 70).apply {
        isEditable = false
        font = Font(Font.MONOSPACED, Font.PLAIN, font.size)
        caretPosition = 0
    }

    init {
        title = caption
        setOKButtonText("Close")
        init()
    }

    override fun createActions() = arrayOf(okAction)
    override fun createCenterPanel() = JBScrollPane(details)
    override fun getPreferredFocusedComponent() = details
}

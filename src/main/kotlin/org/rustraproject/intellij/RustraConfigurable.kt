package org.rustraproject.intellij

import com.intellij.openapi.application.EDT
import com.intellij.openapi.components.BaseState
import com.intellij.openapi.components.RoamingType
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.SimplePersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.service
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.options.ConfigurationException
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.FormBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import java.awt.BorderLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel

@Service(Service.Level.APP)
@State(name = "RustraLocalSettings", storages = [Storage("rustra.xml", roamingType = RoamingType.DISABLED)])
internal class RustraSettings(private val scope: CoroutineScope) :
    SimplePersistentStateComponent<RustraSettings.Paths>(Paths()) {
    class Paths : BaseState() {
        var binary by string()
        var framework by string()
    }

    fun snapshot() = CliSettings(state.binary.orEmpty(), state.framework.orEmpty())

    fun save(paths: CliSettings) {
        state.binary = paths.binary
        state.framework = paths.framework
    }

    fun probe(paths: CliSettings, complete: (String) -> Unit): Job = scope.launch(Dispatchers.EDT) {
        val message = try {
            runInterruptible(Dispatchers.IO) { RustraCli(paths).check().summary() }
        } catch (problem: CliProblem) {
            problem.message.orEmpty()
        }
        complete(message)
    }
}

internal fun Connection.summary() = "Rustra $version\n$binary\nProject preview passed ($files files)."

internal class RustraConfigurable : Configurable {
    private var form: Form? = null

    override fun getDisplayName() = "Rustra"

    override fun createComponent(): JComponent {
        return Form().also { form = it }.panel
    }

    override fun reset() {
        form?.load(service<RustraSettings>().snapshot())
    }

    override fun isModified() = form?.let { it.values() != service<RustraSettings>().snapshot() } ?: false

    override fun apply() {
        val paths = form?.values() ?: return
        try {
            if (paths.binary.isNotEmpty()) paths.executable()
            paths.workspace()
        } catch (problem: CliProblem) {
            throw ConfigurationException(problem.message.orEmpty())
        }
        service<RustraSettings>().save(paths)
    }

    override fun disposeUIResources() {
        form?.dispose()
        form = null
    }

    private class Form {
        private val binary = TextFieldWithBrowseButton().apply {
            addBrowseFolderListener(null, FileChooserDescriptorFactory.singleFile()
                .withTitle("Choose the Rustra Executable"))
        }
        private val framework = TextFieldWithBrowseButton().apply {
            addBrowseFolderListener(null, FileChooserDescriptorFactory.singleDir()
                .withTitle("Choose the Rustra Source Directory"))
        }
        private val status = JBTextArea(4, 45).apply {
            isEditable = false
            isOpaque = false
            lineWrap = true
            wrapStyleWord = true
        }
        private val test = JButton("Test Connection")
        private var job: Job? = null
        val panel: JPanel = FormBuilder.createFormBuilder()
            .addLabeledComponent("Rustra executable:", binary)
            .addComponentToRightColumn(comment("Leave blank to search PATH for $executableName."))
            .addLabeledComponent("Framework directory:", framework)
            .addComponentToRightColumn(comment("Optional. Select the checkout containing crates/rustra."))
            .addComponentToRightColumn(JPanel(BorderLayout()).apply { add(test, BorderLayout.WEST) })
            .addComponentToRightColumn(status)
            .addComponentFillVertically(JPanel(), 0)
            .panel

        init {
            test.addActionListener {
                if (job?.isActive == true) {
                    cancel()
                } else {
                    val paths = values()
                    test.text = "Cancel"
                    status.text = "Checking the CLI and previewing a minimal project…"
                    job = service<RustraSettings>().probe(paths) {
                        status.text = if (paths == values()) it else "Settings changed. Test again."
                        test.text = "Test Connection"
                    }
                }
            }
        }

        fun values() = CliSettings(binary.text.trim(), framework.text.trim())

        fun load(paths: CliSettings) {
            cancel()
            binary.text = paths.binary
            framework.text = paths.framework
        }

        private fun cancel() {
            job?.cancel()
            job = null
            test.text = "Test Connection"
            status.text = ""
        }

        fun dispose() {
            cancel()
            binary.dispose()
            framework.dispose()
        }

        private fun comment(text: String) = com.intellij.ui.components.JBLabel(text).apply {
            foreground = com.intellij.util.ui.UIUtil.getContextHelpForeground()
        }
    }
}

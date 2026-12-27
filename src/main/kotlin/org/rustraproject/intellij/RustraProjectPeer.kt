package org.rustraproject.intellij

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.service
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.platform.GeneratorPeerImpl
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import kotlinx.coroutines.Job
import java.awt.FlowLayout
import java.nio.file.InvalidPathException
import java.nio.file.Path
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.event.DocumentEvent

internal class RustraProjectPeer : GeneratorPeerImpl<ProjectPlan>(), Disposable {
    private val saved = service<RustraSettings>().snapshot()
    private val binary = TextFieldWithBrowseButton().apply {
        text = saved.binary
        textField.toolTipText = "Leave blank to find $executableName on PATH"
        addBrowseFolderListener(null, FileChooserDescriptorFactory.singleFile().withTitle("Choose the Rustra Executable"))
    }
    private val workspace = TextFieldWithBrowseButton().apply {
        text = saved.framework
        textField.toolTipText = "Optional checkout containing crates/rustra"
        addBrowseFolderListener(null, FileChooserDescriptorFactory.singleDir().withTitle("Choose the Rustra Source Directory"))
    }
    private val name = JBTextField()
    private val template = ComboBox(Template.entries.toTypedArray())
    private val postgres = JBCheckBox("PostgreSQL")
    private val redis = JBCheckBox("Redis")
    private val oidc = JBCheckBox("OIDC")
    private val openApi = JBCheckBox("OpenAPI")
    private val docker = JBCheckBox("Dockerfile")
    private val autoStart = JBCheckBox("Start local services on cargo run", true)
    private val localHint = JBLabel()
    private val options = listOf(postgres, redis, oidc, openApi, docker)
    private val preview = JButton("Preview Files")
    private val hint = JBLabel()
    private val files = JBTextArea(8, 40).apply { isEditable = false }
    private var plan: ProjectPlan? = null
    private var error: String? = null
    private var job: Job? = null
    private lateinit var location: TextFieldWithBrowseButton
    private lateinit var validateForm: Runnable
    private val changed = object : DocumentAdapter() {
        override fun textChanged(e: DocumentEvent) = invalidatePreview()
    }

    override fun getComponent(locationField: TextFieldWithBrowseButton, checkValid: Runnable): JComponent {
        location = locationField
        validateForm = checkValid
        for (field in listOf(location.textField, name, binary.textField, workspace.textField)) {
            field.document.addDocumentListener(changed)
        }
        options.forEach { it.addActionListener { invalidatePreview() } }
        autoStart.addActionListener { invalidatePreview() }
        template.addActionListener { invalidatePreview() }
        preview.addActionListener { if (job != null) invalidatePreview() else startPreview() }
        updateDefaults()
        return FormBuilder.createFormBuilder()
            .addLabeledComponent("Package name:", name)
            .addLabeledComponent("Template:", template)
            .addLabeledComponent("Integrations:", row(*options.toTypedArray()))
            .addLabeledComponent("Local setup:", autoStart)
            .addComponentToRightColumn(localHint)
            .addSeparator()
            .addLabeledComponent("Rustra executable:", binary)
            .addLabeledComponent("Framework directory:", workspace)
            .addComponentToRightColumn(JBLabel("Blank uses PATH and CLI defaults. Create saves these paths in Rustra settings."))
            .addComponent(row(preview, hint))
            .addComponent(JBScrollPane(files))
            .panel
    }

    private fun row(vararg components: JComponent) = JPanel(FlowLayout(FlowLayout.LEADING, 4, 0)).apply {
        components.forEach { add(it) }
    }

    private fun target(): Path? = try {
        Path.of(location.text.trim())
    } catch (_: InvalidPathException) {
        null
    }

    private fun suggestedName() = target()?.fileName?.toString()?.lowercase()
        ?.replace(Regex("[^a-z0-9_-]+"), "-")?.trim('-', '_')
        ?.takeIf { it.firstOrNull() in 'a'..'z' } ?: "my-service"

    private fun request(): ProjectRequest? = target()?.let {
        ProjectRequest(it, name.text.trim().ifEmpty { suggestedName() },
            CliSettings(binary.text.trim(), workspace.text.trim()), template.selectedItem as Template,
            postgres.isSelected, redis.isSelected, oidc.isSelected, openApi.isSelected, docker.isSelected,
            autoStart = autoStart.isSelected)
    }

    private fun updateDefaults() {
        name.emptyText.text = suggestedName()
        val services = buildList {
            if (postgres.isSelected) add("PostgreSQL")
            if (redis.isSelected) add("Redis")
            if (oidc.isSelected) add("Keycloak")
        }
        autoStart.isEnabled = services.isNotEmpty()
        localHint.text = when {
            services.isEmpty() && docker.isSelected -> ".env and optional Docker image. cargo run needs no Docker."
            services.isEmpty() -> "Private .env file. No Docker required."
            autoStart.isSelected -> "Docker Compose will start " + services.joinToString(", ") + " in debug mode."
            else -> "Start " + services.joinToString(", ") + " manually with docker compose up -d --wait."
        }
        val required = template.selectedItem == Template.ENTERPRISE && oidc.isSelected
        if (required) openApi.isSelected = true
        openApi.isEnabled = !required
        hint.text = if (required) "Enterprise with OIDC includes OpenAPI." else "Preview checks the CLI without creating files."
    }

    private fun invalidatePreview() {
        job?.cancel()
        job = null
        plan = null
        error = null
        files.text = ""
        preview.text = "Preview Files"
        updateDefaults()
        validateForm.run()
    }

    private fun startPreview() {
        invalidatePreview()
        val input = request() ?: return
        if (input.problem() != null) return
        preview.text = "Cancel Preview"
        hint.text = "Checking the Rustra CLI…"
        job = service<RustraProjectCreation>().preview(input) { result, problem ->
            job = null
            preview.text = "Preview Files"
            if (request() != input) return@preview
            plan = result
            error = problem
            if (result != null) {
                hint.text = "Ready to create " + result.files.size + " files for " + input.name
                files.text = result.files.joinToString("\n") {
                    if (it.toString() == ".env") ".env  (private, created locally)" else it.toString()
                }
                files.caretPosition = 0
            } else {
                hint.text = "Preview failed. Check your settings."
            }
            validateForm.run()
        }
        validateForm.run()
    }

    override fun getSettings() = checkNotNull(plan) { "Preview the project before creating it." }
    override fun isBackgroundJobRunning() = job != null
    override fun validate(): ValidationInfo? {
        if (!::location.isInitialized) return ValidationInfo("Choose a project location.")
        val input = request() ?: return ValidationInfo("Choose a valid project location.")
        val problem = input.problem() ?: error
        return when {
            problem != null -> ValidationInfo(problem)
            job != null -> ValidationInfo("Waiting for the Rustra preview.")
            plan?.request != input -> ValidationInfo("Preview the files to enable Create.")
            else -> null
        }
    }

    override fun dispose() {
        job?.cancel()
        if (::location.isInitialized) location.textField.document.removeDocumentListener(changed)
        binary.dispose()
        workspace.dispose()
    }
}

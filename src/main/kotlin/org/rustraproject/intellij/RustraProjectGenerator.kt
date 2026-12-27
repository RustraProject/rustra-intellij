package org.rustraproject.intellij

import com.intellij.ide.impl.ProjectUtil
import com.intellij.ide.util.projectWizard.AbstractNewProjectStep.AbstractCallback
import com.intellij.ide.util.projectWizard.CustomStepProjectGenerator
import com.intellij.ide.util.projectWizard.ProjectSettingsStepBase
import com.intellij.openapi.application.EDT
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.asContextElement
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.module.Module
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.IconLoader
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.DirectoryProjectGenerator
import com.intellij.platform.DirectoryProjectGeneratorBase
import com.intellij.platform.ProjectGeneratorPeer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import javax.swing.JPanel

internal class RustraProjectGenerator : DirectoryProjectGeneratorBase<ProjectPlan>(),
    CustomStepProjectGenerator<ProjectPlan> {
    override fun getName() = "Rustra"
    override fun getDescription() = "Create a Rustra API service with the local Rustra CLI"
    override fun getLogo() = IconLoader.getIcon("/icons/rustra.svg", javaClass)
    override fun createPeer() = RustraProjectPeer()

    // RustRover otherwise supplies its Rust-specific settings step and toolchain callback.
    override fun createStep(
        projectGenerator: DirectoryProjectGenerator<ProjectPlan>,
        callback: AbstractCallback<ProjectPlan>,
    ) = object : ProjectSettingsStepBase<ProjectPlan>(projectGenerator, CreateRustraProject()) {
        override fun createAdvancedSettings(): JPanel? {
            Disposer.register(this, peer as RustraProjectPeer)
            return super.createAdvancedSettings()
        }
    }

    override fun generateProject(project: Project, baseDir: VirtualFile, settings: ProjectPlan, module: Module) {
        service<RustraProjectCreation>().create(settings, baseDir.toNioPath()) {
            if (!project.isDisposed) baseDir.refresh(true, true)
        }
    }

    private class CreateRustraProject : AbstractCallback<ProjectPlan>() {
        override fun consume(step: ProjectSettingsStepBase<ProjectPlan>?, peer: ProjectGeneratorPeer<ProjectPlan>) {
            // Generate before opening the directory so .idea cannot invalidate the CLI's empty-directory check.
            if (step == null) return
            val plan = peer.settings
            service<RustraProjectCreation>().create(plan, java.nio.file.Path.of(step.projectLocation)) {
                if (ProjectUtil.openOrImportAsync(plan.request.target) == null) {
                    Messages.showInfoMessage("Open the generated folder at " + plan.request.target, "Rustra Project Created")
                }
            }
        }
    }
}

@Service(Service.Level.APP)
internal class RustraProjectCreation(private val scope: CoroutineScope) {
    fun preview(request: ProjectRequest, done: (ProjectPlan?, String?) -> Unit) =
        scope.launch(Dispatchers.EDT + ModalityState.current().asContextElement()) {
            try {
                done(runInterruptible(Dispatchers.IO) { request.preview() }, null)
            } catch (problem: CliProblem) {
                done(null, problem.message)
            }
        }

    fun create(plan: ProjectPlan, target: java.nio.file.Path, open: suspend () -> Unit) {
        scope.launch(Dispatchers.EDT) {
            try {
                if (plan.request.target != target) throw CliProblem("Location changed. Preview the project again.")
                runInterruptible(Dispatchers.IO) { plan.request.create(plan) }
                service<RustraSettings>().save(plan.request.paths)
                open()
            } catch (problem: CliProblem) {
                Messages.showErrorDialog(problem.message.orEmpty(), "Could Not Create Rustra Project")
            }
        }
    }
}

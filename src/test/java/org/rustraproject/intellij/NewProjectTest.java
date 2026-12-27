package org.rustraproject.intellij;

import com.intellij.ide.util.projectWizard.AbstractNewProjectStep;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.ApplicationRule;
import com.intellij.testFramework.EdtRule;
import com.intellij.testFramework.RunsInEdt;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.util.ui.UIUtil;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.RuleChain;
import org.junit.rules.TemporaryFolder;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JTextArea;
import java.nio.file.Files;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public final class NewProjectTest {
    private final TemporaryFolder temp = new TemporaryFolder();

    @Rule
    public final RuleChain ide = RuleChain.outerRule(temp).around(new ApplicationRule()).around(new EdtRule());

    private RustraProjectGenerator generator() {
        var entry = AbstractNewProjectStep.EP_NAME.getExtensionList().stream()
            .filter(it -> it.getName().equals("Rustra")).findFirst().orElseThrow();
        assertNotNull(entry.getLogo());
        return (RustraProjectGenerator) entry;
    }

    @Test
    @RunsInEdt(writeIntent = true)
    public void registersNewProjectStepWithDisabledCreateUntilPreview() {
        var generator = generator();
        var step = generator.createStep(generator, new AbstractNewProjectStep.AbstractCallback<>());
        try {
            var panel = step.createPanel();
            step.setLocation(temp.getRoot().toPath().resolve("hello-api").toString());
            assertFalse(step.checkValid());
            assertFalse(step.getActionButton().isEnabled());
            var integrations = UIUtil.findComponentsOfType(panel, JCheckBox.class);
            var automatic = integrations.stream().filter(it -> "Start local services on cargo run".equals(it.getText()))
                .findFirst().orElseThrow();
            assertFalse(automatic.isEnabled());
            integrations.stream().filter(it -> "Redis".equals(it.getText())).findFirst().orElseThrow().doClick(0);
            assertTrue(automatic.isEnabled());
            assertTrue(automatic.isSelected());
            automatic.doClick(0);
            assertFalse(automatic.isSelected());
            assertTrue(integrations.stream().anyMatch(it -> "OpenAPI".equals(it.getText())));
        } finally {
            Disposer.dispose(step);
        }
    }

    @Test
    @RunsInEdt(writeIntent = true)
    public void previewEnablesCreateAndEditingInvalidatesIt() {
        String cli = System.getenv("RUSTRA_CLI");
        String workspace = System.getenv("RUSTRA_WORKSPACE");
        assumeTrue(cli != null && workspace != null);
        var settings = ApplicationManager.getApplication().getService(RustraSettings.class);
        var saved = settings.snapshot();
        var generator = generator();
        var step = generator.createStep(generator, new AbstractNewProjectStep.AbstractCallback<>());
        var target = temp.getRoot().toPath().resolve("shop-api");
        try {
            settings.save(new CliSettings(cli, workspace));
            var panel = step.createPanel();
            step.setLocation(target.toString());
            var preview = UIUtil.findComponentsOfType(panel, JButton.class).stream()
                .filter(it -> "Preview Files".equals(it.getText())).findFirst().orElseThrow();
            preview.doClick(0);
            PlatformTestUtil.waitWithEventsDispatching("Rustra CLI preview", () -> "Preview Files".equals(preview.getText()), 50);
            assertTrue(step.getActionButton().isEnabled());
            assertTrue(UIUtil.findComponentsOfType(panel, JTextArea.class).stream()
                .anyMatch(it -> it.getText().contains("Cargo.toml")));
            assertFalse(Files.exists(target));
            UIUtil.findComponentsOfType(panel, JCheckBox.class).stream()
                .filter(it -> "OpenAPI".equals(it.getText())).findFirst().orElseThrow().doClick(0);
            assertFalse(step.getActionButton().isEnabled());
            preview.doClick(0);
            PlatformTestUtil.waitWithEventsDispatching("Updated preview", () -> "Preview Files".equals(preview.getText()), 50);
            assertTrue(step.getActionButton().isEnabled());
            step.setLocation(target.resolveSibling("other").toString());
            assertFalse(step.getActionButton().isEnabled());
            assertFalse(Files.exists(target));
        } finally {
            Disposer.dispose(step);
            settings.save(saved);
        }
    }
}

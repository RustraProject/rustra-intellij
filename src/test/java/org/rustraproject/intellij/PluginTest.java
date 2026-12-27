package org.rustraproject.intellij;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.testFramework.ApplicationRule;
import com.intellij.testFramework.EdtRule;
import com.intellij.testFramework.RunsInEdt;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.RuleChain;

import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

public final class PluginTest {
    @Rule
    public final RuleChain ide = RuleChain.outerRule(new ApplicationRule()).around(new EdtRule());

    @Test
    @RunsInEdt(writeIntent = true)
    public void testActionRegistrationAndSettings() {
        var manager = ActionManager.getInstance();
        for (String id : List.of("Tools", "Check", "Doctor", "Inspect", "Routes", "Architecture", "Settings")) {
            assertNotNull(id, manager.getAction("Rustra." + id));
        }
        assertNotNull(ApplicationManager.getApplication().getService(RustraSettings.class));
        var form = new RustraConfigurable();
        try {
            assertNotNull(form.createComponent());
            form.reset();
            assertFalse(form.isModified());
        } finally {
            form.disposeUIResources();
        }
    }
}

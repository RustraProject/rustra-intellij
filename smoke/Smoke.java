package org.rustraproject.smoke;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ApplicationStarter;
import com.intellij.openapi.options.Configurable;

import java.util.List;

/** A separate headless test plugin. Never packaged with Rustra. */
public final class Smoke implements ApplicationStarter {
    @Override public int getRequiredModality() { return NOT_IN_EDT; }

    @Override public void main(List<String> args) {
        try {
            var app = ApplicationManager.getApplication();
            app.invokeAndWait(() -> {
                try {
                    var manager = ActionManager.getInstance();
                    for (String id : List.of("Tools", "Check", "Doctor", "Inspect", "Routes", "Architecture", "Settings")) {
                        if (manager.getAction("Rustra." + id) == null) throw new AssertionError(id);
                    }
                    var loader = manager.getAction("Rustra.Doctor").getClass().getClassLoader();
                    var settings = loader.loadClass("org.rustraproject.intellij.RustraSettings");
                    if (app.getService(settings) == null) throw new AssertionError("Missing service");
                    var form = (Configurable) loader.loadClass("org.rustraproject.intellij.RustraConfigurable")
                        .getConstructor().newInstance();
                    try {
                        if (form.createComponent() == null) throw new AssertionError("Missing settings form");
                        form.reset();
                        if (form.isModified()) throw new AssertionError("Unexpected settings change");
                    } finally {
                        form.disposeUIResources();
                    }
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            });
            // Exercise the packaged bridge with the IDE plugin classloader as well as in JUnit.
            String cli = System.getenv("RUSTRA_CLI");
            if (cli != null && !cli.isBlank()) {
                var loader = ActionManager.getInstance().getAction("Rustra.Doctor").getClass().getClassLoader();
                String prefix = "org.rustraproject.intellij.";
                var paths = loader.loadClass(prefix + "CliSettings");
                var runner = loader.loadClass(prefix + "ProcessRunner");
                var bridge = loader.loadClass(prefix + "RustraCli");
                var config = paths.getConstructor(String.class, String.class)
                    .newInstance(cli, System.getenv().getOrDefault("RUSTRA_WORKSPACE", ""));
                var instance = bridge.getConstructor(paths, runner).newInstance(config, runner.getConstructor().newInstance());
                var connection = bridge.getMethod("check").invoke(instance);
                System.out.println("RUSTRA_CLI_SMOKE_OK " + connection.getClass().getMethod("getVersion").invoke(connection));
            }
            System.out.println("RUSTRA_IDE_SMOKE_OK");
            System.exit(0);
        } catch (Throwable ex) {
            ex.printStackTrace();
            System.exit(1);
        }
    }
}

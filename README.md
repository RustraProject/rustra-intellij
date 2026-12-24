# Rustra for RustRover

A Kotlin plugin that connects [Rustra](https://github.com/RustraProject/Rustra) services to JetBrains RustRover. Check your CLI installation, inspect a service, and diagnose configuration problems from the IDE.

**0.1.0 · IDE01 preview** · RustRover 2026.3.x (build 263) · [MIT](LICENSE-MIT) or [Apache-2.0](LICENSE-APACHE)

## Install from disk

1. Download the `rustra-intellij` artifact from a successful [GitHub Actions run](https://github.com/RustraProject/rustra-intellij/actions/workflows/verify.yml), or [build it locally](#build-and-test). Unpack the artifact once to get the plugin ZIP.
2. Open **Settings → Plugins → ⚙ → Install Plugin from Disk** in RustRover and choose `rustra-intellij-0.1.0.zip`. Leave the plugin ZIP intact. Restart if prompted.
3. Build the [reference CLI](https://github.com/RustraProject/Rustra/tree/816d59b207f8730b224c54b7e2ba55938342469a) with Rust 1.88 or later. Run this in the Rustra framework checkout.

```sh
cargo build --locked -p rustra-cli
```

Open **Settings → Tools → Rustra**. Choose the absolute path to `target/debug/rustra` (Windows uses `rustra.exe`) or leave it blank to search the IDE's PATH. An explicit path takes precedence. If the framework moved, select the directory containing `crates/rustra/Cargo.toml` in **Framework directory**.

Click **Test Connection**. A successful response shows the executable, version and number of files in a minimal project preview. Click **Apply** to save these machine-local settings. The plugin does not install Rust or download the framework.

## Check a service

Use a service created by the Rustra CLI. To create a disposable example, run the following from the framework checkout, replacing the executable path on Windows.

```sh
./target/debug/rustra new ../hello-service --openapi
```

Open the new directory in RustRover. In a workspace with multiple services, select a file inside the service. **Tools → Rustra** uses the nearest directory containing both `rustra.json` and `Cargo.toml` within the project.

| Action | CLI call | What to expect |
| --- | --- | --- |
| Test Rustra Connection | `--version --json`, then `new rustra-probe --dry-run --json` | Validates the executable and checks the preview without creating a service. |
| Run Rustra Doctor | `doctor --json` | Configuration, environment and dependency diagnostics. |
| Inspect Rustra Project | `inspect --json` | Service name, modules, dependencies and endpoints. |
| Show Rustra Routes | `routes --json` | Registered methods and paths, including `GET /hello` in the example. |
| Check Rustra Architecture | `architecture check --json` | Module boundaries and dependency errors. |
| Rustra Settings | — | Edit CLI and framework paths. |

Actions read files on disk. Save edits before running a check. Use only a trusted CLI and trusted projects. Some checks call Cargo and inherit the IDE process environment. Set required variables in that environment, never in the plugin settings. Rustra diagnostics can contain local paths and project information. Review them before sharing.

### Troubleshooting

- If the CLI is missing, choose the executable explicitly. The IDE may inherit a different PATH from your terminal.
- If the preview fails, check the framework source location. The optional framework override applies to the preview. Existing services keep their own Cargo dependency paths.
- If doctor reports problems, inspect the errors in the dialog. Exit 1 is a diagnostic result. For exit 2, run the same command from the service root to examine the CLI error privately. Make sure Cargo is on PATH.
- Each process has a 45-second timeout and a 2 MiB response limit. Use the background progress indicator to cancel a running check.

## Build and test

Use JDK 25 and the checked-in Gradle wrapper. The default SDK is RustRover 2026.3.3. Set `RUSTRA_DEV_IDE` to an existing installation root containing `product-info.json` to reuse it. This is separate from the plugin's CLI settings.

```sh
export JAVA_HOME=/path/to/jdk-25
export RUSTRA_WORKSPACE=/path/to/Rustra
export RUSTRA_CLI="$RUSTRA_WORKSPACE/target/debug/rustra"
./gradlew test buildPlugin verifyPluginStructure verifyPluginProjectConfiguration
python3 smoke/run.py
```

Use `gradlew.bat` and PowerShell environment variables on Windows. The real CLI test needs both Rustra variables. Without them, the unit tests run and the integration test is skipped. CI sets both variables and builds a pinned Rustra revision. No database or running service is needed. The installable ZIP is in `build/distributions/`.

The IntelliJ Platform test starts a test application, looks up the Rustra actions and settings service, and opens and resets the settings form on the event dispatch thread. During packaging, RustRover indexes the plugin in a separate sandbox. The Python 3 check inspects the final ZIP, including the classes, icons, licenses and the actions and form controls in that index. To try the full UI interactively, use `./gradlew runIde` with a licensed IDE.

## Scope

IDE01 provides the plugin infrastructure and CLI integration. The project creation wizard (IDE02), code generators, dedicated tool window, run configurations and code intelligence are planned separately. See [the implementation notes](docs/architecture.md) and [the Rustra CLI reference](https://rustraproject.github.io/Rustra/cli/).

# IDE01 implementation notes

## Boundaries

Rustra owns project semantics. The plugin supplies a small set of typed, read-only requests and interprets machine-readable responses. The framework is an external checkout and never bundled. The reference contract comes from [the Rustra CLI](https://github.com/RustraProject/Rustra/tree/816d59b207f8730b224c54b7e2ba55938342469a/crates/rustra-cli).

- The application service persists two paths in non-roaming IDE storage. No project file selects an executable. An invalid override fails closed. PATH discovery skips relative entries.
- Project actions check IDE trust. They use a project-scoped coroutine and interruptible I/O. Canceling a task or closing a project interrupts the wait and stops the running process tree. The settings probe is separately cancellable.
- The process adapter uses argument arrays, closes stdin, discards stderr and bounds stdout. It launches no shell. The CLI has the user's permissions. The plugin cannot sandbox an untrusted executable.
- The decoder requires a valid version marker and a project preview with both required manifests. A successful diagnostic can have warnings. Exit 1 must contain errors. Unexpected output, timeouts and command failures become user-facing messages without dumping raw responses.
- Actions display plain text. No source editor, VFS or database mutation is requested. An empty temporary working directory isolates the connection check from open projects.

## Development sequence

| Phase | Deliverable |
| --- | --- |
| IDE01 | Plugin packaging, local settings, CLI execution and diagnostics |
| IDE02 | Project wizard backed by a preview and explicit creation |
| IDE03 | Component generation with conflict handling |
| IDE04 | Rustra tool window |
| IDE05 | Run configurations and test integration |
| IDE06 | Code intelligence |
| IDE07 | Compatibility review and Marketplace release preparation |

## Attribution

The light and dark icons reuse the approved [Rustra brand marks](https://github.com/RustraProject/Rustra/tree/816d59b207f8730b224c54b7e2ba55938342469a/brand/svg) in square viewports. The plugin is maintained by RustraProject.

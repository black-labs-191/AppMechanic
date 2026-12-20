> Historical baseline. Use [the current audit](FOUNDATION.md) and [delivery ledger](DELIVERY.md) for version 1.3 and the revised phase order.

# AppMechanic AI Pro • implementation checklist

Track implementation and validation separately. **I** implemented in the indicated scope, **P** partial, **N** planned, **U** unsupported. Items in a cell share that status. An entry in the roadmap is not a control exposed by the app. Phases are incremental and start from the 1.1 baseline.

| Phase | Deliverable | Status | Boundary or acceptance test |
| --- | --- | --- | --- |
| 1 | Navigation, dashboard, settings, architecture, live sample | P | Validate the shell on three viewport classes and on hardware before production |
| 2 | Project workspace, files and package inspection | P | Fixture matrix for standalone, split, bundles and source inputs |
| 3 | Visual preview and resource editing | P | Compare rendered controls with authorized source builds |
| 4 | Compilation, signing and artifacts | P | Current CI builds only the studio itself |
| 5 | Provider adapters and coordinated agents | P | Require typed changes, review, validation and rollback |
| 6 | Debugging and security laboratory | N | Separate disposable developer builds from production |
| 7 | Desktop and remote integration | P | Linux scripts exist. Isolate builds before accepting source uploads |
| 8 | Automation, extensions and marketplace | N | Capability grants, provenance, revocation, isolation |
| 9 | Performance, accessibility and device coverage | P | Browser widths and JVM tests are only a starting point |
| 10 | Production release | N | Device qualification, release signing, privacy and recovery review |

## Detailed scope

| Area | I | P | N | U |
| --- | --- | --- | --- | --- |
| Shell | Dashboard, bottom bar, sidebar, search, shortcut pinning, light/dark/AMOLED, accent selection including Android 12+ system colors, density, transitions | Material 3 styling in WebView, recent projects and activity are session-based, progress covers stages, drag sorting and undo/redo cover shortcuts and layout controls | Android system notifications | — |
| Preview | Static layout selection, add/remove, reorder, duplicate, label, size, alignment, accent, comparison, undo/redo, XML draft | Reconstructed Android XML and immediate visual refresh, image replacement for file assets, browser viewport tests | Runtime source previews, full device emulation, media and icon mapping, custom fonts, navigation links, animation timelines, durable version history | Running arbitrary imported binaries in the privileged editor |
| Package formats | APK and single-package wrapped ZIP index, selective extraction | Android metadata and resource tables | XAPK, APKS, APKM, AAB and splits, package comparison and compatibility suites | Universal binary round-trip fidelity |
| Engineering | Asset text/image edits, manifest component and permission lists | AndroidManifest read-only, native and DEX files listed only | Authorized source manifest editing, package and version changes, min/target SDK, build variants, supported cloning, dependency graph, Java/Kotlin source and native ELF inspection, DEX/Smali analysis, permissions, activity, service, receiver and provider configuration | Signature impersonation, security bypasses, arbitrary protected binary rewriting |
| Customization | Image preview, label colors, visual layout drafts | Translation by prompted edits, media management | Name, icon, splash, palettes across resources, notification preferences, navigation, fonts, language catalogs, accessibility lint, theme replacement, developer flags, resource and size optimization, supported offline modes | Changing server-side decisions through client assets |
| AI | Explicit key prompt, OpenAI model field, suggestion review, editor approval | Natural language for text and labels, undo in layout drafts | Typed plan, permission gates, change summaries, execution logs, validation and rollback, crash repair suggestions, architecture and startup review, UI generation, sandbox payment testing | Unbounded agent execution |
| Agents | — | — | Orchestrator plus Android, Java, Kotlin, Python, JS, TS, C/C++, Rust, Dart/Flutter, React Native, XML, authorized Smali analysis, Linux, Windows, design, debugging, build, defensive security, performance, translation, research, tests, docs and automation roles with shared task results | Guarantees of every language or future model |
| Providers | OpenAI Responses for reviewed edits | — | Provider-neutral interface and separate consent, authentication and capability tests for Claude, Gemini, DeepSeek, Qwen, Llama, Mistral, Ollama and compatible local/cloud endpoints | Silent fallback to external providers |
| Compilation | Studio debug APK build, alignment, signature verification and artifact download in CI | Tool installation, build logs and history for this repo | Source file/folder/ZIP/Git imports, project detection, native Android, Java, Kotlin, Flutter, React Native, Capacitor, Cordova, Gradle, Maven, CMake, NDK, sandboxed local and remote environments, dependencies, errors and fixes, APK/AAB, release signing and custom keystores | Running untrusted build scripts in the app process |
| Testing lab | Declared permission inventory | Build signature verification in CI | Own-app certificate and configuration reports, integrity, auth and license diagnostics, sandbox billing and mock responses isolated to debug variants, development network and API debugging, dependency advisories, crash reporting, controlled instrumentation, static/dynamic checks, OWASP assessment reports | Real payment manipulation or production control circumvention |
| Automation | Studio CI on push/manual dispatch | — | Visual conditional/sequential workflows, natural-language plans, batch actions, scheduling, templates, file monitors, build notifications, failure diagnostics, backups, constrained scripts and history | Silent destructive actions |
| Plugins | — | Internal tool registry | Discovery, installation, updates, custom registration, versions, compatibility, permissions, integrity verification, sandbox, community catalog, developer SDK and API docs | Executing downloaded plugins in the WebView bridge |
| Files | Picker-based import/export, asset archives, text, search, image replacement | Internal, external and cloud picker access depends on document providers | Persistent workspaces, safe hex and binary viewer, diffs, duplicates, checksums, batch rename, conversions, sync, backups and restoration | Unrestricted root filesystem access |
| Devices | Standard Android 8+ application, browser sample | Responsive phone, tablet, desktop web shell, feature availability by host | Capability profiles and probes for optional privileged developer services, rooted test devices, emulators, paired desktop and cloud workers | Assuming root or Shizuku access |
| Protection | Separate output files, staged edits, confirmation on project discard, input limits, no stored AI credentials | Undo, transient operation log, build validation | Recovery snapshots, encrypted storage, transactional persistence, user cancellation during processing, resource monitors, crash recovery, durable audit log, pre/post-build policy checks | Silently overwriting original files |

## Extension rule

Add a working handler, required capabilities, tests and disclosure before registering a tool. Use generated fixtures for CI. Keep imported packages, credentials, private signing keys and user data out of source control. Reassess this checklist and ship a working preview with every phase.

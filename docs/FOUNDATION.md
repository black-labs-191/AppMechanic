# Foundation review and architecture decisions

Baseline 4616858, AppMechanic AI Pro 1.2.0. This audit and the [delivery matrix](DELIVERY.md) supersede the earlier phase ordering in MATRIX.md. Keep that file for the detailed task inventory. The new delivery plan starts with the foundation, before package discovery and any new execution environments.

## Existing screens and interactions

| Surface | Entry and implementation | Status at audit |
| --- | --- | --- |
| Home | workspace.dashboard, brand, import hero, shortcut grid, recent list, changes | Functional, single layout, no persistent projects |
| Rail, bottom tabs, drawer, tool search | workspace.chrome, library, results, category filters, Ctrl/Cmd+K | Four destinations. Filters cover registered tools only. Drawer on handheld widths |
| Personalization | settings, pin and move sheet | Five accents plus API 31 device palette, light/dark/AMOLED, density, motion, six pins, shortcut undo/redo. SharedPreferences or browser storage |
| Projects | workspace.projects, recent rows, switch and discard sheets | Up to five original document handles in memory. Session edits lost on process death |
| Activity | bell and activity sheet | Last 30 operations, review links for current session. No Android notification listener |
| Package overview | studio.overview, permissions and component sheets | Metadata, package size, SDK, activities, services, receivers, providers. No permission mutation |
| File explorer | files, results, name and content search | 40 rows/page, filters, single extraction. Limited to indexed archive |
| File details | edit, within-file find, JSON formatting, image preview and replace, raw extraction, restore | Plain text or image changes under assets only. Binary XML is not plain text |
| Popup playground | toggle and preview sheets for bundled studio.json | Sample behavior only |
| Changes | list of edited assets and layout drafts, separate layout and ZIP export | No rebuilt APK, no project archive |
| Layout library | layoutLibrary, layoutResults, search by name, type or visible text, new mockup | Best-effort static Android XML |
| Designer | design, scene, paint, preview comparison, reorder, duplicate, insert, remove, restore, undo/redo | Selection changes the reconstruction. It cannot run imported code |
| Appearance and advanced | layout editor, JSON validation, generated XML inspection/export | Generates a simplified layout without the original logic |
| AI | prompt, native key/model confirmation, before/after review for a label or buffer | One OpenAI Responses request, no stored key or general task runner |
| Help, progress and errors | help, busy overlay, notices, Android picker, close confirmations | Stage and byte counts for imports. No long-running job manager |

## References reviewed

The first screenshot groups tools, backups, settings and help in a drawer. The second shows a multi-option checklist, which informs future approval previews. The third groups operations by target. The fourth shows an installed-app list, assigned to Phase 2 with Android package visibility limits. The fifth groups output variants and build choices, assigned to Phase 5. Preserve the existing light-first product identity. No third-party artwork, trademark assets, real billing manipulation, entitlement changes or integrity bypass operations are included.

## Code and dependencies

- AndroidManifest, res and src/Main.java own the activity, file picker and restricted WebView. The local bridge uses JSON requests, matching IDs and base64 replies, one native worker, app-private cache and ordinary Android APIs. Only INTERNET is declared. Java, minimum API 26, target/compile API 35, a modern Android System WebView and Android document provider are required.
- Archive.java uses java.util.zip, bounded streaming, UTF-8 validation and a staged asset map. VisualIndex.java reads a subset of binary XML and ARSC tables. Assistant.java uses Android HTTPS and org.json. No runtime third-party native libraries, root, hidden APIs or remote build service.
- assets/index.html loads workspace.js, designer.js and studio.js with workspace.css and style.css. Plus Jakarta Sans is under OFL. The SVG and packaged sample resources support the dashboard and visual tests. Global script bindings couple navigation and editors, so add isolated modules before moving individual screens.
- setup.sh pins Linux Android build tools 35.0.0, platform 35, ECJ 3.39.0 and JVM-only org.json 20250517 with SHA-256 checks. build.sh uses Java 21, keytool, zip/unzip, ECJ, D8, AAPT2, zipalign and apksigner. Local SDK folders measured 147 MiB and 142 MiB excluding archives. The debug key stays outside Git. No Gradle or Maven runtime.
- test.sh uses Java and Python Playwright with Chromium. preview/Sample.java reads the real studio build. preview/build.py generates a single CSP-restricted HTML page with embedded assets and preview/browser.js. Actions uses Ubuntu, Temurin, Python 3.12, Playwright 1.52, checkout, setup-java, setup-python and artifact upload/download actions. CI does not run an Android emulator.

## Architecture plan

Keep the Java and WebView runtime. A Kotlin/Compose migration would change the UI, toolchain and hosting model without solving persistence. Introduce Kotlin/Coroutines/StateFlow, modular Gradle, DI, Room or DataStore only with a measured migration and compatibility tests. Prefer Room for large searchable catalogs later. Keep SAF for document grants. WorkManager is suitable for retryable opt-in jobs, not immediate editing. Use Android Keystore before any future credential persistence. Use separate trust boundaries for the shell, project data and workers.

| Interface | Responsibility and isolation | Acceptance gate |
| --- | --- | --- |
| Core and UI | Typed operation allowlist over the existing request bridge. Preferences never contain files or credentials. Route only registered tools. | Navigation, modes, validation, focus, responsive tests |
| Project and backup | Save a private, immutable copy of an original with staged assets and visual models. Write metadata separately. Open a validated candidate before closing the active project. Export, import and delete one copy through ProjectArchive with integrity checks and stale-staging cleanup. | Persistence, invalid input, restore, failed writes, no original overwrite, tampered and duplicate backups, symlink safety |
| APK and resources | Archive reader and resource decoder return data only. No class loading. | Corrupt and large archive fixtures, independent parsers |
| Visual preview | Bounded data model, explicit control types, undo stack, separate source draft | Render, edit, export and compile generated fixture XML |
| AI orchestration and adapters | Later: typed, budgeted plans, explicit consent per context, provider-specific clients. Never connect a model directly to the WebView bridge. | Provider contract, cost policy, permission denials, rollback |
| Build and test | Later: select approved source toolchain on an isolated worker. Separate production signing. | Artifact digest, log, verifier, device smoke test |
| Security lab | Later: isolated authorized test builds and synthetic accounts only | No production credentials or entitlements, scoped reports |
| Terminal and device | Later: paired device or sandbox session with explicit capabilities | Grant expiry, cancellation, redaction, resource limits |
| Automation and plugin runtime | Later: signed declarative extensions and schema-checked workflow nodes with revocable grants | No downloaded code in the privileged WebView, deterministic failure handling |
| Cloud | Later: Python or Kotlin REST control plane, queued jobs, WebSocket progress, isolated ephemeral workers | Authentication, per-project authorization, quotas, timeouts, encrypted artifacts and cleanup |

### Operation contract target

Requests will carry operation, tool and project IDs, typed inputs, permissions, environment, expected outputs, timeout, memory/storage budgets, approval, backup, validation and rollback policies. Results will contain status, elapsed time, artifacts, changed paths, warnings, errors, redacted logs and validation evidence. Publish numeric progress only when work is measurable. The existing ID-based native bridge covers a subset. No new action should translate arbitrary text into a shell command.

### Try the 1.3 workspace

1. Use **Guided start** to open the sample and choose **Live designer**. Edit the welcome text. Back out to **Changes** and use **Save a copy**. A save includes staged asset edits and visual drafts. Save a text editor buffer first.
2. Under **Projects → Saved projects** search by name or tags, organize favorites and archive or reopen a copy. Open a saved copy and save again to duplicate it. Each Android copy stores the complete package, up to 16 MiB of replaced assets and up to 2 MiB of draft data. Organizing changes only the label and flags. Archiving retains the bytes. Each saved row has **Backup**, which writes one `.apkbackup.zip` through the Android file picker, and **Delete**, which asks for confirmation and removes only that private copy. **Restore backup** in the Saved projects sheet imports a backup as a new copy and refuses one whose identifier already exists. Backups carry SHA-256 digests that detect accidental corruption. They are not signatures and do not authenticate the source, and the package inside is not re-validated as an APK on import. The browser sample shows none of these controls. At app start, leftover `.import-<UUID>` and `.<UUID>` staging folders and `label.tmp` files older than one hour are removed on the same worker that saves, imports and deletes. Symbolic links are unlinked, never followed, and failures are logged rather than hidden. Device and emulator verification of the picker flows is still pending.
3. On Home try “show permissions” or “open files”. Local English keyword matching suggests a tool for review. Use the header search for an indexed path, layout, manifest item or setting. **Professional** in Settings adds direct inspection shortcuts and statistics. Both modes use the same open project.
4. Android copies live in private, no-backup storage. Clearing app data or uninstalling removes them. The browser stores sample edits in local storage subject to browser quotas and origin rules. Keep external exports of important work. No automatic snapshots or cross-device sync are included.


### Distribution and smoke tests

Use Android 8+ with a current WebView. Download AppMechanic.apk from the successful GitHub Actions run. Test builds can have different debug keys. Preserve independent exports before replacing an older installation. The standalone index.html artifact opens in a modern browser with no server and includes the built-in sample. Open the Android APK to import files. Browser storage may be unavailable in restricted file viewers.

Before release, use an emulator and physical device to test picker grants and cancellation, private saves across process death, image replacement, layout export, custom accents, rotation, font scaling, TalkBack and low disk space. Test the opt-in AI feature only with a consenting account, non-sensitive text and explicit review. Never commit a key.

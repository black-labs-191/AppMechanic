# Round 6 Windows adapter: actual Android Studio CLI

The Windows desktop can use the Android-engine branch's `engineering.apk_engine.studio_cli` after its Python package is installed in a **local engine checkout**. The desktop branch does not vendor, merge or silently fetch that branch. Configure the checkout directory and Python executable in the Windows UI. The Java bridge starts Python with explicit arguments, consumes JSONL `progress/result/error` envelopes, reports backend errors and terminates the child on cancellation. No shell interpolation or APK code execution occurs.

Supported CLI actions: `create`, `catalog`, `select`, `approve`. These operate on `appmechanic.apk-project.v1` projects, which are distinct from `studio.flow/1` visual projects. APK project identity is `apk:<source SHA-256>`; source revision is `sha256:<source SHA-256>`. Windows keeps each engine project under its own `apk-projects` directory; never use a Studio display name as APK identity.

The selection response includes the exact plan and fingerprint. The desktop must show the plan and fingerprint to a human, then invoke approve with that exact fingerprint only after deliberate confirmation. Any subsequent selection invalidates prior approval.

**Blocked external export**: the current Python Studio CLI calls `getpass` directly for keystore and key passwords. A headless Java subprocess cannot securely supply those credentials without an authenticated credential transport or a console terminal. Therefore Windows does not expose a fake automated export/signing integration. The existing Java Studio-only PKCS12 builder remains separate. The integration branch must implement a trusted Windows-compatible credential channel, and publish cancellation and atomic output guarantees, before enabling engine export.

AI backend proposals use a different `project` (manifest package) and `revision` (source tree digest) identity; they cannot be treated as APK project proposals. Visual editor `appmechanic.visual.v1` and `appmechanic.visual.operations.v1` formats likewise require a dedicated WebView transport and cannot be imported as `studio.flow/1` without a defined converter. Neither cross-format operation is simulated.

No tests, builds or CI were run. All new integrations require compilation and runtime verification before release.

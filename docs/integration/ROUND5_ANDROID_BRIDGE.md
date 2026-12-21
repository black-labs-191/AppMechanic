# Round 5 Android CLI and identity bridge

Android APK Studio provides JSONL `progress`, `result`, and `error` events. `StudioEventReader` checks event syntax, maximum event size, and one terminal event, without launching external commands. The Windows `DesktopIntegration` interface still needs a native Java process adapter, authenticated source selection, cancellation, progress mapping, and credential prompts.

Android APK identity now derives from source SHA-256 (`apk:<hash>`, `sha256:<hash>`). This must **not** be conflated with AI's source-tree revision, where project is a manifest package and revision is the SHA-256 of the source tree. `identity_bridge` maps both to namespaced integration IDs, preserving native values separately.

The AI branch's Round 5 documentation now states that transactions support both POSIX and Windows locks. Earlier conflict reports describing POSIX-only locking are stale. However, the AI lock and project-integration directory lock are still distinct and do not mutually exclude writers.

No APK modifications, approvals, or signing occur in these adapters.

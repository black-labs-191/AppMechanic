# Shared integration envelope — version 1

`contracts.py` defines a transport-neutral identity envelope with explicit `kind`, `operation`, `revision.scheme`, `revision.value`, SHA-256 payload digest, and capabilities. It does **not** claim Android APK hash, Python tree revision, Windows Blueprint identity and integer history revision are interchangeable.

`native_bridges.py` normalizes Android Studio plans, Windows Blueprint documents, visual XML drafts and AI review records without executing or approving modifications. Each retains its native validation and approval boundary.

## API mismatch resolutions
- Android `engineering.apk_engine.studio` uses canonical compact JSON SHA-256 plan fingerprints. A shared envelope does not grant Android approval. Recalculate and compare the exact native plan fingerprint at approval time.
- AI `engineering.ai_bridge` fingerprints `id`, `revision`, `response`, and `diffs` with its own JSON encoding. Never substitute the envelope fingerprint for the native AI review fingerprint.
- Windows `Blueprint.read` is the authoritative validator for `studio.flow/1`. Python can transport but cannot assert Java validation.
- Visual XML is an inert draft; no automatic resource application or signing.
- All `apply` operations require native revision preconditions and explicit user review. Shared envelope validation is necessary but not sufficient.

No native branch files are changed.

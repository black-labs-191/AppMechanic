# Integration dependency and conflict resolution matrix

| Producer | Consumer | Blocking mismatch | Required bridge |
|---|---|---|---|
| Android Studio APK | Visual editor | APK resource `type/name` vs editable XML properties | Map only supported resource edits; reject unsupported controls |
| Visual editor | Windows Studio | Android XML draft vs `studio.flow/1` pages/items | Explicit schema converter; do not imply pixel-identical rendering |
| AI bridge | Android Studio APK | AI source/resource plans vs native `select_changes` schema | Proposal-only normalization; native fingerprint and approval |
| AI bridge | Windows Studio | AI tree revision vs Blueprint document revision | Separate project ID and base hash precondition |
| AI transactions | Windows | POSIX `fcntl` unavailable on Windows | Windows-compatible lock provider / worker isolation |
| Android Studio | Android mobile | Python/SDK worker not native Android service | IPC worker/service boundary |
| Portable archives | Native project stores | Different archive structures and native validators | Staging, explicit migration, native validation, independent backup |

`integration_preflight.preflight` rejects unregistered cross-format conversions and stale same-format revisions rather than silently attempting changes. It is read-only; no approvals or writes occur. `dependency_matrix` describes platform dependencies, not installation instructions.

## Exact integration policy
Keep native code in its owning branch until a separately approved merge. Adapt interfaces through typed envelopes, never by overwriting native files. Require original backups, explicit approval and immutable revision provenance before any apply. Release is blocked until the native teams provide stable schemas and the resulting integrated build has been validated.

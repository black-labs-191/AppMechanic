# Recovery and interchange operator runbook

1. Identify source kind: Android private APK vault, Android source tree, Windows Blueprint, visual XML draft or AI proposal. Do not infer from filename extension alone.
2. Request an explicit file allowlist from the native adapter. Do not export credentials, signing material, private keys or tokens. `export_selected` rejects common secret filenames, but cannot detect embedded secrets.
3. Freeze source under a native read lock, then export. Verify the resulting archive and preserve the original untouched.
4. On import, verify envelope, file hashes and schema version. Unknown versions and missing capabilities are rejected; there is no implicit migration.
5. Restore only into a fresh destination. Never replace the only good copy or import into a live workspace.
6. Compare source project identity, current file hashes, expected ledger head and proposed change hashes before approval. Reject conflicts instead of automatically rebasing.
7. If recovery is needed, inspect all candidate backups, retain the old ledger, select a verified backup, and restore into a separate directory. Mark recovery as a new event after native validation.
8. For Windows, convert the existing single-`project.json` ZIP into an explicit staging directory through a future Blueprint adapter. For Android, convert the private vault through an Android adapter. Never relabel either ZIP as portable v1.
9. Record which capabilities were lost or unsupported. A transfer is not successful when content is silently discarded.

## Remaining engineering requirements

Add native cross-process locking, atomic no-clobber publication, directory fsync, post-extraction revalidation, bounded ZIP compression ratio and strict ZIP file-type checks; implement migration registry and compatibility fixtures; integrate UI and signing material policies. Current code is not production-certified. No tests, builds or CI checks were run.

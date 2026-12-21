# Migration decision record

- Portable v1 to portable v1: verify and retain; no rewriting.
- Legacy Windows single-`project.json` ZIP to portable v1: `migrate_windows_zip` wraps the parsed JSON in a versioned envelope. Its receipt marks the conversion **not byte-for-byte lossless**, because JSON whitespace and ZIP metadata change. It does not validate Blueprint semantics; Java-side `Blueprint.read` must do that.
- Android private vault to portable v1: blocked until native `assets.bin` converter, APK integrity and metadata policy are agreed.
- Android source tree to portable v1: use an explicit file allowlist and `export_selected`; source revision hash is independent of integer snapshot revision.
- Visual XML draft to portable v1: allowlisted opaque artifact, not an APK patch.
- AI proposal to portable v1: proposal is review metadata, not an authorized apply.

Never claim a native conversion is lossless without comparing content and supported capabilities. Unknown schemas require an explicit registered migration.

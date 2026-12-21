# AppMechanic Android APK engine

Authorized offline APK inspection and approval-gated rebuilding. This Python module is separate from the Android app UI and uses existing SDK/Apktool dependencies.

## Commands

`python -m engineering.apk_engine.cli inspect app.apk`

`python -m engineering.apk_engine.cli plan app.apk --changes changes.json > plan.json`

`python -m engineering.apk_engine.cli rebuild app.apk --changes changes.json --plan plan.json --output changed.apk --keystore release.jks --alias release --approve`

Example changes.json:

```json
[
  {"type":"string","name":"app_name","before":"Old","after":"New"},
  {"type":"manifest","name":"allowBackup","before":"true","after":"false"}
]
```

## Safety model

- ZIP validation checks entry count, names, symlinks, encryption, uncompressed size and CRC.
- Read-only compiled XML and resources.arsc inspection uses bounded chunk parsing.
- Multidex inspection validates sequential DEX filenames, headers, tables and digests.
- Plans are bound to source SHA-256 and exact before/after values.
- Manifest changes are restricted to versionName, label, debuggable, allowBackup and usesCleartextTraffic.
- Only default, simple string/color resources can be modified.
- The APK is decoded, edited, rebuilt, aligned, signed and verified in temporary staging.
- The source APK is never overwritten. A new output filename is required.
- Re-signing may prevent installation over an existing app unless the same signing key is used.

## Recovery and limitations

On failure, temporary staging is removed. An output artifact is never overwritten. Regenerate a plan if source content or resource values changed. Binary XML and resources.arsc are inspected but not directly patched; modifications go through decoded XML. Full DEX disassembly, split-APK rebuilding, complete resource-table decoding, runtime compatibility checks and Android UI integration are unfinished. No tests, builds or CI checks were performed during this development session.

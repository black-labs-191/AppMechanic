# Android APK worker runtime and cross-platform integration

## Dependencies
- Python 3 with the standard library (no pip dependencies in this engine).
- Java runtime capable of executing the bundled Apktool 2.11.1 JAR at `.sdk/apktool_2.11.1.jar`.
- Android build tools at `.sdk/android-15/`: `aapt2`, `zipalign`, `apksigner`. Executable permissions and platform-specific binaries must match the host OS.
- Writable temporary directory, project workspace, output directory, and read access to the signing keystore.
- Valid operator-provided signing alias, keystore password and key password. Never store these in project JSON or AI proposals.

## Host protocol
Invoke `python -m engineering.apk_engine.studio_cli` from repository root (or with repository root on PYTHONPATH). Commands: `create APK FOLDER`, `catalog FOLDER`, `select FOLDER --changes FILE`, `approve FOLDER --fingerprint HEX`, `export FOLDER --output FILE --keystore FILE --alias NAME`. Read one JSON object per stdout line. Events use `event=progress|result|error`. Progress carries `stage` and `status`; result carries `data`; error carries `code,operation,stage,message,recoverable,recovery`. Exit code 0 means success; 1 means failure. Error event is written to stdout for consistent parsing.

On export, the bridge prompts for passwords on its terminal input; a Windows GUI must provide a secure interactive terminal or use a trusted local API worker rather than attempting to send credentials as JSON. SIGINT requests cancellation; SIGTERM is supported on platforms providing it. Windows console signals differ from Unix process-group signals; the host must arrange a supported interrupt or terminate the worker. Cancellation is cooperative, not a guarantee of immediate termination.

The engine stores immutable original APK snapshots and requires exact plan fingerprint approval. An APK project is distinct from a source-tree Studio project; dispatch using `projectType=apk`. The source package name is not a unique project identifier.

## Limitations
- Android split packages and App Bundles are not supported.
- Resource changes are limited to simple default string/color values; compiled resources are decoded and rebuilt by Apktool.
- Signing with a different key can break app update compatibility. Signature scheme compatibility depends on installed apksigner.
- Project metadata writes are atomic but not serialized across concurrent processes.
- No tests, builds, CI, device execution, or runtime compatibility checks were performed.

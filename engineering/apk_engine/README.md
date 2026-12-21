# AppMechanic APK Engine

Offline Android APK analysis and explicitly approved resource modification. Run from repository root with `python -m engineering.apk_engine.cli`.

## Inspection

`python -m engineering.apk_engine.cli inspect application.apk`

Reports bounded archive inventory, DEX header counts, Android manifest and resource dumps, and signer verification. Requires installed Android SDK tools under `.sdk/android-15`.

## Modification

Write `changes.json` as a JSON array, e.g. `[{"type":"string","name":"app_name","before":"Old","after":"New"}]`. Create a plan with:

`python -m engineering.apk_engine.cli plan application.apk --changes changes.json > plan.json`

Then rebuild with:

`python -m engineering.apk_engine.cli rebuild application.apk --changes changes.json --plan plan.json --output modified.apk --keystore my-release.jks --alias release --approve`

Passwords are prompted interactively and supplied to apksigner through environment variables. The original APK is never overwritten. Rebuilding requires Apktool, zipalign, apksigner, and the signing key. Editing is restricted to default simple string and color resources; the operation fails on stale or ambiguous definitions. Re-signing changes the signer unless the original signing key is provided. Only edit APKs you own or have permission to modify.

## Limitations

Binary Android manifests require SDK tooling. DEX inspection is read-only and does not rewrite bytecode. Apktool decoding/rebuilding may not preserve every proprietary APK feature, signature scheme, or runtime behavior. Outputs are not tested, built, or device-verified by this development session.

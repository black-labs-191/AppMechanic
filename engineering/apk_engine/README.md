# AppMechanic Android APK engine

The CLI performs read-only APK analysis and explicit, approval-gated modifications to APKs the operator is authorized to edit. It requires Python 3 and the existing Android SDK/Apktool dependencies in `.sdk/`.

## Inspect

`python -m engineering.apk_engine.cli inspect application.apk`

Inspection validates the archive, parses binary AndroidManifest.xml and resources.arsc structures, inspects every sequential classesN.dex header, and runs Android SDK manifest/resource dump, signature verification, and alignment checks.

## Plan and rebuild

Create `changes.json` containing a JSON array:

```json
[
  {"type":"string","name":"app_name","before":"Old","after":"New"},
  {"type":"manifest","name":"debuggable","before":"false","after":"true"}
]
```

`python -m engineering.apk_engine.cli plan application.apk --changes changes.json > plan.json`

`python -m engineering.apk_engine.cli rebuild application.apk --changes changes.json --plan plan.json --output modified.apk --keystore release.jks --alias release --approve`

Signing passwords are prompted, not stored in the plan. Rebuilding stages an Apktool decode, edits only default simple string/color values and selected manifest attributes, rebuilds, aligns, signs, verifies, then writes a new output path exclusively. A changed input hash, stale value, ambiguous definition, missing signing key, bad signature, or alignment error aborts the operation. The original APK is never modified.

## Recovery

A failed operation leaves the source untouched and temporary staging is cleaned up. If the output path exists, select another output path rather than overwriting it. If signing fails, verify the key alias and passwords. If resource values are stale, inspect the decoded default values and generate a new plan. If the APK is a split package, use a compatible split-aware pipeline; this engine expects standalone APKs.

## Scope and verification

Binary manifest and resources.arsc support is read-only structural inspection; editing uses Apktool's decoded XML and resource files, not in-place binary patching. DEX inspection checks structure and identifiers, but does not rewrite code or enumerate full call graphs. Re-signing may break update compatibility when the original signing key is unavailable. This session intentionally did not run tests, builds, or CI.

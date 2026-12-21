# AppMechanic Android engine

This module implements read-only APK inspection, immutable import snapshots, source-hash-bound modification plans, explicit approval, decoded XML/resource edits, rebuild, alignment, signing, verification and exclusive export.

## Workflow

1. `python -m engineering.apk_engine.cli import app.apk --workspace ./apk-workspace`
2. `python -m engineering.apk_engine.cli inspect ./apk-workspace/<sha256>.apk`
3. Create `changes.json` containing e.g. `[{"type":"string","name":"app_name","before":"Old","after":"New"}]`.
4. `python -m engineering.apk_engine.cli plan app.apk --changes changes.json > plan.json`
5. `python -m engineering.apk_engine.cli rebuild app.apk --changes changes.json --plan plan.json --output modified.apk --keystore release.jks --alias release --approve`

The caller must approve the exact plan and supply signing credentials. The original is not overwritten. Staging is temporary, output creation is exclusive, and failed/cancelled exports remove partial outputs. The Python API accepts a `Cancellation` token via `rebuild(..., cancellation=token)`.

## Constraints

Split packages and Android App Bundles are unsupported. Binary XML/resources.arsc analysis is structural; edits use Apktool-decoded XML. Only default simple string/color values and selected manifest attributes can be edited. Multidex is inspected and must remain byte-identical across rebuilding. Signing uses apksigner with keystore passwords passed through environment variables; original signature identity cannot be preserved without the original signing key. Signature and alignment verification are required before export. Some APKs cannot be round-tripped by Apktool. No tests, builds, CI or device verification were run in this development session.

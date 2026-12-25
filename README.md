# AppMechanic — Black Labs Tech

Android-only APK workshop: inspect, quick-edit, patch (your own apps), repackage,
zipalign, sign and verify APKs entirely on-device.

Package `com.blacklabs.appmechanic` · minSdk 26 · targetSdk 35 · Java 17

## What works

- Splash + login screens matching the Black Labs Tech designs; **Continue as guest**
  opens the full local studio. Online login needs Firebase config (below) and says
  so clearly instead of faking success.
- LinkBin-style home, centered-logo bottom bar, Account, Settings and a
  Customizations studio (11 themes, colors, fonts, bottom-bar styles, persisted).
- Installed-apps discovery; import a single `.apk` (split bundles are rejected
  with a clear message); open an installed app straight into the workshop.
- Inspector: package/version/SDK, permissions, components, ZIP entries, DEX and
  native-lib counts, compression/traversal anomalies, signature schemes and a
  decoded `AndroidManifest.xml` dump.
- Quick Edit with exact diff + authorization confirmation + original backup +
  rollback: app name, package name (provider authorities follow), version
  name/code, min/target SDK, debuggable / allowBackup / cleartext flags,
  remove permissions, remove components, repoint launcher activity.
- Real binary `AndroidManifest.xml` (AXML) parser/editor and `resources.arsc`
  global string-pool editor.
- Icon packs: import any icon-pack ZIP (streaming index, no extraction),
  live search (try `facebook`), previews, and real APK icon replacement across
  densities + adaptive-icon resources, then repack/zipalign/sign/verify.
  `assets/enix-index.json` contains the searchable index of the 4,371-icon Enix
  pack; import the Enix ZIP parts once inside the app to enable previews and
  injection (the 51 MB of PNGs are not committed to this repo).
- Patch recipes (JSON, import/export) for legitimate edits to apps you own:
  remove permissions, disable components, repoint launcher, replace icon,
  rename/reversion. DEX browser (dexlib2) with method listing, instruction
  dump and constant-return patching behind the same diff/approval flow.
- Projects (save/open/duplicate/delete, originals preserved), AES-256-GCM
  encrypted backups (device key or password, last 5 kept, export/restore),
  history and build diagnostics.
- Visual layout editor for text layout XML (compiled binary layouts are marked
  as not safely reconstructable), AI assistant panel for any OpenAI-compatible
  endpoint with your own key (proposals are text; applying goes through the
  Quick Edit diff flow).

Only modify APKs you own or have permission to modify. Every edit shows an
exact diff and requires approval; the rebuilt APK is signed with your
AppMechanic key, so the original must be uninstalled before installing it.

## Build

CI (`.github/workflows/android.yml`) runs unit tests, builds the debug APK,
verifies signature + zipalign and uploads the APK artifact on every push to
`main`. Locally: `gradle testDebugUnitTest assembleDebug` (Gradle 8.9, JDK 17,
Android SDK 35).

## Firebase (optional)

Add a `FIREBASE_GOOGLE_SERVICES_JSON` repository secret containing the
`google-services.json` for project `data-9092a` / package
`com.blacklabs.appmechanic` (raw JSON or base64). CI writes it to
`app/google-services.json` (never committed) and the google-services plugin
applies automatically. Without it, guest/local mode works 100% and online
login reports that configuration is missing.

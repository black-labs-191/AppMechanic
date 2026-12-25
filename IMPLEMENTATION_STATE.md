# Implementation state — AppMechanic (Android only, main)

Verified 2026-12-26: Java compiles, unit tests pass (AXML edit + zipalign),
a signed/zipaligned debug APK was produced and verified with apksigner +
zipalign + aapt2 badging. CI rebuilds and re-verifies on every push to main.
Nothing below is checked unless it is implemented in code; device-only
behaviour still needs a real-device pass.

- [x] A Splash (design-matched, real logo, boot -> login/home routing)
- [x] B Login + guest (guest opens full studio; online login reports missing
      Firebase config clearly; google-services plugin auto-applies when the
      FIREBASE_GOOGLE_SERVICES_JSON secret provides config — Auth UI wiring
      beyond that is pending real config)
- [x] C LinkBin-style UI (home, centered-logo bottom bar, Account, Settings,
      Customizations studio with themes/colors/fonts/bottom-bar, persisted)
- [x] D Icon packs (ZIP import + streaming index + live search + previews +
      real APK icon replacement all densities/adaptive; Enix 4,371-icon index
      bundled as JSON — the PNG ZIP parts themselves are imported in-app,
      not committed: binary/51 MB)
- [x] E Quick Edit (name/package/version/SDK/flags/permissions/components/
      launcher/icon, exact diff, authorization, backup, rollback,
      repack + zipalign + apksig v1/v2/v3 sign + verify)
- [x] F Patch recipes + DEX (JSON recipe engine for legitimate own-app edits;
      dexlib2 method browser, instruction dump, constant-return patch.
      No ads/premium/license-bypass templates by design)
- [x] G Installed apps + APK import (split bundles rejected clearly)
- [x] H Inspector (manifest dump, permissions/components, ZIP/DEX/native,
      anomalies, signature schemes)
- [x] I Visual editor (text layout XML render/edit; compiled layouts marked
      not reconstructable) + manifest/resource editors via AXML/ARSC engines
- [x] J AI assistant (OpenAI-compatible endpoint/model/key, chat, history;
      proposals text-only, apply via Quick Edit diff)
- [x] K Projects, encrypted backup (AES-256-GCM, export/restore, last 5),
      history, diagnostics/build info. Google Drive sync not implemented —
      use backup export to a Drive folder via the system file picker.
- [x] L CI (Android-only workflow: tests, assembleDebug, apksigner verify,
      zipalign check, APK artifact; branch/SHA/time baked into BuildConfig)

Known limits: no smali text reassembly (DEX patching is constant-return),
no split-APK bundles, Firebase Auth and Drive OAuth need real project
credentials before they can be wired and tested.

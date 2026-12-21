# AppMechanic Windows Studio companion

The Windows companion reads portable `studio.flow/1` JSON visual projects. It is a desktop editing and preview environment; it does **not** execute arbitrary imported Android apps.

## Desktop workflow

1. Choose **New project** to create a project or **Open JSON** to import one exported from Android.
2. Choose **Visual editor** to rename the application, change colors, add or rename screens, add text or buttons, and remove the final control on a screen.
3. Use **Undo project edit** to restore a previous guided-edit revision (up to 30 revisions).
4. Choose **Visual preview** to inspect the screens in a separate window. Supported preview controls include labels, buttons, fields, switches, checkboxes, sliders and progress indicators. Button actions can navigate, go back, show dialogs or count taps.
5. Choose **Validate**, then **Save a copy** to write a new JSON file without overwriting an existing file.
6. **Sign and build APK** requires a compatible development PKCS12 keystore and the packaged Android runtime resources.

The preview is an approximation using Swing widgets, not an Android emulator. It is not an APK decompiler or a runtime patcher. The guided editor validates changes against the same portable schema used by the Android app.

## Read-only APK inspection

Use **Inspect APK** to view a package inventory, **Browse APK files** to filter entry names and optionally extract a single entry to a new file.

CLI options supported by the Java entry point:

```text
--check project.json
--inspect-apk file.apk
--list-apk file.apk [filter]
--extract-apk file.apk entry-name output-file
--build project.json development-key.p12 output.apk
```

APK entry extraction does not rewrite the APK and refuses existing output files. Only inspect or modify APKs you own or are authorized to work with.

## Verification status

These features have been committed as source changes. Builds and tests have intentionally not been run in this development session; installation and runtime correctness remain unverified.

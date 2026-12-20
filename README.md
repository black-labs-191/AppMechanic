# AppMechanic AI Pro

A light Android workspace for inspecting APKs, previewing static layouts and editing source assets you own or have permission to change. Android 8.0+ with a current Android System WebView is required.

## Phase 1 · Workspace and navigation

See the [architecture audit](docs/AUDIT.md), [feature matrix](docs/MATRIX.md) and [tool integration review](docs/TOOLS.md). The Android shell uses Material 3 styling in the existing WebView. Tap the menu on mobile or use the desktop sidebar. Search Tools with Ctrl/Cmd+K. Customize up to six shortcuts and reorder with drag-and-drop or the arrows. Appearance settings include light, dark, AMOLED, motion, density and five accents. Android 12+ also offers the device accent. Preferences persist locally.

The bell opens in-app activity for the latest 30 operations. Project history can reopen up to five original documents during the current Android activity. This relies on access granted by the system picker. Session edits are never written to the original. Export before switching projects or leaving the app.

### Interactive browser preview

After a successful build, run `python3 preview/build.py` and open `out/live/index.html` in a browser. The full test suite also generates this file. The GitHub Actions workflow publishes it separately. The offline preview includes the studio’s own packaged sample, with real metadata, files and extracted static layouts. Use **Try designer**, select a label, change its text, try **Advanced**, then download XML. The browser can extract individual original and edited files. Android is required for importing other packages, image replacement, ZIP export and the OpenAI editor. No user archives are embedded by the generator.

## Download the APK

Open [GitHub Actions](https://github.com/black-labs-191/AppMechanic/actions/workflows/android.yml), select the latest successful build and download **AppMechanic.apk** under Artifacts. Sign in to GitHub if needed. The artifact is a signed APK ready to install.

Each push to `main` and each manual run creates a fresh debug signing key. If Android reports a signature mismatch, export your changes before uninstalling the previous test build. These builds are for testing.

## Live designer

From Home, tap **Live designer** for a sample dialog, or **APK or ZIP** to open a standalone APK or a ZIP containing one extracted Android package with a compiled manifest. Open **Live designer** on its overview. Use the dialog filter or **Find by visible text** to locate a static label. A ZIP may contain a single enclosing folder. The importer reads the package without installing or running it.

- **Quick edit** updates the selected control while you type. Move, duplicate or remove a control, add new controls, change the accent, switch between screen and popup presentation, or hide the entire layer. Undo and redo apply to the current editing visit.
- **Advanced** opens a visual style editor with optional JSON editing. Each row supports a label, alignment, size, color and kind. Apply the model before inspecting XML. **Original** compares your draft with the initial reconstruction.
- **AI rewrite** sends the selected label and instruction for a suggested replacement only after you confirm. You decide whether to apply it.
- **XML** saves a simplified Android layout draft. A removed element is omitted and a hidden layer is marked gone. Save each layout separately. Reopen drafts through **Changes** while the project stays open.

The preview approximates static Android XML in a vertical stack. Resource references can fall back to IDs, class names or placeholders. Dialog classification uses layout names. The preview cannot recover runtime screens, custom drawing, Compose logic, navigation, or server content. The exported XML uses standard controls and image placeholders. It does not include event handlers, original resource bindings or business logic. Integrate it manually in your own source project and rebuild. Hiding a preview does not prevent an installed app from showing a dialog.

The reader indexes up to 4,096 layouts and reads resource tables up to 24 MiB. Each preview supports up to 160 elements and 1 MiB of compiled XML. Label search scans up to 16 MiB of layouts. Unreadable entries may be skipped.

## Asset editor

Install the debug build from `out/AppMechanic.apk` on a test device. From Tools, select **Popup playground**. The sample reads this app’s APK. Tap **Toggle popup**, **Preview**, then **Save edit**. Go back and select **Changes → Export changes**. Open the resulting ZIP to see `assets/studio.json` with the edited setting. This setting controls the preview, not other apps.

For your own project, use **APK or ZIP**. Review SDK levels, component names and requested permissions. The file explorer indexes archive entries, with path filters and a literal search across supported text assets. Open individual files to extract a copy. Text, JSON and matching-format image edits are limited to the assets directory. Look for the actual welcome message or setting with **Search inside text assets**. Only settings already used by your source code can affect its behavior.

**Save edit** stages a change in memory. Export a ZIP before switching projects or leaving the app. Review the ZIP and copy the intended files into the matching source tree, typically under `app/src/main/assets/`. Rebuild and sign your own project with its normal toolchain. An asset ZIP is not installable. No decompilation, compiled resource or bytecode editing, APK re-signing, license changes, or system-wide popup removal is provided.

## AI and privacy

The AI editor sends the current text buffer or selected label and instruction to the OpenAI Responses API over HTTPS only after confirmation. Enter a personal API key in the native one-request dialog. The default model is `gpt-5-mini`. You can choose another compatible model ID. API access and billing are separate from ChatGPT. Never use a shared production key, include secrets in the input or trust suggested code without review. The request sets `store: false`. Provider data retention policies still apply. The imported APK is not sent. Applying a suggestion only updates the editor. Save explicitly to stage it.

The app uses Android’s system document picker. An imported package is copied to private cache until the project is closed, replaced, or cleaned up at next launch. The app does not run imported code. Network loads in the WebView are disabled. Extracted files and exported archives may contain sensitive or executable content. Inspect them before reuse.

Limits include 512 MiB per APK or expanded export, 60,000 entries, 256 KiB per UTF-8 text asset, 32 MiB for text search, 12,000 characters per AI edit, 4 MiB and 12 megapixels per PNG/JPEG/WebP image, and 16 MiB of staged replacements. Compiled XML, nine-patches and unsupported formats can be extracted as raw files. Android may reject split packages. Session data is lost on process death.

## Build and test

On Linux x86-64 with Java 21 (including keytool), curl, zip, unzip and sha256sum, run from this checkout

```sh
./setup.sh
./build.sh
./test.sh
```

Setup downloads checksum-pinned Android platform 35, build tools 35, ECJ and the JVM test JSON library to ignored `.sdk/`. Review the Android SDK license before use. Build creates a local debug key and verifies the debug APK. Keep the key private. Test requires Python 3, Python Playwright and Chromium. Java tests use the actual APK. Headless UI tests use a simulated native bridge and simulated AI responses. The suite compiles and links a generated layout using Android build tools. Screenshots land in `out/`.

Device smoke test before release

1. Install on Android and try the sample flow above, including a cancel and a restore.
2. Import a known standalone APK via Files. Verify manifest details and compare one extracted asset with the original.
3. Replace an image, export all assets and check the resulting ZIP in a clean source directory.
4. If desired, use a non-sensitive file to check a live AI edit and cancellation.

Plus Jakarta Sans is bundled under the SIL Open Font License in `assets/OFL.txt`.

# AppMechanic

A light Android workspace for inspecting standalone APKs and editing source assets you own or have permission to change. Android 8.0+ with a current Android System WebView is required.

## Download the APK

Open [GitHub Actions](https://github.com/black-labs-191/AppMechanic/actions/workflows/android.yml), select the latest successful build and download **AppMechanic-debug** under Artifacts. Sign in to GitHub if needed. Unzip the artifact to get `AppMechanic.apk`.

Each push to `main` and each manual run creates a fresh debug signing key. If Android reports a signature mismatch, export your changes before uninstalling the previous test build. These builds are for testing.

## Try it

Install the debug build from `out/AppMechanic.apk` on a test device. From Home, select **Popup playground**. The sample reads this app’s APK. Tap **Toggle popup**, **Preview**, then **Save edit**. Go back and select **Changes → Export changes**. Open the resulting ZIP to see `assets/studio.json` with the edited setting. This setting controls the preview, not other apps.

For your own project, use **Import APK**. Review SDK levels, component names and requested permissions. The file explorer indexes archive entries, with path filters and a literal search across supported text assets. Open individual files to extract a copy. Text, JSON and matching-format image edits are limited to the assets directory. Look for the actual welcome message or setting with **Search inside text assets**. Only settings already used by your source code can affect its behavior.

**Save edit** stages a change in memory. Export a ZIP before switching projects or leaving the app. Review the ZIP and copy the intended files into the matching source tree, typically under `app/src/main/assets/`. Rebuild and sign your own project with its normal toolchain. An asset ZIP is not installable. No decompilation, compiled resource or bytecode editing, APK re-signing, license changes, or system-wide popup removal is provided.

## AI and privacy

The AI editor sends the current text buffer and instruction to the OpenAI Responses API over HTTPS only after confirmation. Enter a personal API key in the native one-request dialog. The default model is `gpt-5-mini`. You can choose another compatible model ID. API access and billing are separate from ChatGPT. Never use a shared production key, include secrets in the input or trust suggested code without review. The request sets `store: false`. Provider data retention policies still apply. The imported APK is not sent. Applying a suggestion only updates the editor. Save explicitly to stage it.

The app uses Android’s system document picker. An imported package is copied to private cache until the project is closed, replaced, or cleaned up at next launch. The app does not run imported code. Network loads in the WebView are disabled. Extracted files and exported archives may contain sensitive or executable content. Inspect them before reuse.

Limits include 512 MiB per APK or expanded export, 60,000 entries, 256 KiB per UTF-8 text asset, 32 MiB for text search, 12,000 characters per AI edit, 4 MiB and 12 megapixels per PNG/JPEG/WebP image, and 16 MiB of staged replacements. Compiled XML, nine-patches and unsupported formats can be extracted as raw files. Android may reject split packages. Session data is lost on process death.

## Build and test

On Linux x86-64 with Java 21 (including keytool), curl, zip, unzip and sha256sum, run from this checkout

```sh
./setup.sh
./build.sh
./test.sh
```

Setup downloads checksum-pinned Android platform 35, build tools 35, ECJ and the JVM test JSON library to ignored `.sdk/`. Review the Android SDK license before use. Build creates a local debug key and verifies the debug APK. Keep the key private. Test requires Python 3, Python Playwright and Chromium. Java tests use the actual APK. Headless UI tests use a simulated native bridge and simulated AI responses. Screenshots land in `out/`.

Device smoke test before release

1. Install on Android and try the sample flow above, including a cancel and a restore.
2. Import a known standalone APK via Files. Verify manifest details and compare one extracted asset with the original.
3. Replace an image, export all assets and check the resulting ZIP in a clean source directory.
4. If desired, use a non-sensitive file to check a live AI edit and cancellation.

Plus Jakarta Sans is bundled under the SIL Open Font License in `assets/OFL.txt`.

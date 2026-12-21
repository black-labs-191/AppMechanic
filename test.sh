#!/bin/bash
set -eu
cd "$(dirname "$0")"
java -jar .sdk/ecj-3.39.0.jar -8 -proc:none -encoding UTF-8 -cp .sdk/json-20250517.jar -d out/test src/Inventory.java src/PackageFiles.java src/ProjectVault.java src/Archive.java src/VisualIndex.java src/Assistant.java src/Provider.java src/ProjectArchive.java tests/ArchiveTest.java tests/PackageFilesTest.java tests/ProjectArchiveTest.java tests/ProjectVaultCleanupTest.java
java -cp out/test:.sdk/json-20250517.jar com.blacklabs.appmechanic.ArchiveTest
java -cp out/test:.sdk/json-20250517.jar com.blacklabs.appmechanic.PackageFilesTest
java -cp out/test:.sdk/json-20250517.jar com.blacklabs.appmechanic.ProjectArchiveTest
java -cp out/test:.sdk/json-20250517.jar com.blacklabs.appmechanic.ProjectVaultCleanupTest
python3 tests/ui.py
mkdir -p out/xml-test/layout
cp out/studio_preview.xml out/xml-test/layout/
.sdk/android-15/aapt2 compile --dir out/xml-test -o out/preview-res.zip
.sdk/android-15/aapt2 compile --dir res -o out/app-res.zip
.sdk/android-15/aapt2 link -I .sdk/android-35/android.jar --manifest AndroidManifest.xml -o out/preview.apk out/preview-res.zip out/app-res.zip
python3 preview/build.py
python3 tests/shell.py
python3 -B tests/worker.py

bash tests/flow.sh

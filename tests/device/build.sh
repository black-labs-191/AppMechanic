#!/bin/bash
set -eu
d=$(mktemp -d out/smoke.XXXXXXXX)
tools=.sdk/android-15
platform=.sdk/android-35/android.jar
java -jar .sdk/ecj-3.39.0.jar -8 -proc:none -bootclasspath "$platform:$tools/core-lambda-stubs.jar" -d "$d" tests/device/Smoke.java
"$tools/d8" --lib "$platform" --min-api 26 --output "$d" "$d/com/blacklabs/studiotest/"*.class
mkdir -p "$d/assets"
cp tests/flow.json "$d/assets/"
"$tools/aapt2" link -A "$d/assets" -I "$platform" --manifest tests/device/AndroidManifest.xml -o "$d/test.apk"
(cd "$d" && zip -q test.apk classes.dex)
"$tools/zipalign" 4 "$d/test.apk" "$d/aligned.apk"
"$tools/apksigner" sign --ks .sdk/debug.jks --ks-pass pass:android --out out/Smoke.apk "$d/aligned.apk"
"$tools/apksigner" verify out/Smoke.apk

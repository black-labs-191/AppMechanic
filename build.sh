#!/bin/bash
set -eu
cd "$(dirname "$0")"
tools=.sdk/android-15
android=.sdk/android-35/android.jar
mkdir -p out
dir=$(mktemp -d out/build.XXXXXXXX)
mkdir "$dir/classes"
java -jar .sdk/ecj-3.39.0.jar -8 -proc:none -encoding UTF-8 -bootclasspath "$android:$tools/core-lambda-stubs.jar" -d "$dir/classes" src/*.java
(cd "$dir/classes" && zip -qr ../classes.jar .)
"$tools/d8" --lib "$android" --min-api 26 --output "$dir" "$dir/classes.jar"
# Compile the same source layout into the private sample preview. Keep it separate from imported XML.
cp -R res "$dir/studio-res"
mkdir -p "$dir/studio-res/xml"
cp engineering/sample/res/layout/card.xml "$dir/studio-res/xml/studio_card.xml"
cp engineering/sample/res/values/card.xml "$dir/studio-res/values/studio_card.xml"
"$tools/aapt2" compile --dir "$dir/studio-res" -o "$dir/res.zip"
"$tools/aapt2" link -I "$android" --manifest AndroidManifest.xml -A assets -o "$dir/base.apk" "$dir/res.zip"
(cd "$dir" && zip -q base.apk classes.dex)
"$tools/zipalign" -f 4 "$dir/base.apk" "$dir/aligned.apk"
if [ ! -f .sdk/debug.jks ]; then
  keytool -genkeypair -keystore .sdk/debug.jks -alias androiddebugkey -storepass android -keypass android -dname 'CN=Android Debug,O=Android,C=US' -keyalg RSA -validity 10000
fi
"$tools/apksigner" sign --ks .sdk/debug.jks --ks-pass pass:android --out out/AppMechanic.apk "$dir/aligned.apk"
"$tools/apksigner" verify --verbose out/AppMechanic.apk

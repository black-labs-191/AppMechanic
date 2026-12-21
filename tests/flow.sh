#!/bin/bash
set -eu
cp=out/test:.sdk/json-20250517.jar:.sdk/android-15/lib/apksigner.jar
java -jar .sdk/ecj-3.39.0.jar -17 -proc:none -cp "$cp" -d out/test src/Blueprint.java src/FlowPackage.java tests/FlowTest.java
app=$(java -cp "$cp" com.blacklabs.appmechanic.FlowTest)
.sdk/android-15/apksigner verify --verbose "$app"
.sdk/android-15/zipalign -c 4 "$app"
.sdk/android-15/aapt2 dump badging "$app" > out/flow-badging.txt
grep -Fq "name='studio.local.fieldnotes'" out/flow-badging.txt
grep -Fq "application: label='Field Notes'" out/flow-badging.txt
cp "$app" out/FieldNotes.apk
echo "Visual project packaging and validation passed"

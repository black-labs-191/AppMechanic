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
unzip -p out/AppMechanic.apk assets/AppMechanic-PC.jar >out/AppMechanic-PC.jar
java -jar out/AppMechanic-PC.jar --check out/flow-edited.json
if java -jar out/AppMechanic-PC.jar --check engineering/change.json >out/rejected-format.log 2>&1; then exit 1; fi
java -jar .sdk/ecj-3.39.0.jar -17 -proc:none -cp out/AppMechanic-PC.jar -d out/test tests/DesktopTest.java
pc=$(java -cp out/AppMechanic-PC.jar:out/test com.blacklabs.appmechanic.DesktopTest)
.sdk/android-15/apksigner verify "$pc"
.sdk/android-15/zipalign -c 4 "$pc"
unzip -p "$pc" assets/project.json | cmp - out/flow-edited.json
echo 'Desktop validation, signing, failure isolation and editor export passed'

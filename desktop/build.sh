#!/bin/bash
set -eu
d="$1"
mkdir -p "$d/pc/META-INF"
cp -R "$d/runtime" "$d/pc/runtime"
cp assets/APACHE-2.0.txt assets/NOTICE.txt "$d/pc"
printf '\nIncludes JSON-java 20250517, public domain. https://github.com/stleary/JSON-java\n' >> "$d/pc/NOTICE.txt"
unzip -oq .sdk/json-20250517.jar 'org/json/*' -d "$d/pc"
unzip -oq "$d/apksig.jar" 'com/android/apksig/*' -d "$d/pc"
java -jar .sdk/ecj-3.39.0.jar -17 -proc:none -encoding UTF-8 -cp "$d/pc" -d "$d/pc" src/Blueprint.java src/FlowPackage.java desktop/Desktop.java desktop/DesktopWorkspace.java desktop/StudioWorkbench.java desktop/StudioDiff.java desktop/ApkResourceBrowser.java desktop/ModificationPlan.java desktop/DesktopIntegration.java desktop/AndroidStudioBridge.java
printf 'Manifest-Version: 1.0\r\nMain-Class: com.blacklabs.appmechanic.Desktop\r\n\r\n' > "$d/pc/META-INF/MANIFEST.MF"
(cd "$d/pc" && zip -qr ../assets/AppMechanic-PC.jar .)

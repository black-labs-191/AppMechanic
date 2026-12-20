#!/bin/bash
set -eu
cd "$(dirname "$0")"
java -jar .sdk/ecj-3.39.0.jar -8 -proc:none -encoding UTF-8 -cp .sdk/json-20250517.jar -d out/test src/Archive.java src/Assistant.java tests/ArchiveTest.java
java -cp out/test:.sdk/json-20250517.jar com.blacklabs.appmechanic.ArchiveTest
python3 tests/ui.py

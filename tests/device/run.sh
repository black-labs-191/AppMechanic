#!/bin/bash
# Disposable CI emulator only. No physical device is targeted.
set -euo pipefail
export ANDROID_SERIAL=emulator-5554
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
evidence=out/device
mkdir -p "$evidence"
trap 'echo "::error::Device smoke failed at line $LINENO"; tail -10 out/device/*.log || true' ERR
test -c /dev/kvm
sudo chown "$(id -u)" /dev/kvm
image='system-images;android-34;google_apis;x86_64'
sdkmanager --install 'emulator' "$image" >"$evidence/sdk.log" 2>&1
echo no | avdmanager create avd -n studio -k "$image" -d pixel_5
emulator @studio -port 5554 -no-window -noaudio -no-snapshot -no-boot-anim -gpu swiftshader_indirect >"$evidence/emulator.log" 2>&1 &
trap 'adb emu kill || true' EXIT
timeout 240 bash -c 'until adb shell getprop sys.boot_completed 2>/dev/null | grep -q 1; do sleep 3; done'
adb shell input keyevent 82
adb install out/AppMechanic.apk
adb install -t out/Smoke.apk
check_card(){
  adb shell am start -W -n com.blacklabs.studiocard/.CardActivity
  sleep 2
  adb shell uiautomator dump /sdcard/screen.xml
  adb pull /sdcard/screen.xml "$evidence/$1.xml"
  grep -Fq "$2" "$evidence/$1.xml"
  adb exec-out screencap -p >"$evidence/$1.png"
}
adb install "$1/original/StudioCard.apk"
check_card original 'Welcome to Studio'
timeout 120 adb shell am instrument -w com.blacklabs.studiotest/.Smoke | tee "$evidence/instrument.log"
grep -q 'proof=.*PASS' "$evidence/instrument.log"
adb install -r "$1/modified/StudioCard.apk"
check_card modified 'Built with AppMechanic'
echo 'Both installed sample versions rendered the expected text.' >> "$GITHUB_STEP_SUMMARY"
cat "$evidence/instrument.log" >> "$GITHUB_STEP_SUMMARY"

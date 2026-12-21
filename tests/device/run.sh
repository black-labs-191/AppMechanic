#!/bin/bash
# Disposable CI emulator only. No physical device is targeted.
set -euo pipefail
export ANDROID_SERIAL=emulator-5554
# Newer command-line tools and emulator releases can default to different AVD roots.
export ANDROID_USER_HOME="$HOME/.android"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
evidence=out/device
mkdir -p "$evidence"
failed(){
  echo "::error::Device smoke failed at line $1"
  for file in out/device/*.log; do
    echo "::warning::$(basename "$file") $(tail -c 800 "$file" | tr '\r\n' ' ')"
  done
}
trap 'failed "$LINENO"' ERR
test -c /dev/kvm
sudo chown "$(id -u)" /dev/kvm
image='system-images;android-34;google_apis;x86_64'
sdkmanager --install 'emulator' "$image" >"$evidence/sdk.log" 2>&1
echo no | avdmanager create avd -n studio -k "$image" -d pixel_5 --path "$ANDROID_AVD_HOME/studio.avd" >"$evidence/avd.log" 2>&1
test -s "$ANDROID_AVD_HOME/studio.avd/config.ini"
if ! test -s "$ANDROID_AVD_HOME/studio.ini"; then
  printf 'avd.ini.encoding=UTF-8\npath=%s/studio.avd\ntarget=android-34\n' "$ANDROID_AVD_HOME" > "$ANDROID_AVD_HOME/studio.ini"
fi
emulator -list-avds | tee -a "$evidence/avd.log" | grep -x studio
adb start-server
emulator -avd studio -port 5554 -no-window -noaudio -no-snapshot -no-boot-anim -no-metrics -accel on -gpu swiftshader -camera-back none -cores 2 -memory 2048 >"$evidence/emulator.log" 2>&1 &
emulator_pid=$!
trap 'timeout 10 adb emu kill || true' EXIT
for i in $(seq 1 80); do
  kill -0 "$emulator_pid"
  if timeout 8 adb shell getprop sys.boot_completed 2>/dev/null | grep -q 1; then break; fi
  if (( i % 12 == 0 )); then
    echo "::notice::Boot poll $i $(adb devices | tail -2 | tr '\n' ' ') $(tail -c 250 out/device/emulator.log | tr '\n' ' ')"
  fi
  sleep 3
done
adb shell getprop sys.boot_completed | grep -q 1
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
adb push "$1/original/StudioCard.apk" /sdcard/Download/StudioCard.apk
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/StudioCard.apk
timeout 120 adb shell am instrument -w com.blacklabs.studiotest/.Smoke | tee "$evidence/instrument.log"
adb install -r "$1/modified/StudioCard.apk"
check_card modified 'Built with AppMechanic'
echo 'Both installed sample versions rendered the expected text.' >> "$GITHUB_STEP_SUMMARY"
cat "$evidence/instrument.log" >> "$GITHUB_STEP_SUMMARY"
grep -q 'picker=.*PASS' "$evidence/instrument.log"
grep -q 'proof=.*PASS' "$evidence/instrument.log"
grep -q 'native=.*PASS' "$evidence/instrument.log"

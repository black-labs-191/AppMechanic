#!/bin/bash
# Disposable CI emulator only. No physical device is targeted.
set -Eeuo pipefail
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
echo no | avdmanager create avd -n studio -k "$image" -d pixel_2 --path "$ANDROID_AVD_HOME/studio.avd" >"$evidence/avd.log" 2>&1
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
adb shell wm dismiss-keyguard
adb shell wm size 720x1280
adb shell wm density 300
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true
sleep 6
adb install out/AppMechanic.apk
adb install -t out/Smoke.apk
adb shell pm grant com.blacklabs.appmechanic android.permission.POST_NOTIFICATIONS
check_card(){
  local variant="$1" heading="$2" xml="$evidence/$1.xml"
  for attempt in 1 2 3 4; do
    adb shell input keyevent KEYCODE_WAKEUP
    adb shell wm dismiss-keyguard
    adb shell am start -W -S -n com.blacklabs.studiocard/.CardActivity > "$evidence/$variant-start.log"
    sleep 3
    if timeout 20 adb shell uiautomator dump "/sdcard/$variant-$attempt.xml" &&
       adb pull "/sdcard/$variant-$attempt.xml" "$xml" && grep -Fq "$heading" "$xml"; then
      adb exec-out screencap -p > "$evidence/$variant.png"
      echo "::notice::Installed and opened $variant. Confirmed '$heading' on screen."
      return 0
    fi
    adb shell dumpsys activity activities | grep -m1 'mResumedActivity\|topResumedActivity' > "$evidence/$variant-window.log" || true
    if test -f "$xml"; then
      python3 - "$xml" <<'ENDPY'
import sys,re,subprocess,xml.etree.ElementTree as ET
print("::notice::Visible nodes", [(n.get('package'),n.get('text')) for n in ET.parse(sys.argv[1]).iter('node') if n.get('text')][:6])
nodes=list(ET.parse(sys.argv[1]).iter('node'))
if any(n.get('package')=='android' and "Pixel Launcher isn't responding" in n.get('text','') for n in nodes):
    button=next((n for n in nodes if n.get('package')=='android' and n.get('text')=='Close app'),None)
    if button is not None:
        left,top,right,bottom=map(int,re.findall(r'[0-9]+',button.get('bounds')))
        print('::warning::Closing unresponsive Pixel Launcher on test emulator')
        subprocess.run(['adb','shell','input','tap',str((left+right)//2),str((top+bottom)//2)],check=True)
ENDPY
    fi
    sleep 2
  done
  echo "::error::Could not verify $variant sample rendering"
  return 1
}
adb install "$1/original/StudioCard.apk"
original_ok=0
if check_card original 'Welcome to Studio'; then original_ok=1; fi
adb push "$1/original/StudioCard.apk" /sdcard/Download/StudioCard.apk
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/StudioCard.apk
adb logcat -b crash -c
timeout 140 adb shell am instrument -w com.blacklabs.studiotest/.Smoke > "$evidence/instrument.log" &
instrument_pid=$!
python3 tests/device/picker.py "$evidence" "$instrument_pid" | tee "$evidence/picker.log"
wait "$instrument_pid"
cat "$evidence/instrument.log"
echo "::notice::Instrumentation $(tail -c 720 "$evidence/instrument.log" | tr '\n' ' ')"
adb logcat -b crash -d >"$evidence/crash.log"
if grep -q 'Process crashed' "$evidence/instrument.log"; then
  echo "::error::Instrumentation crash $(head -c 2500 "$evidence/crash.log" | tr '\r\n' ' ')"
fi
adb install -r "$1/modified/StudioCard.apk"
check_card modified 'Built with AppMechanic'
test "$original_ok" = 1
echo 'Both installed sample versions rendered the expected text.' >> "$GITHUB_STEP_SUMMARY"
cat "$evidence/instrument.log" >> "$GITHUB_STEP_SUMMARY"
grep -q 'picker=.*PASS' "$evidence/instrument.log"
grep -q 'proof=.*PASS' "$evidence/instrument.log"
grep -q 'native=.*PASS' "$evidence/instrument.log"
for name in journal pulse; do
  job="out/acceptance/$name"
  before='Field journal'
  after='Travel notes'
  if [[ "$name" == pulse ]]; then before='Focus timer'; after='Deep work'; fi
  for variant in original modified; do
    label="$before"
    if [[ "$variant" == modified ]]; then label="$after"; fi
    python3 engineering/device.py "$job" --serial "$ANDROID_SERIAL" --variant "$variant" --expect "$label" --approve-install 2>&1 | tee "$evidence/$name-$variant.log"
    cp -r "$job"/session-"$variant"-* "$evidence/$name-$variant"
    python3 - "$evidence/$name-$variant/capture.json" <<'PYTEST'
import json,sys
data=json.load(open(sys.argv[1]))
matches=[area for area in data['capture']['areas'] if area['name']=='heading']
assert len(matches)==1 and data['resources'][matches[0]['values'][0]]['name']=='title'
PYTEST
    echo "::notice::Confirmed $name $variant ($label) on API 34"
    echo "Confirmed $name $variant ($label) on API 34" >> "$GITHUB_STEP_SUMMARY"
  done
done
grep -q 'builder=.*PASS' "$evidence/instrument.log"
grep -q 'visual=.*PASS' "$evidence/instrument.log"
adb pull /sdcard/Download/FieldNotesDevice.apk "$evidence/FieldNotesDevice.apk"
.sdk/android-15/apksigner verify --verbose "$evidence/FieldNotesDevice.apk" | tee "$evidence/flow-signature.log"
.sdk/android-15/zipalign -c 4 "$evidence/FieldNotesDevice.apk"
adb install "$evidence/FieldNotesDevice.apk"
adb shell am start -W -S -n studio.local.fieldnotes/com.blacklabs.appmechanic.FlowActivity >"$evidence/flow-launch.log"
python3 tests/device/flow.py "$evidence" 2>&1 | tee "$evidence/flow-ui.log"
echo "::notice::Verified on-device signing, installation, navigation and counter interaction"

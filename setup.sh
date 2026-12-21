#!/bin/bash
set -eu
cd "$(dirname "$0")"
mkdir -p .sdk
cd .sdk
get(){
  if ! echo "$2  $1" | sha256sum --check --status 2>/dev/null; then
    echo "Downloading $1"
    if ! curl -fsSL --retry 2 --retry-all-errors --connect-timeout 15 "$3/$1" -o "$1.part"; then
      if [[ "$3" == https://repo.maven.apache.org/maven2/* ]]; then
        base="https://maven-central.storage-download.googleapis.com/maven2/${3#https://repo.maven.apache.org/maven2/}"
        curl -fsSL --retry 2 "$base/$1" -o "$1.part" || { echo "::error::Download failed for $1"; exit 1; }
      else
        echo "::error::Download failed for $1"; exit 1
      fi
    fi
    echo "$2  $1.part" | sha256sum -c -
    mv "$1.part" "$1"
  fi
}
# A matching hosted SDK avoids downloading two large archives on each CI run.
if [[ -n "${GITHUB_ACTIONS:-}" && -d "${ANDROID_HOME:-}/build-tools/35.0.0" && -d "$ANDROID_HOME/platforms/android-35" ]]; then
  mkdir -p android-15 android-35
  cp -a "$ANDROID_HOME/build-tools/35.0.0/." android-15/
  cp "$ANDROID_HOME/platforms/android-35/android.jar" android-35/
fi
if ! sha256sum -c --status ../engineering/sdk.sha256 2>/dev/null; then
google=https://dl.google.com/android/repository
get build-tools_r35_linux.zip bd3a4966912eb8b30ed0d00b0cda6b6543b949d5ffe00bea54c04c81e1561d88 "$google"
get platform-35_r02.zip 0988cacad01b38a18a47bac14a0695f246bc76c1b06c0eeb8eb0dc825ab0c8e0 "$google"
unzip -qo build-tools_r35_linux.zip
unzip -qo platform-35_r02.zip
sha256sum -c ../engineering/sdk.sha256
fi
get ecj-3.39.0.jar 01f5a92ac19bb2b3bf85e295a68f2c73c264369109158b566ce9b490af982948 https://repo.maven.apache.org/maven2/org/eclipse/jdt/ecj/3.39.0
get json-20250517.jar 3ea61b2a06e31edf1c91134fe9106b0ebb16628be169f3db75bc7a2b06b45796 https://repo.maven.apache.org/maven2/org/json/json/20250517
# Optional compiler and DEX analysis classpaths. Keep each tool isolated.
if [[ "${1:-}" == "--engineering" ]]; then
  while read -r dir group name version checksum; do
    mkdir -p "$dir"
    (cd "$dir" && get "$name-$version.jar" "$checksum" "https://repo.maven.apache.org/maven2/$group/$name/$version")
  done < ../engineering/dependencies.lock
fi
if [[ "${1:-}" == "--engineering" ]]; then
  get apktool_2.11.1.jar 56d59c524fc764263ba8d345754d8daf55b1887818b15cd3b594f555d249e2db https://github.com/iBotPeaches/Apktool/releases/download/v2.11.1
  get jadx-1.5.2.zip 5a8b480839c9c61527895d81d5572182279d973abe112047417f237df958a3aa https://github.com/skylot/jadx/releases/download/v1.5.2
  unzip -qo jadx-1.5.2.zip 'lib/*' -d jadx
  get bundletool-all-1.18.1.jar 675786493983787ffa11550bdb7c0715679a44e1643f3ff980a529e9c822595c https://github.com/google/bundletool/releases/download/1.18.1
fi

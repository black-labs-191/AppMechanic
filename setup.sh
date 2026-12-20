#!/bin/bash
set -eu
cd "$(dirname "$0")"
mkdir -p .sdk
cd .sdk
get(){
  if ! echo "$2  $1" | sha256sum --check --status 2>/dev/null; then
    curl -fsSL --retry 2 "$3/$1" -o "$1.part"
    echo "$2  $1.part" | sha256sum -c -
    mv "$1.part" "$1"
  fi
}
google=https://dl.google.com/android/repository
get build-tools_r35_linux.zip bd3a4966912eb8b30ed0d00b0cda6b6543b949d5ffe00bea54c04c81e1561d88 "$google"
get platform-35_r02.zip 0988cacad01b38a18a47bac14a0695f246bc76c1b06c0eeb8eb0dc825ab0c8e0 "$google"
get ecj-3.39.0.jar 01f5a92ac19bb2b3bf85e295a68f2c73c264369109158b566ce9b490af982948 https://repo.maven.apache.org/maven2/org/eclipse/jdt/ecj/3.39.0
unzip -qo build-tools_r35_linux.zip
unzip -qo platform-35_r02.zip
get json-20250517.jar 3ea61b2a06e31edf1c91134fe9106b0ebb16628be169f3db75bc7a2b06b45796 https://repo.maven.apache.org/maven2/org/json/json/20250517

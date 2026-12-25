#!/bin/bash
set -x
cd "$(dirname "$0")/.."
export ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
yes | sdkmanager --licenses >/dev/null 2>&1 || true
sdkmanager "platforms;android-36" "build-tools;36.0.0" || true
cd android
./gradlew --no-daemon :app:assembleDebug
rc=$?
cd ..
git checkout -B build-result
mkdir -p result
cp android/app/build/outputs/apk/debug/app-debug.apk result/ 2>/dev/null || true
cp /tmp/build.log result/build.log 2>/dev/null || true
sha256sum result/app-debug.apk > result/SHA256.txt 2>/dev/null || true
echo "gradle_rc=$rc" >> result/SHA256.txt
git add -f result
git -c user.email=build@local -c user.name=build commit -m "build result rc=$rc" || true
git push -f origin build-result

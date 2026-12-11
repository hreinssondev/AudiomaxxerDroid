#!/bin/zsh
# Ship a new version: ./release.sh 0.1.2 "What changed"
# Bumps the version, runs the tests, builds the release APK, commits, tags, pushes and
# publishes a GitHub release. The APK is attached as Audiomaxxer.apk, so this link always
# gives the newest one:
#   https://github.com/hreinssondev/AudiomaxxerDroid/releases/latest/download/Audiomaxxer.apk
# Sign on this Mac only (debug key in ~/.android): an APK signed elsewhere won't update over it.
set -euo pipefail
cd "${0:A:h}"
version=${1:?usage: ./release.sh <version> "<what changed>"}
changes=${2:?usage: ./release.sh <version> "<what changed>"}
[[ -z $(git status --porcelain) ]] || { echo "Commit or stash your changes first."; exit 1; }
git rev-parse -q --verify "refs/tags/v$version" >/dev/null && { echo "v$version already exists."; exit 1; }

if [[ -z ${JAVA_HOME:-} ]]; then
  for j in "/Applications/Android Studio.app/Contents/jbr/Contents/Home" /opt/homebrew/opt/openjdk@17; do
    [[ -x $j/bin/java ]] && { export JAVA_HOME=$j; break; }
  done
fi

gradle=app/build.gradle.kts
code=$(( $(sed -nE 's/.*versionCode = ([0-9]+).*/\1/p' $gradle) + 1 ))
sed -i '' -E "s/versionCode = [0-9]+/versionCode = $code/; s/versionName = \"[^\"]*\"/versionName = \"$version\"/" $gradle

./gradlew -q :app:testDebugUnitTest :app:assembleRelease
apk=build/release/Audiomaxxer.apk
mkdir -p build/release
cp app/build/outputs/apk/release/app-release.apk $apk

git add $gradle
git commit -q -m "Release $version"
git tag "v$version"
git push -q origin HEAD "v$version"

notes="$changes

**Install:** open the link on the phone, then open the downloaded file and allow installing from that app when Android asks (Play Protect: **More details → Install anyway**). It updates over an earlier version and keeps your settings. Android 10 or newer.

**Full engine** (EQ exactly as on iPhone, crossfeed, distortion guard) needs a one-time step from a computer with USB debugging on; without it the app runs the Simple engine:
\`\`\`
adb shell pm grant com.hreinsson.audiomaxxer android.permission.DUMP
adb shell appops set com.hreinsson.audiomaxxer PROJECT_MEDIA allow
\`\`\`"
gh release create "v$version" "$apk" --title "Audiomaxxer $version" --notes "$notes"
echo "Download: https://github.com/hreinssondev/AudiomaxxerDroid/releases/latest/download/Audiomaxxer.apk"

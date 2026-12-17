#!/bin/zsh
# Build the App Bundle for Google Play: ./play.sh
# Builds the version in app/build.gradle.kts as it is (release.sh bumps it), so a GitHub release
# and its Play upload share a version. Play needs a new versionCode for every upload.
# Signed with the upload key, ~/.android/audiomaxxer-upload.jks; its password is in the macOS
# Keychain as "audiomaxxer-upload". Keep a backup of the key; if it is lost, Play support can
# register a new one. Google re-signs the bundle with the app signing key it keeps.
set -euo pipefail
cd "${0:A:h}"

if [[ -z ${JAVA_HOME:-} ]]; then
  for j in "/Applications/Android Studio.app/Contents/jbr/Contents/Home" /opt/homebrew/opt/openjdk@17; do
    [[ -x $j/bin/java ]] && { export JAVA_HOME=$j; break; }
  done
fi
export AMX_UPLOAD_PASSWORD=$(security find-generic-password -s audiomaxxer-upload -w)

./gradlew -q :app:testDebugUnitTest :app:bundleRelease -Pplay

gradle=app/build.gradle.kts
code=$(sed -nE 's/.*versionCode = ([0-9]+).*/\1/p' $gradle)
version=$(sed -nE 's/.*versionName = "([^"]*)".*/\1/p' $gradle)
mkdir -p build/play
out=build/play/Audiomaxxer-$version-$code.aab
cp app/build/outputs/bundle/release/app-release.aab $out
"$JAVA_HOME/bin/jarsigner" -verify $out >/dev/null && echo "$out (version $version, code $code): upload it in Play Console"

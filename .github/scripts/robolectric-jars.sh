#!/usr/bin/env bash
# Puts Robolectric's framework jars in ~/.robolectric, where the unit tests read them
# offline on CI (robolectric.offline=true). Each argument is a version string,
# "<androidVersion>-robolectric-<frameworkSdkBuildVersion>" (Robolectric 4.16.1's
# AndroidSdk.kt), without the "-i7" suffix.
#
# Google's mirror of Maven Central goes first: Maven Central answers GitHub's runners
# with 429 and a Retry-After of hours, which curl obeys, so it is only the fallback,
# and curl never retries on its own here. A jar under 50 MB is an error page, not the
# jar, and counts as a failed try.
set -uo pipefail
mirrors=(
  https://maven-central.storage-download.googleapis.com/maven2
  https://repo1.maven.org/maven2
)
mkdir -p ~/.robolectric
for version in "$@"; do
  v="$version-i7"
  jar=~/.robolectric/android-all-instrumented-$v.jar
  path=org/robolectric/android-all-instrumented/$v/android-all-instrumented-$v.jar
  for attempt in 1 2 3; do
    [ -f "$jar" ] && [ "$(stat -c%s "$jar")" -ge 50000000 ] && break
    for mirror in "${mirrors[@]}"; do
      echo "Downloading $v from $mirror (try $attempt)"
      curl -L --fail --silent --show-error --connect-timeout 20 \
        --speed-limit 1000000 --speed-time 20 --max-time 180 -o "$jar" "$mirror/$path" \
        && [ "$(stat -c%s "$jar")" -ge 50000000 ] && break
      rm -f "$jar"
    done
    [ -f "$jar" ] || sleep 10
  done
  if [ ! -f "$jar" ]; then
    echo "Could not download Robolectric's $v jar."
    exit 1
  fi
  echo "OK: $v ($(stat -c%s "$jar") bytes)"
done

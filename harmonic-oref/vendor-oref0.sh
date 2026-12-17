#!/bin/sh
# Copies oref0 and the three libraries it needs into this module, unmodified, from
# their published releases. Run it from anywhere; `git diff` afterwards shows any
# difference from what is committed. See docs/oref0.md.
set -eu

OREF0_TAG=v0.7.1
LODASH=4.17.21
MOMENT=2.30.1
MOMENT_TIMEZONE=0.5.23
SHOULD=13.2.3

here=$(cd "$(dirname "$0")" && pwd)
main="$here/src/main/resources/oref0"
test="$here/src/test/resources/oref0"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

curl -fsSL "https://codeload.github.com/openaps/oref0/tar.gz/refs/tags/$OREF0_TAG" | tar -xz -C "$work"
src="$work/oref0-${OREF0_TAG#v}"

npm_package() { # name version -> unpacked folder
    mkdir -p "$work/npm/$1"
    curl -fsSL "https://registry.npmjs.org/$1/-/$1-$2.tgz" | tar -xz -C "$work/npm/$1"
    echo "$work/npm/$1/package"
}

rm -rf "$main" "$test"

# oref0: what the advisor runs, at the paths it has in oref0's repository.
for f in LICENSE.txt \
    bin/oref0-shared-node-utils.js \
    lib/basal-set-temp.js lib/glucose-get-last.js lib/medtronic-clock.js lib/round-basal.js \
    lib/determine-basal/determine-basal.js lib/determine-basal/cob.js \
    lib/iob/index.js lib/iob/history.js lib/iob/calculate.js lib/iob/total.js \
    lib/meal/index.js lib/meal/history.js lib/meal/total.js \
    lib/profile/index.js lib/profile/basal.js lib/profile/isf.js lib/profile/targets.js lib/profile/carbs.js
do
    mkdir -p "$(dirname "$main/$f")"
    cp "$src/$f" "$main/$f"
done

# oref0's own tests of the pieces the advisor runs.
for f in determine-basal iob set-temp-basal cobhistory basal; do
    mkdir -p "$test/tests"
    cp "$src/tests/$f.test.js" "$test/tests/$f.test.js"
done

# The libraries oref0 requires, each as one file plus its licence.
p=$(npm_package lodash $LODASH)
mkdir -p "$main/node_modules/lodash" && cp "$p/lodash.js" "$p/LICENSE" "$main/node_modules/lodash/"
p=$(npm_package moment $MOMENT)
mkdir -p "$main/node_modules/moment" && cp "$p/moment.js" "$p/LICENSE" "$main/node_modules/moment/"
# moment-timezone without its zone data: oref0 never names a zone.
p=$(npm_package moment-timezone $MOMENT_TIMEZONE)
mkdir -p "$main/node_modules/moment-timezone" && cp "$p/moment-timezone.js" "$p/LICENSE" "$main/node_modules/moment-timezone/"
# should.js, for oref0's tests only.
p=$(npm_package should $SHOULD)
mkdir -p "$test/node_modules/should" && cp "$p/should.js" "$p/LICENSE" "$test/node_modules/should/"

# What the app's loader defines (Oref0Runtime.kt), one path per line.
(cd "$here/src/main/resources" && find oref0 -name '*.js' | sort) > "$main/modules.txt"
(cd "$here/src/test/resources" && find oref0 -name '*.js' | sort) > "$test/test-modules.txt"

echo "Vendored oref0 $OREF0_TAG, lodash $LODASH, moment $MOMENT, moment-timezone $MOMENT_TIMEZONE, should $SHOULD."

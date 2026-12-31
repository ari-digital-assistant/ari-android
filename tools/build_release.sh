#!/bin/bash
# Builds a release's signed APK, for GitHub, and its bundle, for Google Play.
#
#   tools/build_release.sh v1.0.1 ~/Downloads
#
# The engine is the commit the release's ari-engine submodule records. Needs
# keystore.properties and what the app itself needs to build, and takes about
# 20 minutes.
set -euo pipefail

ref=${1:?usage: $0 <tag> <output folder>}
out=$(realpath "${2:?usage: $0 <tag> <output folder>}")
cd "$(dirname "$0")/.."

commit=$(git rev-parse "$ref^{commit}")
engine=$(git rev-parse "$commit:ari-engine")
name=$(git show "$commit:app/build.gradle.kts" | sed -n 's/^ *versionName = "\(.*\)"$/\1/p')

# From clean copies, whatever the working checkouts are in the middle of. Not
# in /tmp, which is often memory.
tmp=$(mktemp -d "$out/build.XXXXXX")
trap 'rm -rf "$tmp"' EXIT
git clone -q . "$tmp/ari-android"
git -C "$tmp/ari-android" checkout -q "$commit"
git clone -q ../ari-engine "$tmp/ari-engine"
git -C "$tmp/ari-engine" checkout -q "$engine"
cp ../ari-engine/.cargo/config.toml "$tmp/ari-engine/.cargo/" 2> /dev/null || true
cp local.properties "$tmp/ari-android/"
ln -s "$PWD/keystore.properties" "$tmp/ari-android/"

echo "Building Ari $name for GitHub and Google Play, about 20 minutes"
(cd "$tmp/ari-android" && ./gradlew -q :app:assemblePlayRelease :app:bundlePlayRelease)
outputs=$tmp/ari-android/app/build/outputs
mv "$outputs/apk/play/release/app-play-release.apk" "$out/ari-$name.apk"
mv "$outputs/bundle/playRelease/app-play-release.aab" "$out/ari-$name.aab"

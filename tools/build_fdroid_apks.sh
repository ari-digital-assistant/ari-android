#!/bin/bash
# Builds and signs the two APKs F-Droid compares its own builds with. They have
# to match byte for byte, so this uses F-Droid's recipe and its build image.
#
#   tools/build_fdroid_apks.sh v1.0.0 ~/Downloads
#
# The tag must be on GitHub already. Needs podman, keystore.properties and the
# Android SDK, and takes about 15 minutes. Set RECIPE to a local file to try a
# recipe F-Droid doesn't have yet.
set -euo pipefail

ref=${1:?usage: $0 <tag> <output folder>}
out=$(realpath "${2:?usage: $0 <tag> <output folder>}")
cd "$(dirname "$0")/.."

commit=$(git rev-parse "$ref^{commit}")
gradle=$(git show "$commit:app/build.gradle.kts")
name=$(sed -n 's/^ *versionName = "\(.*\)"$/\1/p' <<< "$gradle")
code=$(sed -n 's/^ *versionCode = \([0-9]*\)$/\1/p' <<< "$gradle")
apksigner=$(printf '%s\n' "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/*/apksigner | sort -V | tail -1)
property() { sed -n "s/^$1=//p" keystore.properties; }

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
if [ -n "${RECIPE:-}" ]; then
  cp "$RECIPE" "$tmp/recipe.yml"
else
  curl -sfo "$tmp/recipe.yml" https://gitlab.com/fdroid/fdroiddata/-/raw/master/metadata/dev.heyari.ari.yml
fi
curl -sfo "$tmp/rustup.yml" https://gitlab.com/fdroid/fdroiddata/-/raw/master/srclibs/rustup.yml

# Follows the "fdroid build" job in fdroiddata's .gitlab-ci.yml.
cat > "$tmp/build.sh" <<'IMAGE'
set -euo pipefail
source /etc/profile.d/bsenv.sh
export GRADLE_USER_HOME=$home_vagrant/.gradle
apt-get update -qq
apt-get install -y -qq sudo git openjdk-21-jdk-headless > /dev/null
update-alternatives --set java /usr/lib/jvm/java-21-openjdk-amd64/bin/java
sdkmanager "platform-tools" "build-tools;31.0.0" > /dev/null
git clone -q --depth 1 https://gitlab.com/fdroid/fdroidserver.git "$fdroidserver"
cd "$home_vagrant"
mkdir -p metadata srclibs tmp unsigned logs build .gradle .android
cp /in/rustup.yml srclibs/
# The recipe's last two entries, moved to this version. Without "binary", as
# there is nothing to compare with yet.
python3 - "$NAME" "$COMMIT" "$CODE" > metadata/dev.heyari.ari.yml <<'PYTHON'
import sys, yaml
name, commit, code = sys.argv[1:]
recipe = yaml.safe_load(open("/in/recipe.yml"))
recipe["Builds"] = recipe["Builds"][-2:]
for digit, build in enumerate(recipe["Builds"], 1):
    build.update(versionName=name, versionCode=int(code) * 10 + digit, commit=commit)
    build.pop("binary", None)
recipe.pop("AllowedAPKSigningKeys", None)
yaml.safe_dump(recipe, sys.stdout, sort_keys=False)
PYTHON
chown -R vagrant "$home_vagrant"
fdroid="sudo --preserve-env --user vagrant env HOME=$home_vagrant PATH=$fdroidserver:$PATH PYTHONPATH=$fdroidserver:$fdroidserver/examples fdroid"
$fdroid fetchsrclibs "dev.heyari.ari:$BUILD"
$fdroid build --verbose --test --on-server --no-tarball "dev.heyari.ari:$BUILD"
cp "tmp/dev.heyari.ari_$BUILD.apk" /out/
IMAGE

digit=0
for abi in arm64-v8a x86_64; do
  digit=$((digit + 1))
  build=$code$digit
  echo "Building $abi, version code $build. The log is $out/fdroid-$abi.log"
  podman run --rm -v "$tmp:/in:ro" -v "$tmp:/out" \
    -e NAME="$name" -e CODE="$code" -e COMMIT="$commit" -e BUILD="$build" \
    registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie \
    bash /in/build.sh > "$out/fdroid-$abi.log" 2>&1
  # Realigning the file, or adding a v1 signature, would stop it matching.
  KSP=$(property storePassword) KP=$(property keyPassword) "$apksigner" sign \
    --ks "$(property storeFile)" --ks-key-alias "$(property keyAlias)" \
    --ks-pass env:KSP --key-pass env:KP \
    --alignment-preserved --v1-signing-enabled false --v4-signing-enabled false \
    --in "$tmp/dev.heyari.ari_$build.apk" --out "$out/ari-$name-fdroid-$abi.apk"
done

echo "Done. Add them to the release with:"
echo "gh release upload v$name $out/ari-$name-fdroid-arm64-v8a.apk $out/ari-$name-fdroid-x86_64.apk"

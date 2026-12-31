#!/bin/bash
# Releases Ari: checks that everything is ready, builds it all, lets you try the
# app, then publishes it on GitHub and Google Play. F-Droid finds the new tag on
# GitHub by itself.
#
#   tools/release.sh 1.0.2
#
# Until you've tried the app and said yes, the only thing on GitHub is a
# temporary branch, as F-Droid's build gets the code from there. If publishing
# stops halfway, run it again with the same version and it carries on. Needs gh
# and what build_fdroid_apks.sh and upload_to_play.sh need.
set -euo pipefail
cd "$(dirname "$0")/.."

fail() { echo "$1" >&2; exit 1; }
gradle_value() { sed -n "s/^ *$1 = \"\{0,1\}\([^\"]*\)\"\{0,1\}\$/\1/p" app/build.gradle.kts; }

current=$(gradle_value versionName)
version=${1:-}
[ -n "$version" ] || read -rp "Version to release (the last one was $current): " version
[[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fail "\"$version\" isn't a version number like 1.2.3."

repo=ari-digital-assistant/ari-android
cache=${XDG_CACHE_HOME:-$HOME/.cache}
work=$cache/ari-release-$version
# A worktree, so the release is made without touching this checkout.
tree=$work/ari-android
branch=release/$version
export GH_TOKEN=${GH_TOKEN:-$(gh auth token --user keithvassallomt)}

check() {
  local tool dir name account unreleased tests
  for tool in jq podman; do
    command -v "$tool" > /dev/null || fail "Install $tool first."
  done
  [ -r keystore.properties ] || fail "There is no keystore.properties, so nothing can be signed. See the README."
  account=$(sed -n 's/^playServiceAccount=//p' keystore.properties)
  [ -r "$account" ] || fail "No playServiceAccount file in keystore.properties. See the README."

  for dir in . ../ari-engine; do
    name=$(basename "$(realpath "$dir")")
    git -C "$dir" fetch -q --tags origin main
    [ "$(git -C "$dir" branch --show-current)" = main ] || fail "$name isn't on its main branch."
    [ -z "$(git -C "$dir" status --porcelain --untracked-files=no)" ] || fail "$name has changes that aren't committed."
    [ "$(git -C "$dir" rev-parse HEAD)" = "$(git -C "$dir" rev-parse origin/main)" ] ||
      fail "$name isn't the same as on GitHub. Push or pull first."
    ! git -C "$dir" rev-parse -q --verify "refs/tags/v$version" > /dev/null ||
      fail "$name already has a v$version. If only Google Play is missing it, run: just play $version"
  done
  [ "$version" != "$current" ] && [ "$(printf '%s\n' "$current" "$version" | sort -V | tail -1)" = "$version" ] ||
    fail "$version isn't higher than $current, the last version."

  grep -q '^## \[Unreleased\]' CHANGELOG.md || fail "CHANGELOG.md has no [Unreleased] section."
  unreleased=$(awk '/^## / { on = /^## \[Unreleased\]/; next } on' CHANGELOG.md)
  grep -q '^- ' <<< "$unreleased" || fail "The [Unreleased] section of CHANGELOG.md is empty."
  tools/release_notes.py HEAD "$version" play > /dev/null

  tests=$(gh run list --repo ari-digital-assistant/ari-engine --workflow ci.yml \
    --commit "$(git -C ../ari-engine rev-parse HEAD)" --json conclusion --jq '.[0].conclusion')
  [ "$tests" = success ] || fail "The engine's tests on GitHub haven't passed for its latest commit: ${tests:-no result yet}."
  tools/check_translation_parity.py > /dev/null
  echo "Running the app's tests"
  ./gradlew -q :app:testPlayDebugUnitTest
}

# Take away the temporary branch and the worktree.
discard() {
  if git ls-remote --exit-code origin "refs/heads/$branch" > /dev/null; then
    git push -q origin --delete "$branch"
  fi
  [ ! -d "$tree" ] || git worktree remove --force "$tree"
}

build() {
  local code engine digit commit answer
  discard
  rm -rf "$work"
  mkdir -p "$work"
  trap 'discard; echo "Stopped before publishing anything." >&2' EXIT

  git worktree prune
  git worktree add -q --detach "$tree"
  code=$(($(gradle_value versionCode) + 1))
  engine=$(git -C ../ari-engine rev-parse HEAD)
  (
    cd "$tree"
    sed -i "s/^## \[Unreleased\]/&\n\n## [$version] - $(date +%F)/" CHANGELOG.md
    sed -i "s/^\( *versionCode = \).*/\1$code/; s/^\( *versionName = \).*/\1\"$version\"/" app/build.gradle.kts
    # F-Droid has an APK for each ABI, with its own digit after the version code.
    for digit in 1 2; do
      tools/release_notes.py HEAD "$version" en-GB > "fastlane/metadata/android/en-US/changelogs/$code$digit.txt"
    done
    git add CHANGELOG.md app/build.gradle.kts fastlane
    git update-index --cacheinfo "160000,$engine,ari-engine"
    git commit -q -m "Release $version, build $code"
    git push -q origin "HEAD:refs/heads/$branch"
  )
  commit=$(git -C "$tree" rev-parse HEAD)

  tools/build_release.sh "$commit" "$work"
  tools/build_fdroid_apks.sh "$commit" "$work"

  cat <<EOF

Ari $version (build $code) is ready. Try it on your phone before it goes out:

  adb install -r $work/ari-$version.apk

If your phone has Ari from Google Play, uninstall that first, which deletes its
settings.

EOF
  read -rp "Publish Ari $version on GitHub and Google Play? [y/N] " answer
  if [ "$answer" != y ]; then
    trap - EXIT
    discard
    rm -rf "$work"
    echo "Nothing was published."
    exit 1
  fi
  echo "$commit" > "$work/approved"
  trap - EXIT
}

tag() {
  git -C "$1" rev-parse -q --verify "refs/tags/v$version" > /dev/null ||
    git -C "$1" tag -a "v$version" -m "Ari $version" "$2"
  git -C "$1" push -q origin "v$version"
}

github_notes() {
  cat <<EOF
$(tools/release_notes.py "$1" "$version" en-GB | sed 's/^• /- /')

Every change is in the [full changelog](https://github.com/$repo/blob/v$version/CHANGELOG.md).

## Installing

Ari is on [Google Play](https://play.google.com/store/apps/details?id=dev.heyari.ari) and [F-Droid](https://f-droid.org/packages/dev.heyari.ari/), and both keep it up to date. A new version can take a few days to reach them.

To install it from here instead:

1. Download \`ari-$version.apk\` below. It needs Android 10 or later.
2. Open it and allow your browser or file manager to install apps when Android asks.
3. Follow the setup in the app. If you already have an earlier APK from here, this one installs over it and keeps your settings.

The two \`fdroid\` APKs are there for F-Droid to check its own builds against. To install Ari by hand, use \`ari-$version.apk\`.

**Google Play's Ari and this one can't update each other.** They are signed differently, so to switch from one to the other, uninstall Ari first (this deletes its settings). An APK from here also doesn't update itself: check back for new ones.

To check the download, its SHA-256 is:

\`\`\`
$(cut -d' ' -f1 "$work/ari-$version.apk.sha256")
\`\`\`
EOF
}

publish() {
  local commit
  commit=$(cat "$work/approved")
  git fetch -q origin main
  if ! git merge-base --is-ancestor "$commit" origin/main; then
    git diff --quiet "$commit~" origin/main -- CHANGELOG.md ||
      echo "CHANGELOG.md changed on GitHub during the build. Check the new entries are still under [Unreleased]."
    git -C "$tree" merge -q --no-edit origin/main
    git -C "$tree" push -q origin HEAD:main
  fi
  tag ../ari-engine "$(git rev-parse "$commit:ari-engine")"
  tag . "$commit"

  if ! gh release view "v$version" --repo "$repo" > /dev/null 2>&1; then
    (cd "$work" && sha256sum "ari-$version.apk" > "ari-$version.apk.sha256")
    github_notes "$commit" > "$work/notes.md"
    gh release create "v$version" --repo "$repo" --verify-tag --latest \
      --title "Ari $version" --notes-file "$work/notes.md" \
      "$work/ari-$version.apk" "$work/ari-$version.apk.sha256" \
      "$work/ari-$version-fdroid-arm64-v8a.apk" "$work/ari-$version-fdroid-x86_64.apk"
  fi

  discard
  mv "$work/ari-$version.aab" "$cache/ari-play-$commit.aab"
  rm -rf "$work"
  if [ "$(git branch --show-current)" != main ] || ! git merge -q --ff-only origin/main; then
    echo "Run git pull on main when you're ready, to get the release's commit."
  fi
  echo "Ari $version is on GitHub, and F-Droid will find it there."
}

if [ -f "$work/approved" ]; then
  echo "Carrying on with publishing Ari $version"
else
  check
  build
fi
trap 'echo "Stopped halfway through publishing. To carry on, run: just release $version" >&2' EXIT
publish
trap - EXIT
tools/upload_to_play.sh "v$version" <<< y ||
  fail "Ari $version isn't on Google Play yet. To try that part again, run: just play $version"

#!/bin/bash
# Builds a tagged release and sends it to everyone on Google Play. It asks
# before the step that sends it, and Google still reviews it after that.
#
#   tools/upload_to_play.sh v1.0.1 ~/Downloads/ari-1.0.1-play-notes.txt
#
# The notes are what Play shows as "What's new": <en-GB>...</en-GB>, then the
# same for each other language, 500 characters at most in each. Needs jq,
# keystore.properties with a playServiceAccount line (see the README), and
# what the app itself needs to build.
set -euo pipefail

ref=${1:?usage: $0 <tag> <notes file>}
notes=$(realpath "${2:?usage: $0 <tag> <notes file>}")
cd "$(dirname "$0")/.."

package=dev.heyari.ari
api=https://androidpublisher.googleapis.com
app=$api/androidpublisher/v3/applications/$package

commit=$(git rev-parse "$ref^{commit}")
engine=$(git rev-parse "$ref:ari-engine")
gradle=$(git show "$commit:app/build.gradle.kts")
name=$(sed -n 's/^ *versionName = "\(.*\)"$/\1/p' <<< "$gradle")
code=$(sed -n 's/^ *versionCode = \([0-9]*\)$/\1/p' <<< "$gradle")
property() { sed -n "s/^$1=//p" keystore.properties; }
account=$(property playServiceAccount)
[ -r "$account" ] || { echo "No playServiceAccount file in keystore.properties. See the README." >&2; exit 1; }

release_notes=$(python3 - "$notes" <<'PYTHON'
import json, re, sys
text = open(sys.argv[1], encoding="utf-8").read()
notes = [{"language": lang, "text": body.strip()}
         for lang, body in re.findall(r"<([\w-]+)>(.*?)</\1>", text, re.S)]
if not notes:
    sys.exit("No <en-GB>...</en-GB> notes in " + sys.argv[1])
for note in notes:
    if len(note["text"]) > 500:
        sys.exit(f"The {note['language']} notes are {len(note['text'])} characters. Play takes 500.")
print(json.dumps(notes))
PYTHON
)

# curl that shows Google's reason when a request is refused.
request() {
  local body
  body=$(curl -sS --fail-with-body "$@") || { echo "$body" >&2; return 1; }
  printf '%s' "$body"
}

# Google's OAuth for service accounts: a signed claim, swapped for a token that
# lasts an hour.
base64url() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }
access_token() {
  local now claim unsigned signature
  now=$(date +%s)
  claim=$(jq -c --argjson now "$now" '{iss: .client_email, aud: .token_uri,
    scope: "https://www.googleapis.com/auth/androidpublisher", iat: $now, exp: ($now + 3600)}' "$account")
  unsigned=$(printf '{"alg":"RS256","typ":"JWT"}' | base64url).$(printf '%s' "$claim" | base64url)
  signature=$(printf '%s' "$unsigned" | openssl dgst -sha256 -sign <(jq -r .private_key "$account") | base64url)
  request "$(jq -r .token_uri "$account")" \
    -d grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer \
    -d @<(printf 'assertion=%s' "$unsigned.$signature") | jq -r .access_token
}
# The token goes in through a file descriptor, as anyone on the machine can
# read a command's arguments.
call() { request -H @<(printf 'Authorization: Bearer %s' "$token") "$@"; }

# Opening an edit shows Google will let us in, before the long build. A second
# one replaces it afterwards, in case Play Console was used in the meantime.
token=$(access_token)
call -X POST "$app/edits" > /dev/null

# Kept until it has been sent, so a refusal doesn't mean another long build.
bundle=${XDG_CACHE_HOME:-$HOME/.cache}/ari-play-$commit.aab
if [ ! -f "$bundle" ]; then
  # From clean copies at the release's own commits, whatever the working
  # checkouts are in the middle of. Not in /tmp, which is often memory.
  tmp=$(mktemp -d "$bundle.XXXXXX")
  trap 'rm -rf "$tmp"' EXIT
  git clone -q . "$tmp/ari-android"
  git -C "$tmp/ari-android" checkout -q "$commit"
  git clone -q ../ari-engine "$tmp/ari-engine"
  git -C "$tmp/ari-engine" checkout -q "$engine"
  cp ../ari-engine/.cargo/config.toml "$tmp/ari-engine/.cargo/" 2> /dev/null || true
  cp local.properties "$tmp/ari-android/"
  ln -s "$PWD/keystore.properties" "$tmp/ari-android/"
  echo "Building Ari $name ($code), about 20 minutes"
  (cd "$tmp/ari-android" && ./gradlew -q :app:bundlePlayRelease)
  mv "$tmp/ari-android/app/build/outputs/bundle/playRelease/app-play-release.aab" "$bundle"
fi

token=$(access_token)
edit=$(call -X POST "$app/edits" | jq -r .id)
echo "Uploading $(du -h "$bundle" | cut -f1)"
call --no-silent --progress-bar -X POST -H "Content-Type: application/octet-stream" -T "$bundle" \
  "$api/upload/androidpublisher/v3/applications/$package/edits/$edit/bundles?uploadType=media" > /dev/null
jq -n --arg name "$name" --arg code "$code" --argjson notes "$release_notes" \
  '{track: "production", releases: [{name: $name, versionCodes: [$code], status: "completed", releaseNotes: $notes}]}' |
  call -X PUT -H "Content-Type: application/json" -d @- "$app/edits/$edit/tracks/production" > /dev/null
call -X POST "$app/edits/$edit:validate" > /dev/null

jq -r '.[] | "\n[\(.language)]\n\(.text)"' <<< "$release_notes"
echo
read -rp "Google accepts it. Send Ari $name ($code) to everyone on Google Play? [y/N] " answer
if [ "$answer" != y ]; then
  call -X DELETE "$app/edits/$edit" > /dev/null
  echo "Not sent."
  exit 1
fi
# Without this, sending an update would cancel one Google is still reviewing.
call -X POST "$app/edits/$edit:commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW" > /dev/null
rm "$bundle"
echo "Sent. It goes live when Google approves it."

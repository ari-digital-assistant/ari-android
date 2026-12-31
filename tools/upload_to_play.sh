#!/bin/bash
# Builds a tagged release and sends it to everyone on Google Play. It asks
# before the step that sends it, and Google still reviews it after that.
#
#   tools/upload_to_play.sh v1.0.1
#
# Play shows the notes from the app's own "What's new" pop-up. Needs jq,
# keystore.properties with a playServiceAccount line (see the README), and
# what the app itself needs to build.
set -euo pipefail

ref=${1:?usage: $0 <tag>}
cd "$(dirname "$0")/.."

package=dev.heyari.ari
api=https://androidpublisher.googleapis.com
app=$api/androidpublisher/v3/applications/$package

commit=$(git rev-parse "$ref^{commit}")
gradle=$(git show "$commit:app/build.gradle.kts")
name=$(sed -n 's/^ *versionName = "\(.*\)"$/\1/p' <<< "$gradle")
code=$(sed -n 's/^ *versionCode = \([0-9]*\)$/\1/p' <<< "$gradle")
property() { sed -n "s/^$1=//p" keystore.properties; }
account=$(property playServiceAccount)
[ -r "$account" ] || { echo "No playServiceAccount file in keystore.properties. See the README." >&2; exit 1; }

release_notes=$(tools/release_notes.py "$commit" "$name" play)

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
# release.sh leaves the one it built here too.
bundle=${XDG_CACHE_HOME:-$HOME/.cache}/ari-play-$commit.aab
if [ ! -f "$bundle" ]; then
  tmp=$(mktemp -d "$bundle.XXXXXX")
  trap 'rm -rf "$tmp"' EXIT
  tools/build_release.sh "$commit" "$tmp"
  mv "$tmp/ari-$name.aab" "$bundle"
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

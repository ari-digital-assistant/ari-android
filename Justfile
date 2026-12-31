# Ari for Android: task runner. `just` with no arguments lists the recipes.

# Show the recipes.
default:
    @just --list

# Build a new version, try it on your phone, then publish it on GitHub and Google Play.
[no-exit-message]
release VERSION="":
    @tools/release.sh {{VERSION}}

# Send a version to Google Play again, if Google refused it during `just release`.
[no-exit-message]
play VERSION:
    @tools/upload_to_play.sh v{{VERSION}}

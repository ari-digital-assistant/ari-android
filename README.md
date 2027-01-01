# ari-android

The Android app for **[Ari](https://heyari.dev)** — an open-source, on-device
digital assistant. Wake word, speech recognition, intent routing and a small
language model all run on the phone; the cloud is opt-in, per feature, and
always labelled.

This repo is the *frontend*. The brains live in
[ari-engine](https://github.com/ari-digital-assistant/ari-engine) (Rust, linked
in over UniFFI) and the skills live in
[ari-skills](https://github.com/ari-digital-assistant/ari-skills).

## Installing

Ari needs Android 10 or later. Get it from:

- [Google Play](https://play.google.com/store/apps/details?id=dev.heyari.ari)
- [F-Droid](https://f-droid.org/packages/dev.heyari.ari/), a version that works
  without Google Play Services
- [GitHub releases](https://github.com/ari-digital-assistant/ari-android/releases/latest),
  as an APK you update yourself

Google Play's copy is signed differently from the other two, so they can't
update each other. To switch to or from it, uninstall Ari first, which deletes
its settings.

## Reporting bugs

**Use Report a bug, at the top of Settings › Debug.** If it's about a skill you've
installed, use the bug button on that skill's page instead, so the report names
it. Testing builds also have a round button floating in the corner, which you can
drag out of the way. The report collects your app and engine versions, device and
ROM, installed skills, granted permissions and the stack trace if a testing build
crashed, so you don't have to find any of that yourself.

It comes in two halves, and you choose the second one:

- The **public half** becomes an issue in this repo that anyone can read — your
  description, your versions, your device. No files, and never any audio.
- The **private half** is whatever you tick: a scrubbed log, a screenshot, this
  session's conversation, voice recordings. The ones with your voice in them
  start switched off, and a consent box gates the lot. Say no and the report
  still files perfectly well.

Logs are scrubbed on the phone before anything leaves, and the preview shows
you the scrubbed version rather than the original. Files are held privately for
90 days and then deleted; you can withdraw a report sooner from
**Settings › Debug › My Reports**. The full story, including the bits we can't
promise, is on [heyari.dev/privacy](https://heyari.dev/privacy/#bug-reports).

**Ari 1.0.1 or older?** [File an issue](https://github.com/ari-digital-assistant/ari-android/issues/new/choose)
and fill in the form. The device and build questions matter more than they
look — a lot of Ari's stranger behaviour comes down to which ROM you're on and
how aggressively it kills background services.

Writing up a *skill's* bug on GitHub yourself? That belongs in
[ari-skills](https://github.com/ari-digital-assistant/ari-skills/issues/new/choose).

## Contributing recordings

Ari's wake word was trained on a handful of voices in a handful of rooms, which
is why it hears some people better than others. **Settings › Developer ›
Recordings** is where you can help with that, and it is two separate decisions:
what Ari *keeps* on the phone, and what it *shares*. Everything starts off, you
cannot share a category you are not keeping, and uploads happen over Wi-Fi only.

Clips travel with the language you have Ari set to and an anonymous contributor
code — no account, no device model, and nothing linking them to your bug
reports. Keep a copy of that code: it is the only way to ask for your
recordings back, and **Delete my shared data** on that screen is what uses it.
Unlike bug reports these are kept until you ask, because a training set that
expires every 90 days is no use. The whole story, caveats included, is on
[heyari.dev/privacy](https://heyari.dev/privacy/#recordings).

## Build it

You need a **sibling checkout of `ari-engine`**. The app compiles the Rust
engine as part of its own build and looks for it at `../ari-engine` relative to
this repo, so cloning this one on its own gets you a build failure and not much
else:

```
your-workspace/
├── ari-android/   ← you are here
└── ari-engine/    ← must exist
```

Then:

```bash
git clone https://github.com/ari-digital-assistant/ari-engine
git clone https://github.com/ari-digital-assistant/ari-android
cd ari-android
./gradlew :app:assemblePlayDebug
```

**What you need installed:** JDK 17 or newer, the Android SDK with NDK
`28.0.13004108`, and a Rust toolchain with the `aarch64-linux-android` and
`x86_64-linux-android` targets. Gradle, AGP and Kotlin versions come from the
wrapper and the version catalogue — don't install those by hand.

**Point the Rust build at the NDK.** The engine's llama.cpp dependency needs
`ANDROID_NDK` explicitly and panics without it, and Gradle can't pass it — its
Rust plugin only sets `CARGO_TARGET_DIR`. So either copy
`ari-engine/.cargo/config.toml.example` to `config.toml` and fill in your path,
or export it:

```bash
export ANDROID_NDK="$HOME/Android/Sdk/ndk/28.0.13004108"
```

If you export it, note the Gradle daemon captures the environment it started
with — run `./gradlew --stop` first, or the change won't be seen.

Only `arm64-v8a` and `x86_64` are built. There's no 32-bit slice because there's
no 32-bit build of the Rust engine, and shipping an ABI without one produces an
app that installs fine and crashes on launch.

### If a build dies in the Rust step

Use the SDK's own CMake rather than whatever your system has — on a
distribution that ships no `cmake` at all, it's the only one present:

```bash
export PATH="$HOME/Android/Sdk/cmake/3.22.1/bin:$PATH"
```

`llama-cpp-sys` is fussy about this and the error it gives you doesn't say so.
If it instead says the Android NDK wasn't found, that's `ANDROID_NDK` above.

A stale `app/build/intermediates/rust` can also bake an old absolute cmake path
into its generated Makefiles, which then fails as `make: /usr/bin/cmake: No such
file or directory` no matter what's on `PATH`. Delete that directory and
rebuild.

### Build variants

There are two flavours. `play` is the one for Google Play and GitHub releases.
`fdroid` is for F-Droid, which doesn't accept Google Play Services: it finds
your places with Android's own location, and tells you before the first skill
that skills don't come from F-Droid. The flavour goes in the task name, as in
`assembleFdroidDebug` or `bundlePlayRelease`.

F-Droid also builds the engine from the `ari-engine` submodule in this repo,
which records the exact engine commit each release was made with. Your own
builds use the sibling checkout, so leave the submodule empty. `just release`
moves it.

F-Droid's store page comes from `fastlane/metadata/android/`. F-Droid builds one
APK for each ABI and puts a digit after the version code: 1 for `arm64-v8a`, 2
for `x86_64`. Each release has a file in `changelogs/` for both, so version code
13 has `131.txt` and `132.txt`.

F-Droid publishes our own signed APKs, once its build matches them byte for byte.
It looks for them on the GitHub release when it builds that version, so they go
up with it. `tools/build_fdroid_apks.sh` makes them.

Each flavour has these build types:

| Variant | Signed with | Minified | Testing features |
|---|---|---|---|
| `debug` | shared debug key | no | on |
| `beta` | upload key | **no** | on |
| `release` | upload key | yes | off |

`beta` is what testers get: release-signed and not debuggable, so it behaves
like the shipped app, but deliberately **not** minified — an R8-mangled stack
trace in a bug report is worth nothing. The trade-off is that it isn't
byte-identical to what ships, so it's a build for finding bugs rather than for
final performance numbers.

"Testing features" means the bug report button, the crash prompt, the
onboarding warning and the deliberate-crash row in Debug settings. They're
gated on `BuildConfig.ARI_TESTING`, not on `DEBUG` — the build testers get is
release-signed, so `DEBUG` is false there and gating on it would hide all four
from exactly the people who need them. The audio-capture toggles used to be on
this list, defaulting on in testing builds; they now default off in every build
and are the user's to switch on, because they can leave the device.

Release signing needs a `keystore.properties` at the repo root. Without one you
get an unsigned APK rather than a failure, which is what a fresh clone wants.

### Releasing

1. Write the app's "What's new" pop-up for the new version, in
   `app/src/main/java/dev/heyari/ari/ui/whatsnew/WhatsNew.kt` and the
   `strings.xml` files. Google Play, F-Droid and GitHub show the same text, 500
   characters at most in each language.
2. Commit and push this repo and `ari-engine`.
3. Run `just release`, which needs [just](https://just.systems), `jq`, `podman`
   and `gh`.

It asks for the version number and checks that everything is ready: the pop-up,
the `[Unreleased]` section of the changelog, the tests and the keys. Then it
builds everything, about 40 minutes, and waits for you to try the app on your
phone. Until you say yes, the only thing on GitHub is a temporary `release/`
branch, as F-Droid's build gets the code from there.

After that it tags both repos, creates the GitHub release and sends the bundle to
Google Play. F-Droid finds the new tag by itself. If it stops while publishing,
run it again with the same version and it carries on.

Google reviews each update, and refuses a new one while the last is still in
review. To send a version to Google Play again later:

```bash
just play 1.0.2
```

Uploads sign in as a Google service account. To set one up:

1. In Google Cloud, create a project, enable the
   [Google Play Android Developer API](https://console.cloud.google.com/apis/library/androidpublisher.googleapis.com)
   and create a service account with no roles.
2. Add a JSON key to it, and keep the file outside this repo.
3. In Play Console, Users and permissions, invite the service account's email
   address and give it permission to release Ari to production.
4. Add the key file's full path to `keystore.properties`:
   `playServiceAccount=/path/to/key.json`

## Layout

```
app/src/main/
├── java/dev/heyari/ari/     # the app — Compose, Hilt, one package per concern
│   ├── wakeword/            # microWakeWord + VAD
│   ├── stt/  tts/           # speech in and out
│   ├── skills/              # install, sandbox, route
│   ├── bugreport/           # the reporter, the scrubber, the crash recorder
│   └── ui/                  # screens and navigation
├── cpp/                     # the microfrontend wrapper the wake word needs
├── assets/                  # wake word models, VAD
└── res/values*/strings.xml  # English is canonical; see CONTRIBUTING.md
```

## Contributing

Read **[CONTRIBUTING.md](CONTRIBUTING.md)** first — it covers the translation
policy (short version: **never machine-translate into a language you don't
read**), the CI parity lint, and PR conventions.

App-side changes go straight to `main`. Only `ari-skills` gates things behind
pull requests.

## Licence

[GPL-3.0](LICENSE).

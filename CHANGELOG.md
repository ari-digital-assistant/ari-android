# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).
  
## [Unreleased]

## [1.1.0] - 2027-01-01

### Added

- A paired computer can find people in this phone's contacts, for messages you ask it to
  send. It asks for the name you said and gets back only who that matches, straight from
  the phone, and only if you've let Ari see your contacts.
- Ask a paired computer to text someone and this phone sends it, when Ari is your default
  assistant here. A message for WhatsApp, Telegram, Signal, Slack or Messenger opens in its
  app if you're using the phone, or waits in a notification if you aren't.
- Report a bug from any version of Ari, not only testing builds: the button is at the top
  of Settings, Debug. You're told when someone replies.
- An installed skill's page has a bug button in place of the flag. It asks whether the
  skill isn't working or is offensive, harmful or misleading, and a bug report names the
  skill.
- Home Assistant can go by a bare name on your home network, such as `homeassistant:8123`,
  without needing https.

### Changed

- Flagging a skill has a bigger box for saying what it did, with room for 2,000
  characters.
- Ari says your report is on its way after you report an answer or flag a skill.

### Fixed

- Turning or unfolding the phone while writing a bug report no longer loses the crash
  details or the screenshot that came with it.

## [1.0.1] - 2026-12-26

### Added

- A version of Ari for F-Droid, without Google Play Services. It finds your places with
  Android's own location, and tells you before your first skill that skills don't come from
  F-Droid. The Google Play version works as before.

### Fixed

- An on-device model downloaded in Settings, Assistant is used as soon as it arrives, even
  if you left the page. Before, Ari didn't use it until you picked it or restarted Ari.
- The first screen says Ari can chat, or that you can ask it anything, only when an
  assistant is set up and ready.

## [1.0.0] - 2026-12-24

The first public release.

### Added

- About has a link to Ari's privacy policy.
- Places explains how Ari uses your location, in a pop-up before Android asks for it. The
  page no longer says location is never used for anything else, as weather uses it too.

### Changed

- Ari asks before setting exact alarms, when a skill that rings, such as Timer, is
  installed. The home screen asks too if timers, a paired computer's alarms or listening
  schedules need them, until you allow them or say "Not now", and Settings, Permissions
  has them after that. Without them Android can hold a timer back by several minutes.
  Ari used to have them without asking, which Google Play keeps for alarm clocks and
  calendars.
- The button for reporting a bug is only in testing builds. In this one, report a problem
  on GitHub, which About links to.
- Bug reports and reports about an answer or a skill are now sent by the engine, the same
  code Ari for Linux uses. They look and work as before.
- The check for newer speech and assistant models now follows the engine's rules, the same
  ones Ari for Linux uses. It works as before.

### Fixed

- "Finish setting up listening" goes from the conversation once listening is set back to
  Always or Never. It used to stay when Custom had been left without a schedule or a place.
- Withdrawing a bug report with no connection now says it couldn't, instead of closing Ari.
  A report whose upload meets busy storage now offers another go rather than saying it was
  refused.
- The spinner shown while a report is withdrawn in My Reports sits level with the buttons
  and spins as a circle, rather than an off-centre oval.
- Answers to typed questions no longer show twice after Ari is opened from its "Listening"
  notification. That opened a second copy of Ari over the first, and both added the answer.

## [0.4.0] - 2026-12-21

### Added

- Settings, Devices: pair this phone with Ari on a computer by scanning the QR code in the
  computer's Preferences, under Devices, or by typing its 8-digit code. Rename the phone,
  and see and remove the devices paired with it. Ari asks for the camera to scan, and
  paired devices find each other on the local network. The phone only listens for them
  while one is out of touch, in short bursts, so a paired laptop that's switched on costs
  no battery.
- Paired devices also reach each other over Bluetooth when they aren't on the same Wi-Fi:
  pairing, typed codes, and keeping in touch all work with the phone's Wi-Fi off. Ari
  asks for Nearby devices when pairing, and the Devices page offers it until it's allowed.
- Settings, Devices warns when Ari isn't the default assistant: with the wake word off,
  Android may then close Ari, and paired devices lose touch until it's opened again.
- When this phone and a paired device both hear "Hey Ari", only one answers: the one
  you're using, or else the one that heard you most clearly. The phone counts as in use
  while its screen is on and unlocked. A device you're in a conversation with keeps it,
  and the others stay quiet.
- Say or type "continue this on my laptop" (or "move this to my ThinkPad") to hand the
  conversation to a paired device, which carries on from where you were. A conversation
  handed to this phone joins the end of the chat, marked with the device it came from.
  The chat opens if you're using the phone; otherwise a notification opens it.
- Alarms and timers on standby: what's set on a paired computer is kept on this phone,
  out of sight, and rings here when the computer goes to sleep, goes out of touch, or
  is due while you're away from it. A notification says what moved, and the cards join
  the chat. A timer that moved is the phone's own, so "cancel the pasta timer" works on
  it, and cancelling it on either device cancels it on both. The phone wakes a minute
  before each one is due to check the computer still has it.

### Changed

- Installing an assistant skill that can't answer until its API key is in no longer offers
  it the assistant's job straight away. The offer comes as you leave its page, once the key
  is there.
- Delete all on the wake word samples page asks first.
- The engine now decides whether an on-device model fits the phone's memory, and reads
  and writes the settings backup file, so a computer's backup loads on the phone. Nothing
  changes in what you see.
- The engine now measures wake word samples as they're recorded and writes them, and
  sends shared recordings to heyari.dev, so the computer records and shares the same way.
  The take counter and the too-quiet warning now count in fixed 30 ms steps, and the
  countdown runs on the audio rather than the clock. Nothing else changes in what you see.
- Importing settings leaves a skill the file doesn't list as it is, and a computer's file
  no longer replaces this phone's calendars and task lists (Reminder's list, for one) with
  the computer's. A computer's file also leaves the settings only a phone has as they are,
  such as the listening modes, the voice and Keep Everything, instead of putting them back
  to their defaults.
- A skill's lists are dropdowns, not rows of radio buttons: Music's default service,
  Reminder's "Save reminders to", Home Assistant's agent. Music's list shows only the music
  apps on the phone, and Spotify's settings show only when Spotify is installed.
- An installed skill's page opens on its settings. Its description and screenshots are
  folded into Skill detail below, with its facts and About, as before.
- Answering a card's button or stopping an alarm by voice, installing and updating
  skills, choosing an assistant, reading what a skill asks Ari to show or do (cards,
  alarms, notifications, actions), deciding what pressing a card's button does, and
  finding a skill's sounds and pictures, and the list of speech models with which serves
  your language, measuring your voice when tuning the wake word's sensitivity, and the
  list of on-device assistant models with their sizes and ratings, now run in Ari's
  engine instead of the app, so future desktop versions can share them.
  Nothing should behave differently; if any of them does, please report it.
- Pairing with a computer says to open Ari's Settings there, not Preferences, as the
  desktop's settings now live in its sidebar.

### Fixed

- Wake word samples: the list shows a recording as soon as it's saved, and "Segments
  recorded" counts only the ones saved, not one cancelled during the countdown.
- Shared recordings that storage couldn't take for the moment are sent again later, not
  skipped.
- A skill that needs a newer Ari is no longer offered as an update or in Browse, and
  installing one says "This skill needs a newer version of Ari." On 0.3.0, Music 0.3
  failed every update, and once uninstalled it couldn't be installed again
  ([#59](https://github.com/ari-digital-assistant/ari-android/issues/59)).
- A skill's page shows a failed install, update or load in a snackbar. It was a line at
  the foot of the page, below the description and screenshots, so a failed install
  looked like nothing happening. Offline, the Installed tab and an installed skill's
  page no longer show an error for checks they run on their own
  ([#59](https://github.com/ari-digital-assistant/ari-android/issues/59)).
- "What time does Tesco close" and "a che ora chiude il supermercato" go to the assistant
  instead of getting the time now, and "is the museum open on Sundays" or "is the shop
  open" no longer try to open an app: Open only acts when "open", "launch", "start" or
  "run" begins the request.
- Answers a skill's language model wrote, such as Home Assistant's, show their formatting
  instead of raw dashes and asterisks, and are spoken without them, from version 0.3.7 of
  the Home Assistant skill.
- An empty conversation's suggestions no longer offer a skill's example with a slot
  still in it, such as "start a {minutes} minute countdown for the {name}": each skill
  offers a phrase picked to try, such as "set a timer for 5 minutes", or else its first
  example that can be sent as it is. A different few skills show each time, "/clear"
  included, so one past the first four, such as Timer, gets its turn. The suggestions are
  listed one to a line rather than wrapped into ragged rows. What the empty conversation shows now
  comes from the engine, which the desktop app shares.
- Skills and assistants go by their proper names, "Home Assistant" and "ChatGPT" rather
  than "home-assistant" and "chatgpt", in the skills list, a skill's page, updates and
  Assistant settings, and in Italian where the skill gives one. Installed skills show
  their name and description instead of an id such as "dev.heyari.timer".
- With Home Assistant set up and the phone offline, or away from a home-only server, a
  general question goes to the assistant instead of getting "I couldn't reach Home
  Assistant." A smart-home command still says it couldn't. Needs Home Assistant 0.3.5.
- Tapping a button on a card in the chat, such as a timer's Cancel, no longer reads Ari's
  reply out loud. It shows in the conversation, as replies to typed questions do.
- Turning the phone sideways while talking to Ari no longer ends the conversation and
  starts a new one that hears Ari's own reply as a false wake. An answer's cards left on
  screen no longer close when the phone is turned, either.
- When Ari has made itself less sensitive and you answer "No, put it back", it now goes
  back to Low as well as to the old setting. It used to land on Medium, which was more
  sensitive than before.

## [0.3.0] - 2026-11-23

Changes since 0.2.2, uploaded to Google Play internal testing as versionCode 10.

### Added

- Sensitivity tuning keeps the screen on while it runs, and beeps: a low beep as each
  prompt appears, and a higher one when it's time to speak.

### Changed

- The wake word, speech recognition and the voice session now run in Ari's engine instead
  of the app, so future desktop versions can share them. Nothing should behave
  differently; if anything about talking to Ari does, please report it.
- The empty chat's greeting picks up a name you asked Ari to remember out loud straight
  away, as it already did for a typed one, rather than the next time the app opens.
- When on-device transcription mishears a request so no skill matches it, Ari now tries
  its second transcript before handing the request to the assistant. "Reminded me to buy
  milk" used to reach the assistant, which can't set reminders; the second transcript,
  "remind me to buy milk", reaches the reminders skill.
- With Ari as your default assistant, the assistant gesture (a swipe up from a bottom
  corner) opens Ari already listening, as other assistants do, instead of opening the
  app.
- The background battery link in Settings opens Ari's own battery page, so setting it to
  Unrestricted is two taps instead of hunting for Ari in a list.
- Listening places asks for background location on Ari's own location permission page,
  instead of Ari's app info page, three taps further away. It also asks for precise
  location together with approximate, as Android 12 and up expect.

### Removed

- The "Wait until Ari hears its name" switch. Ari now always stays hidden and silent
  until it has heard its name. With the switch off, the chime played over the end of
  what you were saying, which could make Ari mishear its own name and ignore you.

### Fixed

- Saying a card's button out loud presses it even when speech recognition adds an ending
  to the word. "Cancel" heard as "cancelled" left a timer running.
- In "let's talk" with "Let me interrupt while Ari is speaking" on, Ari no longer takes
  its own voice for your reply. Some of its answer got past the phone's echo cancelling,
  and Ari would cut itself off and answer what it had just said. Ari's answer also stays
  on screen while it speaks, and the "your turn" chime plays when it has finished rather
  than as it starts.
- Cloud speech-to-text works with a self-hosted server at a plain `http://` address,
  including the default one, `http://homeassistant.local:10300/v1`. Android blocked the
  app's unencrypted connections, so those requests always failed. HTTPS addresses are
  now checked against the same list of certificate authorities as cloud assistants.
- Setup downloads the on-device speech model when you continue, as it already did for
  the assistant model. It used to show a Download button, and continuing without
  tapping it left Ari with no speech model.
- A finished sensitivity tuning now takes effect straight away. Before, Ari kept
  listening with the old setting until the microphone next closed.
- Setting a personality no longer stops the assistant formatting its answers. With one
  set, the on-device assistant wrote lists as plain "•" lines with no bold
  ([#58](https://github.com/ari-digital-assistant/ari-android/issues/58)).

## [0.2.2] - 2026-11-22

Changes since 0.2.1, uploaded to Google Play internal testing as versionCode 9.

### Added

- Skill cards, such as the weather and timers, show in the voice overlay as well as in
  the chat. They stay about 10 seconds after Ari finishes speaking, or until closed once
  touched, and their buttons work there. "Hey Ari" works while a card is showing.
- Assistant answers show their formatting: bold, lists, headings, code and tables, as
  the model wrote them. Long-pressing a formatted answer also offers Copy as Markdown;
  Copy still copies plain text
  ([#57](https://github.com/ari-digital-assistant/ari-android/issues/57)).
- Settings > General has a "Pure black in dark mode" switch, which makes Ari's background
  black when your phone is in dark mode, for OLED screens
  ([#56](https://github.com/ari-digital-assistant/ari-android/issues/56)).

### Changed

- The coloured edge on Ari's replies follows the bubble's rounded top corner instead
  of stopping short of it.

### Fixed

- Long-pressing a message while the keyboard was open closed the keyboard, so the
  message and its menu jumped down the screen mid-press. The keyboard now stays open.
- On Android 10 and 11, which have no wallpaper colours, Ari showed a leftover purple
  theme. It now uses an orange theme taken from its logo.

## [0.2.1] - 2026-11-20

Changes since 0.2.0, uploaded to Google Play internal testing as versionCode 8.

### Added

- Long-pressing one of Ari's replies offers Read aloud, so an answer to something you
  typed can be heard too ([#54](https://github.com/ari-digital-assistant/ari-android/issues/54)).

### Changed

- Testing builds: the bug-report button is smaller, faded until you touch it, and starts
  halfway down the right edge instead of over the banners at the top. The first time it
  appears, a hint says it can be dragged out of the way ([#55](https://github.com/ari-digital-assistant/ari-android/issues/55)).

### Fixed

- Tapping a ringing timer's or alarm's notification opened Ari and left it ringing. The
  tap now stops it as Ari opens ([#53](https://github.com/ari-digital-assistant/ari-android/issues/53)).
- Two timers finishing together couldn't both ring: the second silenced the first,
  whose card then showed it ringing at 0 seconds with a Stop that did nothing. They now
  ring together, with Ari saying each one's name in turn, and each has its own Stop. On
  the lock screen, stopping one shows the other.
- "Set a 10 second timer" asked for a duration, because Ari read "second" as the
  number 2. A number followed by "second" is now seconds; "the twenty second of May" is
  still the 22nd.
- On a locked phone, a ringing timer or alarm put the unlock prompt over its Stop
  button, so you had to unlock before you could stop it. Stop now works straight from
  the lock screen, and the phone stays locked.

## [0.2.0] - 2026-11-19

Changes since 0.1.4, uploaded to Google Play internal testing as versionCode 7.

### Added

- The What's new popup ends with a "Full changelog" button that opens this file on
  GitHub.
- Ask a cloud assistant: a switch under the on-device assistant in Settings, off by
  default. When the on-device assistant doesn't know, or a question needs live
  information, Ari offers to ask the cloud assistant you used last (or another one with
  an API key) and, if you say yes, asks it to search the web for the answer. The switch
  stays off until a cloud assistant has a key.
- Typing `/` in the chat box lists Ari's built-in commands (clear the conversation,
  remember or forget something, forget everything, what Ari remembers about you),
  narrowing as you type. Picking one runs it, or fills it in when it needs more words,
  as `/remember` does.
- When Ari forgets the conversation after a quiet spell (90 seconds on the Short
  setting), a faded note in the chat says so. The messages themselves stay until you
  clear them ([#51](https://github.com/ari-digital-assistant/ari-android/issues/51)).

### Changed

- Ari no longer reads its replies out when you type to it, since you're already looking
  at the screen. Anything you say, including dictation into the chat box, is still
  answered aloud.
- The on-device assistant now runs on Google's LiteRT-LM and answers sooner: on a Pixel
  10 Pro Fold, Small in 1.3 seconds instead of 2.3, Medium in 1.5 instead of 4.3 and
  Large in 4.3 instead of 9, with answers as good. Each tier downloads a new model file,
  offered as an update.
  Medium and Large need far less memory, so Medium now suits 6 GB phones and Large 8 GB.
  The new files take more room on the phone once set up: Small 2.1 GB, Medium 3.4 GB,
  Large 5.9 GB ([#52](https://github.com/ari-digital-assistant/ari-android/issues/52)).
- An experimental "Use the GPU" switch under the on-device models runs the assistant on
  the phone's graphics chip. It's off by default: on a Pixel 10 Pro Fold it answered no
  sooner and took longer to load, but other phones' graphics chips may do better. If the
  model won't load there, Ari uses the processor
  ([#52](https://github.com/ari-digital-assistant/ari-android/issues/52)).
- Ari no longer runs the old on-device models (GGUF files, run by llama.cpp). If your
  tier still has its old file, Ari offers the update and can't answer on the device
  until you take it. The debug screen no longer shows a CPU build
  ([#52](https://github.com/ari-digital-assistant/ari-android/issues/52)).
- The on-device models in Settings and onboarding are easier to compare: each shows
  its download size, the memory it uses while answering, and its speed and accuracy
  as five-step bars, in place of a paragraph of text.

### Fixed

- An answer from the on-device assistant ran on below the screen while it was being
  written, so the newest words had to be scrolled to by hand. The chat now follows it,
  unless you have scrolled up to read.
- The assistants got your words as Ari cleans them up for its skills, with number words
  turned into digits: "who came second?" reached them as "who came 2", and the
  on-device assistant asked what you meant. They now get what you said.
- The on-device assistant forgot its own answers when you pushed back on one, such as
  "I think you are wrong". Ari asked it to mark each reply as starting a new topic or
  not, and a new topic wiped the conversation. Ari no longer asks, so a conversation
  ends only after the quiet spell or when you clear it
  ([#48](https://github.com/ari-digital-assistant/ari-android/issues/48)).
- Ari's replies could show that marker as "[new]", sometimes where your name would go
  ([#46](https://github.com/ari-digital-assistant/ari-android/issues/46)).
- The Medium and Large on-device assistants claimed you had asked things you never did,
  such as what colour the sky is, and stuck to it. They took the example questions in
  their own instructions for yours; those are now marked as examples. Small still can
  do this: marking them made its answers worse
  ([#49](https://github.com/ari-digital-assistant/ari-android/issues/49),
  [#50](https://github.com/ari-digital-assistant/ari-android/issues/50)).
- A sentence with a number and "times" in it, such as "you repeated cheetah 3 times",
  went to the calculator, which said it couldn't work it out. The calculator now only
  answers a sum it can do or one you asked for
  ([#47](https://github.com/ari-digital-assistant/ari-android/issues/47)).
- "Search for it" searched the web for the word "it". It now searches for the question
  you just asked, and with nothing to go on, Ari asks what to search for
  ([#51](https://github.com/ari-digital-assistant/ari-android/issues/51)).

## [0.1.4] - 2026-11-18

Changes since 0.1.3, uploaded to Google Play internal testing as versionCode 6.

### Added

- Saying or typing "clear history", "start over" or "new conversation" clears the chat
  and Ari's memory of it, leaving just Ari's "Done, fresh start." Remembered facts stay
  ([#40](https://github.com/ari-digital-assistant/ari-android/issues/40)).
- Testing builds check twice a day for replies to the bug reports sent from the phone,
  and show a notification that opens the issue when someone has replied.
- Skills > Browse has a "Hide installed" filter, which stays on until you turn it off
  ([#41](https://github.com/ari-digital-assistant/ari-android/issues/41)).
- When you ask for something a store skill could do but you don't have it, such as
  "remind me to call Mum" without the Reminder skill, Ari says which skill can and
  shows a button that opens it in Skills to install. It used to hand the request to
  the assistant, which could only say it can't
  ([#44](https://github.com/ari-digital-assistant/ari-android/issues/44)).
- The on-device assistant's models say how much memory each uses while answering,
  measured on a phone, and how that suits this phone: the page says how much memory the
  phone has and marks the biggest model that fits comfortably as recommended. A model
  that would leave little room for other apps asks before downloading, and one that's
  too big for the phone can't be downloaded. Models already downloaded stay
  ([#42](https://github.com/ari-digital-assistant/ari-android/issues/42)).

### Fixed

- A question with "find" or "search" in it, such as "where do you find them in Europe?",
  goes to the assistant, which knows what "them" means from the conversation. It used
  to open a web search with half the words missing. Searches you ask for ("search for
  X", "look up X") keep every word of what you're searching for
  ([#43](https://github.com/ari-digital-assistant/ari-android/issues/43)).
- Leaving Ari's screen switched the on-device assistant off until Ari restarted, and
  questions asked afterwards weren't answered. Ari meant to free the model's memory when
  the phone runs low, but the check also caught the screen closing, and it removed the
  model rather than freeing it. Ari now frees the memory only when Android asks, and the
  next question loads the model again
  ([#42](https://github.com/ari-digital-assistant/ari-android/issues/42)).
- Navigating quickly, such as opening a skill and backing out straight away, could
  leave a screen frozen halfway off the edge. Taps that land while a screen is still
  sliding in or out are now ignored
  ([#39](https://github.com/ari-digital-assistant/ari-android/issues/39)).
- `/clear` now makes the assistant forget the cleared chat too, instead of answering
  follow-ups about it for up to 15 minutes afterwards
  ([#40](https://github.com/ari-digital-assistant/ari-android/issues/40)).

## [0.1.3] - 2026-11-15

Changes since 0.1.2, uploaded to Google Play internal testing as versionCode 5.

### Added

- On-device assistant answers appear in the chat bubble and the voice overlay word by
  word as the model writes them, and Ari starts speaking as soon as the first sentence
  is finished instead of waiting for the whole answer
  ([#37](https://github.com/ari-digital-assistant/ari-android/issues/37)).

### Fixed

- The medium and large on-device models answer questions like "top 5 footballers"
  instead of saying they can't reach live information, and a question about several
  things gets an answer for every one of them
  ([#37](https://github.com/ari-digital-assistant/ari-android/issues/37),
  [#38](https://github.com/ari-digital-assistant/ari-android/issues/38)).
- A model download that gets interrupted now resumes where it stopped. A slow download
  of the medium or large model used to start again from zero every ten minutes and
  never finish. It now shows its progress in a notification, and Settings says when
  it's paused and waiting to resume
  ([#36](https://github.com/ari-digital-assistant/ari-android/issues/36)).

## [0.1.2] - 2026-11-15

Changes since 0.1.1, uploaded to Google Play internal testing as versionCode 3.

### Added

- What's new: the first launch after an update shows a short list of what changed in
  this release, once. Testers no longer need an email for each new build.
- "Take me home" in turn-by-turn mode goes to the home saved in Google Maps when the
  navigation skill has no Home address set.

### Fixed

- The chat's "2 minutes ago" labels follow Ari's language rather than the phone's, so an
  Italian Ari on an English phone says "2 minuti fa"
  ([#35](https://github.com/ari-digital-assistant/ari-android/issues/35)).
- The text box's hint shrinks to fit when it is too long for the box, as the Italian
  one was ([#35](https://github.com/ari-digital-assistant/ari-android/issues/35)).

## [0.1.1] - 2026-11-14

Changes since 0.1.0, the closed-test beta uploaded to Google Play on 2026-11-13
(versionCode 2).

### Added

- Parakeet Ultra, the European speech model: the default on-device speech model for
  25 European languages, Italian among them, and an alternative to Kroko for English
  ([#26](https://github.com/ari-digital-assistant/ari-android/issues/26)).
- Settings lists every on-device speech model that can transcribe your language, marks
  the recommended one, and names the model in each description.
- Phone's speech service: on Android 13 and up, Ari can hand its recording to a speech
  recognition app installed on the phone, such as Marmalade STT, from Settings
  ([#28](https://github.com/ari-digital-assistant/ari-android/issues/28)).
- Personality, in Settings > Conversation: describe how Ari should talk, and the
  on-device or cloud assistant answers in that style
  ([#31](https://github.com/ari-digital-assistant/ari-android/issues/31)).
- How long Ari remembers, in Settings > Conversation: Short (five exchanges, forgotten
  after 90 seconds, as before), Medium (ten, 5 minutes) or Long (twenty, 15 minutes)
  ([#31](https://github.com/ari-digital-assistant/ari-android/issues/31)).
- The lock-screen permission in Settings explains how to allow restricted settings when
  Ari was installed from an APK
  ([#24](https://github.com/ari-digital-assistant/ari-android/issues/24)).
- Settings export and import, in Settings > General and on the first-run wizard's
  welcome screen: a JSON file carries your settings, listening places and installed
  skills. Importing installs the skills and downloads the models the settings use, then
  restarts Ari. API keys and sign-ins are left out
  ([#33](https://github.com/ari-digital-assistant/ari-android/issues/33)).
- The home screen reminds you when your listening places need location access, or when
  your assistant or OpenAI transcription has no API key, with a button to fix it.

### Changed

- With the on-device English speech model, a wake stays hidden and silent until Ari
  has heard its name, as it already did with cloud and Whisper transcription. Things
  that only sound like "Hey Ari" no longer beep or show the banner.
- The home screen's "bare-bones" notice also shows when the only skills installed are
  assistants (ChatGPT, Gemini, Claude).
- File sizes are shown in decimal units everywhere
  ([#24](https://github.com/ari-digital-assistant/ari-android/issues/24)).
- Downloaded models are left out of cloud backups.
- The on-device assistant answers two to three times faster on most phones: Ari now
  picks the build of its maths code that suits the phone's processor, instead of one
  built for the oldest. The Medium model answers in about 3 s rather than 8 on a Pixel
  10 Pro Fold ([#32](https://github.com/ari-digital-assistant/ari-android/issues/32)).
- Settings > Debug shows the device, its chip and memory, which processor build the
  assistant runs, and Ari's versions, with a button to copy them. Bug reports carry
  the chip and the assistant's processor build.
- The message box says whether Ari is listening: "Ari is listening. Say “Hey Ari” or
  type" while the wake word is on, "Ari is not listening. Type your query" while it is
  off. The glow behind it holds steady while Ari waits, and only moves during a turn.
- Speech recognition runs on sherpa-onnx 2.0.1. The wake word now uses ONNX Runtime's
  standard CPU backend, since XNNPACK is no longer in the bundled runtime.
- The on-device assistant runs on a newer llama.cpp (llama-cpp-2 0.1.161).

### Fixed

- The Medium and Large on-device assistants (Gemma 4) answer questions instead of
  saying "Sorry, I didn't understand that".
- The on-device assistant works as soon as its model finishes downloading, instead of
  only after Ari restarts.
- The on-device assistant gives the whole of a list, instead of stopping after its
  opening line ([#30](https://github.com/ari-digital-assistant/ari-android/issues/30)).
- A long conversation no longer makes the on-device assistant fail; it drops the oldest
  exchanges to make room.
- An open, idle Ari no longer uses half a processor core: the glow behind the message
  box redrew the screen 120 times a second, even with nothing happening
  ([#32](https://github.com/ari-digital-assistant/ari-android/issues/32)).
- The on-device assistant gives short answers such as "Paris." or "1945." instead of
  saying it didn't understand
  ([#32](https://github.com/ari-digital-assistant/ari-android/issues/32)).
- Assistant replies, on-device and cloud, no longer show markdown such as `**bold**`;
  bullets show as "•"
  ([#30](https://github.com/ari-digital-assistant/ari-android/issues/30)).
- A wake heard as "Hayari" passes the name check.
- Switching transcription back to On device keeps the speech model you chose, instead of
  returning to the recommended one.
- The chat scrolls to a reply that replaces the thinking dots
  ([#24](https://github.com/ari-digital-assistant/ari-android/issues/24)).
- The glow behind the message box no longer pushes the conversation up on some screens
  ([#24](https://github.com/ari-digital-assistant/ari-android/issues/24)).
- The setup card comes back when the microphone permission is missing, for example
  after a reinstall restored Ari's settings from a backup
  ([#24](https://github.com/ari-digital-assistant/ari-android/issues/24)).

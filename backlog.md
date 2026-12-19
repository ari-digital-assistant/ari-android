# Ari for Android: backlog

`[ ]` not started, `[/]` in progress, `[x]` done.

## Catching up with the desktop

- [ ] There's no list of running timers and set alarms, so you can't see or cancel them except in the chat. Add a page like the desktop's Timers and Alarms (ari-desktop's `crates/ari-gtk/src/timers.rs`).
- [ ] The chat's mic button only dictates into the text box; nothing there starts a proper voice turn. Add a "Talk to Ari" button, as the desktop has (`app/src/main/java/dev/heyari/ari/ui/conversation/AriComposer.kt`).
- [ ] Web searches always go to the phone's default search app. Offer the same choice of search engine as the desktop (`app/src/main/java/dev/heyari/ari/actions/WebSearchLauncher.kt`).
- [ ] The About screen lists no licences or credits, though the Hey Ari wake word model has a non-commercial licence. Add the credits the desktop's About shows (`app/src/main/java/dev/heyari/ari/ui/about/AboutScreen.kt`).
- [ ] Message grouping and time dividers, a timer card's label and urgency, and spotting a missing API key are all decided in Kotlin. Switch to the engine's versions once the desktop's land (`ui/conversation/MessageGrouping.kt`, `GenericCard.kt`, `data/SetupGaps.kt`).

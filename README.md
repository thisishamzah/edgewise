# Edgewise

A panel for Android that opens with a swipe or tap at the edge of the screen. It searches apps, shortcuts, contacts, files, events and settings, and carries out what you type. Needs Android 12 or newer.

<img src="docs/home.png" width="300" alt="The Edgewise panel: usual, pinned and recent apps close to the thumb, above a search field and keyboard">

## Download

**[Download Edgewise for Android](https://github.com/thisishamzah/edgewise/releases)**: open the newest release and tap the `.apk` file under Assets.

1. Open the file on a phone with Android 12 or newer, and allow your browser to install apps when Android asks.
2. Open Edgewise and turn on the edge bar. Every other permission is optional; [PRIVACY.md](PRIVACY.md) explains each one.
3. Recommended: turn on **Edgewise gestures** under Accessibility. Without it, Chrome and other apps refuse taps on their permission questions while the bar is on screen. If Android says it's a restricted setting, open Settings, Apps, Edgewise, ⋮, **Allow restricted settings** first.

This is an early version, so expect problems. Updates install over the old version and keep your settings.

## What it does

- **Search** apps, app shortcuts, contacts, files, calendar events, settings pages, bookmarks and, if you connect it, your Spotify library
- **Typed actions** in English and Dutch: `remind me to pay rent at 9pm`, `timer 5 min tea`, `call mum`, `train to Utrecht`
- **Answers**: sums, units, dates, world clock and several currencies at once
- **Panel** with pinned items you can drag into order, recent apps, what you usually open at this hour, coming events and missed calls (swipe or tap × to remove one)
- **Copied text**: call, navigate, convert or save what you just copied
- **Clipboard**: what you copied and your recent screenshots, to copy again, pin, share or delete
- **Tools**: screenshot, screen recorder, flashlight, compass, level, ruler, stopwatch, coin, dice
- **Bar gestures**, themes, and your own rows, columns and padding
- **Search bar your way**: small, medium or large, buttons inside or beside it, choose which buttons show, or keep the field hidden until you type
- **Settings on tabs**: Edge bar, Panel, Search, Actions and General at the bottom, each with its own pages
- **Lens button your way**: the live Lens camera, a photo, a picture, your last screenshot or just the camera, for a tap and for press and hold
- **Searchable settings**: each result shows its page, heading and current value, and opening one scrolls to it and frames it

## Screenshots

| Type a trip | Convert money | Use a tool |
|---|---|---|
| <img src="docs/trip.png" width="250" alt="Typing 'train to utrecht' offers public transport in Google Maps"> | <img src="docs/currency.png" width="250" alt="Typing '100 euro to dollar' shows the amount in US dollars"> | <img src="docs/tools.png" width="250" alt="Searching 'tool' lists internet, level, dice, ruler and more"> |

| Settings on tabs | Fit it to one hand |
|---|---|
| <img src="docs/panel.png" width="250" alt="Settings, Panel, Content: which apps, calls and events the panel shows, with tabs above and below"> | <img src="docs/space.png" width="250" alt="Settings, Panel, Icons: icon size, row spacing and padding on either side"> |

## Privacy

There is no server and no tracking. Edgewise goes online only for currency rates, the names and icons of links and search engines, and Spotify if you connect it. Contacts, files, calendar, calls, habits and copied text stay on the phone, unless you include them in a backup or open another app with them. [PRIVACY.md](PRIVACY.md) lists every connection and permission.

Google Play Protect may block the install, because the app declares notification access (for counts) and accessibility (for screenshots and the Back and Home gestures). Both are optional.

## Building

The build runs on Ubuntu without Gradle or the Android SDK:

```
sudo apt install aapt apksigner zipalign dalvik-exchange dexdump libandroid-23-java android-sdk-platform-23 libjavassist-java libandroid-json-org-java openjdk-17-jdk zip
export KOTLIN=/path/to/kotlinc   # version 1.8.22
./build.sh
./test.sh
```

Kotlin must be 1.8: newer libraries contain lambdas that `dx` can't translate. `stubs/make.sh` adds the newer Android methods the app uses to Ubuntu's Android 6 library, and `patch_manifest.py` adds the foreground service type that the older `aapt` doesn't know. The app targets Android 16 (SDK 36).

Raise `VC` and `VN` in `env.sh` for every update.

### Signing

The signing key is not in this repository. Put it somewhere safe and create `signing.env`, which git ignores:

```
KEYSTORE=/path/to/edgewise.keystore
KEYSTORE_PASS=...
```

To make a key of your own: `keytool -genkeypair -keystore edgewise.keystore -alias edgewise -keyalg RSA -keysize 2048 -validity 10000`. An update signed with a different key can't install over an existing copy.

## Tests

`test.sh` runs the logic tests and then `simulate/`, a stand-in for Android that opens every screen on a computer and presses everything. It is no replacement for trying the app on a phone.

## Code

| File | What it does |
|---|---|
| `Phrases.kt` | Reads typed actions: finds the time, date and repeat anywhere in a sentence; currency questions, also for several currencies at once |
| `Habits.kt` | Learns what you usually open at which hour and after what; plain logic, kept in `habits.txt` on the phone |
| `Toolbox.kt`, `Chance.kt` | The tools: compass, level, ruler, coin, dice and so on, with the arithmetic kept apart |
| `Recorder.kt` | The screen recorder, saving to Movies/Edgewise |
| `Fit.kt` | How many rows and columns fit on the screen |
| `Actions.kt` | Sends reminders, events, notes and timers to the chosen app or calendar |
| `Tools.kt`, `Search.kt` | Units, dates, world clock, sums; matching and ranking (plain Kotlin, like `Phrases.kt`) |
| `Index.kt` | Collects apps, shortcuts, contacts, files, events, missed calls and links, and answers searches |
| `Store.kt` | Saved data, backup and restore |
| `Net.kt`, `Spotify.kt` | All internet use: currency rates, link names, and the Spotify library (sign-in with PKCE, read only) |
| `Badges.kt` | Counts waiting notifications per app and chat |
| `Colours.kt` | The colour wheel and colour suggestions |
| `Lens.kt` | What the Lens button can do, opening the Google app's Lens screen, and passing it a photo |
| `Keys.kt` | The keyboard inside the full-screen overlay |
| `EdgeService.kt` | The edge bar, its gestures, and the optional accessibility service for Back, Home and so on |
| `PanelActivity.kt` | The panel |
| `Screen.kt`, `MainActivity.kt`, `PageActivity.kt` | Settings: building blocks, the tabs and settings search, every page |
| `Look.kt` | Themes, icons, dialogs |
| `Entry.kt`, `Reminders.kt` | Assistant role, tile, widget, sharing; reminders kept in the app |

Patterns must also compile in ICU, the engine Android uses. Never start a character class with a colon (`[:.]`): ICU may read it as a property name.

## Status

A personal project, written largely with AI. It is tested on one phone and on a simulated one, so expect rough edges elsewhere. Bug reports are welcome.

The idea of an edge panel with universal search comes from Sesame Search & Shortcuts, and [Quick Search](https://github.com/teja2495/quick-search) inspired several features.

## Licence

Edgewise is free software under the [GNU General Public License, version 3](LICENSE). You may use, study, share and change it; if you distribute a changed version, its source must be available under the same licence. It comes without any warranty. [THIRD_PARTY.md](THIRD_PARTY.md) lists what it uses from others.

Edgewise is not affiliated with Samsung, Google, Spotify or any other company whose app or service it can open.

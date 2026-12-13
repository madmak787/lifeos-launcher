# LIFE.OS Launcher

A sci-fi home screen for Android, built from the LIFE.OS poster: a live holographic HUD with a rotating 3D core, glowing panels and animated widgets that show how your time is going, what you said you'd do today, and the app you need. It doesn't look like stock Android and it doesn't imitate an iPhone.

**[Download the latest APK](https://github.com/madmak787/lifeos-launcher/releases/latest/download/LifeOS-Launcher.apk)** · Android 10 or newer · ~1 MB · no internet permission

> Time is a non-renewable resource. Less scrolling, more building.

---

## Contents

- [What it does](#what-it-does)
- [Widgets](#widgets)
- [Permissions — the complete list](#permissions--the-complete-list)
- [Security and privacy](#security-and-privacy)
- [Install](#install)
- [Gestures and commands](#gestures-and-commands)
- [Build from source](#build-from-source)
- [Project layout](#project-layout)
- [Known limits](#known-limits)
- [Credits and licence](#credits-and-licence)

## What it does

**Look and motion**
- Live holographic background: perspective grid floor moving toward you, drifting particles, scanline, edge rulers, parallax between pages
- The LIFE.OS core: two wireframe cubes turning around a neural icosahedron on a holographic platform, with data traces to live readouts
- Glass HUD panels with chamfered corners, glowing edges and a light sweep; poster-style uppercase labels; Orbitron display type
- Hologram app icons: every icon re-rendered as an accent-tinted hologram in a glowing tile
- Boot sequence on cold start, holographic scan reveal for the index and signal feed, staggered widget entrance
- Animation Full / Reduced / Off; runs only while the home screen is visible, drops to reduced in battery saver, follows Android's "remove animations"

**Home screen**
- 1–7 pages, each a grid of 3–6 columns × 4–8 rows; apps and widgets snap to cells
- Dock of 0–6 apps under a single hairline, no blur
- Header with the `[ LIFE.OS ]` wordmark, date and battery (optional)
- Page position shown as `01 / 03`, not dots
- Edit by long-pressing: add widgets or apps, move by tap-to-place, resize, add or remove pages
- Status bar shown or hidden (it comes back with a swipe from the top)
- Background: solid graphite, or your own wallpaper dimmed 0–90 %
- Tuned for the Vivo V40: keeps 20 dp off the curved edges, handles the centre punch-hole and gesture bar

**Index (app drawer) with a command line**
- List with A–Z sections, or a 4-column grid; sort A–Z or by most used (last 14 days)
- Type to filter: prefix, word initials (`gm` → Google Maps), substring, then loose subsequence; Enter opens the first match
- Commands: `:settings` `:wifi` `:bt` `:battery` `:display` `:sound` `:dnd` `:apps` `:vault` `:focus 50` `:feed` `:edit` `:config` `:shade`
- `?anything` searches the web in your browser (LIFE.OS itself never touches the network)
- Per app: app shortcuts, pin to home, add to dock, rename, hide in vault, app info, uninstall
- Work-profile apps included and tagged

**Icons**
- Four styles: **Framed** (default — the icon inside a hairline square with corner ticks), **Glyph** (a two-letter code like a periodic-table symbol, no artwork), **Mono** (Android 13 themed icon layer, else desaturated), **Original** (re-masked to a soft square)
- Any ADW / Nova-compatible icon pack
- Size 40–64 dp, labels on or off, notification counts on icons

**Signal feed (notification centre)**
- Swipe down on the home screen: notifications grouped by app, newest first
- Tap to open, tap ✕ to dismiss, clear all
- Media card for whatever is playing: previous, play/pause, next
- Quick tiles that need no extra permission: torch, internet panel, volume panel, Wi-Fi, Bluetooth, do not disturb, battery, display
- Bell button opens the system shade when you need Android's own quick settings

**Vault**
- Hidden apps only appear after fingerprint, face or your screen-lock PIN (Android `BiometricPrompt`)

**Config**
- Accent: signal mint, amber, ice, signal red, paper
- Interface font: Space Grotesk, JetBrains Mono, or the system font
- Gestures, grid, dock, header, status bar, icon style/pack/size, index layout and sort, hidden apps
- Lifespan inputs, scroll/build app lists, principles list
- Privacy dashboard showing every permission, its state and why it exists
- Export / import all settings as a JSON file you choose; reset layout

## Widgets

All built-in widgets are drawn by LIFE.OS, work offline, and show only real data from your phone or data you typed in.

| Widget | Shows | Needs |
|---|---|---|
| **LIFE.OS core** | Rotating 3D core with readouts: life %, focus today, streak, battery, free memory, week | — |
| **Terminal** | `while (alive) { learn(); build(); improve(); }` typing itself out, with your focus count, build time and streak as comments | Usage access for build time (optional) |
| **Status** | STATUS, MISSION (your directives), MODE (deep work while a focus session runs), TIME | — |
| **Lifespan** | % of life elapsed as a segmented bar, weeks lived and left | Your birth date (stored on the phone only) |
| **Clock** | Time, date, ISO week, day of year. Tap opens alarms | — |
| **Cycles** | Day, week, month and year progress | — |
| **Focus** | 25 / 50 / 90 min deep-work timer, sessions today, day streak | — |
| **Directives** | Three things for today; unfinished ones carry over at midnight, finished ones clear | — |
| **Streak grid** | 18-week contribution grid for one habit you name. Tap logs today | — |
| **Telemetry** | Battery, temperature, charging, memory free, storage free, uptime | — |
| **Scroll meter** | Minutes today in "scroll" apps vs "build" apps, compared with yesterday at the same time | Usage access (optional) |
| **Principles** | One line a day from your own list | — |
| **Month** | This month, today in brackets. Tap opens your calendar app | — |
| **Any Android widget** | Hosted from your other apps; keeps that app's own look | Android asks once per app |

Default layout: page 1 core, lifespan, terminal · page 2 clock, status, directives, principles · page 3 focus, cycles, streak, scroll meter · page 4 telemetry, month · dock with your phone, messages, browser and camera apps.

## Permissions — the complete list

This is everything in [`AndroidManifest.xml`](app/src/main/AndroidManifest.xml). CI prints the permissions of every build into its release notes, and **fails the build if `INTERNET` ever appears**.

| Permission | Kind | What it's for | If you don't allow it |
|---|---|---|---|
| `EXPAND_STATUS_BAR` | Normal, granted at install | Gesture "expand system shade" | — |
| `REQUEST_DELETE_PACKAGES` | Normal, granted at install | "Uninstall" opens Android's own uninstall dialog; you confirm there | — |
| `USE_BIOMETRIC` | Normal, granted at install | Unlocking the vault | — |
| `VIBRATE` | Normal, granted at install | Haptic tick on long-press and when a focus session ends | — |
| `PACKAGE_USAGE_STATS` | Special access, **off** until you turn it on | Scroll meter widget, "most used" sort | Those two features ask you to allow it; nothing else changes |
| Notification listener | Special access, **off** until you turn it on | Signal feed, icon counts, media card | Feed shows a button to turn it on; everything else works |
| Bind app widget | Android asks per app | Placing widgets from other apps | Built-in widgets still work |
| Home role | Android dialog | Becoming the default home screen | You can still open LIFE.OS like an app |

**Never requested:** internet, network state, location, contacts, call log, SMS, phone, camera, microphone, photos/files/storage, calendar data, accounts, accessibility service, device admin, draw over other apps, exact alarms, foreground service, `QUERY_ALL_PACKAGES`.

How it lists apps without `QUERY_ALL_PACKAGES`: through Android's `LauncherApps` API, which is the API meant for home screens. Icon packs and widget providers are found through narrow `<queries>` intent filters.

## Security and privacy

- **No internet.** Without the `INTERNET` permission Android blocks every socket the app could open. Nothing it reads — notifications, usage time, your birth date — can leave the phone through it.
- **No third-party code.** Zero libraries: no AndroidX, no analytics, no crash reporter, no ads. The APK contains this repository's Kotlin, the Kotlin standard library and two open fonts.
- **No obfuscation.** Release builds are not minified, so the bytecode in the APK matches the source and can be decompiled and compared by anyone.
- **Notifications stay in memory.** The feed copies title and text into RAM while the listener runs; nothing is written to disk.
- **No backups off the phone.** `allowBackup="false"` plus data-extraction rules exclude all data from Google cloud backup and device-to-device transfer. The only export is the JSON file you create yourself.
- **Reproducible pipeline.** Every APK is built by the GitHub Actions workflow in this repo from a tagged commit; the Gradle wrapper is checked against official checksums; the release lists the APK SHA-256 and the signing-certificate SHA-256.
- **Exported components:** only the home activity (it must be, to be a launcher) and the notification listener, which only the system can bind because it requires `BIND_NOTIFICATION_LISTENER_SERVICE`.

See [SECURITY.md](SECURITY.md) for how to report a vulnerability and how to verify a download.

## Install

Full walkthrough of each Android prompt: [docs/INSTALL.md](docs/INSTALL.md). Short version:

1. On the phone, open **[the latest APK link](https://github.com/madmak787/lifeos-launcher/releases/latest/download/LifeOS-Launcher.apk)**.
2. Open the downloaded file. Android asks to allow your browser to install apps → allow it for this one install (you can turn it off again afterwards).
3. If Google Play Protect offers to scan the app, let it — the app has nothing to hide. If it says the developer is unknown, choose **More details → Install anyway**.
4. Open **LIFE.OS** and tap **Set as home**.
5. Optional: Config → Privacy and permissions → turn on notification access and usage access.

On **Android 13+**, sideloaded apps can't receive notification access until you allow it: **App info → ⋮ → Allow restricted settings**. Config has a button that takes you there.

On **Vivo (Funtouch OS / OriginOS)**: Vivo may show its own install check before Android's — continue it. To stop the battery manager from freezing the signal feed, allow LIFE.OS background activity in Settings → Battery.

**Android developer verification (2027):** Google is extending developer verification to all countries from January 2027. After that, apps from unregistered developers install only through Android's advanced sideloading flow or `adb install`. Normal tap-to-install keeps working once the package is registered by a verified developer; `adb install LifeOS-Launcher.apk` works either way.

To go back to your old launcher: Android Settings → Apps → Default apps → Home app.

## Gestures and commands

| Gesture | Default | Options |
|---|---|---|
| Swipe up | Open index | Any action below |
| Swipe down | Open signal feed | |
| Double-tap empty space | Expand system shade | |
| Two-finger swipe down | Expand system shade | |
| Long-press empty space | Home menu | fixed |
| Long-press an app or widget | Item menu | fixed |

Actions: nothing, open index, open signal feed, expand system shade, open config, open vault, start a 50-minute focus session, edit home.

Double-tap to lock is deliberately missing: it needs an accessibility service, which can read everything on screen.

## Build from source

Requirements: JDK 17, Android SDK 35 (Android Studio Ladybug or newer, or command-line tools).

```bash
git clone https://github.com/madmak787/lifeos-launcher.git
cd lifeos-launcher
./gradlew assembleRelease        # debug-signed if no release key is configured
adb install app/build/outputs/apk/release/app-release.apk
```

Releases: push a tag `vX.Y.Z`; the workflow builds, signs, audits and publishes. One-time key setup is in [docs/RELEASING.md](docs/RELEASING.md).

## Project layout

```
app/src/main/java/me/khanamir/lifeos/
  LauncherActivity.kt   home screen, gestures, edit mode, widget hosting, vault
  SettingsActivity.kt   Config screen and privacy dashboard
  data/                 Prefs, layout model, app list, icon packs and icon rendering, backup
  home/                 grid, pager, dock, header, page indicator, hosted widget frame
  drawer/               index and command line
  feed/                 notification listener, signal feed, quick tiles, media card
  widgets/              ten built-in widgets
  ui/                   design tokens, fonts, line icons, bottom sheet
docs/PLAN.md            design direction and internal audit
```

Design: the poster's world — deep teal-black glass, one signal colour with glow, Orbitron for display, JetBrains Mono for data, chamfered HUD panels and the `[ LIFE.OS ]` corner brackets. Everything is drawn in code on a shared frame clock, so the APK stays small and there are no image or animation libraries.

## Known limits

- Android doesn't let any app replace the system notification shade, quick settings or lock screen without root. The signal feed is an alternative you open from the home screen.
- Some phone makers limit full-screen gesture navigation or the recents animation for third-party launchers. Not yet tested on every Vivo firmware; 3-button navigation always works.
- Widgets from other apps keep their own design.
- Tap-to-place editing, not drag and drop, in this version.

## Credits and licence

- Code: MIT, see [LICENSE](LICENSE)
- Fonts: [Orbitron](https://github.com/theleagueof/orbitron), [Space Grotesk](https://github.com/floriankarsten/space-grotesk) and [JetBrains Mono](https://github.com/JetBrains/JetBrainsMono), SIL Open Font License 1.1 (licence texts in `app/src/main/assets/fonts/`)
- Design rules adapted from [unslop by @heydamir](https://github.com/heydamir/unslop), CC BY 4.0
- Built by Mohd Amir Khan ([@madmak787](https://github.com/madmak787), [khanamir.me](https://khanamir.me))

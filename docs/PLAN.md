# LIFE.OS Launcher — plan, direction and internal audit

## 1. Goal

A home-screen replacement for Android that changes the whole look of the phone: not stock Android, not an iPhone imitation. Inspired by the LIFE.OS poster: time is non-renewable, build more than you scroll. Primary test device: **Vivo V40** (Funtouch OS 14/15, Android 14/15, 6.78" curved AMOLED, 1260×2800, centre punch-hole).

## 2. Design direction (unslop)

unslop by @heydamir was used as the design rule set. The poster itself is heavy slop (holographic brain, glows, neon borders, uppercase tracked labels, gradient type), so the app keeps its *idea* and *palette*, not its effects.

| | |
|---|---|
| Product | A home screen that shows people how their time is going and gets them to the app they need without browsing |
| Character | exact, terse, instrument-like |
| World | a flight-deck instrument panel at night: graphite metal, hairline engraving, one signal colour |
| Moments | 1. the Lifespan meter (the poster's "time elapsed" bar, made real with your birth date) · 2. the clock face |
| Signature | corner brackets `[ ]` from the LIFE.OS wordmark — marks focus, selection and widget corners, nowhere else |

Rules applied in code (`ui/Theme.kt`):

- 4 dp grid for every margin, padding and gap; list rows 48 dp; dock 64 dp
- one graphite neutral ramp (bg `#0E0F10` → surfaces `#15171A` / `#1C1F22`), three text roles, hairlines = text at 8 %
- one accent, user-selectable, default **signal mint `#3DDCB4`** (the poster colour, kept as brand); used for the life meter fill, selection and the primary action only
- no gradients, glows, blurs, neon borders, pulsing or looping animation; depth from surface steps + hairlines
- type: Space Grotesk 400/500 for the interface, JetBrains Mono for figures/meta, tabular numbers, sentence case. The wordmark "LIFE.OS" is the only uppercase string (brand)
- line icons drawn in code, one 1.5 dp stroke, text-role colour
- motion: one easing `cubic-bezier(0.22,1,0.36,1)`, 160 ms feedback / 240 ms enter; transform + alpha only
- no fake data: every widget shows real device data or data you entered

Conflict noted: the poster uses uppercase tracked labels throughout. unslop says sentence case; the launcher follows unslop and keeps uppercase only in the wordmark.

## 3. Architecture decisions

| Decision | Why |
|---|---|
| Kotlin, **Android framework only, zero third-party libraries** (no AndroidX, no Compose) | Smallest attack surface; every line auditable; APK ~1 MB; nothing to phone home. Also builds without any Maven dependency except the Gradle plugin |
| Custom `View`s drawn on `Canvas` | Full control of the instrument look; no XML layouts, so the UI can't fall back to stock Android widgets |
| **No `INTERNET` permission** | The app physically cannot send data anywhere. Verifiable in the manifest and in Settings → Apps → permissions |
| No `QUERY_ALL_PACKAGES` | App list comes from `LauncherApps` + `<queries>` intents, the way Google requires |
| No Accessibility service | Accessibility can read the screen; a launcher doesn't need it. Means no "double-tap to lock" (documented) |
| Settings in `SharedPreferences` as JSON, backup via Storage Access Framework | No storage permission; you choose the backup file |
| `minSdk 29` (Android 10), `targetSdk 35` | Covers the V40 and most phones from 2019 on; current target avoids the "built for an older version of Android" install warning |

### Modules (packages)

```
app/src/main/java/me/khanamir/lifeos/
  LauncherActivity        home screen host, gestures, overlays, AppWidgetHost
  SettingsActivity        "Config" — all customisation screens
  data/  Prefs, LayoutStore, AppRepository, IconPackManager, Backup
  ui/    Theme, Fonts, Icons (line icons), Brackets, Motion, components
  home/  PagedView, CellGrid, Dock, HudHeader, EditController
  drawer/  DrawerView (index + command line), CommandParser
  feed/  SignalFeedView, NotificationService, MediaCard, QuickTiles
  widgets/ LifespanWidget, ClockWidget, CyclesWidget, FocusWidget,
           DirectivesWidget, StreakGridWidget, TelemetryWidget,
           ScrollMeterWidget, PrinciplesWidget, MonthWidget, HostedWidget
  vault/  VaultGate (BiometricPrompt / device PIN)
```

## 4. Feature list (v1.0)

**Home**
- 1–7 pages, grid 3–6 columns × 4–8 rows, per-page layout
- dock of 0–6 apps
- HUD header: wordmark, date, battery, optional
- edit mode (long-press empty space): add widget, move/resize/remove items by tap-to-place, page add/remove
- system status bar: shown, dimmed or hidden (immersive)
- display-cutout and curved-edge safe insets (V40 punch-hole + 3D curve)

**Gestures** (each assignable): swipe up, swipe down, double-tap, two-finger swipe down → open index / open signal feed / expand system shade / open config / open vault / start focus session / nothing

**Index (app drawer) + command line**
- list or grid, A–Z with section letters, most-used first option
- type-to-filter with fuzzy match (initials: `wa` → WhatsApp); Enter launches the top hit
- commands: `:settings`, `:wifi`, `:bt`, `:battery`, `:display`, `:sound`, `:dnd`, `:vault`, `:focus 50`, `:theme`, `:config`, `?query` (web search through your browser — the launcher itself has no internet)
- per-app: app info, uninstall, hide, rename, pin to home/dock, app shortcuts (Android 7.1+ static/dynamic shortcuts)
- work-profile apps shown with a badge

**Icons**
- styles: Original · Mono (Android 13 themed icon layer, else desaturated + tinted) · Framed (icon in hairline square with corner ticks) · Glyph (two-letter code in a frame, no artwork)
- icon packs (ADW/Nova `appfilter.xml` format: thousands of packs on Play)
- size 40–64 dp, labels on/off, per-app rename
- notification counts on icons

**Signal feed (notification centre)**
- full-screen panel (swipe down by default) listing notifications grouped by app, newest first
- tap to open, ✕ to dismiss, clear all, per-app mute in the feed
- media card for whatever is playing (play/pause/skip) via MediaSession
- quick tiles that need no special permission: torch, internet panel, volume panel, Wi-Fi, Bluetooth, DND, battery saver settings
- honest limit: Android does not let any app replace the system notification shade; the feed is an alternative you open from the home screen

**Widgets — built in (instrument style, all offline)**
| Widget | What it shows | Data source |
|---|---|---|
| Lifespan | % of life elapsed, weeks lived / remaining, segmented bar | your birth date + horizon (default 80 y), stored only on phone |
| Clock | large tabular time, date, ISO week, day of year | system clock |
| Cycles | day / week / month / year progress bars | system clock |
| Focus | deep-work timer 25 / 50 / 90 min, sessions today, streak | local |
| Directives | three things for today, resets at midnight, done count | local |
| Streak grid | 18-week contribution grid for one habit, tap to log today | local |
| Telemetry | battery, temperature, charge state, RAM free, storage free, uptime | system APIs, no permission |
| Scroll meter | minutes today in apps you mark as "scroll" vs "build", vs yesterday | Usage access (optional) |
| Principles | one line per day from your list (seeded with the poster's six) | local |
| Month | month grid, today bracketed | system clock |
| Any Android widget | hosted via AppWidgetHost | the providing app |

**Config**: accent (mint, amber, ice, signal red, paper), background (graphite or your wallpaper with 0–90 % dim), interface font (Space Grotesk / JetBrains Mono / system), icon style/pack/size, grid, dock, gestures, header, status bar, drawer layout/sort, hidden apps, lifespan inputs, scroll/build app lists, permissions dashboard, backup/restore, reset, about + licences.

**Vault**: hidden apps open only after fingerprint/face or the phone PIN (`BiometricPrompt`).

## 5. Permissions (complete list)

| Permission | Type | Used for | If you refuse |
|---|---|---|---|
| `EXPAND_STATUS_BAR` | normal (auto) | gesture "expand system shade" | — |
| `REQUEST_DELETE_PACKAGES` | normal (auto) | "Uninstall" in app menu opens the system uninstall dialog | — |
| `USE_BIOMETRIC` | normal (auto) | vault unlock | — |
| `VIBRATE` | normal (auto) | haptic tick on long-press, focus session end | — |
| `BIND_APPWIDGET` | asked per widget by the system | placing third-party widgets | built-in widgets still work |
| Notification access | special, optional | signal feed, icon counts, media card | feed shows a "grant" row; everything else works |
| Usage access (`PACKAGE_USAGE_STATS`) | special, optional | scroll meter widget, "most used" sort | those two features show "grant" |
| Home role | system dialog | becoming the default home app | you can still open it as an app |

**Not requested, by design:** INTERNET, location, contacts, SMS, phone, camera, microphone, storage, accessibility, device admin, overlay, QUERY_ALL_PACKAGES, exact alarms, foreground service.

## 6. Build and release

- GitHub Actions on every tag `v*`: JDK 17 → Gradle → `assembleRelease` → v2+v3 APK signature with your release key (repo secrets) → GitHub Release with the APK and its SHA-256
- without secrets the workflow still builds a debug-signed APK as a CI artifact, and says so
- R8 minify off (keeps the build reproducible and the bytecode readable for audits)

## 7. Internal audit (risks found and decisions)

| # | Risk | Decision |
|---|---|---|
| 1 | "Install with no warnings" can't be guaranteed: Android always asks you to allow installs from the browser/file manager; Play Protect may offer to scan an unknown app | Minimise triggers (current targetSdk, no sensitive permissions, no accessibility, stable signing key). Document the exact screens. Offer Play Protect scan as a good thing |
| 2 | Google developer verification goes worldwide from **January 2027**; unregistered apps then need the advanced flow or ADB | README section with options: register the package as a verified developer (free limited-distribution account exists) or use ADB / the advanced flow |
| 3 | Vivo firmware may restrict full-screen gestures or recents animation with third-party launchers | Documented as untested; recommend testing gestures after switching; can fall back to 3-button navigation |
| 4 | Vivo iManager may freeze the notification listener | Settings → Battery → background power consumption → allow for LIFE.OS (documented) |
| 5 | Curved screen edges swallow touches | 24 dp side margins, no edge controls |
| 6 | Workspace can't reach Google Maven, so no local APK build here | Zero-dependency design; type-checked locally against the Android 35 SDK stubs with kotlinc 2.0.21; full build happens in CI |
| 7 | Reading notifications is sensitive | Data held in memory only, never written to disk, never leaves the device (no INTERNET); listener can be revoked any time |
| 8 | Birth date is personal | stored only in app-private prefs; excluded from Android cloud backup (`allowBackup=false`); export only by you |
| 9 | Replacing the system notification shade / lock screen / quick settings is impossible without root | Out of scope, stated plainly |
| 10 | iPhone-look avoided | no rounded-square icon grid by default, no dock blur, no widgets-as-bubbles; framed icons + instrument panels instead |

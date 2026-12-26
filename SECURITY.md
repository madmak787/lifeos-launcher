# Security

## Reporting a vulnerability

Please open a private report through **Security → Report a vulnerability** on this repository (GitHub private vulnerability reporting). Don't file public issues for security problems. Expect a first reply within 7 days.

## What the app can and can't do

| Can | Can't |
|---|---|
| List launchable apps through `LauncherApps` | Use the network in the offline build (no `INTERNET` permission) |
| Fetch public news lists from dev.to, hn.algolia.com, api.github.com, lobste.rs and www.reddit.com, trends from trends.google.com and en.wikipedia.org, and job lists from remotive.com, remoteok.com, jobicy.com, himalayas.app and www.arbeitnow.com (standard build, feed only, HTTPS) | Fetch lists from any other host: the list code rejects every other host |
| Media: show one browser tab you control (starts on YouTube), stream the radio station or song you pick, fetch station lists from radio-browser.info, songs from api.jamendo.com (with your key) and lyrics from lrclib.net or api.lrcmux.dev | Browse or play anything you didn't open; send your music history anywhere |
| Load a story you tap: its images, and for linked articles the article's own page in an in-app view (HTTPS only, cookies off, no file access, cleared on close) | Load anything in the background, or keep cookies, storage or history from those pages |
| Read your call log and contacts, place and answer calls, **only** when LIFE.OS is your phone app | Read notifications, SMS, files, photos or the camera |
| Caller screen clips, **only** on LIFE.OS Phone's own call screen (no overlay) | Record calls, or send anything about calls anywhere: the number is used only to pick the name and clip, in memory |
| Read app usage time, **only** after you enable usage access | See your screen or other apps' content: no accessibility service |
| Ask Android to show the uninstall dialog | Uninstall anything without your confirmation |
| Host widgets you choose, and offer its own Clock and Glance widgets to any home or lock screen | Read what other widgets show |
| Draw a live wallpaper while it's on screen, reading the motion sensor only then (Pulse also uses the sound visualizer if you allowed "Real music bars") | Run the wallpaper, sensor or visualizer while the wallpaper isn't visible |
| Run in the background only for what you turned on: the music player (while playing), hourly weather and speed updates (while those widgets are placed), job alerts and the weekly backup | Anything else in the background |
| — | Accessibility service, notification access, SMS, display over other apps or device admin: none are declared, and CI fails any build that has them |

## No sensitive access (v2.73)
Banking and UPI apps refuse to run while a sideloaded app holds an accessibility service or can draw over other apps, and Play Protect blocks installing sideloaded apps that declare SMS, accessibility or notification-listener access. LIFE.OS declares none of these, nor device admin, app installs, VPN, screen capture, autofill or an all-apps query. CI reads each APK's manifest with `aapt2 dump xmltree` and fails the build if any appears.

## Verifying a download

Each release lists:

- the SHA-256 of the APK (`SHA256SUMS.txt`)
- the SHA-256 of the signing certificate
- the permissions in each build, dumped by `aapt2` (the offline build fails CI if INTERNET appears; the standard build fails if it adds anything other than INTERNET)

Check on a computer:

```bash
sha256sum LifeOS-Launcher.apk
apksigner verify --print-certs LifeOS-Launcher.apk   # from Android build-tools
aapt2 dump permissions LifeOS-Launcher.apk
```

Every future version is signed with the same certificate. If an update ever shows a different certificate digest, don't install it.

## Supply chain

- No third-party libraries. The only build inputs are the Android Gradle Plugin, the Kotlin Gradle plugin and the Kotlin standard library.
- `gradle-wrapper.jar` is validated against Gradle's published checksums on every CI run.
- Releases are built only by `.github/workflows/build.yml` from a tagged commit; the signing key lives in repository secrets, never in the repository.
- R8 minification is off so the shipped bytecode can be compared against this source.

## Reel counter (v2.71, removed in v2.73)

The Reel counter is an accessibility service you switch on yourself in Android's Accessibility settings. It is limited to short-video apps (Instagram, YouTube, Facebook, Snapchat, Moj, Josh, Mitron, TikTok) and listens only to scroll and screen-change events. From each scroll it takes the scrolling view's size and position number to tell a swipe to the next full-screen video; it reads no text, messages, names or images, performs no actions, and sends nothing anywhere. Counts per day and app stay in LIFE.OS's private settings (last 60 days). Turn it off in Accessibility settings at any time.

## Caller names from caller ID apps (v2.66)

With notification access already granted, LIFE.OS reads the title and text of notifications from known caller ID apps only (Truecaller, Whoscall, Hiya, CallApp) to keep the name they gave an unknown number. Stored on the phone in LIFE.OS's private settings (newest 500), never sent anywhere; off with Settings → Phone → Names from Truecaller.

## Battery buddy overlay (v2.64)

"Buddy over all apps" uses Display over other apps for one small, untouchable window in the status-bar row. It shows only the character picture, never reads the screen or other apps, and takes no touches. Turning it off (or picking no buddy) removes the window.

## Security review (v2.58.1)

A full pass over the manifest, receivers, PendingIntents, WebViews, network and storage:
- **Fake incoming calls blocked**: the call-state receiver must stay open to Android's broadcast, so another app could send a fake "ringing" and make LIFE.OS show a caller screen. It now acts only when the phone itself reports a ringing call.
- **Checked and fine**: every PendingIntent is immutable; network is HTTPS only with system certificate authorities only (no user-added CAs) and no cleartext; both WebViews block file and content access (the browser also blocks mixed content); no cloud backup or device-to-device transfer of any data; intruder photos stay in the app's private storage; the phone app answers only DIAL from other apps (it never places a call for another app); the call-action receiver is not exported; the screen saver, wallpaper, call screening and device-admin services can only be bound by the system.

## AI wallpaper microphone (v2.53)
The AI live wallpaper listens through the microphone only while it's on screen, to make it react to voices. Each
32 ms of sound is filtered to the voice band, turned into a loudness number in memory and thrown away: nothing is
recorded, saved or sent anywhere, and no camera is used by the wallpaper. "Voice detected", "Capturing face" and the
REC timer it shows are on-screen effects only. Android shows its green microphone dot while it listens.

## Intruder photo (v2.53, removed in v2.73)
Off unless you turn it on in Settings, Screen lock. It needs the camera permission and the device admin's
watch-login policy, which tells LIFE.OS that a wrong PIN, pattern or password was entered (Android doesn't report
failed fingerprint or face attempts). After a wrong attempt LIFE.OS opens an invisible screen over the lock screen
for about a second and takes one front-camera photo (at most one every 20 seconds). It's saved only in LIFE.OS's
private app storage. The next time you unlock and come to the home screen it's shown to you with Delete, which
removes it at once, or Keep. Photos are never uploaded, shared or put in backups (backups are off).

## Microphone for room music (v2.16)
With "Dance to music in the room" on and the microphone permission granted, the music visualizer reads the
microphone only while its screen is showing and the phone itself plays nothing. Each 46 ms frame is turned into
48 loudness levels in memory and thrown away. Nothing is recorded, written to storage or sent. Android shows
its green microphone dot while this runs. Turn it off in Settings, Music visualizer.

## Lyrics on the visualizer
The title and artist of the playing song are sent to lrclib.net (and, if it has nothing, api.lrcmux.dev) to fetch synced lyrics (standard build only),
the same lookup the player's lyrics already use. Off switch: Settings, Music visualizer, Lyrics.

## Utility widgets (v2.17, standard build)
These requests happen only while the matching tile is on your home screen (background jobs stop three days after it was last shown):
- **api.open-meteo.com** and **air-quality-api.open-meteo.com**: the latitude and longitude of the city you typed, once an hour.
- **geocoding-api.open-meteo.com**: the city name you type, when you search for it.
- **speed.cloudflare.com**: test downloads and uploads of random bytes (about 3 to 40 MB per test), every 2 hours by default, Wi-Fi only unless you allow mobile data. No identifiers are sent.
No location permission is used. Results are kept in the app's private storage. Today's data usage on the Network meter comes from Android's own counters through usage access, which LIFE.OS already asks for screen time.

## Suggestions and job alerts (v2.18)
- Suggestions use a launch log kept in the app's private storage (package name, time, the app opened just before, headphones yes/no; last 800 launches) and, with usage access, Android's own usage events from the last 21 days, read on the phone. Nothing is uploaded. Settings → Recent apps → Forget learned habits deletes the log.
- Job alerts, when you turn them on, fetch the same public job boards Discover uses (remotive.com, remoteok.com, jobicy.com, himalayas.app, arbeitnow.com, hn.algolia.com) in a background job every 3 hours, and post at most one notification a day. Matching runs on the phone. They need the notification permission.

## Weekly backup (v2.19)
Off until you pick a file. LIFE.OS keeps a lasting permission to that one file only (Android's Storage Access Framework; no storage permission) and rewrites it about once a week. If you pick a file in Google Drive or another cloud app, that app uploads it under your account; LIFE.OS itself sends nothing. The file contains your settings, layout, notes text, job tracker, player history and launch log in plain JSON, so keep it somewhere private. Turning it off releases the permission.

## Radi page (v2.22)
Uses the accelerometer, which needs no permission, only while the Radi page is on screen: for the tilt parallax and to notice a shake. It checks whether music is playing (the same check the visualizer uses) so Radi can dance. Visit count and last visit time are kept in the app's own storage. Nothing is sent anywhere.

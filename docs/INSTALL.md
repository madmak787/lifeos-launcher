# Installing LIFE.OS

Written against a Vivo V40 (Funtouch OS 14/15, Android 14/15). Other phones follow the same steps; menu names differ slightly.

## 1. Download

Open this link on the phone: <https://github.com/madmak787/lifeos-launcher/releases/latest/download/LifeOS-Launcher.apk>

Prefer no internet permission at all? Use the offline build instead (no news feed): <https://github.com/madmak787/lifeos-launcher/releases/latest/download/LifeOS-Launcher-Offline.apk>. Both are signed with the same key.

Chrome may say the file type can be harmful. Choose **Download anyway** — that message appears for every APK.

## 2. Allow the install

Tap the finished download. Android shows **"For your security, your phone currently isn't allowed to install unknown apps from this source"**.

1. Tap **Settings**.
2. Turn on **Allow from this source** for Chrome (or your file manager).
3. Go back and tap **Install**.

You can turn that switch off again after installing. It only lets that one app (Chrome) hand APKs to the installer.

Vivo phones may first show their own installation check. Continue through it.

## 3. Google Play Protect

Because the app isn't from the Play Store, Play Protect may:

- offer to **scan** the app — accept; the scan sends the app to Google for checking, which is a good thing for an APK from the internet
- warn that the developer is **unknown** — tap **More details → Install anyway**

What keeps warnings to a minimum: the app targets the current Android version, requests no sensitive permissions, has no accessibility service, and is always signed with the same key.

## 4. Make it your home screen

Open **LIFE.OS**. The first screen offers **Set as home** — tap it and choose LIFE.OS in Android's dialog.

If you skipped it: open LIFE.OS → long-press empty space → **Config** → **Default home app**. Or Android Settings → Apps → Default apps → Home app (the name differs between Funtouch OS and OriginOS versions).

## 5. Optional access

Config → **Privacy and permissions**:

- **Notification access** → turns on the signal feed, icon counts and media card.
  On Android 13 and later, if the switch is greyed out: Android Settings → Apps → LIFE.OS → ⋮ (top right) → **Allow restricted settings**, then try again.
- **Usage access** → turns on the scroll meter widget and most-used sorting.

## 6. Vivo battery manager

If the signal feed stops updating after a while: Settings → Battery → Background power consumption management → LIFE.OS → allow. Also lock LIFE.OS in recents if your firmware offers it.

## Gesture navigation on Vivo

Some firmware limits full-screen gestures or the recents animation for any third-party launcher. If swipe-home or recents behaves oddly, switch to 3-button navigation in Settings → System navigation.

## Going back

Android Settings → Apps → Default apps → Home app → pick your previous launcher. Uninstall LIFE.OS like any app; it leaves nothing behind.

## From 2027: developer verification

Google is rolling out Android developer verification to all countries from January 2027. Apps from developers who haven't registered will then need Android's advanced sideloading flow or a computer:

```bash
adb install LifeOS-Launcher.apk
```

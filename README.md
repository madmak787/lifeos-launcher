# LIFE.OS Launcher

A fast, private home screen for Android that takes the best ideas from Nova, Niagara, Smart Launcher, Lawnchair, Kvaesitso and Action Launcher, without ads, accounts or trackers.

**Download (ready-made APKs, no building needed):** **[LIFE.OS](https://github.com/madmak787/lifeos-launcher/releases/latest/download/LifeOS-Launcher.apk)** · **[Offline build](https://github.com/madmak787/lifeos-launcher/releases/latest/download/LifeOS-Launcher-Offline.apk)** · Android 10+ · about 16 MB · [all releases](https://github.com/madmak787/lifeos-launcher/releases)

| Build | Internet | News feed |
|---|---|---|
| [`LifeOS-Launcher.apk`](https://github.com/madmak787/lifeos-launcher/releases/latest/download/LifeOS-Launcher.apk) | Yes, for the news feed only, and only to dev.to, Hacker News, GitHub and Lobsters | Yes |
| [`LifeOS-Launcher-Offline.apk`](https://github.com/madmak787/lifeos-launcher/releases/latest/download/LifeOS-Launcher-Offline.apk) | No internet permission at all | No |

Both are signed with the same key; install either and switch any time.

How the features were chosen: [docs/LAUNCHER-RESEARCH.md](docs/LAUNCHER-RESEARCH.md). Design rules: [docs/DESIGN.md](docs/DESIGN.md).

## Screenshots

Taken on a vivo V40 (Android 16). A few private details are blurred.

**Home, widgets and buddies**

<table><tr>
<td width="33%" valign="top"><img src="docs/screenshots/home-widgets.jpg" alt="Widgets: time gone, lifespan, screen time, quote, network, memory" width="260"><br><sub>Widgets: time gone, lifespan, screen time, quote, network, memory</sub></td>
<td width="33%" valign="top"><img src="docs/screenshots/control-centre-buddies.jpg" alt="Control centre with the little buddies" width="260"><br><sub>Control centre with the little buddies</sub></td>
<td width="33%" valign="top"><img src="docs/screenshots/control-centre.jpg" alt="Control centre: tiles, brightness, volume" width="260"><br><sub>Control centre: tiles, brightness, volume</sub></td>
</tr></table>

**Search and apps**

<table><tr>
<td width="33%" valign="top"><img src="docs/screenshots/search-elsewhere.jpg" alt="Search, with "Search elsewhere" for the web, Play Store and your apps" width="260"><br><sub>Search, with "Search elsewhere" for the web, Play Store and your apps</sub></td>
<td width="33%" valign="top"><img src="docs/screenshots/app-drawer-suggested.jpg" alt="App drawer: categories, A–Z rail, suggestions for this time of day" width="260"><br><sub>App drawer: categories, A–Z rail, suggestions for this time of day</sub></td>
<td width="33%" valign="top"><img src="docs/screenshots/app-library.jpg" alt="App Library: folders sorted on the phone" width="260"><br><sub>App Library: folders sorted on the phone</sub></td>
</tr></table>

**Music and calls**

<table><tr>
<td width="33%" valign="top"><img src="docs/screenshots/music-india-fm.jpg" alt="India FM: Mirchi, Red, Big, Fever and more" width="260"><br><sub>India FM: Mirchi, Red, Big, Fever and more</sub></td>
<td width="33%" valign="top"><img src="docs/screenshots/music-snake.jpg" alt="Music screen: snake visualizer, DJ lights, player bar" width="260"><br><sub>Music screen: snake visualizer, DJ lights, player bar</sub></td>
<td width="33%" valign="top"><img src="docs/screenshots/caller-screen.jpg" alt="Caller screen with a dancing clip (preview)" width="260"><br><sub>Caller screen with a dancing clip (preview)</sub></td>
</tr></table>

**Play**

<table><tr>
<td width="33%" valign="top"><img src="docs/screenshots/games-arrows.jpg" alt="Arrows puzzle" width="260"><br><sub>Arrows puzzle</sub></td>
<td width="33%" valign="top"><img src="docs/screenshots/games-car-race.jpg" alt="Car race" width="260"><br><sub>Car race</sub></td>
<td width="33%" valign="top"><img src="docs/screenshots/characters.jpg" alt="Characters page: Robo, Fennec, Knight and Mage together (preview)" width="260"><br><sub>Characters: up to four together (preview)</sub></td>
</tr></table>

**Feeds**

<table><tr>
<td width="33%" valign="top"><img src="docs/screenshots/feed-discover.jpg" alt="Discover: dev.to, Hacker News, GitHub, Lobsters" width="260"><br><sub>Discover: dev.to, Hacker News, GitHub, Lobsters</sub></td>
<td width="33%" valign="top"><img src="docs/screenshots/feed-trending.jpg" alt="Trending: hashtags, people, rising repos" width="260"><br><sub>Trending: hashtags, people, rising repos</sub></td>
<td width="33%" valign="top"><img src="docs/screenshots/feed-jobs.jpg" alt="Jobs: today's best matches, remote and Gulf" width="260"><br><sub>Jobs: today's best matches, remote and Gulf</sub></td>
</tr></table>


---

## Home screen

Three styles, switchable any time (long-press empty space → Home layout):

- **Grid** (Nova / Pixel): pages, grid from 4×5 to 6×8, dock of 0–7 icons with optional background, search bar, page transitions (slide, depth, fade), infinite scroll.
- **List** (Niagara): favourites as large labels, the latest notification under each, a media card, and a **wave alphabet** on the right edge that bends toward your thumb and reaches every app one-handed.
- **Minimal** (Olauncher): the list without icons, for fewer distractions.

Editing in grid mode:
- Long-press an icon for its app shortcuts and actions; **keep holding and move to drag** it.
- **Drop an app onto another app to make a folder**; drop onto a folder to add to it.
- While dragging, a bar at the top offers **Remove**, **App info** and **Uninstall**; hover at a screen edge to change page (a new page appears past the last one).
- **Resize widgets** with handles.
- **Lock layout** (Nova's "lock desktop"): nothing can be moved, added, removed or resized; unlocking can require fingerprint or PIN.
- **Organise into folders**: one tap groups apps not yet on your home screen into category folders on a new page (with undo).
- Optional: add newly installed apps to home automatically.

### Install websites and add shortcuts from other apps (v2.75)
- **Chrome's "Install app" and "Add to Home screen" now work.** Android tells apps whether the home screen accepts new icons, and LIFE.OS never said yes, so Chrome left both out of its menu.
- Any app can now offer an icon: a website, a chat, a contact, a file. A small sheet shows the icon and name, and **nothing is added until you tap Add**.
- The icon goes to the first free spot on your grid home. Drag it anywhere, including the dock; long-press to remove it. It can't go into a folder.
- Installed web apps are listed in the app drawer like any app. If you require unlock for an app, its shortcuts ask too.
- No new permission: this is Android's own home-screen feature.

### Fix: equalizer crashed in the Studio look (v2.77.1)
Opening the equalizer with the Studio look chosen crashed at once: it set the status-bar icon colour before the screen existed. Fixed.

### Equalizer looks, sing along, volume to 200%, and recents per day (v2.77)
- **Equalizer looks**: tap **Look** to switch the whole equalizer between **Classic** (curve and every setting) and **Studio** (a soft dark console with glowing Low, Mid, High and All faders, ringed Bass, Surround and Master knobs, and an output card). Your sound stays the same when you switch. More looks can be added.
- **Volume up to 200%**: **Volume** (Classic) or **Master** (Studio) goes from 0 to 200% in 0.5% steps; 100% is the phone's own level, 200% is twice the amplitude (+6 dB). Passing 100% gives a buzz and a warning, and a limiter stops peaks from crackling. Works on LIFE.OS music and music apps using LIFE.OS as their equalizer.
- **Sing along**: **Vocals only** keeps the singer, **Music only** removes the singer (karaoke), with the song's lyrics filling in line by line as they're sung. LIFE.OS separates the centre of the stereo mix in real time (no AI model, nothing uploaded), so instruments mixed in the centre can stay with the voice, and mono songs don't separate. On LIFE.OS music, not radio.
- **Recents by person** now counts each day on its own: "Tauheed (12)" under Today is today's calls only.

### Equalizer, and recents grouped by person (v2.76)
**Equalizer** (Music screen, the Snake chip's row, or Settings → Equalizer):
- A true **ten-band** equalizer (31 Hz to 16 kHz) you drag on a curve, in half-dB steps. Double-tap a point to set it back to 0.
- **Preamp**, **bass boost**, **surround** (virtualizer), **loudness**, **reverb** (rooms, halls, plate) and left/right **balance**. A limiter and automatic headroom keep boosts from clipping.
- **18 built-in presets**: Flat, Bass boost, Deep bass, Less bass, Treble boost, Vocal, Podcast and speech, Pop, Rock, Hip-hop, Electronic, Bollywood, Jazz, Classical, Acoustic, Late night, Small speaker, Surround.
- **Your own presets, as many as you like**: save, update, rename, delete (long-press a preset).
- **A preset per output**: phone speaker, wired or USB, and each Bluetooth device by name. LIFE.OS switches when it connects.
- Works on LIFE.OS's own music always. For Spotify, YouTube Music and most players, choose **Equalizer** in that app's settings and pick LIFE.OS: it then works on that app's sound. An "All music on the phone" switch tries every app, where the phone allows it.
- Needs no special permission.

**Recents** in Life Call:
- **Group recents** (⋮ menu): **By day** (as before), **By person** (one row per person each day, newest on top, with that day's count, missed calls and talk time) or **Every call** (each call with its length). Tap any row for the full history.
- **SIM 1 / SIM 2** chips on dual-SIM phones.

### Call history by date, and time between calls (v2.74)
In Life Call:
- **Search by date**: type a date in search, like `23 dec`, `23/12`, `23-12-2025`, `yesterday`, `monday`, `this week`, `last month` or `december`. That day's calls show, with a row that opens them in Recents.
- **Date chip** in Recents: Today, Yesterday, This week, Last week, This month, Last month, any day, or a range from one day to another. It reads the whole call log, not only recent calls, and shows a summary: calls, missed, talk time. Tap the chip again to clear it.
- **To call back** chip: missed calls from people you haven't called or talked to since.
- **A number's history** now lists every call by day, each with the **time since the call before it** ("2 h 14 min after the previous call"), and for missed calls **how long until you returned it**, or "not returned yet". Above the list, a summary: total calls since the first one, in, out and missed, total, longest and average talk time, how often you usually talk and at what time of day, how long since the last call, and missed calls still waiting. Shows 15 calls, then 100 more at a time. **Copy history** copies it as text.

### No sensitive permissions, so banking and UPI apps keep working (v2.73)
v2.71's reel counter used an accessibility service, and with it switched on banking and UPI apps refused to open. LIFE.OS now leaves out **everything** that banking apps check for and that Google Play Protect blocks in sideloaded apps:
- **Accessibility service**: the reel counter (and its Planner card) is removed.
- **SMS** (READ_SMS, RECEIVE_SMS, SEND_SMS, MMS): Life Text and the separate Messages build are removed. Use your phone's own messages app.
- **Notification access**: the notification list in Control Center, icon badges, previews in list home, music controls for other apps' music, and caller names read from Truecaller's notifications are removed. Android's own shade shows notifications; Control Center's card opens it. LIFE.OS's own music player still has full controls.
- **Display over other apps**: the battery buddy over all apps and the caller screen over another phone app are removed. The caller clips still play when LIFE.OS is your phone app (that's a normal Android role, not an overlay).
- **Device admin**: gesture lock, Lock + snake and the intruder photo are removed (so the camera permission is gone too). The Lock gesture and tile now open the dark standby screen.

CI fails any build whose manifest contains any of these, plus app installs, VPN, screen capture, autofill and all-apps queries. What's left needs no special access beyond optional usage access, and LIFE.OS as your phone app (Android's own role).

If you turned anything on before: **Settings → Accessibility → LIFE.OS Reel counter → Off**, and **App info → Display over other apps → Off**. Updating also removes them, since the app no longer declares them.

### Standard downloads install from a browser again (v2.72.1)
v2.71 put the reel counter's accessibility service into every build, and Play Protect in India blocks browser installs of any app with one. The counter now ships only in **LifeOS-Launcher-Messages.apk** (with Life Text), so the standard and offline downloads install with Play Protect on, as before. The Planner's Reels card says so when the counter isn't in the build. CI now reads each manifest, not only its permission list, so this can't slip through again.


### Rain wallpaper, rebuilt with twelve rules of real rain (v2.72)

The Rain live wallpaper is now a rainy café street seen through a misted window:
- **Overcast light**: a soft, shadowless night sky over lit buildings.
- **Warm light inside**: the café window glows warm (about 2,400 K) with people at the counter, and spills onto the street.
- **Wet cloth**: a heavy, darker red awning; **drip timing**: drops gather on its edge, grow, and fall about every 0.8 s.
- **Backlit rain**: falling streaks show brightly only in front of the lamp, the café and the neon sign, faint elsewhere.
- **Wet darkening** and **stretched reflections**: the street is dark with a sheen, and every light is smeared down it, shimmering.
- **Puddles** that are flatter and darker, with **ripples** spreading where drops land, and **splash crowns** where they hit the street.
- **Condensation**: mist over the glass that slowly comes back; **droplet trails**: running drops (steered by tilt) clear thin paths through it; **touch the home screen to wipe the glass** with your finger.
- A flickering neon cup sign with steam (an original sign).

### Reel counter (v2.71)

- **Counts the reels you scroll** in Instagram Reels, YouTube Shorts, Facebook, Snapchat, Moj, Josh, Mitron and TikTok: each swipe to the next full-screen video counts once (quick double swipes count once, going back doesn't count).
- **Floating counter**: while you're in one of those apps, a small pill at the top shows today's count next to the **reel brain**, an original LIFE.OS character that wilts as you scroll: bright and smiling when fresh, half-shut eyes when foggy, droopy lids and eye bags when tired, a frown, a sweat drop and a wobble when fried. The number bumps on every reel and the pill turns red past your daily limit.
- **Planner → Reels today**: the brain, today's count against your limit, the top apps, and the week as bars with your limit line (red where you went over).
- **Settings in the card**: turn it on in Accessibility (Installed apps → LIFE.OS Reel counter), daily limit (30 to 300), floating counter on or off.
- **Privacy**: it notices only scrolling inside those apps; it reads nothing on screen and keeps counts on the phone (see SECURITY.md).

### A Planner that changes with your day (v2.70)

- **Living view** at the top of the Planner, drawn by LIFE.OS (original art, no images to download), with your greeting and an "N of M done" ring. Everything you finish today adds to it:
  - **Meadow**: the sky follows the clock (dawn peach, day blue, sunset pink, starry night with the moon), clouds drift, a boat bobs on the lake, the house lights up at night, and a flower grows in for each thing done; butterflies come once it's blooming.
  - **Koi pond**: koi swim in loops over shimmering water and a lily pad (some with lotus flowers) floats up for each thing done.
  - **Night sky**: twinkling stars, a shooting star now and then, and each thing done joins a glowing constellation.
  - **Coral reef**: light rays, fish and bubbles, and a coral grows for each thing done.
  - **Winter village**: snow falls, the tree's lights twinkle, and a window lights up for each thing done.
  - Switch views from the bar under it (long-press for the list). It moves only while the Planner is on screen.
- **Habit tiles** with All / To do / Done tabs: colourful tiles with a check, your streak and a flower that opens when done; tap to finish (it pops), long-press to rename, "+ New habit" tile.
- **Levels**: Seedling, Sprout, Bud, Bloom, Meadow… Wildwood, worked out from everything you keep up (habits, books, goal steps, journal lines, good things, sleep and mood), with a progress bar; reaching a new level gets a confetti celebration ("Lovely" to close).
- **Energy and three good things**: drag the energy slider (Drained → Charged) and write three good things from today.
- **Sleep**: drag the moon along the arc to set last night's hours (quarter-hour steps with a tick), see how far from your goal you are, and the week as capsules. Long-press to change the goal.
- **Water**: ice cubes bob on top and bubbles rise as the glass fills.

### Themes change the whole interface (v2.69)

- **Interface styles**: every panel, card, chip, sheet, search bar and text field in LIFE.OS (home search, app drawer, Settings, Notifications, Messages, Phone, News, Music, App Library, the Planner) now takes its shape from the theme, not only its colours:
  - **Soft** (Ember, Cloud): moulded, neumorphic shapes that rise out of the background with a light and a dark edge; buttons raised; text fields and search bars pressed in.
  - **Glass** (Aurora, Sage, Midnight): see-through panels with a fine light rim over the wallpaper; fields clear with a rim; sheets slightly see-through with an edge.
  - **Paper** (Garden, Blush): printed-page panels with hairline borders, **serif headings and big numbers**, and fields that are just an underline (accent while typing).
  - **Flat** (Graphite, Paper, AMOLED, Signal): solid rounded shapes, as before.
- **Settings → Look → Interface style** to mix them: keep "From the theme", or put any style with any theme (Glass on Graphite, Soft on Garden…).
- Shadows are drawn inside each shape with no blur or extra layers, so it costs about the same as flat.

### Peeking battery buddies (v2.68)

- **Peeking buddies** (Settings → Status bar → Battery buddy): a Cat, Bunny, Bear, Frog, Penguin, Ghost, Robot or Fox hides **behind** the battery, its head peeking over the top and its paws resting on the **front** of it. They bob gently and blink, beam with happy eyes and wave a paw while charging, and sink down with a worried look and a sweat drop when the battery is low. Drawn by LIFE.OS itself (original characters, no image files), so they add nothing to the download.
- With **Buddy over all apps**, a peeking buddy sits behind Android's own battery icon in every app (Android's icon covers its lower half; its paws stay hidden there).
- The battery moves down a little when a buddy peeks, so its head fits in the bar; a taller bar (Settings → Status bar → Bar height) gives it more room.

### Messages: read means read (v2.67)

- **Opening a conversation marks it read in LIFE.OS**, even when Android won't let LIFE.OS change the inbox itself (when it isn't the default SMS app, or the phone refuses). LIFE.OS remembers when you last opened each conversation, so badges and the Unread count drop as soon as you've looked, and notifications only list messages you haven't seen.
- **The inbox opens on Unread**: once you've read something it drops out of that view (everything stays under All), and an empty Unread says "All caught up".
- **Mark everything read** works on every phone, and "Mark all read" on the summary card clears all unread when you're on All or Unread.
- Newest first everywhere: a new one-time code always replaces the older one in its notification (from v2.65), and lists and notifications put the latest message last in the conversation and first in the inbox.

### Caller names from Truecaller (v2.66)

- **Names from Truecaller** (Settings → Phone, on by default): when Truecaller (or Whoscall, Hiya, CallApp) names an unknown caller in its notification ("Missed call from Spam Stock Market", a call alert), LIFE.OS ties that name to the number of the call that just happened (or a number in the text) and shows it on the call screen and in call history, marked "via Truecaller" and "Spam" when it says spam. Updates live if the name arrives while it's ringing. LIFE.OS looks nothing up online; it only keeps what your caller ID app already showed you, on this phone. Saved contacts always win.
- **Truecaller pop-up during calls**: Truecaller's own pop-up works with LIFE.OS as the phone app when Truecaller is chosen as Android's "Caller ID & spam app" and may display over other apps; the new row opens Android's default apps screen to choose it.

### Call keypad, lock-screen calls and Messages fixes (v2.65)

- **Call keypad**: a key's tone now plays for as long as you hold it (at least 150 ms), like a normal phone, so phone menus that ignored a quick "#" or "*" now get it. Mute and Speaker sit on the keypad screen too, and it says so if there's no call to send keys to.
- **Incoming calls while locked**: the screen is woken, and if the call screen hasn't come up shortly after (some phones hold back the first start while locked) LIFE.OS opens it again at about 1, 2 and 4.5 seconds while it's still ringing. If calls still hide, Settings → Phone → Calls on the lock screen opens vivo's "Lock screen display" and "Pop-up windows" switches.
- **One-time codes**: a new code replaces the older one in a single notification, showing only the newest code (Copy copies that one), whichever sender it came from. Before, a burst of codes could show an old one on top.
- **Grouping**: a company's service, transactional and plain headers (VM-HDFCBK-S, JD-HDFCBK-T, AX-HDFCBK) are now one conversation; offers (-P) stay separate.
- **Mark as read** from a notification now marks the whole conversation read across all its headers, and clears the code notification too.

### Buddy over all apps and the Wallet card (v2.64)

- **Battery buddy over every app** (Settings → Status bar → Buddy over all apps): your character sits in Android's status-bar row, just left of the battery icon, in every app. Set how far from the right edge it sits so it lines up on your phone. Android doesn't let apps draw on its status bar, so it is a tiny see-through window in that row: touches pass through it, it hides when an app goes full screen, and it moves for a few seconds when the battery changes (plugged in, a new 10%, screen on) and otherwise holds still to save battery. Needs "Display over other apps".
- **Wallet** (Planner): a card-shaped panel with what you've spent this month against your monthly budget (or how much you're over), the last 7 days as bars, and your top kinds of spending. Tap to add an amount and pick what it was for (Food, Travel, Shopping, Bills, Health, Fun, Family, Other), with Undo. On the phone only; not linked to any bank.

### The rest of the motion set and three new Planner cards (v2.63)

- **Liquid heart**: favourites in Music are now a heart that fills with liquid (with a little slosh) when you like a song or station, and drains when you unlike it.
- **Shimmer loading**: News, Jobs and the article reader show shimmering placeholder lines shaped like what's coming, instead of "Loading…".
- **Button to progress**: when News or Jobs can't load, "Try again" turns into a spinner, then a tick or a cross.
- **Menus grow from your finger**: long-press menus open out of the spot you pressed, and their rows arrive one after another.
- **Magnetic buttons**: buttons in sheets lean toward your finger and spring back when you let go.
- **Search expand**: the home search pill stretches up and out as the search opens.
- **Velocity tilt**: Planner cards lean back slightly with the speed you scroll, then settle.
- **Planner, new cards**: a **month calendar** with each day shaded by how many habits you ticked (‹ › to change month), a **life balance wheel** (rate Health, Career, Money, Family, Friends, Growth, Fun and Mind from 1 to 10) and a **vision board** of word tiles for the year.

### Moving controls and a battery buddy (v2.62)

- **Switches that squash**: every on/off row in Settings now has a switch; the knob stretches as it slides and squashes as it lands, and the page updates once it has landed.
- **Hold to confirm** for things that can't be undone: deleting a conversation, clearing call history, resetting folders and resetting the home layout. A fill runs across while you hold and drains back if you let go; a quick tap only tells you to hold.
- **Gliding tabs** in the app drawer (All, New, Social…): one pill slides to the tab you pick, stretching a little as it travels; labels change colour as it passes, and the tab under your finger leans toward it.
- **Battery buddy** (Settings → Status bar, with the LIFE.OS bar): one of your characters stands beside the battery. It rests when the battery is low, waves or livens up while charging, and idles otherwise. It moves only while the home screen is showing.
- **Status bar size**: bar height (26 to 44 dp) and side margins (8 to 24 dp), for rounded screen corners or a bigger buddy.

### Seven new themes and the Planner (v2.61)

- **Themes** (Settings → Look → Theme, each with a one-line description), each with its own accent unless you pick one: **Ember** (soft charcoal and orange, like moulded rubber controls), **Cloud** (pale blue-grey with coral), **Aurora** (night blue with amber), **Garden** (warm cream with leaf green), **Blush** (blush paper with rose, like a magazine planner), **Sage** (grey-green with fresh sage) and **Midnight** (navy with periwinkle). On light themes the accent is deepened until it reads clearly.
- **Looks** for each one (type "look ember", "look garden"… in search, or Settings → Looks): theme, corners, icons, labels, wallpaper dim and living glow set together; "look undo" puts your previous look back.
- **Planner** (new button in Notifications, next to Characters): your day and year on one page, in your theme's colours.
  - **Today's score** ring that counts up: Top 3 done 40, habits 30, water 20, a journal line 10 (parts you haven't set up don't count against you). Tap to set your name for the greeting.
  - **Top 3 today**: the same list as the Today widget; tap to tick, long-press to edit or remove.
  - **Habits** with the last 7 days as dots and "N days in a row"; tap any day to tick it.
  - **Water**: a glass that fills with a gentle wave as you tap; long-press to remove a glass or change the goal.
  - **How do you feel?**: five faces and your last 7 days as small bars.
  - **Your tree**: grows branches and leaves with your habit consistency over the last 30 days.
  - **Savings goal** in rupees with a progress bar; **Reading** with page progress and a shelf of finished books; **One line a day** with your last three lines; **Goals** for the year (tap to add a step); **the year in dots**.
  - Everything is stored on the phone only; nothing leaves it.

### Search box: calculator, converter and commands checked (v2.60)

Every example the search box suggests was tested, and the gaps fixed:
- **Calculator**: "3x4", "15% of 200", "5!" now work; "100 - 18%" gives 82 and "100 + 18%" gives 118 (percent of the number before it, like a shop calculator).
- **Converter**: spelled-out and plural units ("5 kilometers to miles", "1 litre to ml", "1 hour to min", "10 kmph to mph"), feet and inches ("5'10 to cm", "6 feet to cm"), and area (sq ft, sq m, sq yd/gaj, acres, hectares). Answers are rounded to 4 decimals (3.1069 mi, not 3.10685596119).
- **Money** ("100 usd to inr", "50 aed in inr") needs today's rate, so it offers a one-tap web search instead of a made-up number.
- **Timer and alarm**: "timer 2 hours", "timer 1.5h", "timer 1 hour 30 min", "timer 45 seconds", "alarm noon", "alarm midnight".
- **Web search, define and "Search elsewhere"** now open in your default browser; before, they needed the Google app and could do nothing without it.

### Call audio device and lock-screen calls (v2.59)

- **Start calls on** (Settings → Phone): Automatic, Phone earpiece, Speaker, Bluetooth (whichever is connected) or a particular Bluetooth device by name. Life Call calls start there, even with earbuds connected, and you can still switch during the call. Android keeps a call's mic and speaker on the same device (earbuds' mic with earbuds' sound; phone mic with earpiece or speaker), and it doesn't let one app choose devices for other apps' calls (WhatsApp, Teams), so this covers calls made and taken in Life Call.
- **Calls on the lock screen** (Settings → Phone): shows whether Android lets incoming calls fill the screen while locked; tap to allow it (Android 14+), or to open vivo's own permission screen for "Lock screen display" and "Pop-up windows", which vivo keeps off for apps installed outside its store.

### Security review (v2.58.1)

- Another app can no longer fake an incoming call to make LIFE.OS show its caller screen: it now checks with the phone that a call is really ringing. The rest of the review is in SECURITY.md.

### Smaller download, wallpaper smoothness (v2.58)

- **Caller-screen clips re-encoded**: Robot buddy and Purple monster are 1.36 MB smaller in total (3.43 → 2.07 MB) and look the same (99% / 98.5% structural similarity to the old files).
- **Wallpaper smoothness** (Settings → Wallpaper → Smoothness): Smooth (30 frames a second, as before), Balanced (20) or Battery saver (12). The live wallpaper is the biggest steady user of battery while the home screen is showing, so fewer frames save power. On low battery or Android's Battery saver it drops to 12 on its own (with "Calm on low battery" on).

### D-pad handle (v2.57)

- **Handle in the middle of the D-pad**: grab it and drag it up, down, left, right or diagonally and it steers like the D-pad. It leans on a short stem from its socket, its shadow moves with it, a small light shows while it is steering, and it glides back to the centre when you let go. Pressing an arm directly still works, and the handle moves there too.
- **Grips** in landscape are now smooth curved handles that fade in, with no hard line across the sides.

### Handheld player, game rumble and a turn key (v2.56)

The game player is now drawn as a pocket console: the picture sits behind a dark glass bezel (caption stripes, a power light that dims when paused) in a moulded shell with a top seam, the LIFE.OS badge and a speaker grille. Upright it is a tall pocket console; sideways it is a wide one with grips.
- **Shells**: Midnight, Classic, Atomic and Crimson, or **Minimal** for the earlier flat see-through buttons (Menu → Shell, remembered).
- **Buttons that move**: domed A and B (plus Turbo A, Turbo B and A+B) sink when pressed and rise back; the raised D-pad tilts toward the direction you press and has a centre dimple and moulded arrows; slanted rubber Select and Start; Save, Load, Fast and Menu are rubber keys under the screen.
- **Smoother D-pad**: a direction holds a few degrees past its edge, so a thumb near a boundary no longer flickers between two directions; a light tick when the direction changes.
- **Thumb stick** (Menu → Controls): appears where the thumb lands, the knob follows it up to the rim, the base follows if the thumb slides far, and both glide back when you let go. Eight directions with the same hold.
- **Turn key**: a small round key turns the game sideways or upright even with the phone's auto-rotate off (a dot shows the turn is held). Long-press it, or Menu → Screen turn, to follow the phone again.
- **Game rumble** (Menu → Game rumble: light, strong or off): a deep double thud for crashes and explosions, a thud for hits, a click for shots and a tick for jumps, on NES and Game Boy. Old consoles had no rumble, so it is worked out from the sound chip: low, long noise bursts are crashes, short sharp ones are shots, a rising square-wave sweep is a jump. Hits at a steady beat or in fast runs are music drums and are left out. Off during fast forward and while paused.

### Games screen, redesigned (v2.55)

Play now looks like a games screen: an animated arcade backdrop (a striped sun setting over a purple sky, twinkling stars, hills, a neon grid floor running towards you, and original pixel sprites floating up: an alien, a coin, a heart, a slime, a potion, a game pad, a star). It runs only while on screen and holds still when the phone is calming animations.
- **Header**: a back button sits in the header now, so it no longer covers the "Games" title, and the page keeps clear of the status bar whatever its size. Help and **+ Add** are on the right.
- **Continue**: the last game, big, with its screenshot and a Play button.
- **Library**: Recent or A–Z, and a button to switch between **grid** and **list** (remembered). With both NES and Game Boy games, chips filter **All / NES / Game Boy**.
- **Grid**: every thumbnail the same shape so rows line up; two across upright, more on a wider screen. Each shows a console badge (NES red, GB green, GBC purple), the title and Resume / Included / Not played yet.
- **List**: thumbnail, title, where you are ("Resume · 15 hours ago") and a Play button on each row.

### Config, reorganised (v2.54)

Config was one very long page. It now opens on a **search box** and ten categories, most-used first; tap one to see just its settings, and the back arrow (or Back) returns to the list:

1. **Look and wallpaper**: theme, colours, live wallpaper for home and lock screen
2. **Home screen**: layout, icons, gestures, app drawer, recent apps, App Library, rotation
3. **Notifications and Control Center**: status bar, tiles, news feed
4. **Phone and messages**: calling, caller screen and photos, messages, spam
5. **Sounds**: ringtone, notification, alarm and keypad tones
6. **Music and standby**: music visualizer, snake, standby and always-on
7. **Screen lock and privacy**: gesture lock, intruder photo, permissions
8. **Widgets and extras**: widgets, weather, Play and Characters, moments
9. **Wellbeing and memory**: daily limits, focus, tidying memory
10. **Backup and about**: backup and restore, version, help

**Search** finds any setting by its name or description, across every category (typing "wallpaper" shows the wallpaper styles, the lock-screen wallpaper and so on, under their headings). Every setting is still there; links from elsewhere in LIFE.OS that open a particular part of Config go straight to its category.

### AI wallpaper and intruder photo (v2.53)

**AI live wallpaper** (Settings → Live wallpaper → Style or Lock screen → AI). It looks like an assistant that's listening: a glowing orb inside turning segmented rings, a voice line and a level meter that move with the voices around the phone, and "AI ACTIVE · LISTENING" at the bottom. When someone talks it switches to red with "VOICE DETECTED · ANALYSING" and lines like "Voiceprint: unknown"; if they keep talking, a face-scan frame with a sweeping line, "CAPTURING FACE" and a blinking REC timer appear, staying a few seconds after they stop. Set it as the lock-screen style to put off anyone who picks up your phone.
- It's much more sensitive to voices than Pulse is to music: it listens on Android's voice-recognition input, counts only the voice band (300 Hz to 3.4 kHz), and measures against the room's own background noise, which it keeps learning, so a quiet voice a few metres away registers while a steady fan or traffic rumble doesn't.
- Nothing is recorded: each moment of sound becomes a loudness number in memory and is dropped. The scan and REC timer are on-screen effects; the wallpaper uses no camera. It listens only while it's on screen, and Android shows its microphone dot. Choosing it asks for the microphone if needed. If Android keeps the microphone from a wallpaper on your phone, the scene still moves gently, just without reacting.

**Intruder photo** (Settings → Screen lock, off until you turn it on). After a wrong PIN, pattern or password on the lock screen, the front camera quietly takes a photo (no shutter sound; at most one every 20 seconds). The next time you unlock and come to the home screen, LIFE.OS shows "Someone tried to unlock your phone" with the photos, the time and the number of wrong attempts: **Delete** removes them from the phone at once, **Keep** saves them (Settings → Screen lock → Kept intruder photos). Close the sheet without choosing and it's shown again next time.
- Turning it on asks for the camera, then Android's device admin screen to allow the "notice wrong unlock attempts" part (needed again even if gesture lock was already allowed, since this update adds it).
- Android tells apps about wrong PINs, patterns and passwords only, not failed fingerprint or face attempts. To take the photo, LIFE.OS opens an invisible screen over the lock screen for about a second; Android shows its camera dot meanwhile. Photos stay in LIFE.OS's private storage and are never uploaded.

### Play and Characters open from Notifications (v2.52)

Play (games) and Characters are no longer pages after your home pages. Each now has its own button in Notifications, next to Snake: **Play** opens the game shelf and **Characters** opens your characters, instantly, over your wallpaper as before, with a close button (or Back) to return. Both buttons are added to your tiles automatically, right after Snake; move or hide them like any other tile. Games, saves, recent games and the characters you picked are all kept.

Settings → Extra pages (the on/off switches and the order) is gone; in its place, **Play and Characters** has shortcuts to open either screen. The home page dots now count only your home pages.

### Battery: percentage inside, and when it runs out (v2.51)

**Battery icon:** in the Notifications header and on the home status bar, the battery is now filled as far as the charge and has its percentage written inside it. The number is dark where it sits on the fill and light on the empty part, so it reads at any level. The fill turns red at 15% and below, green with a bolt while charging.

**When it runs out:** under the battery in the Notifications header, a line says when it should run out, like "Till ~11:40 PM" (or "Till ~9:30 AM Fri" if it's after midnight), or while charging, "Full ~1:05 AM". Tapping it opens Android's battery usage.

How it's worked out (Android doesn't give apps a battery-life prediction, so LIFE.OS learns one on the phone):
- LIFE.OS notes the battery level each time it changes, with whether the phone was plugged in, for the last two days (a few KB, kept only on the phone). The notification listener notes it too, so the history keeps going while LIFE.OS isn't on screen.
- On battery, it blends how fast the battery has dropped in the **last few hours** of the current stretch off the charger (what you're doing now, 60%) with your **average drain** over every stretch off the charger in the last two days (your usual day, 40%). Heavy use right now brings the time in, but one busy hour doesn't wipe out what a normal day looks like. A quiet stretch (screen off, little drain) moves it out.
- Right after unplugging, before there's anything to measure, it uses your earlier days. With no history at all yet, it uses the power the phone is drawing right now, if the phone reports it.
- While charging, Android's own prediction is used when the phone provides it (it knows the charger); otherwise it's worked out from how fast this charge is going.
- If it's too early to tell, the line simply isn't shown.

### Light card fix (v2.50.1)

The Light card now lists only the lights Android officially reports. On a vivo V40 it had also shown "Back light 2" and "Back light 3", found on cameras the phone hides from apps; they looked switchable but weren't, so their buttons never changed and stayed "On". They're gone from the card (still listed in Light details), and **All off** now works.

**Light details** now shows the values of the maker's own camera settings about flash, ring and colour lights, plus which of them a camera app can set. vivo's Aura light (and its warm-to-cool colour slider in the camera app) works through settings like these rather than Android's light switch, so this list is what's needed to try driving it from LIFE.OS.

### Light controls in Notifications (v2.50)

When the flashlight is on, Notifications shows a **Light** card (in the empty "all caught up" space, or at the top when there are notifications):
- **Every light the phone has**, each with its own On / Off: the flashlight, a front light if there is one, and any other light the phone exposes, including ones on cameras it keeps out of the usual list (some makers put a second light there; a hidden id that's just another lens of the main camera is skipped, since it shares the same flash).
- **Brightness slider** for each light that the phone allows to dim (Android 13 and later), remembered for next time. The quick toggle and gestures turn the flashlight on at your last brightness.
- **All off** turns every light off at once.
- **Light details** lists what the phone tells apps about its lights: each camera, whether it has a light, how many brightness levels, and any maker-specific settings whose names mention a flash, ring, LED or colour temperature. **Copy** puts it on the clipboard.

About the vivo Aura light's colour: Android has no public way for an app to change a flash's colour; vivo controls the Aura light's colour temperature inside its own camera app. If your phone exposes the Aura light as a separate light, it appears in the card with its own switch (and brightness, if offered). If Light details shows a vivo-specific Aura or colour-temperature setting, share it and colour control can be tried in a later version.

### Live calls, alarms and timers in Notifications (v2.49)

Calls, ringing alarms and timers now sit in a **Live now** section at the top of LIFE.OS Notifications, with big buttons, for any app:

| Live item | What you get |
|---|---|
| Incoming call (phone app, WhatsApp, Meet, Teams and others) | Caller and app, big **Decline** and **Answer** buttons |
| Call in progress | Running call time, **Hang up**, and the app's other buttons such as Mute |
| Ringing alarm or "time's up" | The clock app's own buttons, large: **Snooze** beside **Stop** / **Dismiss** |
| Timer or stopwatch | The running time, ticking live, with its own buttons (Pause, Reset, +1 min…) |

Tapping a live card opens the app's own screen for it (the full-screen call or alarm screen when there is one). Focus never holds these back, and they're always first, before conversations and other notifications.

**Live pill on the home status bar:** with LIFE.OS's status bar on, a pill in the middle shows what's live: green "Incoming · name" or "name · 3:12" for calls, amber for an alarm (gently pulsing while it rings), or the timer's time. Tap it to go straight back to the call or timer, or, for a ringing call or alarm, to open Notifications with its big buttons. Android's own status bar is hidden on the home screen in this mode, which also hid its call chip; the pill takes its place. Calls from LIFE.OS's own phone app show here too.

Why calls were hard before: apps using Android's call style (Android 12+) keep Answer, Decline and Hang up apart from the normal buttons, so LIFE.OS didn't see them. They're now read from there, with a fallback that recognises the buttons by name (Answer, Accept, Pick up, Join · Decline, Reject · Hang up, End call, Leave) for older apps.

Also in Notifications:
- **Buttons that open a screen now work on Android 14 and later.** LIFE.OS now tells Android the app may open its screen when you tap a notification button, as the system shade does; before, some buttons (like Answer, Open or View) could silently do nothing.
- **Progress bars** for downloads, uploads, installs and backups, as the app reports them.
- Notifications that update many times a second (a download, a timer) are gathered and applied together, about twice a second, so the open list doesn't keep rebuilding; calls and alarms still appear at once.

### Battery, smoothness, size and security pass (v2.48)

A full review of the app for battery, lag, size and security. Nothing was removed.

**Battery**
- The music screens (Groove, Snake and the nine visualizers) now stop the sound visualizer and the microphone whenever they're not on screen, for example after pressing Home, and start again when you come back. Before, a music screen left in the background kept listening.
- The home screen no longer redraws its widgets for clock and battery updates while another app is in front; it catches up once when you return. Battery updates (which arrive every few seconds while charging) only redraw when the level or charging state actually changes.
- Coming back to the home screen no longer rescans every installed app each time. Installs, updates and removals already arrive live from Android, so the full rescan is now a safety net at most once a minute (and at once if you change the phone's language).

**Smoothness**
- "What's playing" is now looked up off the main thread and cached. The animated home background and the music screens used to ask Android directly from their drawing code every 2 to 3 seconds, which could cost a frame during a swipe. The album art is fetched again only when the song changes.
- Groove made about 16 new gradients, a path and lists on every frame; they're now made once and moved with a matrix, so nothing new is created while it plays. The visualizer bars, the animated home background and the standby clocks got the same treatment; clocks and dates are worked out once a minute instead of every frame.
- The shared fill paint used by most drawing code is reused on the main thread instead of being created on every draw.
- The characters' common clips (idle, walk, run, jump) open in the background as soon as they're on the page, and the pictures in the Characters list are prepared in the background, so neither stalls a frame.

**Size**
- The release build now removes unused code from the bundled Kotlin library. LIFE.OS's own classes are kept whole and nothing is renamed, so the shipped code stays readable for anyone auditing it and crash logs keep real names.
- Fonts trimmed to the alphabets and symbols actually needed (Latin, Greek, Cyrillic, punctuation, currency including ₹, arrows, maths and shapes), keeping the weight and size axes and tabular figures. Every character the app's own text uses is still covered.
- The 30 tones were re-made from their source at a lower but still clean bit rate; Robo's "hit" clip, which was a byte-for-byte copy of its "no" clip, is now one file used for both.

**Security and privacy**
- Fixed: another app could ask LIFE.OS Phone to place a call straight away by sending it a number in its internal "call now" extra, using LIFE.OS's call permission without asking you. "Call now" requests now need a private key that only LIFE.OS's own missed-call notifications carry; a request from anywhere else only fills in the number for you to call yourself.
- Checked and fine: backups are off; the network is HTTPS only with system certificates and a fixed list of hosts; the in-app browser has no file access and can't hand off to other apps; notification actions use locked PendingIntents (the one editable one, quick reply, is addressed to LIFE.OS only); the MMS file provider refuses paths outside its folder; system-facing receivers check the call log rather than trusting what they're sent; nothing personal is written to the system log; and no keys or passwords are in the repository or its history.

### Different live wallpapers on the lock screen and home screen (v2.47)

Settings → Live wallpaper → **Lock screen** gives the lock screen its own style (for example Black hole while locked, Fireflies at home), or keeps it the same as home. The lock style shows while the phone is locked; the moment you unlock, the last frame of the lock style fades out over the home style in under half a second, and each style carries on where it was instead of restarting.

How it knows which screen it's on: Android lets a single live wallpaper run on both screens, so LIFE.OS checks whether the phone is locked (on unlock, screen on and off, and twice a second while drawing, so a quick face or fingerprint unlock is caught). On Android 14 and later, if you applied LIFE.OS to only one screen, it uses the style for that screen. Apply it to **both** home and lock screen in Android's preview for separate styles to work.

Limits: Video can't be one of two different styles (a video takes over the wallpaper's drawing surface and can't share it), so with a video on the home screen it plays on both. Some phones draw their own lock screen and don't show live wallpapers there at all; on those, only the home style is seen.

Also fixed: the Pulse wallpaper could start listening to the music twice when settings changed, and not stop fully afterwards.

### Caller photos over the call clip (v2.46)

The call screen can now show the caller's photo big, together with the moving clip, not instead of it. Pick a photo for someone in **Phone → their name → Caller photo**, or let it use the full-size photo from their contact card (Settings → Caller screen → Use contact photos; the call screen used to load only the small thumbnail). Works on LIFE.OS's own call screen and on the caller screen shown over your phone's own app.

Every photo is fixed up automatically, so a dull or dark snap still looks right over a bright clip:
- **Levels:** the darkest 1% goes to black and the brightest 1% to white (stretched at most ×1.7), dark photos get a lift, and colour is raised 12%.
- **Face crop:** Android's built-in face finder places the face where each look wants it (no extra libraries; nothing leaves the phone).
- **Sharpness guard:** a photo under 360 px on its short side is always shown as a Halo, so it never looks blurry when stretched.

Five looks, set for everyone in Settings → Caller screen → Caller photo look, or per person:

| Look | What it does |
|---|---|
| Poster | Full-width photo at the top that fades into the clip below the shoulders, drifting in slowly |
| Card | Rounded photo card with a soft shadow, floating and tilting a little over the clip |
| Duotone | Photo in two tones taken from its own main colour, screen-blended so the clip shows through the dark parts |
| Halo | Round photo with a turning colour ring and rings that pulse while it rings |
| Off | Only the small round photo by the name |

The ideas come from iOS Contact Posters (photo styles such as Duotone and Color Wash). Their "depth effect" puts the person in front of the name; that needs a machine-learning cut-out, which LIFE.OS doesn't do because it uses only Android itself, so the photo is blended with soft fades instead. During a call in progress, Card and Halo shrink up out of the way of the buttons; the keypad fades the photo back. **Preview** in the photo sheet shows the caller screen with that person's photo and clip. Photos you pick are copied, turned upright and kept privately in the app's own storage on your phone; they're never uploaded or put in the repository.

### Call ended is now unmistakable, and closes fast (v2.45.2)

When a call ends, the call look (character or clip) stops at once instead of carrying on dimmed behind "Call ended", which made it look like the call was still going. The screen goes dark, a red end-call badge drops in with the handset tipping down, a ring spreads out from it and the signal line goes flat, with a short "hang-up" buzz. "Call ended · time" turns red, and a thin bar along the bottom shows the screen closing by itself in about 2 seconds. Call again, Message, Note and Save still work in that time. A touch gives one short extra moment (it used to add 6 seconds on every touch), writing a note keeps it open until you're done, and a dropped call that Android hasn't cleared yet no longer keeps the screen up.

### Style switcher right on the music screen (v2.45.1)

A slim rail on the right edge of the music screen changes the look on the fly: the **top arrow** goes to the previous look, the **bottom arrow** to the next, and the **number in the middle** (like 3/11) opens the full list with Auto-change. It dims when you leave it alone and lights up when you tap the screen. In landscape it sits beside the brightness sun so the two never overlap. The list now uses the same bottom sheet as Settings, with a line about each look.

### 11 music visualizers, swipe to switch, and infinite zoom (v2.45)

The music screen now has 11 looks instead of two. **Swipe left or right** to change; the name shows for a moment. **Long-press** for the full list, with a line about each, and an **Auto-change** switch that moves to the next look every 32 beats (or every 40 seconds in quiet parts). Settings → Music visualizer → Style has the same list.

| Look | What it does |
|---|---|
| Groove | Beat-punching ring and sound wave (as before) |
| Snake | Roams the screen with bars on its body (as before) |
| Neon rings | Rings of bars around the middle over a neon floor grid |
| Ripple tunnel | Wavy rings rush out of the middle like a tunnel |
| Spectrum HUD | Clean bars, live wave, tempo and song title in a screen frame |
| Wave terrain | The last few seconds of sound as a mirrored landscape of lines |
| Light strands | Coloured strands of light pouring from a bright centre |
| Vortex | **Infinite zoom**: each frame zooms into the last and spins on the bass |
| Kaleido | **Infinite zoom**: eight-way mirror whose trails fall inward forever |
| Hex tunnel | Hexagons fly at you, twisting with the beat |
| Spiral | A galaxy of sparks spun out from the middle |

How the infinite zoom works: like MilkDrop and VJ feedback loops, every frame draws the previous one slightly enlarged and turned, then adds new shapes on top. The kick pushes the zoom harder, the mid range turns it, and old frames fade so it never burns to white. It runs in a buffer at 40% of the screen size, so it stays smooth on the phone.

The DJ lights, lyrics, player bar, clock and brightness sun work on every look. Nothing flashes the whole screen, in line with the guideline of no more than three flashes a second. Battery saver still drops it to 20 frames a second. Each look is checked by a unit test that runs 10 seconds of fake music in portrait, landscape and silence.

### Snake button: your choice of lock or no lock, and five new live wallpapers (v2.44)
- **Snake button, your choice** (Settings → Music snake → Snake button):
  - **Just opens**: the snake fills the screen and keeps it on, and nothing is locked, so there's no PIN when you leave.
  - **Locks too**: locks the phone and shows the snake over the lock screen.
  - The music card, the Control Center Snake tile and gestures follow your choice. Android's Quick Settings has a tile for each (**Music snake** and **Lock + snake**), so the other is always one tap away.
- **Five new live wallpapers** (Settings → Live wallpaper → Style), all original and drawn live, responding to tilt:
  - **Mesh**: soft colour fields melting into each other, the palette slowly turning (the minimalist-gradient look that tops 2026 wallpaper trends).
  - **Rain**: drops on a window over blurred city lights; running drops slide the way gravity pulls as you tilt.
  - **Black hole**: a glowing disk whirling round a black shadow with a bright photon ring, its far side bent over the top, brighter on the side coming towards you.
  - **Daylight**: the sky follows your real time of day: dawn, bright blue day with drifting clouds, golden dusk, then moon and stars.
  - **Fireflies**: layered pine forest at dusk with fireflies drifting and blinking under a big moon.

### Lock + snake in one tap, from anywhere (v2.43.4)
- **Lock + snake** locks the phone and shows the music snake on the lock screen in a single tap. It's now in:
  - **Android's Quick Settings** (the notification shade), so it works from any app. Add it once: pull down Quick Settings → edit (pencil) → drag in **Lock + snake**.
  - **LIFE.OS Control Center** (the Snake tile, now labelled Lock + snake) and the **Now Playing** card.
  - **The snake screen itself**: a **Lock + snake** button at the top right when you've opened the snake normally.
  - A home **gesture**, if you set one to "Music snake (lock + snake)".
- **First time**: it needs two one-time permissions, letting LIFE.OS lock the screen and (Android 14 and later) full-screen notifications. It now tells you which one is missing and opens the right settings page, instead of quietly opening the snake without locking.

### The snake only shows on the lock screen when you ask (v2.43.3)
After locking the phone, the music snake kept appearing on the lock screen. Two things caused it: the snake that opens by itself on an untouched home screen while music plays was treated as if you'd asked for it over the lock screen, and the automatic "show when I lock" setting brought it up on every lock.
- The snake now appears on the lock screen **only when you ask**: the **Snake** button (Control Center tile or the "Music snake" shortcut) locks the phone and shows it.
- Opened any other way (by itself on the home screen, or from standby), the snake **closes when you lock the phone**.
- It no longer opens by itself while the phone is locked.
- The automatic "Show every time I lock the phone while music plays" setting has been switched off once. Turn it back on in Settings → Music snake if you want it.

### More on the call screen (v2.43.2)
- **Keypad while it's ringing out**: the Keypad button works from the moment you dial. Keys you type during "Calling…" are kept and sent, in order, as soon as they answer (handy for phone menus and extensions), and the keypad says so.
- **New third row**: **Contact** opens the person's contact card (or **Save** adds an unknown number to contacts), **Message** opens a text to them while you keep talking, and **Home** takes you to your home screen with the call still going (its notification brings you back).

### Characters act out real little stories (v2.43.1)
The scenes used to pick lines at random, so conversations jumped between topics, thought bubbles cut in, and characters lay down at odd moments. Now each scene is a scripted episode with a beginning, a middle and an end. Lines take turns, each waits for the reply, only one character talks at a time, and actions match the words:
- **Jokes** with a proper set-up ("Want to hear a joke?" → "Go on…" → the question → "Why? 🤔" → the punchline → a laugh or a groan).
- **Challenge**: "Bet I'm stronger than you 💪" → "Prove it!" → a hit and an "Oof!" → "My turn!" → a hit back → "Okay, okay… a tie? 🤝".
- **Magic trick** (Mage): "Abracadabra…" turns the other into a frog 🐸 for a second.
- **Race**, **tag**, **show-and-tell a new move**, **"I'm hungry"** that ends in pizza, **"Have you seen my sword?"** (it's right behind you), **"You're in my spot!"** that ends in "Friends? 🤝", **"What time is it?"** with the real time, and **a secret** about the phone's owner.
- **Character episodes**: the robots scan and compare batteries, then dance; Bones tells a skeleton joke; the Barbarian is told to use his inside voice; the fox gets petted and plays chase.
- **Time of day**: stargazing and **bedtime** at night (they say good night and lie down together), stretching and "Good morning! ☀️" in the morning, and a dance together when music plays.
- Episodes fit who's in them and aren't repeated until nine others have played.
- With company on the page, characters no longer flop down at random or think out loud between scenes; they idle and stroll without walking through each other. Speech bubbles sit over the speaker's own head, so it's clear who's talking.

### Characters talk, play-fight and show off together (v2.43)
With two or more characters on the page, every few seconds two of them walk up to each other, turn to face each other and act out a little scene:
- **Chats** with speech bubbles: a "typing" bubble first, then the words appear as they're said, with waves, nods and shrugs. Lines suit each character (Robo beeps, the Mage threatens frogs, Bones has bone jokes), the time of day and what's playing.
- **Play-fights**: "En garde!", then each uses its own attack (Robo punches, Bolt kicks, the Mage casts, the heroes swing, the fox pounces). The other is knocked back with a 💥 and an "Oof!", hits back, and they end with "GG 🤝".
- **Show and tell**: one shows off a move and the other cheers ("Woah! 👏") or teases ("Show-off 🙄").
- **Races** across the page, with a 🏁 for the winner and a "No fair!" from the other.
- **Dancing together** when music plays, with floating ♪ notes.
- On their own, characters sometimes think out loud in thought bubbles (🤔, "🍕?", "Zzz…" at night).
- Bubbles pop in with a bounce, float gently, point at the speaker's mouth, wrap long lines and fade out. Characters facing the camera now also turn to look the way they're facing.
- Picking a character up ends its scene, and you can still tap, pet and throw them at any time.

### Sheets close properly everywhere (v2.42.1)
The Characters picker couldn't be closed: it opened inside the page instead of over the whole screen, so the dimmed area was too small to tap and Back didn't reach it. Every sheet now opens over the whole screen, whichever page or panel opens it, so tapping outside, swiping down and Back all close it. This also fixes the same problem in the Play page's and App Library's sheets. The Characters picker also has a Done button.

The game menu no longer runs off the bottom of the screen in landscape (Quit was out of reach). In landscape its buttons sit in two columns, and the list scrolls if it ever needs to.

### Tones: soft sounds made for LIFE.OS (v2.42)
LIFE.OS now has its own soft tones, composed for it in the timbres people like most for gentle phone sounds: kalimba, marimba, glass bells, vibraphone and warm keys, kept in the voice range with soft attacks and nothing piercing.
- **Ringtones**: Daybreak (kalimba melody), Glasshouse (glass-bell arpeggios), Lantern (vibraphone lullaby), Paper Boats (bouncing marimba), Moss (lo-fi keys).
- **Notification and message sounds**: Droplet, Pebble, Bloom, Feather, Petal, Glint, Knock, Firefly, Sprout, Cocoa.
- **Alarms** that start almost silent and swell over about 30 seconds: Sunrise, Tide, Meadow.
- **Keypad**: Life Call's keypad plays soft taps, each key a step up a pentatonic scale, so numbers have a little tune. Classic beeps are still a choice.
- **Settings → Sounds**: tap a tone to hear it, then Use. LIFE.OS adds it to your phone's sound lists and makes it the default, so calls, Life Text, WhatsApp and the clock app all use it (Android asks once for "Modify system settings"). "Add all to the phone's sound lists" puts every tone in Android's own pickers.
- All 30 tones together take 1.1 MB (OGG). They're synthesized from scratch, with no samples; the generator is `tools/tones/synth.py`, and the tones are under the project's MIT licence.

### Game Boy and Game Boy Color, two more characters, fixes (v2.41)
- **Game Boy and Game Boy Color games** now play on the Play page next to NES games, with the same controller, quick Save/Load, Fast forward, Continue and screenshots. Add .gb and .gbc files (or a .zip) with Add game. Color games play in colour; original Game Boy games use shades you pick in the menu (**Colours**: Classic green, Pocket grey, Warm, Ice). Battery saves work, including the clock in games that have one (MBC3).
- The Game Boy player is written from scratch in Kotlin: the LR35902 CPU, picture (background, window, sprites, Color palettes and VRAM banks, H-blank DMA, double speed), sound (both square channels, wave, noise) and cartridges with no chip, MBC1, MBC2, MBC3 and MBC5. Tested with Blargg's cpu_instrs (all 11 pass), instr_timing, halt_bug and 9 of the 12 sound tests, and Matt Currie's dmg-acid2 and cgb-acid2, which match their reference pictures pixel for pixel.
- **Included game**: *Libbet and the Magic Floor*, a Game Boy Color puzzle by Damian Yerrick from Martin Korth's Magic Floor, zlib licence (https://github.com/pinobatch/libbet). Licence text: `app/src/main/assets/nes/LICENSE-libbet.txt`.
- **Multi-game carts**: the menu has **Back to the game list**, like the Reset button on a real console. On a 1200-in-1, leave Contra and pick another game.
- **Two new characters**: **Bolt**, a chunky blue robot (emotes, a kick, a sprint) by Ariana Chow (CC0), and **Cubey**, the cube-headed hero of Kenney's 3D platformer kit (CC0). Nine characters in all; any four on the page together.
- **Discover**: articles behind a "confirm you're human" check (Ars Technica, for example) now get past it. The in-app page used to block cookies, so the check's pass was thrown away and it asked again forever. Cookies now work while the page is open and are still all deleted when you leave.

### Characters: seven new friends on one page (v2.40)
Pompom and Radi are gone. The Characters page now has seven animated 3D characters, all free-licensed models rendered to transparent clips: **Robo** (a robot with waves, thumbs up, nods, head shakes, a punch and a dance), **Fennec** (a fox that trots and gallops), and four little heroes, **Knight**, **Mage**, **Rogue** and **Barbarian**, plus **Bones** the skeleton (cheers, sitting and lying on the floor, the Mage casts a spell).
- **Several on one page**: tap the Characters chip and choose up to four at once. Each one wanders, idles, does its own moves, sits or lies down (more at night), dances when music plays, and two that meet wave or cheer at each other.
- **Touch**: drag one to pick it up and throw it (it tilts as you swing it, bounces off the screen's sides, and throw it out of the top and a marker shows where it'll land; a hard landing knocks it over). Tap to play, double-tap to pet, tap the floor to call the nearest one over, shake the phone and they all jump. Quick sideways swipes still turn the page, even over a character.
- **Shadows** shrink and fade as a character rises, and read on dark wallpapers too.
- The seven characters' clips take about 12 MB (Pompom alone was 7.4 MB).
- Made by: Robo is "Robot Expressive" by Tomás Laulhé (Quaternius), CC0, modified by Don McCurdy, CC0. Fennec is a low-poly fox by PixelMannen (CC0), rigged and animated by @tomkranis (CC-BY 4.0), from the Khronos glTF Sample Assets. Knight, Mage, Rogue, Barbarian and Bones are from the KayKit Character Packs by Kay Lousberg, CC0. Also listed in the app (Characters chip → Made by).

### 8-way D-pad, combo button, multi-game carts (v2.39)
- **8-way D-pad**: eight equal 45° zones, so up-left, up-right, down-left and down-right are as easy as straight directions (Contra-style aiming). The corner between two arms lights up on a diagonal.
- **A+B combo button** below A and B: jump and fire together, or a special move in fighting games. In the menu, choose hold (both held) or rapid (both pressed 15 times a second). With Turbo A and Turbo B that makes A, B, Turbo A, Turbo B and A+B.
- **Board 227** (multi-game cartridges with a menu) now plays.

### Play page becomes an NES shelf, new controller (v2.38)
- **The Play page is now just NES games**: Continue (a screenshot of where you left off and a Play button), Add game, Help, a library of cards sorted by Recent or A–Z, search once you have more than 8. Long-press a game to start over, rename, delete or read its licence. Everything works offline; added games stay through updates.
- **The other games and their categories are gone** (Puzzle, Arcade and the 8-bit games), along with their code.
- **Controller**, laid out for each orientation:
  - Portrait: picture on top, then a bar with Save, Load, Fast and Menu, then the D-pad on the left and A/B with Turbo A/B above them on the right, Select and Start at the bottom.
  - Landscape: picture full height in the middle; Save/Load and Fast/Menu at the top of the side columns, D-pad and buttons in the middle, Select and Start at the bottom.
  - Touch areas are larger than the drawn buttons, a finger keeps its button while it moves, and you can roll between A and B. Button size: Small, Medium or Large (menu). Turbo presses 15 times a second.

### NES player (v2.37)
The Play page plays NES game files right in LIFE.OS.
- **Emulator written for LIFE.OS** in Kotlin (`app/src/main/java/me/khanamir/lifeos/nes`): 6502 CPU with the unofficial opcodes, dot-by-dot picture chip, all five sound channels, cartridge boards 0, 1, 2, 3, 4 (MMC3), 7, 66 and 227. Checked against the standard test ROMs: nestest (all 8,991 instructions match), blargg's instr_test (all 16), instr_timing, ppu_vbl_nmi basics and NMI control, sprite hit, OAM read, APU length and IRQ, and MMC3 clocking and details.
- **Add game file**: pick a .nes (or a .zip with .nes files inside) from your phone. Files that aren't NES games are refused; games on boards it can't play yet are marked.
- **Playing**: on-screen D-pad, A, B (slide between them to press both), Select and Start, in portrait or landscape. Game controllers and keyboards work. The menu has save and load state, restart, sound and fast forward. Games' own saves are kept, and leaving remembers where you were.
- **Help** in the NES tab: which files work, how to add them, where to find free games, controls and saves.
- **Included game**: *Dushlan*, a falling-block puzzle. © 2016 Peter McQuillan, BSD licence; sound engine GGSound (Unlicense). Source: https://github.com/soiaf/Dushlan. Licence text: `app/src/main/assets/nes/LICENSE-dushlan.txt`.
- LIFE.OS doesn't include or download commercial games (such as Mario or Contra). Only play files you have the right to use.

### 8-bit games and a game list (v2.36)
- **All games** on the Play page opens the full list: pick a kind (Puzzle, Arcade, 8-bit), then a game. Each card shows its picture, your level and how to play. The chips under the title show the games of the kind you're in.
- **Four original 8-bit games**, in our own pixel art with on-screen buttons (hold a direction and tap jump at the same time):
  - **Pixel Run**: run and jump to the flag; stomp blobs, avoid the spiky ones, hit purple blocks for coins, checkpoint halfway.
  - **Run & Gun**: fight soldiers, turrets and drones to the gate and shoot out its core; hold ^ to aim up.
  - **Star Blaster**: drag to fly, auto fire; waves of fighters and asteroids, power-ups, a boss every fifth level.
  - **Mine Climb**: climb ladders to the gem while boulders zigzag down the floors.
  Each has levels that get longer and harder.

### New Control Center (v2.35)
Rebuilt after looking at Android 16 (Material 3 Expressive), iOS and HyperOS Control Center, and Nothing OS:
- **Connections block**: Wi-Fi, mobile data, Bluetooth and airplane mode as four round toggles in one card (long-press for full settings).
- **Tall sliders** for brightness and media volume, filled from the bottom with a handle bar; drag moves from where you start, so they never jump. Tap the sun for auto brightness, the speaker to mute. Ring and alarm volume sit below with their values. Volume keys update them live.
- **Tile grid**: four columns, tiles small (icon and short name) or wide (icon, name and state). Choose in Edit → Sizes. Switching animates colour and shape. Battery saver now shows its state.
- **Header**: time, date and a drawn battery (green while charging, red when low).
- **Media**: the card takes a tint from the album art and shows a progress bar.
- **Notifications**: ongoing, conversations and the rest, then silent. Each app is a stack you can open. Avatars carry the app's icon as a badge. Swipe right to clear; a short swipe left reveals Snooze (15 min, 1 h, 2 h, tomorrow 8 am) and Settings. Reply inline without leaving. Clear all slides the cards away. Empty: "You're all caught up".
- **Depth**: on Android 12+ the home screen blurs behind the panel.
Wi-Fi, data, Bluetooth and airplane leave the tile list once (they're in the block); you can add them back.

### Light theme crash fix (v2.34.1)
With a light theme on Android 16, Settings, Life Call and Life Text crashed on opening: they set dark status-bar icons before the window existed. They now wait for the window and can no longer crash there.

### Discover stays fresh (v2.34)
Discover used to show the same stories for days, because it asked for slow lists (dev.to's top of the week, GitHub's most-starred repos of the week) and sorted by points. Now:
- **Fresher sources**: dev.to rising and today's top (plus the last two days per tag), GitHub repos made in the last two days, Lobsters' newest alongside its hottest, and a new **Tech news** source read from the public feeds of TechCrunch, The Verge, Gadgets 360 and Ars Technica (each can fail on its own).
- **Ranked by freshness**: like Hacker News, interest divided by age, with points compared only within each source so GitHub stars don't outweigh everything.
- **New to you**: stories that arrived since your last visit are marked New, counted in the header and gathered under a New chip. Stories you saw before sink; opened ones grey out and sink further. This history stays on the phone and is pruned after 21 days.
- **Refreshing**: pull down to refresh; Discover fetches again whenever the list is over 10 minutes old. If new stories arrive while you're scrolled down, a "new stories" pill offers them instead of moving the list under your finger. A source that fails keeps its last stories.
- **Top stories** shows real pictures only (GitHub previews are text cards), at most two per source.

### Seven new games and Pompom fixes (v2.33)
**New games**: 2048 (swipe, reach the target tile), Mines (tap to open, hold to flag; the first tap is always safe), Memory (find the pairs within the moves), Lights out (always solvable, with a hint), Slide puzzle (3×3 up to 5×5, always solvable), Brick breaker (drag the paddle; tougher bricks later) and Hop (tap to flap through the gaps). 18 games in all, each with levels that get harder; the header shows your best level. Their rules are tested in CI.

**Pompom**: throw him hard and he flies out of the top of the screen; a small marker shows where he'll come down, and he lands with a comment. His shadow now shows on dark wallpapers too (a soft pool of light on the floor with a darker contact shadow). Picking him up after a short hold no longer turns into a roll.

### Swiping past games and Pompom (v2.32.6)
Games no longer trap your swipes. A game waits behind a light "Tap to play" veil, so swiping anywhere turns the home page; one tap starts it (choosing a game, Shuffle, Restart, Try again and Next level start it straight away). While you play, swipes that start at the screen's left or right edge still turn the page. Leave the page, finish a game, or leave it untouched for 12 seconds, and the veil comes back (moving games pause). On Pompom's page, a quick sideways swipe turns the page even over him; holding him a moment, or dragging up or down, picks him up, and taps work as before.

### Karaoke lyrics (v2.32.5)
Lyrics on the full-screen music stage now show as a two-line karaoke window. The line being sung starts in soft colours and fills with full colour from start to end as it's sung (right to left for Urdu and Arabic). The next line waits below, smaller. When it's due, the lines glide up: the sung line drifts out of the top, the next one rises and grows into its place, and the one after comes up from below. Only two lines are ever visible.

### Snake when home is left alone (v2.32.4)
While music plays (not videos) and the LIFE.OS home screen is on but untouched, the snake opens by itself after the time you choose: 15 or 30 seconds, 1, 2 or 5 minutes, or off (Settings → snake section, 30 seconds by default). Touch it to go back. Videos are told apart by how the playing app tags its sound (music, speech or movie). It works on the home screen, because Android doesn't let a launcher see touches inside other apps.

### Pages overview and smooth dock (v2.32.3)
Long-press the page dots (or Home menu → Pages) to see every home page as a picture: drag one to move it, tap ★ to choose the page LIFE.OS opens on and the Home button returns to, tap the bin to remove a page, tap a page to go there. Nothing changes until Done. Dock icons now glide to make room and a newly dropped app settles in.

### Dock (v2.32.2)
Dock icons are always centred as a group: one icon sits in the middle, two or three around it. Drag an app between icons and a gap opens where it will go; the others make room. Only dropping right onto an icon's centre (it lights up) makes a folder. A full dock says so instead of guessing.

### Play Protect and the Messages build (v2.32.1, Messages build removed in v2.73)
Google Play Protect in India blocks installing any app that declares SMS permissions (READ_SMS, RECEIVE_SMS) when it comes from a browser, messaging app or file manager, whatever the app does. So Life Text lives in its own file, **LifeOS-Launcher-Messages.apk**, and the normal downloads install without any warning, Play Protect on. To use Life Text, install the Messages build from a computer (USB install isn't covered by that check):

```
adb install -r LifeOS-Launcher-Messages.apk
```

It's signed with the same key, so it replaces the standard build and keeps your settings. CI fails any standard or offline build that declares READ_SMS, RECEIVE_SMS or accessibility.

### Life Text and Life Call (v2.32)
LIFE.OS's phone and messages apps now have their own names and icons, **Life Call** and **Life Text**: adaptive icons (they follow your phone's icon shape and themed icons) with a small LIFE.OS badge so they read as part of the launcher. Both are in your app list and can go on any home screen.

**Life Call's first screen** puts everything on one page: a search bar always at the top, your calls in the middle, and the keypad docked at the bottom. Type on the keypad and the list becomes matching people and numbers (names by their letters, numbers by digits); clear it and your calls come back. Scroll your calls and the keypad folds away; the round keypad button brings it back. Calls, Contacts and Favourites sit in the bottom bar.

**Life Text** (Settings → Messages; make it your default messages app to receive texts in it):
- **Sorted on your phone into Personal, OTP, Banking, Bills, Orders, Travel, Updates and Offers**, and one text can be in several (a bank debit for an electricity bill is Banking and Bills). India's TRAI sender suffixes (-P promotional, -S service, -T transactional, -G government) are used first, then the words in the text.
- **Important first**: people, OTPs, banking, bills, orders and travel (you choose which). Every category one tap away, plus All, Unread, Starred, Archived and Spam, with unread counts.
- **One conversation per company**: VM-HDFCBK, AD-HDFCBK, JD-HDFCBK… are shown together as "HDFC Bank"; its promotional header stays separate so offers never bury transactions.
- **Cards**: the latest OTP (copy in one tap), this month's spent and received from bank texts, unread in Important, scheduled texts.
- **Notifications by kind**: OTPs with "Copy" and "Copy and delete", people with Reply and Mark as read, offers quiet unless you want them.
- **Search every message** (not only recent ones), sort (newest, oldest, unread first, A–Z), unread-only filter, and select many to read, pin, archive, delete, mute, move to a category or mark as spam.
- **Conversations**: bubbles by day, tappable links and numbers, a Copy chip on OTPs, the amount and balance on bank texts, picture messages, sent and delivered marks, retry for failed texts, a category filter inside a conversation, star, forward, share, "remind me" later.
- **Composer**: SIM choice, characters left and SMS count, quick texts, signature, and **scheduled texts** (hold the send button).
- **Group texts** go to each person separately; **picture and group messages** you receive are downloaded and shown (sending pictures isn't supported yet).
- **Clean-up rules**: delete OTP-only texts after 24 hours to a week, offers after a week to 3 months; starred texts are always kept.
- **Spam**: mark a sender as spam (shared with Life Call's spam list); it moves to Spam without notifications.

Switching to Life Text means RCS chats (Google Messages' internet chat) continue as normal texts. Everything stays in Android's own message store; switching back to another app keeps all your texts.

### Weather city (v2.31.1)
Type your city (the grey "Lucknow" is only an example) or tap **Use my location** once; nothing is tracked afterwards.

### Spam and telemarketers (v2.31)
Settings → Spam and telemarketers. Choose what happens to each kind of call: **allow**, **show a warning** ("Likely spam" on the call screen and notification), **ring silently** (it shows, without sound or vibration) or **block** (never rings; listed in recents as blocked).
- **Private numbers**: callers who hide their number.
- **Promotional calls (140…)**: India's 140 series, used by registered telemarketers.
- **Your spam list**: numbers you mark as spam from their details in Recents (or add by hand).
- **Number patterns**: your own prefixes, like `+92` (a country) or `1409` (a series).
- **International numbers**: calls from other countries, a common trick for missed-call fraud.
- **Not in your contacts**: anyone you haven't saved, optionally except people you called in the last 90 days.

One tap sets a recommended mix; "Filtered calls" lists what was blocked or silenced and why. Your saved contacts are never filtered, and neither are India's 1600 / 1601 numbers (banks, government and service calls), which TRAI doesn't allow apps to filter. Everything is decided on the phone from the number alone. To stop telemarketers at the source too, one tap opens a BLOCK PROMO text to 1909 (TRAI's Do Not Disturb).

### LIFE.OS Phone (v2.30)
A full phone app built into LIFE.OS. Make it your default phone app (Settings → Phone, or the card in the app; Android asks you, and you can switch back any time in Settings → Apps → Default apps) and every call uses it. Until then nothing changes: your phone's own app handles calls, and the optional caller screen keeps working over it. If LIFE.OS ever failed while a call was connecting, Android hands the call to the phone's own app by itself, so you can't lose a call.

- **Call screen**: your caller clip full screen behind the caller (random, one for all, or per contact; while ringing, or ringing and talking). Photo, name, number, SIM, your note about them, and "140 series · promotional" for India's registered telemarketers. Swipe up to answer; decline, decline with a text (Android sends it for you), or "Remind me" in 10 minutes to 3 hours.
- **While talking**: mute, keypad tones (menus, extensions), speaker, Bluetooth and wired headsets, hold, add call, merge into a conference, switch between calls, notes. The screen turns off at your ear. A second call shows as a banner: decline, hold and answer, or end and answer.
- **After the call**: call again, message, add a note, or save the number.
- **Keypad**: finds people as you type, by name (T9: 625 finds "MAK"), initials or any part of a number; paste with a long-press; long-press 0 for +, 1 for voicemail, 2–9 for speed dial. Call with an empty keypad brings back the last number.
- **Recents**: grouped by day, repeated calls folded into one row, filters (missed, contacts, unknown), SIM tag, red for missed. Tap for details: call (or with the other SIM), message, WhatsApp, note, caller clip, SIM for this number, copy, block, delete, recent history.
- **Contacts and favourites**: A–Z with a fast scroller, starred favourites, who you call most, speed dial.
- **Two SIMs**: ask each time, a default SIM, or a SIM per number.
- **Blocking**: Android's own block list, kept if you change phone apps.
- **Missed calls**: notification with Call back and Message.
- From the keypad, Android's hidden test codes (`*#*#…#*#*`) and USSD codes like `*123#` work as in the built-in dialer.

What it can't do: record calls (Android blocks call audio for apps that aren't built into the phone) or name unknown callers from an online database (that needs a server and your contacts uploaded; LIFE.OS has neither).

### Pompom in 3D (v2.29)
Pompom is the real 3D plush character from the reference sheet, on a transparent page: just him and a soft shadow over your own wallpaper. His look comes from rendered clips cut out of a green screen (transparent animated WebP, ~7 MB in all): sitting and standing idles, walk and run, sleep, dance, jump, giggle, wave, curious and roll.

All his behaviour is in one plain-Kotlin brain (`buddy/PompomBrain.kt`) that also runs off the phone, where a scripted minute of touches is rendered to video and checked frame by frame before release.
- **Tap the floor**: he walks there, or runs if it's far, at the speed his feet actually move in the clip (no sliding), facing the way he goes.
- **Double-tap** him to jump (the clip's own jump; the shadow shrinks as he rises). **Three taps**: giggles. **Press and hold**: petting, he giggles until you let go.
- **Pick him up**: lifted by the paws, swinging like a pendulum as you move. **Throw him**: real gravity and spin, bouncing off the walls and the top of the page; a soft landing squashes into sitting, a hard one tumbles into a roll along the floor. **Flick** him sideways to roll.
- On his own: curious looks, a wave, standing for a while, a stroll; dances while music plays; sleeps at night until you tap him.
- Similar poses blend; different ones (side views, held, rolling) switch inside a quick squash, so two pandas are never on screen at once.

### Setup guide (v2.27)
A short guide on first launch: make LIFE.OS your home app, pick a home style and colour, add your birth date for the life line, the two optional permissions explained, your gestures, and features worth a look. Every step can be skipped. Run it again from Settings → About → Setup guide. After each update, a one-time "What's new" lists the highlights.

### Live wallpapers, system widgets, new faces and styles (v2.26)
Android only lets a phone maker's own theme store add entries to its always-on display, system style and icon style menus. So these live in LIFE.OS and reach the real home and lock screens in the ways Android allows:
- **Live wallpaper** (Settings → Live wallpaper → Set as wallpaper; choose home, lock screen or both): *Prism* (glass ribbons that catch the light as you tilt), *Galaxy* (a turning 3D spiral you look around by tilting), *Aurora* (northern lights over mountains), *Pulse* (moves with your music; real sound with "Real music bars" allowed, otherwise a steady beat), *Flip cards* (two to four of your photos; flick the phone left or right to turn to the next) and *Video* (any caller clip). It runs only while on screen, at 30 frames a second, and uses the motion sensor only then.
- **Widgets for any home screen**: *LIFE.OS Clock* (big clock, date, next alarm, battery) and *LIFE.OS Glance* (battery ring, weather and air quality, next alarm, life line). They're marked for lock screens too, so phones that accept other apps' lock screen widgets list them there.
- **New standby faces**: Glass, Prism, Orbit (hours and minutes as planets on tilted orbits), Dot matrix and Horizon (the sun or moon crosses the sky with the time of day).
- **Icon styles**: Glass, Duotone (your accent), Line, Ink and Pastel (each app's own colour), plus "Follow corner roundness" so icon shapes match the rest of LIFE.OS.
- **Your colour and roundness**: pick any accent colour, and set corners anywhere from square to round with a slider.

### Caller screen (v2.25)
Off until you turn it on in Settings → Caller screen. When a call rings, a dancing clip plays full screen, muted (your ringtone plays as usual), behind the caller's name and number.
- **Clips**: two built-in 3D clips (Robot buddy, Purple monster), plus any videos you add from your phone. Vertical 9:16 clips look best. Every clip loops without a jump: just before the end a fresh copy fades in from the start (v2.25.1), so your videos need no editing. Rename or remove your own anytime.
- **Random or per contact**: add several videos at once; each joins the random list (switch any off). Each call picks from that list, never the same clip twice in a row. Give a contact their own clip; a clip that's off the random list but given to contacts plays only for them. Or set one clip for every call under *Plays*.
- **Answer** by swiping the green button up (no pocket answers). **Decline** with the red button, or decline with a quick text that opens your messages app with the reply typed in. **Phone screen** switches to your phone app's own screen.
- Optional: the torch blinks while ringing, and the caller's name is spoken.
- Needs phone access and Display over other apps; on vivo also allow "Display pop-up windows while running in the background". A second call while you're talking is left to your phone app.

### Player bar, lyrics everywhere, search elsewhere (v2.24)
- **Music screen player bar**: elapsed and total time, a seek line you drag, and previous, play/pause and next. It works for any app's music (YouTube, Spotify, LIFE.OS) through its media session. It dims after a few seconds; a tap brings it back. The snake and DJ lights stay as they were.
- **Lyrics in your language**: Hindi songs show Hindi (Devanagari, or romanised Hindi when that's all that exists) and English songs show English. Urdu or Arabic copies are skipped unless you pick *Any* under Settings → Lyrics language. Right-to-left lines are laid out right to left.
- **More lyric sources**: messy YouTube titles ("Kesariya - Brahmāstra | Arijit Singh | Official Video") are cleaned into song and singer names first. Then LRCLIB is tried with several name variants, then LRCMux. When only unsynced lyrics exist, they are spread across the song so they still move, roughly in time.
- **Search elsewhere**: under every search, rows for the web (Google in your default browser) and the Play Store, plus YouTube, Maps, Spotify, Amazon, Flipkart and LinkedIn if installed, and Call when you type a number. When no installed app matches, the Play Store comes first.

### Full-screen DJ lights (v2.23)
On the music visualizer the screen itself becomes the light: each beat floods the whole screen with a new vivid colour that fades in and out, a soft glow follows the bass between beats, and the snake or Groove animation shows faintly on top (lyrics stay crisp). Brightness goes to full while it's on (the sun dial still overrides). A **DJ lights** button on the screen cycles Flood → Beams → Off; Settings → Music visualizer has the same choice. Flashes are limited to about three a second and ramp in rather than strobe, since fast flashing can trigger seizures in some people.

### India FM (v2.22.2)
The music player opens on **India FM**: Radio Mirchi, Red FM, Big FM, Radio City, Fever FM, Ishq FM, AIR Vividh Bharati and AIR FM Gold. Streams come from the listener-run Radio Browser directory: LIFE.OS keeps those online now, puts your city's first (the Weather tile's city), and if a station has no working stream its row opens the official app in the Play Store. Next/previous step through the stations. Also a **Radio** home widget (your favourite or last station, play/pause, next) and the `fm` command (`fm red`, `fm mirchi`, `radio vividh`). Only secure (https) streams play.

### Pompom and page options (v2.22.1)
The character page now has **Pompom**, a plush chibi panda built from its character sheet: big head, fluffy black ears, tilted eye patches with glossy brown eyes, pink cheeks, black shoulder band, paw pads. Poses: sit, stand, walk, run, jump, fall over, roll, lie down, sleep. Expressions: happy, excited (paws to cheeks), curious, surprised, thinking (paw to chin), sleepy, mischievous, delighted, sad, focused, plus dizzy and scared. It reads a book, sips tea in a scarf on cold mornings and wears sunglasses on hot sunny days (both from the Weather tile's city), puts on headphones while music plays, holds a heart while petted, sleeps under a blanket at night, is sad if you've been away for days, and takes your photo when you come back after a few hours. Touch: tap (giggle, then laughing on its back), ears, hold to pet, drag and throw, quick sideways swipe to roll, double-tap to jump, tap the ground to walk or run there, shake for dizzy. Switch between Pompom and Radi with the chip on the page. Settings → Extra pages turns Play and the character page on or off and sets their order.

### Radi (v2.22)
The very last page is home to **Radi**, an original radish buddy, drawn live with soft 3D shading, squash-and-stretch and a garden that follows the time of day and tilts with your phone. Radi breathes, blinks, looks around and follows your finger; walks where you tap; dances while music plays; waves when you come back; dozes off late at night. Tap to make it giggle (keep tapping and it laughs, then gets shy), tap the leaves for a surprise, hold to pet it (hearts), drag it around and throw it (it lands squashed, or dizzy from high up), double-tap for a spin jump, shake the phone to make it dizzy. Animation runs only while the page is on screen. Settings → Play → Radi page turns it off.

### Play (v2.20)
A page after your home pages with quick puzzles: **Arrows**, **Word search**, **Path link**, **Car jam**, **Nut sort**, **Block crush** and **Tic tac toe**, plus (v2.21) arcade games with a target per level: **Snake**, **Car race**, **Block tower** and **Stick bridge**, which pause when you leave the page. Every game generates its own levels and keeps getting harder, and every puzzle is checked to be solvable before you see it (the solvers also power Hint). Each game remembers your level; coming back after two minutes opens a different game, and the chips switch games at any time. Works offline; nothing is sent anywhere. Settings → Play turns the page off or resets levels.

### Widget gallery (v2.19.3)
Long-press the home screen → Widgets opens a full-screen gallery: two cards per row, grouped (Time, Focus and habits, Weather and internet, Phone, Music). Each LIFE.OS card shows a live miniature of the real widget at the size you pick with the size chips, with its own icon; Add places it. "From your apps" shows other apps' widgets with the preview their app ships. Also fixed: menu rows where a long description ran over the title.

### Crash rescue (v2.19.1)
If LIFE.OS crashes twice within three minutes, a rescue screen opens (it runs in its own process) with the exact error and buttons to **Copy** or **Share** it, **Start in safe mode** (no widgets, moments, living background or background jobs), **Try again** or **Use another launcher**. A widget that fails to start now shows a small placeholder instead of taking the home screen down. Safe mode is also in Settings → About.

### Looks and weekly backup (v2.19)
- **Quick looks** (Settings → Look, or type `look hacker` in search): Monk (black, chalk, no labels or badges), Hacker (black, lime, monospace, square), Studio (graphite, blue, very round, soft glow) and LIFE.OS (the original). Each sets theme, accent, font, corners, icons, labels, badges and dimming together; your layout is untouched. Undo puts the previous look back (`look undo`).
- **Automatic weekly backup**: Settings → Backup → pick a file once (Google Drive works through Android's file picker); LIFE.OS rewrites it about once a week. Backups now also carry the job tracker, player history and favourites, and learned habits. Voice-memo audio isn't included.
- **Standby life line** now shows weeks left as well as the share of life lived (turn on in Settings → Standby → Lifespan bar; needs your birth date).

### Suggestions and job alerts (v2.18)
- **Suggested for now**: the recent-apps row has two tabs, Suggested and Recent. Suggested ranks apps by your own habits: the time of day you usually open them, weekday or weekend, what you just opened (chat → camera), and whether headphones are connected. Recent launches count more (half weight every 14 days). It learns from LIFE.OS launches and, with usage access, Android's usage history; it needs about 20 launches before it shows anything. Worked out on the phone. "Forget learned habits" in Settings → Recent apps.
- **Daily job alerts** (off by default): one notification a day, at or after the hour you pick, with up to five new jobs that match your Jobs preferences (skills, minimum pay, Remote/Gulf, perks). Never repeats a job it already showed you. Tap it to open Discover → Jobs. Turn on in Jobs → Preferences or Settings → News feed; "Send a test alert now" shows today's top matches.

### Utility tiles (v2.17)
Small widgets, 2×1 by default, that sit side by side. Long-press the home screen → **Add utilities page** for a ready-made page, or add them one by one from Widgets (the picker offers each size).

| Tile | What it shows | Source | Refresh |
|---|---|---|---|
| Internet speed | Download, upload (Mbps), ping; taller tiles show history | Cloudflare speed-test servers | Every 2 h by default (1/2/4/6/12 h or off), Wi-Fi only unless allowed; tap to test now |
| Weather | Temperature, condition, high/low, feels-like, rain chance; wide shows the next 6 hours | Open-Meteo | Hourly |
| Air quality | US AQI with band, PM2.5, PM10 | Open-Meteo air quality | Hourly |
| Sunrise & sunset | Sun's position on its arc, time to sunrise/sunset, daylight | Open-Meteo | Hourly |
| Network meter | Live ↓/↑ speed, last 40 s graph, Wi-Fi and mobile data used today | Android (TrafficStats, usage access for today's totals) | Every second while visible |
| Memory | RAM used and free; tap frees LIFE.OS's own caches | Android | 5 s |
| Temperature | Battery temperature, heat slowdown status and headroom, last-hour graph | Android | 15 s |
| Storage | Free space and a usage bar | Android | On draw |
| World clock | Dubai by default; up to 6 cities with time difference and day/night | On the phone; city search uses Open-Meteo | Every minute |
| Countdown | Days left (or since) a date you pick, with progress | On the phone | Every 30 min |

Weather needs a city, typed once (no location permission). Settings → Weather & speed widgets has the city, °C/°F, speed-test interval and Wi-Fi-only switch. Weather, air and sunrise share one call an hour; background jobs run only while one of these tiles is on your home screen. The offline build shows the phone-only tiles.

### Music stage (v2.16)
- **DJ lights** behind Groove and Snake: sweeping ceiling beams, a floor wash and mirror-ball spots, all on the beat.
- **Lyrics**: time-synced lines in bold rainbow letters that glide in one by one and ride a wave with the bass (standard build, from lrclib.net, then api.lrcmux.dev).
- **Room music**: when the phone plays nothing, the visualizer listens through the microphone and dances to a speaker nearby. Levels only, nothing recorded.
- **Brightness sun** in the corner: touch and slide. **Double-tap to close**; one tap only shows the hint.
- **Tidy on lock**: LIFE.OS frees its own image and lyrics caches when the screen turns off and whenever Android asks for memory.

### Moments (v2.15)
At most one a day, dismissed with a tap, switchable off in Settings → Moments:
- **Morning** (first visit home, 5–11 AM): greeting, today's open tasks, next alarm, lifespan, yesterday's screen time, one-tap 50-minute focus.
- **Night journal** (after 9 PM): one question, answered by voice or typing, saved to Notes. Also `journal <text>` in search.
- **Weekly review** (Sunday evening or Monday morning, or long-press home → Weekly review): focus sessions, habits kept, screen time vs last week, jobs applied, notes captured.
Everything is computed on the phone; nothing is sent anywhere.

### Swipe back (v2.14.1)
Every panel closes the same way: a short drag or a flick. The panel follows your finger, and carousels or sliders inside it keep their own swipes. Over a web page, start the swipe at the screen edge.

## Gestures and actions

Configurable: swipe up, swipe down, double tap, pinch in, pinch out, two-finger swipe up, two-finger swipe down, home button while home.

Actions: app drawer, search, notification panel, system notification shade, quick settings, standby screen, lock screen, open any app, torch, config, vault, edit home, first page, show/hide status bar, news feed.

Per icon:
- **Swipe-up actions** (Nova): swipe up on a home icon to open another app, e.g. swipe up on Phone for WhatsApp.
- **Covers** (Action Launcher): a folder that looks like its first app. Tap opens that app, swipe up opens the folder.

## Icons and folders
- Shapes: system, circle, squircle, rounded square, square, teardrop
- **Themed icons**: Android 13 monochrome icons tinted to the theme; other icons tinted to match
- Icon packs (ADW / Nova), size 80–130 %, labels on/off
- **Notification badges**: dot or count, on apps and folders
- Rename apps; hide apps in the **vault** (fingerprint / PIN)
- **App lock**: chosen apps ask for fingerprint or PIN when opened from LIFE.OS
- Unlock animation (fingerprint scan or face-mesh scan) around Android's own biometric prompt; can be switched off

## App drawer and search
- Grid (3–6 columns) or list, A–Z or most used
- **Recent apps** in thumb reach: a row at the bottom of the drawer (or the top), and optionally above the dock on the home screen. Choose 4 to 10 apps, labels on or off. Counts apps opened from LIFE.OS, plus apps opened elsewhere if you allow usage access. History stays on the phone; Clear forgets it
- **Search bar at the bottom** of the drawer, as an option
- **Private space** (Android 15+): its own tab with lock and unlock; work profile apps get a Work tab
- **Automatic category tabs** (Smart Launcher style) from Android's own app categories: Social, Productivity, Games, Audio, Video, Photos, News, Maps…
- **New** tab (installed in the last 7 days), **Work** tab (work profile)
- A–Z fast scroller; swipe down at the top to close
- **Offline search** (Kvaesitso style):
  - fuzzy app matching, including initials (`gm` → Google Maps)
  - **calculator**: `+ − × ÷ ^ %`, brackets, `sqrt sin cos tan log ln abs pi e`; tap a result to copy
  - **unit converter**: length, mass, volume, data, time, speed, temperature (`5 km to mi`, `72 f in c`, `2.5 gb to mb`)
  - settings shortcuts and actions (`wifi`, `battery`, `dnd`, `vault`, `standby`, `torch`…)
  - hand-off to your browser for web search

## App Library
Swipe left past the last home page (or anywhere in list home).
- Apps sorted into folders automatically, on the phone: **UPI & payments, Banking, Investing, Quick delivery, Food, Shopping, Entertainment, Travel & rides, Social, AI, Work & productivity, Government & ID, Recharge & bills, Health & fitness, Learning, News & reading, Games, Photos & creativity, Utilities, Other**, plus **Suggestions** (recent apps) and **Recently added**
- Cards in the iOS App Library style: tap one of the big icons to open that app, tap the small cluster to open the whole folder
- **Your own folders**: create, rename (built-in ones too), reorder, delete; long-press any app to move it to another folder or back to its automatic one
- Search at the top; swipe right to go back

## Media
Swipe left from the App Library. The screen is split in two.
- **Top: one fixed browser tab on YouTube.** Always opens YouTube's home page; YouTube's own search, thumbnails, history and recommendations; full-screen button fills the screen and turns sideways. Back, home and reload buttons; start page can be changed
  - **Continue in Brave**: hands the video to Brave at the same second, for screen-off and lock-screen play (turn on Background play in Brave). LIFE.OS doesn't block YouTube ads or play YouTube in the background itself
  - Whatever is playing in Brave, YouTube or another browser shows under the tab with its controls
- **Bottom: music.** What's playing in any app (Spotify, YT Music, Brave, LIFE.OS) with controls, seek, app switcher and **time-synced lyrics** (LRCLIB). Then LIFE.OS's own player, which keeps playing in the background with a media notification and lock-screen controls:
  - **Hindi radio** and **English radio**: live stations from the Radio Browser directory (Bollywood, Hindi, top 40, pop)
  - **On phone**: songs saved on your phone
  - **Free songs**: full Creative Commons songs from Jamendo (add your free client ID)
  - **Favourites** (star any song or station) and **History**, kept on the phone
- **Resize and swap**: drag the bar between the sections with a finger (snaps to 10%, ¼, ⅓, ½, ⅔, ¾, 90%), tap its size label for presets, the arrows to swap the two, double-tap to reset. At 10% a section keeps only its buttons (browser toolbar, or a mini player)
- Android doesn't let one app show another app (like Brave) inside itself, so the top tab is LIFE.OS's own browser

## Music visualizer
Two styles while anything plays, in any app (long-press to switch):
- **Groove** (default): catches the beat in the live sound. The song's album art turns like a vinyl record in the centre and punches on every kick; a colour-wheel ring of 96 mirrored bars, an orbit with circling dots and beat rings around it; six silk ribbons below, each following its own slice of the music from bass to highs, glowing where they overlap; a halo that breathes with the beat, dust that drifts up with the highs, sparks on strong beats; the whole scene nods on every beat; curated palettes change every 16 beats
- **Snake**: a neon rainbow snake roams the screen, curls into loops, grows music bars along its body and lunges on the beat
- **Sync to music** (recommended) makes it follow the real beat; a button on the screen asks once
- **On lock**: lock the phone while music plays and the screen comes back on, dim and almost all black, with the snake running over the lock screen; it sleeps again 20 seconds after the music stops. Uses Android's full-screen notification (how alarm screens appear), since no app can draw on a screen that's off
- **In standby** and as the **screen saver** while charging, whenever music plays
- **Real music bars** (optional): reads the sound the phone plays through Android's audio Visualizer. Android puts that behind the microphone permission; nothing is recorded or stored. Off, the bars follow a made-up beat
- **Snake button**: on the music card, as a Control Center tile, or any gesture. One tap locks the phone (if screen lock is allowed for LIFE.OS) and brings the snake up over the lock screen
- Clock and song name; tap to leave. Preview in Config → Music snake

## Command bar
Type in the drawer search and press Enter:
`note buy milk` · `todo ship login` · `timer 25` / `timer 1h30` / `timer 90s` · `alarm 6:30` · `remind call mom at 6pm` · `focus 50` · `limit instagram 30` · `call 98…` · `sms 98… on my way` · `wa 98… hi` · `mail me@x.com Hello` · `yt arijit` · `play kesariya` · `job react dubai` · `map connaught place` · `g kotlin flows` · `define serendipity`.
Typing just the word (`timer`) shows what it does. Alarms, timers, messages, maps and music are handed to your own apps.

## Mindful use
- **Daily limits**: long-press any app → Daily limit (15 min to 2 h, or "pause before opening"). Opening it from LIFE.OS shows a short breathing pause with how long you've used it today; "Not now" is the bigger button
- **Focus mode reshapes the launcher**: during a focus session, distracting apps (your limited apps plus Social, Entertainment and Games, adjustable) are dimmed on home, hidden from the drawer and paused before opening; their notifications are held in Control Center; the characters rest; optional Do not disturb
- Covers apps opened from LIFE.OS. Android doesn't let a launcher step in when an app opens from a notification or recents

## Stability and battery
- **Tests in CI**: the command, time, calculator, search and salary parsers are unit-tested before every release build
- **Error log on the phone**: crashes and screens that failed to draw are written to a small log (Config → About → Error log) that you can share or clear. Nothing is sent automatically
- A widget, character or visualizer that fails to draw is skipped instead of taking the home screen down
- **Calm animations on low battery**: below 20% or in Android's power saving, the characters rest and visualizers drop to a slower frame rate
- The app list refreshes in the background when you come home, so returning to the home screen doesn't stutter

## Rotation
- Follows Android's auto-rotate: turns with the phone when it's on, and stays in the orientation you locked (portrait or landscape) when it's off. Or fix it to portrait or landscape in Config
- Everything adapts sideways: more drawer, library and tile columns; home icons drop their labels when cells get short

## Notifications and status bar
- **Control Center** (swipe down on home): time, date and battery; Internet and Bluetooth cards; **up to 24 tiles** you pick and order (five per row); brightness with auto, and media, ring and alarm volume sliders; now playing
  - Tiles that switch right there: torch, Do not disturb, auto-rotate, auto-brightness, sound/vibrate/silent, focus timer. Wi-Fi, mobile data, Bluetooth, location, airplane, hotspot, NFC and cast show their live state and open Android's own panel, since Android 10+ doesn't let apps switch those. Long-press a tile for its full settings
  - Notifications sorted into **Conversations, Notifications and Silent**, grouped by app with "N more", message threads shown, the app's own buttons, **quick reply**, snooze 1 hour, per-app clear, swipe left or right to dismiss
  - Swipe up to close; pull down again at the top to open Android's own shade
  - **Little characters**: built mix-and-match from 24 body shapes, colours, 7 eye styles and 6 mouths, playing 22 behaviours anywhere on the screen: peeking from behind cards and icons, from every edge, hanging from the top, climbing a card's side, walking a card's edge, waddling, hopping, rolling, dropping in with a bounce, floating, thinking with a bubble, sleeping, dancing, spinning, waving, sneezing, and pair scenes (meeting with a heart, chase, hide and seek, conga). Up to five at once, and the director avoids repeating recent characters, scenes and places. Tap one and it jumps; scroll and the peekers duck
  - Android doesn't let any app replace its system notification shade, so Control Center is LIFE.OS's own pull-down
- **Quick tiles**: torch, internet, Bluetooth, volume, do not disturb, display, standby, settings
- **Media card** with artwork and controls
- **LIFE.OS status bar** (optional): time, notification app icons, Wi-Fi, mobile data, battery; pull down for Android's shade
- Notification previews in the list home; badges on icons

## Standby and always-on
A pure-black, always-on style screen that shifts a little every minute to protect OLED panels.
- Clocks: digital, analog, stacked, words; accent-coloured clock option; brightness 2–60 %
- Blocks: date, next alarm, battery, now playing, focus timer, lifespan bar, notification icons, each on/off
- Open it by gesture, quick tile or search; as **Android's screen saver** while charging/docked; or automatically on charge
- Shows over the lock screen when opened; tap to leave

## Discover (news feed)
*Standard build.* Swipe right on the first home page (anywhere in list/minimal home).
- **dev.to** for your tags (default: nextjs, react, typescript, javascript, laravel, php, wordpress, ai, webdev)
- **Hacker News** front page, **trending GitHub repos** (last 7 days), **Lobsters**
- **Top stories** carousel with cover images, source and tag chips, **Latest** cards with reactions, comments and read time
- Bottom bar: For you · Saved · Search (searches titles, descriptions and tags)
- Cached on the phone so it opens instantly; refreshes at most every 30 minutes while open

- **Reddit**: your subreddits (default programming, webdev, reactjs, nextjs, laravel, cscareerquestions), posts and comments read in the app, no account

### Trending
Tech first, then a short look at the world. Bottom bar → ⚡.
- **Tech hashtags this week** from the top dev.to and Lobsters posts, with counts; tap one to filter your feed
- **People to follow in tech**: this week's most-loved dev.to authors and the developers behind rising GitHub repos
- **Rising on GitHub**: most-starred new repos this week
- **Trending searches** (Google, your country: IN by default), **In the news** and **Most read today** (Wikipedia), which show the people and events everyone is looking up. World trends can be turned off
- X/Twitter trends aren't included: there's no free public source

### Jobs
A tab in Discover for finding high-paying remote work and jobs in Dubai and the Gulf, without doomscrolling job sites.
- Real listings from **Remotive, RemoteOK, Jobicy, Himalayas, Arbeitnow** and the monthly **HN "Who is hiring"** thread (public APIs, no account or key)
- Ranked on the phone by your skills, pay, perks and freshness. **Today's best matches** shows ten; the rest only if you ask
- Salaries converted to **USD per year**; minimum-pay filter; "open to India, worldwide or the Gulf" filter
- **Perk tags** read from the listing: Housing, Food, Visa, Flights, Relocation, Tax-free, Health, Equity
- Filters: Top · Remote · Gulf · With perks · **Tracker** (Saved → Applied → Interview → Offer → Closed, with notes). The tracker stays on the phone
- **One-tap searches** with your role filled in: LinkedIn (Dubai, Remote, Gulf), Naukrigulf, Bayt UAE, Indeed UAE, GulfTalent, Naukri remote. They open the installed app, where you're already signed in
- **LinkedIn:** LIFE.OS never signs in to LinkedIn or reads your account (LinkedIn offers no such access to apps). It opens your LinkedIn app with the search ready, and "On LinkedIn" on any job finds that company's listing there

### Reading in the app
Stories open inside LIFE.OS, not in your browser.
- **dev.to** articles and **GitHub READMEs** render natively: headings, links, images, scrollable code blocks
- **Hacker News** and **Lobsters** links open in an in-app page with an automatic **Reader view**; switch between reader and web page any time
- **Discussion** threads from dev.to, Hacker News and Lobsters under each story
- Text size, reading progress bar, share, copy link, open original
- **Save** a story to read it later, offline; saved stories live only on your phone
- The in-app page runs with cookies off, no file access and no mixed content; its cache, storage and history are wiped when you close the story

## Widgets
At a Glance · Clock · Watch face · Now playing · Month · Battery · any Android widget from your other apps, plus:
- **Notes**: type, **speak (voice to text)** or **record a voice memo**; latest notes listed, tap to edit or play
- **Screen time**: today's total, more or less than yesterday, unlocks, top apps; taller sizes add the last 7 days
- **Phone**: battery and temperature, storage, memory, network, time since restart
- **Time gone**: today, this week, month and year as progress bars
- **Motivation**: a new line every hour; tap for the next, add your own
- **Habits**: tick daily, last 7 days as dots, streaks
- **Focus** (25/50/90 min, streak, last 7 days chart) · **Lifespan** (your life in weeks, this year's 52 weeks as dots) · **Today** (three tasks; unfinished ones carry over)
- **Add dashboard page** (long-press home → Add dashboard page) lays out Motivation, Screen time, Time gone, Phone and Habits on a new page
- Every text box has a **mic** for speaking instead of typing (Android's speech recognizer). Control Center has a **Voice note** tile

## Theme
- **Living background** (Config → Look): slow-drifting colour fields that follow the time of day (dawn peach, day blue, golden-hour amber, night indigo) and breathe with your music. As a soft glow over your wallpaper, or replacing it. Runs only while the home screen shows; holds still on low battery
- Presets: follow system, Graphite, Paper (light), AMOLED, Signal (original LIFE.OS teal)
- **Colours from your wallpaper** (Material You on Android 12+)
- Accent: from wallpaper, mint, blue, amber, coral, violet, lime, chalk
- Font: Inter, system or JetBrains Mono; corner roundness; wallpaper dimming or solid background

## Privacy and permissions

**No ads, analytics, crash reporters, accounts or third-party libraries.** The APK holds this repo's Kotlin, the Kotlin standard library and two open fonts. Release builds aren't obfuscated, so anyone can compare the APK with the source.

| Permission | When | Why |
|---|---|---|
| `INTERNET` | Standard build only | News feed. Story lists come only from `dev.to`, `hn.algolia.com`, `api.github.com`, `lobste.rs`, `www.reddit.com`; trends only from `trends.google.com` and `en.wikipedia.org` (plus the sources above); job lists only from `remotive.com`, `remoteok.com`, `jobicy.com`, `himalayas.app`, `www.arbeitnow.com`. When you open a story, its images and (for linked articles) the article page load from that story's own site. HTTPS only; no cookies or identifiers |
| `ACCESS_NETWORK_STATE` | Install | Wi-Fi / mobile icons in the LIFE.OS status bar (connection type only) |
| `EXPAND_STATUS_BAR` | Install | Gestures that open Android's shade or quick settings |
| `REQUEST_DELETE_PACKAGES` | Install | Uninstall opens Android's own confirmation |
| `USE_BIOMETRIC` | Install | Vault, app lock, layout unlock |
| `VIBRATE` | Install | Haptics |
| `PACKAGE_USAGE_STATS` | Off until you allow it | "Most used" drawer sort |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK` | Only while you play radio or songs | Keeps the Media player going in the background with a media notification. Stops when you stop |
| `POST_NOTIFICATIONS` | Asked the first time you play | Shows the player's media notification |
| `READ_MEDIA_AUDIO` (`READ_EXTERNAL_STORAGE` on Android 12 and older) | Asked when you open "On phone" | Lists songs saved on the phone. Nothing leaves the phone |
| `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS` | Asked the first time you record a voice memo or turn on "Real music bars" | Voice memos in the Notes widget (saved on the phone only), and music snake bars from Android's audio Visualizer. Nothing is sent anywhere |
| `USE_FULL_SCREEN_INTENT` | Off until you turn on "Show when I lock the phone" (Android 14+ asks you) | Wakes the screen to the music snake when you lock while music plays |
| `ACCESS_NOTIFICATION_POLICY` | Off until you allow Do Not Disturb access | Do not disturb and silent-mode tiles in Control Center |
| `WRITE_SETTINGS` | Off until you allow "Modify system settings" | Brightness slider, auto-brightness and auto-rotate tiles |
| `ACCESS_HIDDEN_PROFILES` | Android 15+, only while LIFE.OS is your home app | Lists apps in **Private space** under their own drawer tab, with lock and unlock. They never appear in All, search or suggestions |
| Bind widget | Asked per app | Placing other apps' widgets |

| Motion sensor (no permission needed) | Only while a LIFE.OS live wallpaper is on screen | Tilt effects in the wallpaper. Nothing is stored |
| `READ_PHONE_STATE`, `READ_CALL_LOG`, `ANSWER_PHONE_CALLS` | Off until you turn on the Caller screen | See that a call is ringing and its number, and answer or decline it from the caller screen. Call history isn't read; nothing is stored or sent |
| `READ_CONTACTS` | Optional, asked with the Caller screen | Shows the caller's name. Only the ringing number is looked up |
| `ACCESS_COARSE_LOCATION` | Only when you tap "Use my location" for weather | Sets your weather city once; no tracking, no background location |
| `CALL_PHONE`, `WRITE_CALL_LOG`, `WRITE_CONTACTS` (plus phone, call log and contacts) | LIFE.OS Phone, granted by Android when you make LIFE.OS the default phone app | Place calls; show recents and mark missed calls seen; star favourites. Call history, contacts, notes and block rules stay on the phone; nothing is uploaded |

Never requested: location, SMS, camera, files/photos, calendar data, accounts, accessibility, `QUERY_ALL_PACKAGES`. To list your apps, the manifest declares only a `<queries>` entry for apps with a launcher icon, the standard way launchers do it.

CI checks every release: the offline build fails if `INTERNET` appears; the standard build fails if it adds anything except `INTERNET`. Releases list checksums, the signing certificate and exact permissions. See [SECURITY.md](SECURITY.md). Settings stay on the phone, excluded from Google backup and device transfer.

## Moving to a new phone
Config → Backup → **Export** saves layout, folders, dock, favourites, theme, gestures, hidden and locked apps and widget data to a file you choose (Drive, USB, anywhere). On the new phone: install LIFE.OS → Config → Backup → **Import**. Widgets from other apps need re-adding, because their ids belong to the old phone.

## Install
1. Open the download link on your phone and open the file.
2. Allow your browser to install apps when Android asks.
3. If Play Protect offers a scan, let it. If it says the developer is unknown: More details → Install anyway.
4. Open LIFE.OS, pick a home style, tap **Set as home**.

Android 13+: if notification access is greyed out, App info → ⋮ → Allow restricted settings. Vivo: allow LIFE.OS background activity in Settings → Battery. Full guide: [docs/INSTALL.md](docs/INSTALL.md). From January 2027 Google requires developer verification for sideloaded apps worldwide; `adb install` keeps working regardless.

## Build from source
JDK 17, Android SDK 35:
```bash
git clone https://github.com/madmak787/lifeos-launcher.git && cd lifeos-launcher
./gradlew assembleStandardRelease assembleOfflineRelease
```
Releasing: put the new version in `VERSION` and push to `main`; CI tags, signs, audits and publishes ([docs/RELEASING.md](docs/RELEASING.md)).

## What Android doesn't allow
No launcher can replace the system lock screen, built-in always-on display or notification shade without root, so LIFE.OS doesn't pretend to. It offers standby (over the lock screen and as a screen saver), its own notification panel and status bar instead. App lock covers apps opened from LIFE.OS, not from notifications or recents. Android draws the fingerprint/face prompt itself; LIFE.OS animates around it.

## Credits
Code: MIT ([LICENSE](LICENSE)) · Fonts: [Inter](https://github.com/rsms/inter), [JetBrains Mono](https://github.com/JetBrains/JetBrainsMono) (SIL OFL 1.1) · Design rules: [unslop by @heydamir](https://github.com/heydamir/unslop) (CC BY 4.0) · Characters: Robot Expressive by Tomás Laulhé/Quaternius and Don McCurdy (CC0); Fox by PixelMannen (CC0), rig and animation by [@tomkranis](https://sketchfab.com/tomkranis) (CC BY 4.0); KayKit Character Packs by [Kay Lousberg](https://kaylousberg.com) (CC0); 3D Godot Robot by Ariana Chow ([@AGChow](https://github.com/AGChow), CC0); Kenney's Starter Kit 3D Platformer character by [Kenney](https://kenney.nl) (CC0) · Game: Libbet and the Magic Floor by Damian Yerrick (zlib) · Built by Mohd Amir Khan ([@madmak787](https://github.com/madmak787), [khanamir.me](https://khanamir.me))

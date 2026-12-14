# Launcher research (December 2026)

What the leading Android launchers do well, in depth, and what LIFE.OS 2.0 takes from each.
Status of each project is as of December 2026.

## The field

| Launcher | Model | State in 2026 | Known for |
|---|---|---|---|
| **Nova** | Grid, pages, dock, drawer | Founder left Sept 2025; sold to Instabridge Jan 2026, now with ads/subscription | Deepest customisation: gestures, icon swipe actions, lock desktop, subgrid, drawer groups, backup |
| **Niagara** | Single vertical list | Active | Wave alphabet, inline notifications under favourites, one-hand use, media card |
| **Smart Launcher 6** | Home page + categorised app page | Active (6.6) | Automatic app categories, ambient theme from wallpaper, smart search, built-in responsive widgets, widget stacks |
| **Lawnchair** | Pixel/Launcher3 based | Active (15 beta) | Pixel look, At a Glance, Material You, icon shapes, themed icons, imports Nova backups, device-admin lock |
| **Kvaesitso** | Search-first, widget panel | Active (1.41, F-Droid) | Global search with calculator and unit converter, built from scratch, own widgets, no AOSP code |
| **Action Launcher** | Grid | Maintained | Quicktheme (colours from wallpaper), Covers (folder hidden behind an icon), Shutters (swipe icon to see its widget), Quickdrawer |
| **Microsoft Launcher** | Grid + feed | Maintained | Feed, sticky notes, to-do, calendar |
| **Hyperion** | Grid | Maintained | Per-element colours and fonts |
| **Olauncher / Before** | Text-only list | Active | Minimal, distraction-free home |

## Feature catalogue and what LIFE.OS does with it

✓ = in 2.0 · ◐ = partial · → = later · ✗ = not possible on Android without root

### Home screen
| Feature | From | LIFE.OS 2.0 |
|---|---|---|
| Multiple pages, configurable grid (3–7 × 4–9) | Nova, Lawnchair | ✓ |
| Drag and drop with page-edge flipping | all grid launchers | ✓ |
| Drop app on app → folder; drop on folder → add | Nova, Pixel | ✓ |
| Remove / App info / Uninstall drop targets while dragging | Pixel, Nova | ✓ |
| **Lock layout** — no moving, removing, resizing or adding; long-press shows "Layout is locked" with unlock | Nova "Lock desktop", Action, Smart | ✓ (Config + home menu, optional biometric to unlock) |
| Widget resize with handles | Nova | ✓ |
| Subgrid (half-cell) positioning | Nova | → |
| Widget overlap | Nova | → |
| Infinite page scroll | Nova | ✓ |
| Page transition effects | Nova | ✓ slide, depth, fade |
| Dock: 0–7 icons, background on/off | all | ✓ |
| Search pill on home | Pixel, Nova | ✓ (opens search) |
| At a Glance: date, next alarm, battery while charging, now playing, focus timer | Pixel, Lawnchair, Smart | ✓ |
| Auto-add new apps to home | Lawnchair | ✓ option |

### Alternative home layouts
| Feature | From | LIFE.OS 2.0 |
|---|---|---|
| List home: favourites as large labels | Niagara | ✓ |
| Wave alphabet on the screen edge | Niagara | ✓ |
| Notification preview under each favourite | Niagara | ✓ |
| Media card on home | Niagara, Smart | ✓ |
| Text-only minimal home | Olauncher, Before | ✓ |
| Search-first home with widget panel | Kvaesitso | ◐ (search + glance; widget panel →) |

### Icons
| Feature | From | LIFE.OS 2.0 |
|---|---|---|
| Icon shape: system, circle, squircle, rounded square, square, teardrop | Lawnchair, Smart | ✓ |
| Themed (monochrome) icons tinted with the theme | Pixel, Lawnchair, Smart | ✓ |
| Icon packs (ADW/Nova appfilter) | all | ✓ |
| Icon size, label on/off, label lines, label size | Nova | ✓ |
| Rename apps | Nova | ✓ |
| Notification badges: dot or count | Nova | ✓ |
| Per-app icon picked from a pack | Nova | → |

### Gestures and actions
| Feature | From | LIFE.OS 2.0 |
|---|---|---|
| Swipe up, swipe down, double tap, pinch in, pinch out, two-finger up/down, home-button-while-home | Nova, Smart | ✓ |
| Actions: drawer, search, notification panel, system shade, quick settings, standby, lock, open app, torch, config | Nova, Lawnchair | ✓ |
| **Icon swipe actions** (swipe up on an icon opens another app or shortcut) | Nova | ✓ |
| **Covers**: folder looks like an app; tap opens the first app, swipe up opens the folder | Action, Nova | ✓ |
| Shutters: swipe an icon to see that app's widget | Action | → |
| Double tap to lock via optional device admin (off by default) | Nova, Lawnchair | ✓ optional |

### App drawer and search
| Feature | From | LIFE.OS 2.0 |
|---|---|---|
| Grid or list, columns, A–Z or most used | Nova | ✓ |
| **Automatic categories** (games, social, productivity…) as tabs | Smart Launcher | ✓ from Android's app category data |
| Work profile tab | Pixel | ✓ |
| Recently installed section | Niagara | ✓ |
| Hide apps (vault behind biometric) | Nova, Smart | ✓ |
| Fuzzy search with initials | Kvaesitso | ✓ |
| Calculator in search | Kvaesitso, Smart | ✓ |
| Unit converter (length, mass, temperature, volume, data, speed, time) | Kvaesitso | ✓ |
| Settings shortcuts and commands in search | Kvaesitso | ✓ |
| Web search hand-off to your browser | all | ✓ (LIFE.OS stays offline) |
| Contacts / calendar / file search | Kvaesitso, Smart | → (needs permissions LIFE.OS deliberately doesn't hold) |

### Theme
| Feature | From | LIFE.OS 2.0 |
|---|---|---|
| Colours from wallpaper / Material You | Smart "ambient", Action "Quicktheme", Lawnchair | ✓ |
| Presets: Graphite, Paper (light), AMOLED, Dynamic, Signal | Hyperion | ✓ |
| Light / dark / follow system | all | ✓ |
| Accent picker | all | ✓ |
| Fonts | Smart, Lawnchair | ✓ Inter, system, mono |
| Corner radius / density | Smart | ✓ |
| Wallpaper scrim | Niagara, Smart | ✓ |

### Notifications, status bar, lock screen, always-on
| Feature | From | LIFE.OS 2.0 |
|---|---|---|
| Notification panel inside the launcher, grouped, swipe to dismiss | Niagara, Smart | ✓ |
| Media controls | Niagara, Smart | ✓ |
| Custom status bar (time, network, battery, notification icons) when the system bar is hidden | Action ("hide status bar") | ✓ |
| Replace the system notification shade | — | ✗ Android doesn't allow it |
| Replace the lock screen | — | ✗ only with root or insecure overlays; LIFE.OS won't fake one |
| **Standby / always-on style display** | Pixel Standby, Samsung AOD | ✓ as Android screen saver (charging/docked) and as a standby screen that can show over the lock screen when you open it |

### Data
| Feature | From | LIFE.OS 2.0 |
|---|---|---|
| Backup and restore layout + settings | Nova, Niagara, Lawnchair | ✓ JSON via file picker |
| Import from another launcher | Lawnchair (Nova import) | → |

## Sources

- Android Authority: launcher ranking (Oct 2026); Nova under Instabridge (Feb, Apr 2026); Kvaesitso hands-on
- heise.de: Nova Launcher new owner (Jan 2026)
- itechguides: Niagara and Lawnchair fact sheets (Oct 2026)
- APKMirror changelogs: Smart Launcher 6.x, Lawnchair 15 beta
- F-Droid: Kvaesitso 1.41
- Android Central / 9to5Google: Action Launcher Covers, Shutters, Quicktheme
- Nova Play listing and Nova tips (TechPP, Beebom, NextPit)

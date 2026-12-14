# Design (2.0)

Built with unslop by @heydamir as the rule set.

| | |
|---|---|
| Product | A home screen that gets you to the right app fast, shows what matters at a glance, and lets you shape every surface |
| Character | calm, precise, tactile |
| World | a well-made watch dial: matte surfaces, one signal colour, clear numerals |
| Moments | the At a Glance line and the wave alphabet |
| Signature | the `[ ]` bracket from the LIFE.OS wordmark, kept for the app icon |

Rules in code (`theme/Theme.kt`): one tinted neutral ramp per theme, three text roles, one accent (from the wallpaper or chosen), 4 dp spacing grid, Inter 400/500/600, tabular figures, one easing curve `cubic-bezier(0.22,1,0.36,1)`, no gradients or glows on the home screen. Text drawn on wallpaper gets a soft drop shadow for legibility only.

The one deliberate exception is the optional unlock animation (fingerprint / face scan, terminal log), which the owner asked for. It plays only while unlocking and can be switched off in Config.

Architecture: Kotlin, Android framework only, all UI drawn in code. No AndroidX, no Compose, no image or animation libraries. Feature research: [LAUNCHER-RESEARCH.md](LAUNCHER-RESEARCH.md).

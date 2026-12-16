package me.khanamir.lifeos.ui

import android.app.Activity
import android.app.DatePickerDialog
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.khanamir.lifeos.data.Actions
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * The setup guide: a few short pages after install (and any time from Settings → About → Setup guide).
 * Every step can be skipped; everything it sets is also in Settings. Nothing is turned on without a tap.
 */
class Guide(private val act: Activity, private val host: FrameLayout, private val hooks: Hooks) {
    interface Hooks {
        fun isHome(): Boolean
        fun askHome()
        fun setHomeMode(mode: Int)
        fun notificationsOn(): Boolean
        fun usageOn(): Boolean
        fun openNotificationAccess()
        /** Called when the guide closes; [lookChanged] means the screen should restart to apply a new colour. */
        fun done(lookChanged: Boolean)
    }

    private val prefs = Prefs.get(act)
    private val p get() = Theme.p
    private var page = 0
    private val pages = 8
    private var lookChanged = false
    private val view = FrameLayout(act).apply { setBackgroundColor(Theme.p.bg); isClickable = true; elevation = Theme.dp(20) }
    private val body = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    val isOpen get() = view.parent != null

    fun show() {
        if (isOpen) return
        page = 0
        val scroll = ScrollView(act).apply { isFillViewport = true; addView(body, ViewGroup.LayoutParams(-1, -2)) }
        view.removeAllViews()
        view.addView(scroll, FrameLayout.LayoutParams(-1, -1).apply { bottomMargin = Theme.dpi(96) })
        view.addView(footer, FrameLayout.LayoutParams(-1, Theme.dpi(96), Gravity.BOTTOM))
        host.addView(view, FrameLayout.LayoutParams(-1, -1))
        render()
        view.alpha = 0f; view.animate().alpha(1f).setDuration(220).start()
    }

    /** Refreshes ticks after coming back from Android settings. */
    fun refresh() { if (isOpen) render() }

    /** Back steps back a page; on the first page it closes the guide. Returns true if handled. */
    fun back(): Boolean { if (!isOpen) return false; if (page > 0) { page--; render() } else close(); return true }

    private fun close() {
        view.animate().alpha(0f).setDuration(180).withEndAction { host.removeView(view); hooks.done(lookChanged) }.start()
    }

    // Footer: dots, Skip and Next.
    private val dots = object : View(act) {
        val pt = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: Canvas) {
            val r = Theme.dp(3.5f); val gap = Theme.dp(14); val x0 = width / 2f - (pages - 1) * gap / 2
            for (i in 0 until pages) { pt.color = if (i == page) p.accent else p.text2 and 0x55FFFFFF; c.drawCircle(x0 + i * gap, height / 2f, if (i == page) r * 1.3f else r, pt) }
        }
    }
    private val skip = TextView(act).apply { Theme.style(this, p.text2, 15f, Type.medium); gravity = Gravity.CENTER; setPadding(Theme.dpi(20), 0, Theme.dpi(20), 0); setOnClickListener { close() } }
    private val next = TextView(act).apply { Theme.style(this, Theme.onColor(p.accent), 15f, Type.semibold); gravity = Gravity.CENTER; setPadding(Theme.dpi(26), 0, Theme.dpi(26), 0)
        background = roundBg(p.accent, 24f); setOnClickListener { if (page < pages - 1) { page++; render() } else close() } }
    private val footer = FrameLayout(act).apply {
        addView(dots, FrameLayout.LayoutParams(-1, Theme.dpi(12), Gravity.TOP).apply { topMargin = Theme.dpi(4) })
        addView(skip, FrameLayout.LayoutParams(-2, Theme.dpi(48), Gravity.START or Gravity.BOTTOM).apply { setMargins(Theme.dpi(8), 0, 0, Theme.dpi(22)) })
        addView(next, FrameLayout.LayoutParams(-2, Theme.dpi(48), Gravity.END or Gravity.BOTTOM).apply { setMargins(0, 0, Theme.dpi(20), Theme.dpi(22)) })
    }

    private fun render() {
        body.removeAllViews()
        body.setPadding(Theme.dpi(24), Theme.dpi(72), Theme.dpi(24), Theme.dpi(24))
        when (page) {
            0 -> welcome(); 1 -> homeApp(); 2 -> layout(); 3 -> colour(); 4 -> lifeLine(); 5 -> access(); 6 -> gestures(); else -> explore()
        }
        skip.text = if (page == pages - 1) "" else "Skip setup"
        next.text = when (page) { 0 -> "Start"; pages - 1 -> "Done"; else -> "Next" }
        dots.invalidate()
    }

    // Building blocks ------------------------------------------------------------------------------------
    private fun badge(glyph: String) = body.addView(object : View(act) {
        val pt = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: Canvas) {
            pt.color = p.accent and 0x33FFFFFF; c.drawCircle(height / 2f, height / 2f, height / 2f, pt)
            Glyphs.draw(c, glyph, height / 2f, height / 2f, height * 0.46f, p.accent)
        }
    }, LinearLayout.LayoutParams(Theme.dpi(64), Theme.dpi(64)).apply { bottomMargin = Theme.dpi(24) })

    private fun title(t: String) = body.addView(TextView(act).apply { Theme.style(this, p.text1, 30f, Type.semibold); text = t; setLineSpacing(0f, 1.05f) })
    private fun text(t: String) = body.addView(TextView(act).apply { Theme.style(this, p.text2, 16f); text = t; setLineSpacing(0f, 1.25f) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(12); bottomMargin = Theme.dpi(20) })

    /** A tappable row: label, detail, and a tick or status on the right. */
    private fun choice(label: String, detail: String?, on: Boolean, status: String? = null, tap: () -> Unit) {
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(Theme.dpi(18), Theme.dpi(14), Theme.dpi(18), Theme.dpi(14))
            background = roundBg(if (on) p.accent and 0x26FFFFFF else p.surface, 18f, if (on) p.accent else 0); setOnClickListener { tap() } }
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(act).apply { Theme.style(this, p.text1, 16f, Type.medium); text = label })
        if (detail != null) col.addView(TextView(act).apply { Theme.style(this, p.text2, 13.5f); text = detail })
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        if (status != null) row.addView(TextView(act).apply { Theme.style(this, if (on) p.accent else p.text2, 13.5f, Type.medium); text = status; setPadding(Theme.dpi(12), 0, 0, 0) })
        body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(10) })
    }

    // Pages ----------------------------------------------------------------------------------------------
    private fun welcome() {
        badge(Glyphs.HOME)
        title("Welcome to LIFE.OS")
        text("A fast, private home screen with no ads, accounts or trackers.\n\nThis takes about a minute. You can skip any step, and everything here is in Settings later.")
    }

    private fun homeApp() {
        badge(Glyphs.HOME)
        title("Make it your home")
        text("So the home button brings you here. You can switch back any time in Android settings.")
        val held = hooks.isHome()
        choice(if (held) "LIFE.OS is your home app" else "Set LIFE.OS as home", if (held) null else "Android asks you to confirm", held, if (held) "Done" else "Set") { if (!held) hooks.askHome() }
    }

    private fun layout() {
        badge(Glyphs.GRID)
        title("Pick a home style")
        text("You can change it later in Settings → Home.")
        listOf("Grid" to "Pages of apps and widgets, folders, a dock", "List" to "Your favourite apps as a list, with notification previews", "Minimal" to "Just text: calm and quick")
            .forEachIndexed { i, (n, d) -> choice(n, d, prefs.homeMode == i) { hooks.setHomeMode(i); render() } }
    }

    private fun colour() {
        badge(Glyphs.EDIT)
        title("Your colour")
        text("Used for highlights, buttons, rings, widgets and wallpapers. It applies when you finish.")
        val grid = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        var row: LinearLayout? = null
        Theme.ACCENTS.forEachIndexed { i, c ->
            if (i % 4 == 0) { row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }; grid.addView(row, LinearLayout.LayoutParams(-1, Theme.dpi(76))) }
            val isOn = prefs.accent == i
            val label = Theme.ACCENT_NAMES[i]
            row!!.addView(object : View(act) {
                val pt = Paint(Paint.ANTI_ALIAS_FLAG)
                override fun onDraw(cv: Canvas) {
                    val cx = width / 2f; val cy = Theme.dp(24); val r = Theme.dp(20)
                    pt.style = Paint.Style.FILL; pt.color = if (i == 0) p.text2 else c; cv.drawCircle(cx, cy, r, pt)
                    if (i == 0) { pt.color = p.bg; pt.textAlign = Paint.Align.CENTER; pt.textSize = Theme.dp(11); cv.drawText("Auto", cx, cy + Theme.dp(4), pt) }
                    if (isOn) { pt.style = Paint.Style.STROKE; pt.strokeWidth = Theme.dp(2.5f); pt.color = p.text1; cv.drawCircle(cx, cy, r + Theme.dp(5), pt) }
                    pt.style = Paint.Style.FILL; pt.color = p.text2; pt.textAlign = Paint.Align.CENTER; pt.textSize = Theme.dp(11.5f); cv.drawText(if (i == 0) "Wallpaper" else label, cx, Theme.dp(66), pt)
                }
            }.apply { setOnClickListener { prefs.accent = i; lookChanged = true; render() } }, LinearLayout.LayoutParams(0, -1, 1f))
        }
        body.addView(grid)
        choice("Your own colour", "Pick any colour", prefs.accent == Theme.CUSTOM) {
            val pk = ColorPicker(act, if (prefs.accent == Theme.CUSTOM) prefs.accentCustom else p.accent) {}
            android.app.AlertDialog.Builder(act).setTitle("Your colour").setView(pk)
                .setPositiveButton("Use") { _, _ -> prefs.accentCustom = pk.color; prefs.accent = Theme.CUSTOM; lookChanged = true; render() }
                .setNegativeButton("Cancel", null).show()
        }
    }

    private fun lifeLine() {
        badge(Glyphs.CLOCK)
        title("See your time")
        text("Add your birth date for the Lifespan widget and life line: weeks lived and weeks left. It stays on this phone.")
        val set = prefs.birthEpochDay >= 0
        val d = if (set) LocalDate.ofEpochDay(prefs.birthEpochDay) else LocalDate.now().minusYears(25)
        choice(if (set) "Born " + d.format(DateTimeFormatter.ofPattern("d MMMM yyyy")) else "Add birth date", if (set) "Tap to change" else "Optional", set, if (set) "Set" else null) {
            DatePickerDialog(act, { _, y, m, dd -> val nd = LocalDate.of(y, m + 1, dd); if (!nd.isAfter(LocalDate.now())) { prefs.birthEpochDay = nd.toEpochDay(); render() } }, d.year, d.monthValue - 1, d.dayOfMonth).show()
        }
    }

    private fun access() {
        badge(Glyphs.BELL)
        title("Two optional permissions")
        text("Both are off unless you allow them, and both stay on this phone. LIFE.OS works without them.")
        val n = hooks.notificationsOn(); val u = hooks.usageOn()
        choice("Notification access", "Notification dots and previews, music controls, lyrics on the music screen", n, if (n) "Allowed" else "Allow") { if (!n) hooks.openNotificationAccess() }
        choice("Usage access", "Screen time, smart suggestions and data used today", u, if (u) "Allowed" else "Allow") {
            if (!u) try { act.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } catch (e: Exception) {}
        }
        text("More, like the caller screen or the microphone for music sync, is asked only when you turn that feature on.")
    }

    private fun gestures() {
        badge(Glyphs.ARROW)
        title("Gestures on home")
        text("Change any of them in Settings → Gestures.")
        fun line(g: String, a: Int) { if (a != Actions.NONE) choice(g, Actions.NAMES.getOrElse(a) { "" }, false) {} }
        line("Swipe up", prefs.gUp); line("Swipe down", prefs.gDown); line("Two-finger swipe up", prefs.gTwoUp); line("Two-finger swipe down", prefs.gTwoDown)
        line("Pinch in", prefs.gPinchIn); line("Pinch out", prefs.gPinchOut); line("Double tap", prefs.gDouble)
        choice("Long-press an app or widget", "Edit, move, resize, app info", false) {}
        choice("Swipe from the left edge anywhere", "Goes back", false) {}
    }

    private fun explore() {
        badge(Glyphs.STAR)
        title("Worth a look")
        text("A few things that are easy to miss. Tap one to open it in Settings.")
        fun go(label: String, detail: String, section: String?) = choice(label, detail, false) {
            act.startActivity(Intent(act, me.khanamir.lifeos.SettingsActivity::class.java).apply { if (section != null) putExtra("section", section) })
        }
        go("Life Call", "LIFE.OS as your phone app: call screen with your clips, keypad and calls on one screen", "phone")
        go("Life Text", "Messages sorted for you: Important first, OTP copy, bank summary, clean-up", "messages")
        go("Caller screen", "A dancing clip when someone calls: random, or one per contact", "call")
        go("Live wallpaper", "Prism, Galaxy, Aurora, Pulse, your photos or a clip, on home and lock screen", "wallpaper")
        go("Standby and always-on", "Clock faces for charging and night: Glass, Orbit, Dot matrix, Horizon", "standby")
        go("Look and icons", "Colour, corner roundness, icon styles", "look")
        choice("Play and Characters", "Swipe past your last home page: NES and Game Boy games, and animated characters to play with", false) {}
        choice("Music", "India FM, your music and the snake visualizer, from the Media page", false) {}
    }
}

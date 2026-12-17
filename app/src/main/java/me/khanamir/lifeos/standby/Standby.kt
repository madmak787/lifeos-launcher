package me.khanamir.lifeos.standby

import android.app.Activity
import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.service.dreams.DreamService
import android.text.format.DateFormat
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.feed.SignalService
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Always-on style standby face: pure black, large clock, date, next alarm, battery, notification icons.
 * Moves a few dp every minute so nothing burns into an AMOLED panel.
 */
class StandbyView(ctx: Context) : View(ctx) {
    private val prefs = Prefs.get(ctx)
    private val dim = 0xFFB9BCC2.toInt()
    private val big = Theme.text(0xFFE6E7EA.toInt(), 96f, Type.display, tabular = true).apply { textAlign = Paint.Align.CENTER }
    private val mid = Theme.text(dim, 18f, Type.regular).apply { textAlign = Paint.Align.CENTER }
    private val small = Theme.text(0xFF8A8D94.toInt(), 14f, Type.regular, tabular = true).apply { textAlign = Paint.Align.CENTER }
    private var battery = -1; private var charging = false
    private var shiftX = 0f; private var shiftY = 0f
    private val rnd = Random(System.currentTimeMillis())

    private val tick = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_BATTERY_CHANGED) {
                val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val s = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                battery = if (l >= 0) l * 100 / s.coerceAtLeast(1) else -1
                val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            } else {
                shiftX = (rnd.nextFloat() - 0.5f) * Theme.dp(24); shiftY = (rnd.nextFloat() - 0.5f) * Theme.dp(40)
            }
            invalidate()
        }
    }
    private val sig: () -> Unit = { invalidate() }

    init { setBackgroundColor(0xFF000000.toInt()); keepScreenOn = true }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val f = IntentFilter().apply { addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_BATTERY_CHANGED) }
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(tick, f, Context.RECEIVER_NOT_EXPORTED) else context.registerReceiver(tick, f)
        SignalService.addListener(sig)
    }
    override fun onDetachedFromWindow() { try { context.unregisterReceiver(tick) } catch (_: Exception) {}; SignalService.removeListener(sig); super.onDetachedFromWindow() }

    private val faces = Faces(); private val pen = me.khanamir.lifeos.call.AndroidPen()
    // Worked out once a minute rather than on every frame of the moving faces (30 a second).
    private val fDate = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())
    private val fHH = DateTimeFormatter.ofPattern("HH"); private val fhh = DateTimeFormatter.ofPattern("hh"); private val fmm = DateTimeFormatter.ofPattern("mm")
    private val fHm = DateTimeFormatter.ofPattern("HH:mm"); private val fhm = DateTimeFormatter.ofPattern("h:mm")
    private var minuteSeen = -1L; private var dateText = ""; private var h24Seen = false
    private val wordsP by lazy { Theme.text(0xFFE6E7EA.toInt(), 34f, Type.medium).apply { textAlign = Paint.Align.CENTER } }
    private fun minuteCheck(now: LocalDateTime) {
        val m = System.currentTimeMillis() / 60_000
        if (m != minuteSeen) { minuteSeen = m; dateText = now.format(fDate); h24Seen = DateFormat.is24HourFormat(context) }
    }
    private val born = android.os.SystemClock.uptimeMillis()

    override fun onDraw(c: Canvas) {
        val cx = width / 2f + shiftX; var y = height * 0.36f + shiftY
        val now = LocalDateTime.now(); minuteCheck(now)
        val st = prefs.standbyStyle
        if (st >= Faces.FIRST) {
            // New faces: drawn through the shared pen; the moving ones redraw at 30 fps, Orbit every second.
            pen.c = c
            val acc = Theme.p.accent
            y = faces.draw(pen, st, width.toFloat(), height.toFloat(), cx, y, now.hour, now.minute, now.second + now.nano / 1e9f,
                h24Seen, dateText, acc,
                (android.os.SystemClock.uptimeMillis() - born) / 1000f) + Theme.dp(8)
            if (isShown) { if (Faces.animated(st)) postInvalidateDelayed(33) else if (st == 6) postInvalidateDelayed(1000) }
            info(c, cx, y, dateDone = true)
            return
        }
        val clockCol = if (prefs.standbyAccentClock) Theme.p.accent else 0xFFE6E7EA.toInt()
        big.color = clockCol
        val h24 = h24Seen
        when (prefs.standbyStyle) {
            1 -> { val r = minOf(width, height) * 0.28f; drawAnalog(c, cx, y, r, now); y += r + Theme.dp(40) }
            2 -> { // stacked hours over minutes
                big.textSize = minOf(Theme.sp(150f), width * 0.42f)
                val hh = now.format(if (h24) fHH else fhh); val mm = now.format(fmm)
                c.drawText(hh, cx, y - big.textSize * 0.08f, big)
                c.drawText(mm, cx, y + big.textSize * 0.82f, big.apply { color = Theme.withAlpha(clockCol, 0.6f) })
                y += big.textSize * 0.82f + Theme.dp(40)
            }
            3 -> { // words
                val wp = wordsP.apply { color = clockCol }
                words(now).forEachIndexed { i, w -> c.drawText(w, cx, y - Theme.dp(40) + i * Theme.dp(46), wp) }
                y += Theme.dp(80)
            }
            else -> {
                big.textSize = minOf(Theme.sp(110f), width * 0.26f)
                c.drawText(now.format(if (h24) fHm else fhm), cx, y, big)
                y += Theme.dp(44)
            }
        }
        info(c, cx, y, dateDone = false)
    }

    /** Date, alarm, battery, music, life line and notification icons under the clock. */
    private fun info(c: Canvas, cx: Float, y0: Float, dateDone: Boolean) {
        var y = y0; val now = LocalDateTime.now()
        if (prefs.standbyDate && !dateDone) { c.drawText(dateText, cx, y, mid); y += Theme.dp(30) }
        val parts = ArrayList<String>()
        if (prefs.standbyAlarm) nextAlarm(context)?.let { parts.add("Alarm $it") }
        if (prefs.standbyBattery && battery >= 0) parts.add(if (charging) "Charging $battery%" else "$battery%")
        if (prefs.standbyFocus) me.khanamir.lifeos.widgets.Focus.remaining(prefs)?.let { parts.add("Focus $it") }
        if (parts.isNotEmpty()) { c.drawText(parts.joinToString("  ·  "), cx, y, small); y += Theme.dp(28) }
        if (prefs.standbyMedia) nowPlaying()?.let { c.drawText("♪  $it", cx, y, small); y += Theme.dp(28) }
        if (prefs.standbyLife && prefs.birthEpochDay >= 0) {
            val b = java.time.LocalDate.ofEpochDay(prefs.birthEpochDay)
            val total = java.time.temporal.ChronoUnit.DAYS.between(b, b.plusYears(prefs.horizonYears.toLong())).toDouble()
            val pct = (java.time.temporal.ChronoUnit.DAYS.between(b, java.time.LocalDate.now()) / total).coerceIn(0.0, 1.0)
            val w = minOf(width * 0.5f, Theme.dp(220)); val h = Theme.dp(4)
            c.drawRoundRect(cx - w / 2, y, cx + w / 2, y + h, h, h, Theme.fill(0xFF2A2C30.toInt()))
            c.drawRoundRect(cx - w / 2, y, cx - w / 2 + (w * pct).toFloat(), y + h, h, h, Theme.fill(Theme.withAlpha(Theme.p.accent, 0.8f)))
            val weeksLeft = java.time.temporal.ChronoUnit.WEEKS.between(java.time.LocalDate.now(), b.plusYears(prefs.horizonYears.toLong())).coerceAtLeast(0)
            c.drawText(String.format(Locale.US, "%.1f%% of life · %,d weeks left", pct * 100, weeksLeft), cx, y + Theme.dp(22), small); y += Theme.dp(44)
        }
        if (prefs.standbyNotifs) {
            val repo = AppRepository.get(context)
            val pk = SignalService.signals.map { it.pkg }.distinct().take(6)
            val s = Theme.dpi(18); val gap = Theme.dp(10)
            var x = cx - (pk.size * s + (pk.size - 1) * gap) / 2
            val p = Paint().apply { alpha = 170 }
            pk.forEach { pkg -> repo.findByPackage(pkg)?.let { e -> c.drawBitmap(repo.icon(e, s), x, y, p); x += s + gap } }
        }
    }

    private fun nowPlaying(): String? = try {
        val msm = context.getSystemService(android.media.session.MediaSessionManager::class.java)
        val mc = msm?.getActiveSessions(SignalService.component(context))?.firstOrNull { it.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING }
        mc?.metadata?.let { md -> listOfNotNull(md.getString(android.media.MediaMetadata.METADATA_KEY_TITLE), md.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST)).joinToString(" — ").ifBlank { null } }
    } catch (e: Exception) { null }

    private fun words(t: LocalDateTime): List<String> {
        val n = listOf("twelve", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven")
        val m = (t.minute + 2) / 5 * 5
        val h = if (m > 30) (t.hour + 1) % 12 else t.hour % 12
        val mins = mapOf(5 to "five", 10 to "ten", 15 to "quarter", 20 to "twenty", 25 to "twenty-five", 30 to "half")
        return when {
            m == 0 || m == 60 -> listOf("it's", n[if (m == 60) (t.hour + 1) % 12 else h], "o'clock")
            m <= 30 -> listOf(mins[m] ?: "", "past", n[h])
            else -> listOf(mins[60 - m] ?: "", "to", n[h])
        }
    }

    private fun drawAnalog(c: Canvas, cx: Float, cy: Float, r: Float, now: LocalDateTime) {
        val tickP = Theme.stroke(0xFF5A5D63.toInt(), 1.5f); val major = Theme.stroke(dim, 2f)
        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0 - 90)
            val inner = if (i % 5 == 0) r * 0.86f else r * 0.93f
            c.drawLine(cx + (inner * cos(a)).toFloat(), cy + (inner * sin(a)).toFloat(), cx + (r * cos(a)).toFloat(), cy + (r * sin(a)).toFloat(), if (i % 5 == 0) major else tickP)
        }
        val hA = Math.toRadians((now.hour % 12 + now.minute / 60.0) * 30 - 90)
        val mA = Math.toRadians(now.minute * 6.0 - 90)
        c.drawLine(cx, cy, cx + (r * 0.5f * cos(hA)).toFloat(), cy + (r * 0.5f * sin(hA)).toFloat(), Theme.stroke(0xFFE6E7EA.toInt(), 5f))
        c.drawLine(cx, cy, cx + (r * 0.78f * cos(mA)).toFloat(), cy + (r * 0.78f * sin(mA)).toFloat(), Theme.stroke(0xFFE6E7EA.toInt(), 3f))
        c.drawCircle(cx, cy, Theme.dp(4), Theme.fill(Theme.p.accent))
    }

    companion object {
        fun nextAlarm(ctx: Context): String? {
            val info = ctx.getSystemService(AlarmManager::class.java)?.nextAlarmClock ?: return null
            val t = Instant.ofEpochMilli(info.triggerTime).atZone(ZoneId.systemDefault())
            val sameDay = t.toLocalDate() == java.time.LocalDate.now()
            val within = info.triggerTime - System.currentTimeMillis() < 24 * 3600_000L
            val time = t.format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(ctx)) "HH:mm" else "h:mm a"))
            return when { sameDay || within -> time; else -> t.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())) + " " + time }
        }
    }
}

/** Standby screen you open from the launcher. Can show over the lock screen; tap to leave. */
class StandbyActivity : Activity() {
    companion object {
        const val SNAKE = "snake"
        /** Why the snake opened: "lock" (you pressed Lock + snake, or turned on "Show when I lock the phone"),
         *  "idle" (home left alone while music plays) or "open" (you opened it). Only "lock" shows over the lock screen. */
        const val WHY = "snakeWhy"
    }
    private var screenOffReg = false
    private val screenOff = object : android.content.BroadcastReceiver() { override fun onReceive(c: android.content.Context, i: Intent) { finish() } }
    private val idle = android.os.Handler(android.os.Looper.getMainLooper())
    private var quietSince = 0L
    private val watch = object : Runnable {
        override fun run() {
            // The snake stays only while music plays; 20 s after it stops, let the screen sleep again.
            if (PlayingNow.any(this@StandbyActivity) || (Spectrum.micLive && android.os.SystemClock.uptimeMillis() - Spectrum.lastBeatMs < 8000)) quietSince = 0L
            else if (quietSince == 0L) quietSince = android.os.SystemClock.uptimeMillis()
            else if (android.os.SystemClock.uptimeMillis() - quietSince > 20_000) { finish(); return }
            idle.postDelayed(this, 4000)
        }
    }

    override fun onDestroy() { idle.removeCallbacksAndMessages(null); if (screenOffReg) try { unregisterReceiver(screenOff) } catch (_: Exception) {}; screenOffReg = false; super.onDestroy() }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        if (code == 44 && res.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) { Prefs.get(this).snakeRealBars = true; recreate() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Theme.init(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val prefs = Prefs.get(this)
        val demo = intent.getBooleanExtra("demo", false)
        val asked = intent.getBooleanExtra(SNAKE, false) && !demo
        val why = intent.getStringExtra(WHY) ?: "open"
        val fromLock = asked && why == "lock"
        val snake = demo || asked || (prefs.snakeAuto && PlayingNow.any(this))
        // The snake appears over the lock screen only when you asked for that. Opened any other way, locking the
        // phone closes it, so it's never sitting there when you wake the phone. (The plain standby clock, which
        // you open on purpose, still shows over the lock screen as before.)
        val overLock = fromLock || !snake
        setShowWhenLocked(overLock)
        if (!overLock) try { registerReceiver(screenOff, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF)); screenOffReg = true } catch (_: Exception) {}
        if (fromLock) { setTurnScreenOn(true); SnakeOnLock.clear(this); idle.postDelayed(watch, 4000) }
        val styles = Viz.NAMES.size
        if (prefs.musicStyle !in 0 until styles) prefs.musicStyle = 0
        var v: View = if (!snake) StandbyView(this) else VizView.make(this, prefs.musicStyle, demo)
        val frame = android.widget.FrameLayout(this)
        frame.addView(v, android.widget.FrameLayout.LayoutParams(-1, -1))
        if (!snake) v.setOnClickListener { finish() }
        else {
            // On the music screen a stray tap shouldn't end the party: double-tap closes, one tap shows the hint
            // and wakes the brightness sun, long-press switches Groove/Snake.
            val dial = BrightnessDial(this)
            frame.addView(dial, android.widget.FrameLayout.LayoutParams(Theme.dpi(52), Theme.dpi(230), android.view.Gravity.BOTTOM or android.view.Gravity.END).apply { setMargins(0, 0, Theme.dpi(10), Theme.dpi(24)) })
            // DJ lights switch on the screen itself: Flood → Beams → Off.
            val djNames = listOf("DJ lights off", "DJ lights: flood", "DJ lights: beams")
            val dj = android.widget.TextView(this).apply {
                Theme.style(this, 0xEEFFFFFF.toInt(), 13f, me.khanamir.lifeos.theme.Type.medium); text = djNames[prefs.djMode.coerceIn(0, 2)]; gravity = android.view.Gravity.CENTER
                setPadding(Theme.dpi(14), 0, Theme.dpi(14), 0); background = me.khanamir.lifeos.ui.roundBg(0x66000000, 18f); alpha = 0.55f
                setOnClickListener {
                    prefs.djMode = when (prefs.djMode) { 1 -> 2; 2 -> 0; else -> 1 }
                    text = djNames[prefs.djMode]; performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    window.attributes = window.attributes.apply { screenBrightness = if (prefs.djMode == 1) 1f else prefs.standbyBrightness / 100f }
                    alpha = 1f; animate().alpha(0.55f).setStartDelay(2500).setDuration(600).start()
                }
            }
            frame.addView(dj, android.widget.FrameLayout.LayoutParams(-2, Theme.dpi(36), android.view.Gravity.BOTTOM or android.view.Gravity.START).apply { setMargins(Theme.dpi(14), 0, 0, Theme.dpi(30)) })
            // Opened normally: one tap locks the phone and keeps the snake going on the lock screen.
            if (!fromLock) {
                val lockBtn = android.widget.TextView(this).apply {
                    Theme.style(this, 0xEEFFFFFF.toInt(), 13f, me.khanamir.lifeos.theme.Type.medium); text = "Lock + snake"; gravity = android.view.Gravity.CENTER
                    setPadding(Theme.dpi(14), 0, Theme.dpi(14), 0); background = me.khanamir.lifeos.ui.roundBg(0x66000000, 18f); alpha = 0.7f
                    setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM); if (SnakeOnLock.setup(this@StandbyActivity) == null) finish(); SnakeOnLock.now(this@StandbyActivity) }
                }
                frame.addView(lockBtn, android.widget.FrameLayout.LayoutParams(-2, Theme.dpi(36), android.view.Gravity.TOP or android.view.Gravity.END).apply { setMargins(0, Theme.dpi(40), Theme.dpi(14), 0) })
            }
            // Player bar: time, seek, previous / play-pause / next, above the song title.
            val bar = MediaBar(this)
            frame.addView(bar, android.widget.FrameLayout.LayoutParams(-1, Theme.dpi(84), android.view.Gravity.BOTTOM).apply { setMargins(Theme.dpi(8), 0, Theme.dpi(8), Theme.dpi(78)) })
            val hint = android.widget.TextView(this).apply {
                Theme.style(this, 0xCCFFFFFF.toInt(), 14f, me.khanamir.lifeos.theme.Type.medium); text = "Swipe or use the arrows to change · Double-tap to close"; alpha = 0f
                setPadding(Theme.dpi(16), Theme.dpi(8), Theme.dpi(16), Theme.dpi(8)); background = me.khanamir.lifeos.ui.roundBg(0x55000000, 18f) }
            frame.addView(hint, android.widget.FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL).apply { topMargin = Theme.dpi(48) })
            // The style's name, shown for a moment whenever it changes.
            val label = android.widget.TextView(this).apply {
                Theme.style(this, 0xFFFFFFFF.toInt(), 16f, me.khanamir.lifeos.theme.Type.medium); alpha = 0f; gravity = android.view.Gravity.CENTER
                setPadding(Theme.dpi(18), Theme.dpi(8), Theme.dpi(18), Theme.dpi(8)); background = me.khanamir.lifeos.ui.roundBg(0x66000000, 18f) }
            frame.addView(label, android.widget.FrameLayout.LayoutParams(-2, -2, android.view.Gravity.CENTER).apply { bottomMargin = Theme.dpi(120) })
            lateinit var touch: View.OnTouchListener
            var rail: StyleRail? = null
            fun show(style: Int, announce: Boolean) {
                val s = ((style % styles) + styles) % styles
                if (s == prefs.musicStyle && v.parent != null && !announce) return
                prefs.musicStyle = s
                // Old view out first, so the music listener stops before the new one starts it again.
                val idx = frame.indexOfChild(v).coerceAtLeast(0)
                frame.removeView(v)
                v = VizView.make(this, s, demo); v.setOnTouchListener(touch)
                frame.addView(v, idx, android.widget.FrameLayout.LayoutParams(-1, -1))
                label.text = "${s + 1}/$styles  ${Viz.NAMES[s]}"
                rail?.style = s
                label.animate().cancel(); label.alpha = 1f; label.animate().alpha(0f).setStartDelay(1300).setDuration(500).start()
            }
            fun picker() {
                // Every style in one list (same sheet as Settings), plus Auto-change.
                val sh = me.khanamir.lifeos.ui.Sheet(frame).title("Visualizer style", "Swipe the screen or use the arrows on the right to change on the fly")
                Viz.NAMES.indices.forEach { i -> sh.item(Viz.NAMES[i], Viz.ABOUT[i], checked = i == prefs.musicStyle) { show(i, true) } }
                sh.toggle("Auto-change every 32 beats", { prefs.vizAuto }, { prefs.vizAuto = !prefs.vizAuto })
                sh.button("Done", primary = true) { sh.dismiss() }.show()
            }
            // Style switcher on the right edge: previous, list, next. Between the Lock button and the brightness sun.
            rail = StyleRail(this, styles, { d -> show(prefs.musicStyle + d, true) }, { picker() }).also {
                it.style = prefs.musicStyle
                val land = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                // Portrait: above the sun. Landscape (short screen): beside the sun so they never overlap.
                frame.addView(it, android.widget.FrameLayout.LayoutParams(Theme.dpi(46), Theme.dpi(150), android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL).apply {
                    if (land) setMargins(0, Theme.dpi(40), Theme.dpi(74), 0) else setMargins(0, 0, Theme.dpi(12), Theme.dpi(90)) })
                it.wake()
            }
            val gd = android.view.GestureDetector(this, object : android.view.GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: android.view.MotionEvent) = true
                override fun onSingleTapConfirmed(e: android.view.MotionEvent): Boolean {
                    dial.wake(); bar.wake(); rail?.wake(); hint.animate().cancel(); hint.alpha = 1f; hint.animate().alpha(0f).setStartDelay(1400).setDuration(500).start(); return true }
                override fun onDoubleTap(e: android.view.MotionEvent): Boolean { finish(); return true }
                override fun onLongPress(e: android.view.MotionEvent) { v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); picker() }
                override fun onFling(e1: android.view.MotionEvent?, e2: android.view.MotionEvent, vx: Float, vy: Float): Boolean {
                    val dx = e2.x - (e1?.x ?: e2.x); val dy = e2.y - (e1?.y ?: e2.y)
                    if (kotlin.math.abs(dx) < Theme.dpi(60) || kotlin.math.abs(dx) < kotlin.math.abs(dy) * 1.3f) return false
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    show(prefs.musicStyle + (if (dx < 0) 1 else -1), true); return true
                }
            })
            touch = View.OnTouchListener { _, e -> gd.onTouchEvent(e); true }
            v.setOnTouchListener(touch)
            // Auto-change: a new style every 32 beats, or every 40 seconds when no beats come.
            val auto = object : Runnable {
                var lastBeats = Spectrum.beats; var lastAt = android.os.SystemClock.uptimeMillis()
                override fun run() {
                    val now = android.os.SystemClock.uptimeMillis()
                    if (prefs.vizAuto && (Spectrum.beats - lastBeats >= 32 || now - lastAt > 40_000)) {
                        lastBeats = Spectrum.beats; lastAt = now; show(prefs.musicStyle + 1, true)
                    } else if (!prefs.vizAuto) { lastBeats = Spectrum.beats; lastAt = now }
                    idle.postDelayed(this, 1000)
                }
            }
            idle.postDelayed(auto, 1000)
        }
        if (snake && !Spectrum.granted(this)) {
            // One tap to sync the visuals to the real sound (and to music playing in the room).
            frame.addView(android.widget.TextView(this).apply {
                Theme.style(this, 0xFFFFFFFF.toInt(), 15f, me.khanamir.lifeos.theme.Type.medium); text = "Sync to music"; gravity = android.view.Gravity.CENTER
                setPadding(Theme.dpi(22), 0, Theme.dpi(22), 0); background = me.khanamir.lifeos.ui.roundBg(0x33FFFFFF, 22f)
                setOnClickListener { requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 44) }
            }, android.widget.FrameLayout.LayoutParams(-2, Theme.dpi(44), android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL).apply { bottomMargin = Theme.dpi(110) })
        }
        setContentView(frame)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { it.hide(WindowInsets.Type.systemBars()); it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        }
        // Low brightness for an always-on feel (your setting); full brightness when the screen itself is the DJ light.
        val p = Prefs.get(this@StandbyActivity)
        window.attributes = window.attributes.apply { screenBrightness = if (snake && p.djMode == 1) 1f else p.standbyBrightness / 100f }
    }
}

/** The same face as an Android screen saver ("Screen saver" in Display settings), shown while charging or docked. */
class StandbyDream : DreamService() {
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        Theme.init(this)
        isInteractive = false; isFullscreen = true; isScreenBright = false
        val pr = Prefs.get(this)
        setContentView(if (pr.snakeDream && PlayingNow.any(this)) VizView.make(this, pr.musicStyle) else StandbyView(this))
    }
}

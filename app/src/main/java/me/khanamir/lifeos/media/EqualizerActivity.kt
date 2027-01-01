package me.khanamir.lifeos.media

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.media.audiofx.AudioEffect
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import me.khanamir.lifeos.theme.GlyphButton
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Snack
import me.khanamir.lifeos.ui.SquashSwitch
import me.khanamir.lifeos.ui.roundBg
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Equalizer: ten bands you drag on a curve, preamp, bass boost, surround, loudness, reverb and balance, with built-in
 * presets and as many of your own as you like, and a preset per output (speaker, wired, each Bluetooth device).
 * Also opens when a music app (Spotify, YouTube Music…) asks for an equaliser, and then works on that app's sound.
 */
class EqualizerActivity : Activity() {
    private val p get() = Theme.p
    private lateinit var root: FrameLayout
    private lateinit var col: LinearLayout
    private lateinit var curve: CurveView
    private lateinit var chips: LinearLayout
    private val sliders = HashMap<String, Pair<SeekBar, TextView>>()
    private var fromApp: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Theme.init(this)
        EqStore.load(this)
        handle(intent)
        EqEngine.own(this)
        build()
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handle(intent); build() }

    /** Opened by a music app's "Equalizer" button: attach to its session. */
    private fun handle(i: Intent?) {
        if (i?.action == AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL) {
            val s = i.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1)
            fromApp = i.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME) ?: callingPackage
            if (s > 0) EqEngine.attach(this, s, fromApp)
            if (!EqStore.on) EqStore.setOn(this, true)
        }
    }

    private fun build() {
        root = FrameLayout(this).apply { setBackgroundColor(p.bg) }
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; clipToPadding = false }
        col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(20), Theme.dpi(8), Theme.dpi(20), Theme.dpi(40)) }
        scroll.addView(col)
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { _, ins ->
            val b = ins.getInsets(WindowInsets.Type.systemBars()); scroll.setPadding(0, b.top, 0, b.bottom); ins }
        window.setDecorFitsSystemWindows(false)
        if (!p.dark) Theme.lightBars(window, nav = true)

        // Header: back, title, on/off
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(GlyphButton(this, Glyphs.BACK, p.text1).apply { contentDescription = "Back"; setOnClickListener { finish() } }, LinearLayout.LayoutParams(Theme.dpi(40), Theme.dpi(40)))
        head.addView(TextView(this).apply { Theme.style(this, p.text1, 22f, Type.semibold); text = "Equalizer"; setPadding(Theme.dpi(8), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = SquashSwitch(this, EqStore.on)
        sw.setOnClickListener { val v = !EqStore.on; sw.flip(v) { EqStore.setOn(this, v); refresh() } }
        head.addView(sw)
        col.addView(head, LinearLayout.LayoutParams(-1, Theme.dpi(56)))

        col.addView(note(workingLine()))

        // Presets
        col.addView(label("Presets"))
        chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(8) })
        fillChips()

        // Curve
        curve = CurveView(this) { gains, done -> EqStore.edit(this, EqStore.current.copy(name = editedName(), gains = gains), done); if (done) { fillChips() } }
        col.addView(curve, LinearLayout.LayoutParams(-1, Theme.dpi(250)).apply { topMargin = Theme.dpi(16) })
        col.addView(note("Drag a point up or down. Double-tap a point to set it back to 0 dB."))

        // Sliders
        col.addView(label("Sound"))
        slider("preamp", "Preamp", 0, 180) { v -> String.format(java.util.Locale.US, "%+.1f dB", (v - 120) / 10f) }
        slider("bass", "Bass boost", 0, 100) { "$it%" }
        slider("surround", "Surround", 0, 100) { "$it%" }
        slider("loudness", "Loudness", 0, 100) { "$it%" }
        slider("balance", "Balance", 0, 200) { v -> val b = v - 100; when { b == 0 -> "Centre"; b < 0 -> "Left ${-b}%"; else -> "Right $b%" } }

        col.addView(row("Reverb", EqMath.REVERBS[EqStore.current.reverb]) {
            val s = Sheet(root).title("Reverb", "Adds the sound of a room around the music.")
            EqMath.REVERBS.forEachIndexed { i, n -> s.item(n, checked = EqStore.current.reverb == i) { EqStore.edit(this, EqStore.current.copy(name = editedName(), reverb = i), true); build() } }
            s.show()
        })

        // Output presets
        val (outKey, outName) = EqEngine.output(this)
        col.addView(label("Now playing on $outName"))
        val assigned = EqStore.byOutput[outKey]
        col.addView(row("Preset for $outName", assigned ?: "Not set") {
            val s = Sheet(root).title("Preset for $outName", "LIFE.OS switches to it whenever $outName plays.")
            s.item("Not set", checked = assigned == null) { EqStore.setForOutput(this, outKey, null); build() }
            EqStore.all().forEach { pr -> s.item(pr.name, checked = assigned == pr.name) { EqStore.setForOutput(this, outKey, pr.name); EqStore.use(this, pr); build() } }
            s.show()
        })
        if (EqStore.byOutput.isNotEmpty()) col.addView(note(EqStore.byOutput.entries.joinToString("\n") { (k, v) -> outLabel(k) + ": " + v }))

        // Where it works
        col.addView(label("Where it works"))
        col.addView(toggleRow("All music on the phone", "Tries to apply to every app. Not every phone allows it; if nothing changes, use the music app's Equalizer setting instead", EqStore.everywhere) { EqStore.setEverywhere(this, it) })
        col.addView(note("Always on LIFE.OS's own music. For Spotify, YouTube Music and most players, open Equalizer in that app's settings and choose LIFE.OS: it then works on that app's sound."))

        // Actions
        val acts = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun btn(t: String, primary: Boolean, go: () -> Unit) = acts.addView(TextView(this).apply {
            Theme.style(this, if (primary) p.onAccent else p.text1, 14f, Type.medium); text = t; gravity = Gravity.CENTER
            background = roundBg(if (primary) p.accent else p.surface2, 22f); setOnClickListener { go() }
        }, LinearLayout.LayoutParams(0, Theme.dpi(44), 1f).apply { rightMargin = Theme.dpi(8) })
        btn("Save as preset", true) { saveSheet() }
        btn("Reset to flat", false) { EqStore.use(this, EqMath.BUILT_IN[0]); refresh() }
        col.addView(acts, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(24) })

        setContentView(root)
        refresh()
    }

    private fun outLabel(k: String) = when { k == "speaker" -> "Phone speaker"; k == "wired" -> "Wired or USB"; k.startsWith("bt:") -> k.removePrefix("bt:"); else -> k }

    private fun workingLine(): String {
        if (!EqEngine.supported()) return "This phone doesn't offer audio effects to apps, so the equalizer can't change the sound."
        val apps = EqEngine.attachedApps().filter { it != packageName }.map { appName(it) }
        val from = fromApp?.let { appName(it) }
        return buildString {
            append(if (EqStore.on) "On" else "Off")
            append(" · LIFE.OS music")
            if (apps.isNotEmpty()) append(", ").append(apps.joinToString(", "))
            if (EqStore.everywhere) append(", all music where allowed")
            if (from != null && from !in apps) append(" · opened from $from")
        }
    }

    private fun appName(pkg: String) = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }

    /** Editing a built-in preset makes it "Custom"; your own keep their name until you save or switch. */
    private fun editedName() = EqStore.current.let { if (it.builtIn || EqStore.find(it.name)?.builtIn == true) "Custom" else it.name }

    private fun fillChips() {
        chips.removeAllViews()
        val match = EqStore.matching()
        fun chip(t: String, on: Boolean, long: (() -> Unit)? = null, tap: () -> Unit) = chips.addView(TextView(this).apply {
            Theme.style(this, if (on) p.onAccent else p.text1, 14f, Type.medium); text = t; gravity = Gravity.CENTER; setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0)
            background = roundBg(if (on) p.accent else p.surface2, 18f); setOnClickListener { tap() }
            if (long != null) setOnLongClickListener { long(); true }
        }, LinearLayout.LayoutParams(-2, Theme.dpi(36)).apply { rightMargin = Theme.dpi(8) })
        if (match == null) chip(EqStore.current.name.let { if (it == "Custom" || EqStore.find(it) == null) "Custom" else "$it (edited)" }, true) { saveSheet() }
        EqStore.custom.forEach { pr -> chip(pr.name, match?.name == pr.name, { customSheet(pr) }) { EqStore.use(this, pr); refresh() } }
        EqMath.BUILT_IN.forEach { pr -> chip(pr.name, match?.name == pr.name) { EqStore.use(this, pr); refresh() } }
    }

    private fun saveSheet() {
        val s = Sheet(root).title("Save as preset", "Saves the bands, preamp, bass, surround, loudness and reverb as they are now.")
        val mine = EqStore.custom.firstOrNull { it.name == EqStore.current.name }
        if (mine != null) s.item("Update \"${mine.name}\"", glyph = Glyphs.CHECK) { EqStore.overwrite(this, mine); Snack.show(root, "Saved ${mine.name}"); refresh() }
        s.input("Name, like Car or Gym") { n -> val pr = EqStore.saveAs(this, n); Snack.show(root, "Saved ${pr.name}"); refresh() }
        s.show()
    }

    private fun customSheet(pr: EqPreset) {
        val s = Sheet(root).title(pr.name, "Your preset")
        s.item("Use", glyph = Glyphs.CHECK) { EqStore.use(this, pr); refresh() }
        s.item("Rename", glyph = Glyphs.EDIT) { Sheet(root).title("Rename").input("Name", pr.name) { EqStore.rename(this, pr, it); build() }.show() }
        s.item("Delete", danger = true) { EqStore.delete(this, pr); build() }
        s.show()
    }

    private fun refresh() {
        val c = EqStore.current
        curve.set(c.gains, EqStore.on)
        setSlider("preamp", (c.preamp * 10).roundToInt() + 120)
        setSlider("bass", c.bass); setSlider("surround", c.surround); setSlider("loudness", c.loudness)
        setSlider("balance", EqStore.balance + 100)
        fillChips()
        (col.getChildAt(1) as? TextView)?.text = workingLine()
    }

    private var setting = false
    private fun setSlider(k: String, v: Int) { sliders[k]?.let { (b, t) -> setting = true; b.progress = v; setting = false; t.text = fmt[k]?.invoke(v) } }
    private val fmt = HashMap<String, (Int) -> String>()

    private fun slider(key: String, title: String, min: Int, max: Int, show: (Int) -> String) {
        fmt[key] = show
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(TextView(this).apply { Theme.style(this, p.text1, 15f); text = title }, LinearLayout.LayoutParams(0, -2, 1f))
        val value = TextView(this).apply { Theme.style(this, p.text2, 14f); fontFeatureSettings = "tnum" }
        top.addView(value)
        col.addView(top, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(14) })
        val bar = SeekBar(this).apply {
            this.min = min; this.max = max
            progressTintList = android.content.res.ColorStateList.valueOf(p.accent); thumbTintList = android.content.res.ColorStateList.valueOf(p.accent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, v: Int, user: Boolean) { value.text = show(v); if (user && !setting) change(key, v, false) }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) { change(key, s?.progress ?: 0, true) }
            })
        }
        col.addView(bar, LinearLayout.LayoutParams(-1, Theme.dpi(36)))
        sliders[key] = bar to value
    }

    private fun change(key: String, v: Int, done: Boolean) {
        val c = EqStore.current
        if (key == "balance") { EqStore.setBalance(this, v - 100, done); return }
        val n = when (key) {
            "preamp" -> c.copy(name = editedName(), preamp = (v - 120) / 10f)
            "bass" -> c.copy(name = editedName(), bass = v)
            "surround" -> c.copy(name = editedName(), surround = v)
            else -> c.copy(name = editedName(), loudness = v)
        }
        EqStore.edit(this, n, done)
        if (done) fillChips()
    }

    private fun label(t: String) = TextView(this).apply { Theme.style(this, p.text3, 13f, Type.medium); text = t; setPadding(0, Theme.dpi(24), 0, 0) }
    private fun note(t: String) = TextView(this).apply { Theme.style(this, p.text3, 13f); text = t; setLineSpacing(Theme.dp(3), 1f); setPadding(0, Theme.dpi(8), 0, 0) }

    private fun row(t: String, v: String, go: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, Theme.dpi(14), 0, Theme.dpi(14))
        addView(TextView(context).apply { Theme.style(this, p.text1, 15f); text = t }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(TextView(context).apply { Theme.style(this, p.text2, 14f); text = v })
        setOnClickListener { go() }
    }

    private fun toggleRow(t: String, d: String, on: Boolean, flip: (Boolean) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, Theme.dpi(12), 0, Theme.dpi(4))
        val txt = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        txt.addView(TextView(context).apply { Theme.style(this, p.text1, 15f); text = t })
        txt.addView(TextView(context).apply { Theme.style(this, p.text3, 13f); text = d; setPadding(0, Theme.dpi(2), Theme.dpi(12), 0) })
        addView(txt, LinearLayout.LayoutParams(0, -2, 1f))
        val sw = SquashSwitch(context, on); var state = on
        addView(sw)
        setOnClickListener { state = !state; sw.flip(state) { flip(state) } }
        sw.setOnClickListener { performClick() }
    }

    companion object {
        fun open(ctx: Context) { try { ctx.startActivity(Intent(ctx, EqualizerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {} }
    }
}

/** The ten bands as a smooth curve with draggable points, ±12 dB. */
class CurveView(ctx: Context, private val changed: (FloatArray, Boolean) -> Unit) : View(ctx) {
    private val p = Theme.p
    private var gains = FloatArray(EqMath.FREQS.size)
    private var on = true
    private var drag = -1
    private var lastTap = 0L; private var lastTapBand = -1
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Theme.dp(3); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = Theme.dp(1) }
    private val txt = Theme.text(p.text3, 11f, Type.regular).apply { textAlign = Paint.Align.CENTER; fontFeatureSettings = "tnum" }
    private val path = Path(); private val area = Path()

    init { background = me.khanamir.lifeos.ui.roundBg(p.surface, 20f) }

    fun set(g: FloatArray, isOn: Boolean) { if (drag < 0) gains = g.copyOf(); on = isOn; invalidate() }

    private val padX get() = Theme.dp(22); private val top get() = Theme.dp(26); private val bottom get() = height - Theme.dp(30)
    private fun x(i: Int) = padX + (width - 2 * padX) * i / (EqMath.FREQS.size - 1f)
    private fun y(db: Float) = top + (bottom - top) * (EqMath.RANGE - db) / (2 * EqMath.RANGE)
    private fun db(yy: Float) = (EqMath.RANGE - (yy - top) / (bottom - top) * 2 * EqMath.RANGE).coerceIn(-EqMath.RANGE, EqMath.RANGE)

    override fun onDraw(c: Canvas) {
        // Grid: 0 dB and ±6 dB
        for (d in listOf(-6f, 0f, 6f)) { grid.color = if (d == 0f) p.outlineStrong else p.outline; c.drawLine(padX, y(d), width - padX, y(d), grid) }
        txt.textAlign = Paint.Align.LEFT; c.drawText("+12", Theme.dp(6), top - Theme.dp(8), txt); txt.textAlign = Paint.Align.CENTER
        val accent = if (on) p.accent else p.text3
        // Smooth curve through the points (Catmull-Rom as cubic Béziers)
        path.reset(); area.reset()
        val n = gains.size
        for (i in 0 until n) {
            val xi = x(i); val yi = y(gains[i])
            if (i == 0) { path.moveTo(xi, yi); continue }
            val x0 = x((i - 2).coerceAtLeast(0)); val y0 = y(gains[(i - 2).coerceAtLeast(0)])
            val x1 = x(i - 1); val y1 = y(gains[i - 1])
            val x3 = x((i + 1).coerceAtMost(n - 1)); val y3 = y(gains[(i + 1).coerceAtMost(n - 1)])
            path.cubicTo(x1 + (xi - x0) / 6, y1 + (yi - y0) / 6, xi - (x3 - x1) / 6, yi - (y3 - y1) / 6, xi, yi)
        }
        area.addPath(path); area.lineTo(x(n - 1), y(0f)); area.lineTo(x(0), y(0f)); area.close()
        fill.color = (accent and 0x00FFFFFF) or 0x26000000; c.drawPath(area, fill)
        line.color = accent; c.drawPath(path, line)
        for (i in 0 until n) {
            val r = if (i == drag) Theme.dp(11) else Theme.dp(7)
            fill.color = p.bg; c.drawCircle(x(i), y(gains[i]), r + Theme.dp(2), fill)
            fill.color = accent; c.drawCircle(x(i), y(gains[i]), r, fill)
            c.drawText(EqMath.label(EqMath.FREQS[i]), x(i), height - Theme.dp(10), txt)
            if (i == drag) {
                val t = String.format(java.util.Locale.US, "%+.1f", gains[i])
                c.drawText(t, x(i), y(gains[i]) - Theme.dp(18), Theme.text(p.text1, 13f, Type.medium).apply { textAlign = Paint.Align.CENTER })
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val i = (0 until gains.size).minByOrNull { abs(x(it) - e.x) } ?: return false
                if (abs(x(i) - e.x) > (width - 2 * padX) / (gains.size - 1f)) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                val now = System.currentTimeMillis()
                if (i == lastTapBand && now - lastTap < 300) { gains[i] = 0f; drag = -1; invalidate(); changed(gains.copyOf(), true); lastTap = 0; return true }
                lastTap = now; lastTapBand = i
                drag = i; invalidate(); return true
            }
            MotionEvent.ACTION_MOVE -> if (drag >= 0) {
                val v = (db(e.y) * 2).roundToInt() / 2f   // half-dB steps
                if (v != gains[drag]) { if ((v == 0f) != (gains[drag] == 0f)) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); gains[drag] = v; invalidate(); changed(gains.copyOf(), false) }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (drag >= 0) { drag = -1; invalidate(); changed(gains.copyOf(), true); return true }
        }
        return true
    }
}

package me.khanamir.lifeos.games

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.roundBg
import org.json.JSONObject
import java.util.Random
import kotlin.math.min

/** What a game board tells the page. */
interface GameHost {
    fun won()
    fun lost(why: String)
    fun status(text: String)
    fun tick()        // light haptic
    fun thud()        // stronger haptic (mistake, crash)
    /** Tap to play: until then the game takes no gestures, so swiping turns the home page. */
    val playing: Boolean get() = true
    fun touched() {}
}

/**
 * Base for every game: a square-ish board that owns its touches (so page swipes and the drawer gesture don't
 * steal a drag), a level-seeded random generator (the same level always gives the same puzzle), and an
 * animation clock that only runs while the board is on screen.
 */
abstract class GameBoard(ctx: Context, val level: Int, val host: GameHost, seedSalt: String) : View(ctx) {
    protected val p = Theme.p
    protected val rnd = Random((seedSalt.hashCode().toLong() shl 20) xor (level * 7919L) xor 0x5DEECE66DL)
    protected var over = false
    private var animating = false
    open val hasHint = false
    open fun hint() {}
    open val endless = false   // arcade games: no puzzle to "solve", just a target
    /** Moving games stop when the page is swiped away or the phone locks; they wait for a tap to go on. */
    open fun pause() {}

    /** Start/stop a frame loop for games that move by themselves. */
    protected fun animate(on: Boolean) { animating = on; if (on) postInvalidateOnAnimation() }
    override fun onDraw(c: Canvas) {
        try { draw2(c) } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("game ${javaClass.simpleName}", e) }
        if (animating && isShown) postInvalidateOnAnimation()
    }
    abstract fun draw2(c: Canvas)

    /**
     * While you play, the game keeps your finger (the page doesn't turn under a drag or hold), except for touches
     * that start at the screen's left or right edge, which always turn the page.
     */
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            val edge = Theme.dp(28); val sw = resources.displayMetrics.widthPixels
            val nearEdge = e.rawX < edge || e.rawX > sw - edge
            if (host.playing && !nearEdge) parent?.requestDisallowInterceptTouchEvent(true)
            host.touched()
        }
        if (!host.playing) return false
        return super.dispatchTouchEvent(e)
    }
    protected fun finishWin() { if (!over) { over = true; animate(false); host.won() } }
    protected fun finishLose(why: String) { if (!over) { over = true; animate(false); host.lost(why) } }

    // Small drawing helpers shared by the games.
    protected val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    protected val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Type.semibold }
    protected fun rr(c: Canvas, r: RectF, rad: Float, color: Int) { fill.color = color; c.drawRoundRect(r, rad, rad, fill) }
    protected fun centerText(c: Canvas, t: String, x: Float, y: Float, size: Float, color: Int) {
        txt.textSize = size; txt.color = color; val f = txt.fontMetrics; c.drawText(t, x, y - (f.ascent + f.descent) / 2, txt)
    }
    /** A board square that fits the view, centred, with room [bottomRoom] reserved below (trays etc.). */
    protected fun square(bottomRoom: Float = 0f): RectF {
        val s = min(width.toFloat(), height - bottomRoom) - Theme.dp(8)
        val l = (width - s) / 2; val t = ((height - bottomRoom) - s) / 2
        return RectF(l, t, l + s, t + s)
    }
}

/** Game catalogue. */
class GameDef(val id: String, val name: String, val blurb: String, val make: (Context, Int, GameHost) -> GameBoard) {
    val cat: String get() = Games.catOf(id)
}

object Games {
    val all: List<GameDef> by lazy {
        listOf(
            GameDef("arrows", "Arrows", "Tap an arrow to send it off the board. Clear them all. Blocked arrows cost a heart") { c, l, h -> ArrowsGame(c, l, h) },
            GameDef("words", "Word search", "Drag across letters to find every word") { c, l, h -> WordSearchGame(c, l, h) },
            GameDef("link", "Path link", "Draw one line through every square, passing the numbers in order") { c, l, h -> PathLinkGame(c, l, h) },
            GameDef("jam", "Car jam", "Slide cars and trucks to get the red car out") { c, l, h -> CarJamGame(c, l, h) },
            GameDef("nuts", "Nut sort", "Move nuts between bolts until each bolt holds one colour") { c, l, h -> NutSortGame(c, l, h) },
            GameDef("blocks", "Block crush", "Drop pieces, fill rows and columns to clear them. Reach the target score") { c, l, h -> BlockCrushGame(c, l, h) },
            GameDef("ttt", "Tic tac toe", "Beat the computer. It gets sharper each level, then the board grows") { c, l, h -> TicTacToeGame(c, l, h) },
        ) + Arcade2.defs + Puzzles4.defs + Retro.defs
    }
    fun find(id: String?) = all.firstOrNull { it.id == id }

    /** Kinds of game, for the game list. */
    val CATS = listOf("Puzzle", "Arcade", "8-bit")
    private val ARCADE = setOf("snake", "race", "tower", "bridge", "bricks", "hop")
    private val RETRO = setOf("pixelrun", "rungun", "blaster", "climb")
    fun catOf(id: String) = when (id) { in RETRO -> "8-bit"; in ARCADE -> "Arcade"; else -> "Puzzle" }

    // ---- Progress, kept on the phone ----
    private fun o(ctx: Context) = Prefs.get(ctx).json("games")
    fun level(ctx: Context, id: String) = o(ctx).optJSONObject(id)?.optInt("level", 1) ?: 1
    fun best(ctx: Context, id: String) = o(ctx).optJSONObject(id)?.optInt("best", 1) ?: 1
    fun setLevel(ctx: Context, id: String, level: Int) {
        val p = Prefs.get(ctx); val all = p.json("games")
        val g = all.optJSONObject(id) ?: JSONObject()
        g.put("level", level).put("best", maxOf(g.optInt("best", 1), level)).put("at", System.currentTimeMillis())
        all.put(id, g); p.setJson("games", all)
    }
    fun last(ctx: Context): String? = o(ctx).optString("_last").ifBlank { null }
    fun setLast(ctx: Context, id: String) { val p = Prefs.get(ctx); val a = p.json("games"); a.put("_last", id).put("_lastAt", System.currentTimeMillis()); p.setJson("games", a) }
    fun lastAt(ctx: Context) = o(ctx).optLong("_lastAt")
    fun total(ctx: Context) = all.sumOf { level(ctx, it.id) - 1 }
}

/**
 * The Play page, after the last home page. Each time you arrive (after two minutes away) it opens a different
 * game; the chips switch games, each keeping its own level.
 */
class GamesPage(ctx: Context) : FrameLayout(ctx), GameHost {
    private val p = Theme.p
    private val prefs = Prefs.get(ctx)
    private var game: GameDef = Games.find(Games.last(ctx)) ?: Games.all.first()
    private var board: GameBoard? = null
    private val title = TextView(ctx); private val sub = TextView(ctx); private val statusV = TextView(ctx)
    private val chips = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
    private val stage = FrameLayout(ctx)
    private val hintBtn = TextView(ctx)
    private var card: View? = null
    private var leftAt = 0L
    override var playing = false; private set
    private val gate = FrameLayout(ctx)
    private val gateText = TextView(ctx)
    private val idle = Runnable { if (playing && card == null) { board?.pause(); showGate("Tap to keep playing") } }

    init {
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(16), Theme.dpi(40), Theme.dpi(16), Theme.dpi(12)) }
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        val names = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        Theme.style(title, p.text1, 24f, Type.semibold); Theme.style(sub, p.text2, 13f, Type.medium)
        names.addView(title); names.addView(sub)
        head.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(pill("Shuffle") { pickRandom(play = true) }, LinearLayout.LayoutParams(-2, Theme.dpi(36)).apply { rightMargin = Theme.dpi(8) })
        head.addView(TextView(ctx).apply {
            Theme.style(this, p.onAccent, 14f, Type.medium); text = "All games"; gravity = Gravity.CENTER
            setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0); background = roundBg(p.accent, 18f); setOnClickListener { openLibrary() }
        }, LinearLayout.LayoutParams(-2, Theme.dpi(36)))
        col.addView(head)
        col.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(chips); setPadding(0, Theme.dpi(10), 0, Theme.dpi(6)) })
        col.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))
        // "Tap to play" veil over the board: swipes pass through to the home pages, a tap starts the game.
        gate.setBackgroundColor(Theme.withAlpha(p.bg, 0.35f)); gate.isClickable = true; gate.setOnClickListener { play() }
        gate.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            Theme.style(gateText, p.onAccent, 16f, Type.medium); gateText.gravity = Gravity.CENTER; gateText.setPadding(Theme.dpi(24), 0, Theme.dpi(24), 0)
            gateText.background = roundBg(p.accent, 24f)
            addView(gateText, LinearLayout.LayoutParams(-2, Theme.dpi(48)))
            addView(TextView(ctx).apply { Theme.style(this, p.text2, 13f); text = "Swipe sideways for other pages"; gravity = Gravity.CENTER; setPadding(0, Theme.dpi(10), 0, 0) })
        }, LayoutParams(-2, -2, Gravity.CENTER))
        val foot = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, Theme.dpi(8), 0, 0) }
        Theme.style(statusV, p.text2, 13f, Type.medium)
        foot.addView(statusV, LinearLayout.LayoutParams(0, -2, 1f))
        Theme.style(hintBtn, p.text1, 14f, Type.medium); hintBtn.text = "Hint"; hintBtn.gravity = Gravity.CENTER
        hintBtn.setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0); hintBtn.background = roundBg(p.surface, 18f); hintBtn.setOnClickListener { board?.hint() }
        foot.addView(hintBtn, LinearLayout.LayoutParams(-2, Theme.dpi(36)).apply { rightMargin = Theme.dpi(8) })
        foot.addView(pill("Restart") { load(play = true) }, LinearLayout.LayoutParams(-2, Theme.dpi(36)))
        col.addView(foot)
        addView(col, LayoutParams(-1, -1))
        load()
    }

    private fun pill(t: String, act: () -> Unit) = TextView(context).apply {
        Theme.style(this, p.text1, 14f, Type.medium); text = t; gravity = Gravity.CENTER
        setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0); background = roundBg(p.surface, 18f); setOnClickListener { act() }
    }

    private fun renderChips() {
        chips.removeAllViews()
        // The kind of game you're in, then its games. Tapping the kind opens the full list on that kind.
        chips.addView(TextView(context).apply {
            Theme.style(this, p.accent, 13f, Type.semibold); text = game.cat + "  ▾"; gravity = Gravity.CENTER
            setPadding(Theme.dpi(14), 0, Theme.dpi(14), 0); background = roundBg(p.accentSoft, 16f)
            setOnClickListener { openLibrary(game.cat) }
        }, LinearLayout.LayoutParams(-2, Theme.dpi(34)).apply { rightMargin = Theme.dpi(6) })
        Games.all.filter { it.cat == game.cat }.forEach { g ->
            val on = g.id == game.id
            chips.addView(TextView(context).apply {
                Theme.style(this, if (on) p.onAccent else p.text1, 13f, Type.medium)
                text = "${g.name} · ${Games.level(context, g.id)}"; gravity = Gravity.CENTER
                setPadding(Theme.dpi(14), 0, Theme.dpi(14), 0); background = roundBg(if (on) p.accent else p.surface, 16f)
                setOnClickListener { if (g.id != game.id) { game = g; load(play = true) } else play() }
            }, LinearLayout.LayoutParams(-2, Theme.dpi(34)).apply { rightMargin = Theme.dpi(6) })
        }
    }

    private fun showGate(text: String = "Tap to play") {
        playing = false; removeCallbacks(idle)
        gateText.text = text
        if (gate.parent == null) stage.addView(gate, LayoutParams(-1, -1))
        gate.bringToFront(); card?.bringToFront()
        gate.visibility = VISIBLE; gate.animate().cancel(); gate.alpha = 0f; gate.animate().alpha(1f).setDuration(Theme.FAST).start()
    }
    private fun play() {
        playing = true
        gate.animate().cancel(); gate.animate().alpha(0f).setDuration(Theme.FAST).withEndAction { gate.visibility = GONE }.start()
        val before = statusV.text
        statusV.text = "Playing · swipe from the screen edge to leave"
        postDelayed({ if (statusV.text.startsWith("Playing ·")) statusV.text = before }, 2500)
        touched()
    }
    override fun touched() { removeCallbacks(idle); if (playing) postDelayed(idle, 12_000) }

    private fun load(play: Boolean = false) {
        card?.let { stage.removeView(it) }; card = null
        val lvl = Games.level(context, game.id)
        title.text = game.name
        val best = Games.best(context, game.id)
        sub.text = "Level $lvl" + (if (best > lvl) " · best $best" else "") + " · ${game.blurb}"
        statusV.text = ""
        stage.removeAllViews()
        val b = try { game.make(context, lvl, this) } catch (e: Throwable) { me.khanamir.lifeos.data.Diag.caught("game ${game.id}", e); null }
        board = b
        if (b != null) stage.addView(b, LayoutParams(-1, -1))
        hintBtn.visibility = if (b?.hasHint == true) VISIBLE else GONE
        Games.setLast(context, game.id)
        renderChips()
        gate.visibility = GONE; (gate.parent as? android.view.ViewGroup)?.removeView(gate)
        if (play) play() else showGate()
    }

    /** A different game than the one just played, favouring ones not played for a while. */
    fun pickRandom(play: Boolean = false) {
        val others = Games.all.filter { it.id != game.id }
        val now = System.currentTimeMillis()
        val weights = others.map { g -> val at = Prefs.get(context).json("games").optJSONObject(g.id)?.optLong("at") ?: 0L; 1.0 + ((now - at) / 3_600_000.0).coerceAtMost(48.0) }
        var r = Math.random() * weights.sum(); var pick = others.first()
        for (i in others.indices) { r -= weights[i]; if (r <= 0) { pick = others[i]; break } }
        game = pick; load(play)
    }

    /** The page came into view. */
    fun arrived() { if (leftAt > 0 && SystemClock.elapsedRealtime() - leftAt > 2 * 60_000L && card == null) pickRandom() else { board?.invalidate(); if (card == null && playing) showGate("Tap to keep playing") } }
    fun left() { leftAt = SystemClock.elapsedRealtime(); board?.pause(); closeLibrary(); if (playing && card == null) showGate("Tap to keep playing") }

    // ---- Game list ----
    private var library: GameLibrary? = null
    fun openLibrary(cat: String = "All") {
        if (library != null) return
        board?.pause(); if (playing) showGate("Tap to keep playing")
        val lib = GameLibrary(context, cat, game.id, { g -> closeLibrary(); if (g.id != game.id) { game = g; load() } }, { closeLibrary() })
        library = lib
        addView(lib, LayoutParams(-1, -1))
        lib.alpha = 0f; lib.translationY = Theme.dp(24)
        lib.animate().alpha(1f).translationY(0f).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).start()
    }
    fun closeLibrary(): Boolean {
        val lib = library ?: return false
        library = null
        lib.animate().alpha(0f).translationY(Theme.dp(24)).setDuration(Theme.FAST).withEndAction { removeView(lib) }.start()
        return true
    }

    // ---- GameHost ----
    override fun won() {
        val lvl = Games.level(context, game.id)
        Games.setLevel(context, game.id, lvl + 1)
        tick(); performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        playing = false; removeCallbacks(idle)
        showCard("Level $lvl cleared", "Next: level ${lvl + 1}", "Next level") { load(play = true) }
        renderChips()
    }
    override fun lost(why: String) { thud(); playing = false; removeCallbacks(idle); showCard(why, "Level ${Games.level(context, game.id)}", "Try again") { load(play = true) } }
    override fun status(text: String) { statusV.text = text }
    override fun tick() { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
    override fun thud() { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }

    private fun showCard(head: String, body: String, primary: String, act: () -> Unit) {
        val c = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; background = roundBg(Theme.withAlpha(p.surface, 0.96f), 24f)
            setPadding(Theme.dpi(24), Theme.dpi(22), Theme.dpi(24), Theme.dpi(20)); isClickable = true; elevation = Theme.dp(8)
            addView(TextView(context).apply { Theme.style(this, p.text1, 22f, Type.semibold); text = head; gravity = Gravity.CENTER })
            addView(TextView(context).apply { Theme.style(this, p.text2, 14f); text = body; gravity = Gravity.CENTER; setPadding(0, Theme.dpi(4), 0, Theme.dpi(16)) })
            addView(TextView(context).apply {
                Theme.style(this, p.onAccent, 15f, Type.medium); text = primary; gravity = Gravity.CENTER; background = roundBg(p.accent, 22f)
                setOnClickListener { act() }
            }, LinearLayout.LayoutParams(Theme.dpi(200), Theme.dpi(44)))
            addView(TextView(context).apply {
                Theme.style(this, p.text1, 14f, Type.medium); text = "Another game"; gravity = Gravity.CENTER
                setOnClickListener { pickRandom(play = true) }
            }, LinearLayout.LayoutParams(Theme.dpi(200), Theme.dpi(40)).apply { topMargin = Theme.dpi(6) })
        }
        card = c
        stage.addView(c, LayoutParams(-2, -2, Gravity.CENTER))
        c.alpha = 0f; c.scaleX = 0.92f; c.scaleY = 0.92f
        c.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(Theme.ENTER).setInterpolator(android.view.animation.OvershootInterpolator(1.6f)).start()
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean = super.dispatchTouchEvent(e)
    @Suppress("unused") private val keep = prefs
}

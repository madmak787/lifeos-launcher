package me.khanamir.lifeos.home

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.OverScroller
import me.khanamir.lifeos.data.AppEntry
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import kotlin.math.abs

/** What home views ask of the launcher. */
interface HomeCallbacks {
    val overlay: ViewGroup
    fun launch(e: AppEntry, v: View)
    fun itemLongPress(v: View, item: Item?, entry: AppEntry?, source: DragSource)
    fun emptyLongPress(page: Int, cx: Int, cy: Int)
    fun openFolder(item: Item, v: View)
    fun swipeUpOnIcon(v: View, item: Item?, entry: AppEntry): Boolean
    fun doubleTapEmpty()
    fun startSafely(i: android.content.Intent)
    fun haptic()
    /** An icon with its own swipe action asks the home screen not to treat the swipe as a page gesture. */
    fun claimSwipe()
}

enum class DragSource { PAGE, DOCK, FOLDER, DRAWER, LIST }

object Metrics {
    /** Icon size in px for the home grid, from the user's size setting. */
    fun icon(ctx: Context) = Theme.dpi(52f * Prefs.get(ctx).iconSize / 100f)
    fun landscape(ctx: Context) = ctx.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    /** Labels are dropped when a cell is too short for icon and label (landscape on a phone). */
    fun labelFits(h: Int) = h >= Theme.dpi(70)
}

/** Text colour for things drawn straight on the home background. */
object HomeStyle {
    /** true while the wallpaper shows behind the home screen. */
    var onWallpaper = true
    val fg get() = if (onWallpaper) 0xFFFFFFFF.toInt() else Theme.p.text1
    val fg2 get() = if (onWallpaper) 0xD9FFFFFF.toInt() else Theme.p.text2
    /** Soft drop shadow so white text stays legible on bright wallpapers; none on solid backgrounds. */
    fun legible(p: Paint): Paint { if (onWallpaper) p.setShadowLayer(Theme.dp(3), 0f, Theme.dp(1), 0x8C000000.toInt()) else p.clearShadowLayer(); return p }
}

/** Paints shared by icon views. */
private object IconPaints {
    fun label(dark: Boolean) = HomeStyle.legible(Theme.text(HomeStyle.fg, 12f, Type.medium).apply { textAlign = Paint.Align.CENTER })
}

/** App icon with label, notification badge and optional swipe-up action. */
class AppIconView(ctx: Context, var entry: AppEntry, val item: Item?, private val cb: HomeCallbacks,
                  private val source: DragSource, private val showLabel: Boolean = Prefs.get(ctx).labels,
                  private val labelColor: Int? = null) : View(ctx) {
    var count = 0
        set(v) { if (field != v) { if (v > field && isAttachedToWindow) popAt = android.os.SystemClock.uptimeMillis(); field = v; invalidate() } }
    private var popAt = 0L
    private val prefs = Prefs.get(ctx)
    private val repo = AppRepository.get(ctx)
    private val labelP = IconPaints.label(Theme.p.dark).apply { if (labelColor != null) { color = labelColor; clearShadowLayer() } }
    private val dot = Theme.newFill(Theme.p.accent)
    private val badgeT = Theme.text(Theme.p.onAccent, 10f, Type.semibold, tabular = true).apply { textAlign = Paint.Align.CENTER }
    private var downY = 0f; private var downX = 0f; private var swiped = false
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2

    init {
        isClickable = true; isLongClickable = true; isFocusable = true
        contentDescription = entry.label
        setOnClickListener { cb.launch(entry, this) }
        setOnLongClickListener { cb.itemLongPress(this, item, entry, source); true }
    }

    private val restPaint = Paint().apply { alpha = 70 }
    fun iconRect(): RectF {
        val labelH = if (showLabel && Metrics.labelFits(height)) Theme.dp(20) else 0f
        val s = Metrics.icon(context).coerceAtMost(width - Theme.dpi(4)).coerceAtMost((height - labelH - Theme.dp(4)).toInt()).coerceAtLeast(Theme.dpi(24))
        val top = ((height - s - labelH) / 2f).coerceAtLeast(0f)
        val left = (width - s) / 2f
        return RectF(left, top, left + s, top + s)
    }

    override fun onDraw(c: Canvas) {
        val r = iconRect()
        // Apps that rest during focus are dimmed.
        c.drawBitmap(repo.icon(entry, r.width().toInt()), r.left, r.top, if (me.khanamir.lifeos.data.Mindful.resting(context, entry)) restPaint else null)
        if (showLabel && Metrics.labelFits(height)) {
            var t = entry.label
            val max = width - Theme.dp(6)
            if (labelP.measureText(t) > max) { val n = labelP.breakText(t, true, max - labelP.measureText("…"), null); t = t.take(n.coerceAtLeast(1)) + "…" }
            c.drawText(t, width / 2f, r.bottom + Theme.dp(16), labelP)
        }
        // New notifications make the badge pop in with a little overshoot.
        val k = ((android.os.SystemClock.uptimeMillis() - popAt) / 380f).coerceIn(0f, 1f)
        if (k < 1f) {
            val y = k - 1; val s = 1 + 2.7f * y * y * y + 1.7f * y * y
            c.save(); c.scale(s, s, r.right - r.width() * 0.1f, r.top + r.width() * 0.1f); drawBadge(c, r, count, prefs.badge, dot, badgeT); c.restore(); postInvalidateOnAnimation()
        } else drawBadge(c, r, count, prefs.badge, dot, badgeT)
    }

    override fun performClick(): Boolean { performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); return super.performClick() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; swiped = false; if (item != null && prefs.swipeActions().has(entry.key)) cb.claimSwipe() }
            MotionEvent.ACTION_MOVE -> if (!swiped && downY - e.y > slop && abs(e.x - downX) < downY - e.y) {
                if (cb.swipeUpOnIcon(this, item, entry)) { swiped = true; cancelLongPress(); isPressed = false; return true }
            }
        }
        if (swiped) return true
        return super.onTouchEvent(e)
    }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        // Squash on press, spring back on release.
        if (pressed) animate().scaleX(0.88f).scaleY(0.88f).setDuration(90).setInterpolator(Theme.EASE).start()
        else animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
    }

    fun snapshot(): Bitmap { val b = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888); draw(Canvas(b)); return b }
}

fun drawBadge(c: Canvas, r: RectF, count: Int, mode: Int, dot: Paint, text: Paint) {
    if (count <= 0 || mode == 0) return
    if (mode == 1) {
        val rr = r.width() * 0.11f
        c.drawCircle(r.right - rr * 0.9f, r.top + rr * 0.9f, rr, dot)
    } else {
        val s = if (count > 99) "99+" else count.toString()
        val h = Theme.dp(18); val w = maxOf(h, text.measureText(s) + Theme.dp(10))
        val br = RectF(r.right - w * 0.75f, r.top - h * 0.25f, r.right + w * 0.25f, r.top + h * 0.75f)
        c.drawRoundRect(br, h / 2, h / 2, dot)
        val f = text.fontMetrics
        c.drawText(s, br.centerX(), br.centerY() - (f.ascent + f.descent) / 2, text)
    }
}

/** Folder: 2×2 preview on a plate, or a Cover (looks like its first app). */
class FolderIconView(ctx: Context, val item: Item, private val cb: HomeCallbacks, private val source: DragSource) : View(ctx) {
    var count = 0
        set(v) { if (field != v) { field = v; invalidate() } }
    private val prefs = Prefs.get(ctx)
    private val repo = AppRepository.get(ctx)
    private val labelP = IconPaints.label(Theme.p.dark)
    private val plate = Theme.newFill(Theme.withAlpha(if (Theme.p.dark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(), 0.18f))
    private val dot = Theme.newFill(Theme.p.accent)
    private val badgeT = Theme.text(Theme.p.onAccent, 10f, Type.semibold, tabular = true).apply { textAlign = Paint.Align.CENTER }
    private var downY = 0f; private var swiped = false
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 2

    init {
        isClickable = true; isLongClickable = true
        contentDescription = "Folder ${item.title}"
        setOnClickListener {
            val first = repo.find(item.children.firstOrNull())
            if (item.cover && first != null) cb.launch(first, this) else cb.openFolder(item, this)
        }
        setOnLongClickListener { cb.itemLongPress(this, item, null, source); true }
    }

    fun iconRect(): RectF {
        val labelH = if (prefs.labels && Metrics.labelFits(height)) Theme.dp(20) else 0f
        val s = Metrics.icon(context).coerceAtMost(width - Theme.dpi(4)).toFloat().coerceAtMost(height - labelH - Theme.dp(4)).coerceAtLeast(Theme.dp(24))
        val top = ((height - s - labelH) / 2f).coerceAtLeast(0f)
        return RectF((width - s) / 2f, top, (width + s) / 2f, top + s)
    }

    override fun onDraw(c: Canvas) {
        val r = iconRect()
        val apps = item.children.mapNotNull { repo.find(it) }
        if (item.cover && apps.isNotEmpty()) {
            c.drawBitmap(repo.icon(apps[0], r.width().toInt()), r.left, r.top, null)
            // small stack mark: tells you a swipe opens more
            val m = r.width() * 0.16f
            c.drawRoundRect(r.right - m * 1.6f, r.bottom - m * 1.1f, r.right + m * 0.2f, r.bottom + m * 0.3f, m * 0.4f, m * 0.4f, Theme.fill(Theme.p.surface3))
            Glyphs.draw(c, Glyphs.FOLDER, r.right - m * 0.7f, r.bottom - m * 0.4f, m * 1.1f, Theme.p.text1)
        } else {
            val path = me.khanamir.lifeos.icons.IconEngine.shapePath(if (prefs.iconShape == 0) 2 else prefs.iconShape, r.width())
            c.save(); c.translate(r.left, r.top); c.drawPath(path, plate); c.restore()
            val cell = r.width() * 0.34f; val gap = r.width() * 0.08f
            val ox = r.left + (r.width() - cell * 2 - gap) / 2; val oy = r.top + (r.height() - cell * 2 - gap) / 2
            apps.take(4).forEachIndexed { i, e ->
                val x = ox + (i % 2) * (cell + gap); val y = oy + (i / 2) * (cell + gap)
                c.drawBitmap(repo.icon(e, cell.toInt()), x, y, null)
            }
        }
        if (prefs.labels && Metrics.labelFits(height)) {
            var t = item.title.ifBlank { "Folder" }
            val max = width - Theme.dp(6)
            if (labelP.measureText(t) > max) { val n = labelP.breakText(t, true, max - labelP.measureText("…"), null); t = t.take(n.coerceAtLeast(1)) + "…" }
            c.drawText(t, width / 2f, r.bottom + Theme.dp(16), labelP)
        }
        drawBadge(c, r, count, prefs.badge, dot, badgeT)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downY = e.y; swiped = false; if (item.cover) cb.claimSwipe() }
            MotionEvent.ACTION_MOVE -> if (item.cover && !swiped && downY - e.y > slop) {
                swiped = true; cancelLongPress(); isPressed = false; cb.openFolder(item, this); return true
            }
        }
        if (swiped) return true
        return super.onTouchEvent(e)
    }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        animate().scaleX(if (pressed) 0.94f else 1f).scaleY(if (pressed) 0.94f else 1f).setDuration(Theme.FAST).setInterpolator(Theme.EASE).start()
    }
}

/** Grid of cells. Children carry an Item; spans come from the item. */
class CellLayout(ctx: Context, val page: Int, private val cb: HomeCallbacks) : ViewGroup(ctx) {
    class LP(val item: Item) : ViewGroup.LayoutParams(0, 0)
    var cols = 5; var rows = 6
    val cellW get() = (width - paddingLeft - paddingRight).toFloat() / cols
    val cellH get() = (height - paddingTop - paddingBottom).toFloat() / rows
    /** Target outline while dragging: x, y, w, h in cells. */
    var hint: IntArray? = null
        set(v) { field = v; invalidate() }
    var hintOk = true
    var editing = false
        set(v) { field = v; invalidate() }

    private val gd = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onDoubleTap(e: MotionEvent): Boolean { cb.doubleTapEmpty(); return true }
        override fun onLongPress(e: MotionEvent) {
            cb.haptic()
            val x = ((e.x - paddingLeft) / cellW).toInt().coerceIn(0, cols - 1); val y = ((e.y - paddingTop) / cellH).toInt().coerceIn(0, rows - 1)
            cb.emptyLongPress(page, x, y)
        }
    })

    init { setWillNotDraw(false); clipChildren = false; clipToPadding = false }

    fun add(v: View, item: Item) = addView(v, LP(item))

    fun cellAt(x: Float, y: Float): Pair<Int, Int> =
        ((x - paddingLeft) / cellW).toInt().coerceIn(0, cols - 1) to ((y - paddingTop) / cellH).toInt().coerceIn(0, rows - 1)

    fun cellRect(x: Int, y: Int, w: Int, h: Int) = RectF(paddingLeft + cellW * x, paddingTop + cellH * y, paddingLeft + cellW * (x + w), paddingTop + cellH * (y + h))

    override fun onMeasure(ws: Int, hs: Int) {
        val w = MeasureSpec.getSize(ws); val h = MeasureSpec.getSize(hs)
        setMeasuredDimension(w, h)
        val cw = (w - paddingLeft - paddingRight).toFloat() / cols; val ch = (h - paddingTop - paddingBottom).toFloat() / rows
        for (i in 0 until childCount) {
            val v = getChildAt(i); val it = (v.layoutParams as LP).item
            v.measure(MeasureSpec.makeMeasureSpec((cw * it.w).toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec((ch * it.h).toInt(), MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val v = getChildAt(i); val it = (v.layoutParams as LP).item
            val x = (paddingLeft + cellW * it.x).toInt(); val y = (paddingTop + cellH * it.y).toInt()
            v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
        }
    }

    override fun onDraw(c: Canvas) {
        if (editing) {
            val d = Theme.fill(Theme.withAlpha(0xFFFFFFFF.toInt(), 0.35f))
            for (x in 0..cols) for (y in 0..rows) c.drawCircle(paddingLeft + cellW * x, paddingTop + cellH * y, Theme.dp(1.5f), d)
        }
        hint?.let { h ->
            val r = cellRect(h[0], h[1], h[2], h[3]); val inset = Theme.dp(4)
            r.inset(inset, inset)
            val col = if (hintOk) Theme.p.accent else Theme.p.danger
            c.drawRoundRect(r, Theme.r(16f), Theme.r(16f), Theme.fill(Theme.withAlpha(col, 0.18f)))
            c.drawRoundRect(r, Theme.r(16f), Theme.r(16f), Theme.stroke(Theme.withAlpha(col, 0.8f), 1.5f))
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean { gd.onTouchEvent(e); return true }
}

/** Horizontal pager: snapping, page transitions (slide, depth, fade), optional infinite scroll. */
class Pager(ctx: Context) : ViewGroup(ctx) {
    var current = 0; private set
    var onPageChanged: ((Int) -> Unit)? = null
    var infinite = false
    var effect = 0
    private val scroller = OverScroller(ctx, Theme.EASE)
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val minFling = ViewConfiguration.get(ctx).scaledMinimumFlingVelocity * 2
    private val maxFling = ViewConfiguration.get(ctx).scaledMaximumFlingVelocity
    private var fx = 0f        // scroll position while dragging, kept as a float so slow drags don't stutter
    private var childScrolls = false
    private var downX = 0f; private var downY = 0f; private var lastX = 0f
    private var dragging = false
    private var vt: VelocityTracker? = null
    var locked = false   // while dragging an item, paging happens by edge-hover only
    /** How many pages are home pages; any after them (Play, Radi) aren't part of the layout. */
    var homeCount = 0
    /** Called when the user pulls right past the first page (opens the news feed). */
    var onPullRight: (() -> Unit)? = null
    /** Called when the user pulls left past the last page (opens the App Library). */
    var onPullLeft: (() -> Unit)? = null

    override fun onMeasure(w: Int, h: Int) {
        val W = MeasureSpec.getSize(w); val H = MeasureSpec.getSize(h)
        setMeasuredDimension(W, H)
        for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(W, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(H, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) getChildAt(i).layout(i * width, 0, (i + 1) * width, height)
        if (scroller.isFinished && !dragging) scrollTo(current.coerceIn(0, (childCount - 1).coerceAtLeast(0)) * width, 0)
    }

    override fun onScrollChanged(l: Int, t: Int, ol: Int, ot: Int) {
        super.onScrollChanged(l, t, ol, ot)
        if (width == 0) return
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            // Pages that are fully off screen are hidden, so their animations (games, buddy) pause while you swipe.
            val vis = abs(i * width - l) < width
            if (vis != (v.visibility == View.VISIBLE)) v.visibility = if (vis) View.VISIBLE else View.INVISIBLE
            val f = ((i * width - l).toFloat() / width).coerceIn(-1f, 1f)   // -1 left .. 0 centre .. 1 right
            when (effect) {
                1 -> { val s = 1f - abs(f) * 0.12f; v.scaleX = s; v.scaleY = s; v.alpha = 1f - abs(f) * 0.6f }
                2 -> { v.alpha = 1f - abs(f); v.translationX = -f * width * 0.6f }
                else -> { v.scaleX = 1f; v.scaleY = 1f; v.alpha = 1f; v.translationX = 0f }
            }
        }
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (locked) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastX = e.x; dragging = false; childScrolls = false; fx = scrollX.toFloat()
                if (!scroller.isFinished) { scroller.abortAnimation(); dragging = true; fx = scrollX.toFloat() }
                vt?.recycle(); vt = VelocityTracker.obtain(); vt?.addMovement(e)
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                val dx = abs(e.x - downX); val dy = abs(e.y - downY)
                if (!childScrolls && dx > slop && dx > dy * 1.2f) {
                    // A sideways list under the finger (like the game list) scrolls itself; the page moves once it reaches its end.
                    val dir = if (e.x < downX) 1 else -1
                    if (canScrollAt(this, downX + scrollX, downY, dir)) childScrolls = true
                }
                if (!childScrolls && (childCount > 1 || (onPullRight != null && e.x > downX) || (onPullLeft != null && e.x < downX)) && e.pointerCount == 1 && dx > slop && dx > dy * 1.2f) {
                    dragging = true; lastX = e.x; fx = scrollX.toFloat(); parent.requestDisallowInterceptTouchEvent(true)
                }
            }
        }
        return dragging
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (vt == null) vt = VelocityTracker.obtain()
        vt?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; lastX = e.x; return true }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.x - downX) > slop) dragging = true
                if (dragging) {
                    val max = ((childCount - 1) * width).toFloat()
                    val d = lastX - e.x
                    fx += if (fx + d < 0 || fx + d > max) d / 3 else d     // rubber band past the ends
                    scrollTo(Math.round(fx), 0)
                }
                lastX = e.x
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                vt?.computeCurrentVelocity(1000)
                val v = vt?.xVelocity ?: 0f
                val last = (childCount - 1) * width
                if (!infinite || childCount <= 1) if (current == childCount - 1 && onPullLeft != null && (scrollX > last + Theme.dp(24) || (scrollX > last && v < -minFling))) { snapTo(current); vt?.recycle(); vt = null; dragging = false; onPullLeft?.invoke(); return true }
                if (current == 0 && onPullRight != null && (scrollX < -Theme.dp(24) || (scrollX < 0 && v > minFling))) { snapTo(0); vt?.recycle(); vt = null; dragging = false; onPullRight?.invoke(); return true }
                var target = Math.round(scrollX.toFloat() / width.coerceAtLeast(1))
                // A flick goes to the next page in the direction it was thrown, from wherever the page is.
                if (abs(v) > minFling) { val pos = scrollX.toFloat() / width.coerceAtLeast(1); target = if (v < 0) kotlin.math.ceil(pos).toInt() else kotlin.math.floor(pos).toInt()
                    if (target == current && abs(pos - current) < 0.02f) target = if (v < 0) current + 1 else current - 1 }
                flingV = abs(v).coerceAtMost(maxFling.toFloat())
                if (infinite && childCount > 1) {
                    if (target >= childCount) { jump(0); return true }
                    if (target < 0) { jump(childCount - 1); return true }
                }
                snapTo(target)
                vt?.recycle(); vt = null; dragging = false
            }
        }
        return true
    }

    private fun jump(page: Int) {
        vt?.recycle(); vt = null; dragging = false
        animate().alpha(0f).setDuration(Theme.FAST).withEndAction { snapTo(page, false); animate().alpha(1f).setDuration(Theme.FAST).start() }.start()
    }

    fun snapTo(page: Int, animate: Boolean = true) {
        val p = page.coerceIn(0, (childCount - 1).coerceAtLeast(0))
        val changed = p != current
        current = p
        val dx = p * width - scrollX
        if (animate && width > 0 && dx != 0) {
            // Duration follows the distance left and how fast it was thrown, so a flick finishes quickly and smoothly.
            val dist = abs(dx).toFloat()
            val ms = if (flingV > minFling) (dist / flingV * 1000f * 1.6f) else 180f + 200f * dist / width
            scroller.startScroll(scrollX, 0, dx, 0, ms.toInt().coerceIn(140, 380)); postInvalidateOnAnimation()
        } else scrollTo(p * width, 0)
        flingV = 0f
        if (changed) onPageChanged?.invoke(p)
    }

    private var flingV = 0f

    override fun computeScroll() { if (scroller.computeScrollOffset()) { scrollTo(scroller.currX, 0); postInvalidateOnAnimation() } }

    /** Is there a view under (x, y) — in this view's content coordinates — that can still scroll sideways in [dir]? */
    private fun canScrollAt(g: ViewGroup, x: Float, y: Float, dir: Int): Boolean {
        for (i in g.childCount - 1 downTo 0) {
            val c = g.getChildAt(i)
            if (c.visibility != View.VISIBLE) continue
            if (x < c.left || x >= c.right || y < c.top || y >= c.bottom) continue
            val cx = x - c.left + c.scrollX; val cy = y - c.top + c.scrollY
            if (c !== this && c.canScrollHorizontally(dir) && c !is Pager) return true
            if (c is ViewGroup && canScrollAt(c, cx, cy, dir)) return true
        }
        return false
    }

    fun page(i: Int) = getChildAt(i) as? CellLayout
}

/** Page position as short pills; the current one is wider and uses the accent. */
class PageIndicator(ctx: Context) : View(ctx) {
    var page = 0; set(v) { field = v; invalidate() }
    var count = 1; set(v) { field = v; invalidate() }
    override fun onDraw(c: Canvas) {
        if (count <= 1) return
        val h = Theme.dp(4); val w = Theme.dp(6); val wide = Theme.dp(16); val gap = Theme.dp(6)
        val total = (count - 1) * (w + gap) + wide
        var x = (width - total) / 2f; val y = height / 2f
        for (i in 0 until count) {
            val ww = if (i == page) wide else w
            c.drawRoundRect(x, y - h / 2, x + ww, y + h / 2, h / 2, h / 2, Theme.fill(if (i == page) HomeStyle.fg else Theme.withAlpha(HomeStyle.fg, 0.4f)))
            x += ww + gap
        }
    }
}

/**
 * Dock: one row of apps and folders, on an optional rounded surface. Icons are always centred as a group (one icon
 * sits in the middle, two around it, and so on). Dropping between icons inserts there and the others make room;
 * only dropping right onto an icon's centre makes a folder.
 */
class Dock(ctx: Context) : ViewGroup(ctx) {
    var slots = 5
    var background = true
    private val bg get() = Theme.fill(Theme.withAlpha(Theme.p.surface, if (Theme.p.dark) 0.72f else 0.78f))
    /** While dragging: the icon you'd make a folder with, or where it would be inserted (a gap opens there). */
    var mergeAt = -1; private set
    var insertAt = -1; private set
    private var gapFor = -1   // index of an icon being dragged out of the dock: closes its old spot while you drag
    fun hint(merge: Int, insert: Int, dragging: Int) {
        if (merge == mergeAt && insert == insertAt && dragging == gapFor) return
        mergeAt = merge; insertAt = insert; gapFor = dragging; requestLayout(); invalidate()
    }
    fun clearHint() = hint(-1, -1, -1)
    init { setWillNotDraw(false) }
    fun slotWidth() = (width - paddingLeft - paddingRight).toFloat() / slots.coerceAtLeast(1)
    /** Left edge of the first icon when [n] icons are centred. */
    private fun start(n: Int) = paddingLeft + ((width - paddingLeft - paddingRight) - slotWidth() * n) / 2f

    /**
     * Where a drop at [x] lands among [n] centred icons: Pair(icon to merge with or -1, insertion index 0..n).
     * The middle 40% of an icon merges; anywhere else inserts before or after it.
     */
    fun target(x: Float, n: Int): Pair<Int, Int> {
        val sw = slotWidth(); if (sw <= 0f) return -1 to n
        val rel = (x - start(n)) / sw
        val idx = kotlin.math.floor(rel).toInt(); val frac = rel - idx
        if (idx in 0 until n && abs(frac - 0.5f) < 0.2f) return idx to -1
        return -1 to Math.round(rel).coerceIn(0, n)
    }

    override fun onMeasure(w: Int, h: Int) {
        val W = MeasureSpec.getSize(w); val H = MeasureSpec.getSize(h)
        setMeasuredDimension(W, H)
        val sw = ((W - paddingLeft - paddingRight).toFloat() / slots.coerceAtLeast(1)).toInt()
        for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(sw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(H - paddingTop - paddingBottom, MeasureSpec.EXACTLY))
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val sw = slotWidth()
        val kids = (0 until childCount).map { getChildAt(it) }.sortedBy { (it.tag as? Int) ?: 0 }
        // The icon being dragged out leaves its place; a drag over the dock opens a gap where it would go.
        val shown = kids.filterIndexed { k, _ -> k != gapFor }
        val n = shown.size + (if (insertAt >= 0) 1 else 0)
        val s = start(n)
        var pos = 0
        shown.forEachIndexed { k, v ->
            if (insertAt >= 0 && k == insertAt) pos++
            val x = (s + sw * pos).toInt(); pos++
            slide(v, x)
            v.layout(x, paddingTop, x + v.measuredWidth, height - paddingBottom)
        }
        if (gapFor in kids.indices) kids[gapFor].let { v -> v.layout(v.left, paddingTop, v.left + v.measuredWidth, height - paddingBottom) }
    }
    /**
     * Icons glide to their new place instead of jumping: when making room for a drop, closing a gap, or when the
     * dock is rebuilt after a drop (positions are remembered per app across rebuilds).
     */
    private fun slide(v: View, newX: Int) {
        val key = ((v as? AppIconView)?.let { it.item?.id?.toString() ?: it.entry.key } ?: (v as? FolderIconView)?.item?.id?.toString()) ?: return
        val old = lastX[key]
        val known = lastX.isNotEmpty()
        lastX[key] = newX
        if (old == null) {
            // Just dropped into the dock: it settles in instead of popping up.
            if (known && v.getTag(R_SETTLED) == null) { v.setTag(R_SETTLED, true); v.scaleX = 0.7f; v.scaleY = 0.7f; v.alpha = 0f; v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220).setInterpolator(Theme.EASE).start() }
            return
        }
        val from = old - newX + v.translationX.toInt()
        if (from == 0) return
        v.animate().cancel()
        v.translationX = from.toFloat()
        v.animate().translationX(0f).setDuration(220).setInterpolator(Theme.EASE).start()
    }
    companion object { private val lastX = HashMap<String, Int>(); private const val R_SETTLED = 0x7f0b0e01 }

    override fun onDraw(c: Canvas) {
        if (background) c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), Theme.r(28f), Theme.r(28f), bg)
        val sw = slotWidth()
        val shownCount = childCount - (if (gapFor >= 0) 1 else 0)
        if (mergeAt >= 0) {
            val x = start(shownCount) + sw * mergeAt
            c.drawRoundRect(x + Theme.dp(6), Theme.dp(6), x + sw - Theme.dp(6), height - Theme.dp(6), Theme.r(16f), Theme.r(16f), Theme.fill(Theme.withAlpha(Theme.p.accent, 0.3f)))
        } else if (insertAt >= 0) {
            val x = start(shownCount + 1) + sw * insertAt
            c.drawRoundRect(x + Theme.dp(10), Theme.dp(10), x + sw - Theme.dp(10), height - Theme.dp(10), Theme.r(14f), Theme.r(14f), Theme.stroke(Theme.withAlpha(Theme.p.accent, 0.8f), 1.5f))
        }
    }
}

/** Wraps a hosted Android widget: long press opens our menu, and Android learns its real size. */
class HostedFrame(ctx: Context, val hostView: AppWidgetHostView, private val onLong: (View) -> Unit) : FrameLayout(ctx) {
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downX = 0f; private var downY = 0f
    private var fired = false
    private val longPress = Runnable { fired = true; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); onLong(this) }
    init { val m = Theme.dpi(4); addView(hostView, LayoutParams(-1, -1).apply { setMargins(m, m, m, m) }) }

    @Suppress("DEPRECATION")
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val wd = ((w - Theme.dpi(8)) / Theme.density).toInt(); val hd = ((h - Theme.dpi(8)) / Theme.density).toInt()
        if (wd > 0 && hd > 0) try { hostView.updateAppWidgetSize(null, wd, hd, wd, hd) } catch (_: Exception) {}
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { fired = false; downX = e.x; downY = e.y; postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong()) }
            MotionEvent.ACTION_MOVE -> if (abs(e.x - downX) > slop || abs(e.y - downY) > slop) removeCallbacks(longPress)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        return fired
    }
    override fun onTouchEvent(e: MotionEvent): Boolean { if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) fired = false; return true }
}

fun View.screenRect(): Rect { val l = IntArray(2); getLocationOnScreen(l); return Rect(l[0], l[1], l[0] + width, l[1] + height) }

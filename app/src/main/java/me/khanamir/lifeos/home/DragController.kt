package me.khanamir.lifeos.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import me.khanamir.lifeos.data.AppEntry
import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.data.Layout
import me.khanamir.lifeos.data.LayoutStore
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import kotlin.math.abs
import kotlin.math.hypot

interface DragHost {
    val layout: Layout
    val pager: Pager
    val dock: Dock
    val dragLayer: FrameLayout
    val dropBar: DropBar
    val cols: Int
    val rows: Int
    fun commit()
    fun addPage(): Int
    fun appInfo(e: AppEntry)
    fun uninstall(e: AppEntry)
    fun dragStarted(source: DragSource)
    fun dragEnded()
}

/** Bar at the top while dragging: Remove, App info, Uninstall. */
class DropBar(ctx: Context) : View(ctx) {
    var targets: List<Pair<String, String>> = emptyList()   // id to label
        set(v) { field = v; invalidate() }
    var hot = -1
        set(v) { if (v != field) { field = v; invalidate(); if (v >= 0) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) } }
    private val tp = Theme.text(0xFFFFFFFF.toInt(), 14f, Type.medium).apply { textAlign = Paint.Align.CENTER }
    fun indexAt(x: Float) = if (targets.isEmpty()) -1 else (x / (width.toFloat() / targets.size)).toInt().coerceIn(0, targets.size - 1)
    override fun onDraw(c: Canvas) {
        if (targets.isEmpty()) return
        val w = width.toFloat() / targets.size
        targets.forEachIndexed { i, (id, label) ->
            val r = RectF(i * w + Theme.dp(6), Theme.dp(6), (i + 1) * w - Theme.dp(6), height - Theme.dp(6))
            val danger = id == "uninstall" || id == "remove"
            val bg = when { i == hot && danger -> Theme.p.danger; i == hot -> Theme.p.accent; else -> Theme.withAlpha(0xFF000000.toInt(), 0.45f) }
            c.drawRoundRect(r, r.height() / 2, r.height() / 2, Theme.fill(bg))
            val g = when (id) { "remove" -> Glyphs.CLOSE; "info" -> Glyphs.INFO; else -> Glyphs.TRASH }
            val tw = tp.measureText(label)
            val gx = r.centerX() - tw / 2 - Theme.dp(12)
            val fg = if (i == hot && !danger) Theme.p.onAccent else 0xFFFFFFFF.toInt()
            Glyphs.draw(c, g, gx, r.centerY(), Theme.dp(18), fg)
            tp.color = fg
            val f = tp.fontMetrics
            c.drawText(label, r.centerX() + Theme.dp(10), r.centerY() - (f.ascent + f.descent) / 2, tp)
        }
    }
}

class DragController(private val ctx: Context, private val host: DragHost) {
    private class Armed(val view: View, val item: Item?, val entry: AppEntry?, val source: DragSource, val x: Float, val y: Float, val folder: Item?)
    private var armed: Armed? = null
    var dragging = false; private set
    private var dragView: ImageView? = null
    private var offX = 0f; private var offY = 0f
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 1.5f
    private var flipAt = 0L; private var flipDir = 0
    private var onStart: (() -> Unit)? = null

    val isArmed get() = armed != null

    /** Called on long-press. The popup stays until the finger actually moves. */
    fun arm(view: View, item: Item?, entry: AppEntry?, source: DragSource, rawX: Float, rawY: Float, folder: Item? = null, onStart: (() -> Unit)? = null) {
        armed = Armed(view, item, entry, source, rawX, rawY, folder); this.onStart = onStart
    }
    fun disarm() { if (!dragging) armed = null }

    /** Returns true when the drag owns the gesture. */
    fun move(rawX: Float, rawY: Float): Boolean {
        val a = armed ?: return false
        if (!dragging) {
            if (hypot(rawX - a.x, rawY - a.y) < slop) return false
            start(a, rawX, rawY)
        }
        drag(rawX, rawY)
        return true
    }

    private fun start(a: Armed, rawX: Float, rawY: Float) {
        dragging = true
        onStart?.invoke()
        val v = a.view
        val bmp = Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        val r = v.screenRect()
        val layerLoc = IntArray(2); host.dragLayer.getLocationOnScreen(layerLoc)
        offX = rawX - r.left; offY = rawY - r.top
        val iv = ImageView(ctx).apply { setImageBitmap(bmp); alpha = 0.92f }
        host.dragLayer.addView(iv, FrameLayout.LayoutParams(v.width, v.height))
        iv.x = r.left - layerLoc[0].toFloat(); iv.y = r.top - layerLoc[1].toFloat()
        iv.animate().scaleX(1.08f).scaleY(1.08f).setDuration(Theme.FAST).setInterpolator(Theme.EASE).start()
        dragView = iv
        if (a.source == DragSource.PAGE || a.source == DragSource.DOCK) v.visibility = View.INVISIBLE
        host.dropBar.targets = when {
            a.source == DragSource.FOLDER -> listOf("remove" to "Remove")
            a.source == DragSource.DRAWER || a.source == DragSource.LIST -> listOfNotNull("info" to "App info", if (a.entry != null) "uninstall" to "Uninstall" else null)
            a.entry != null -> listOf("remove" to "Remove", "info" to "App info", "uninstall" to "Uninstall")
            else -> listOf("remove" to "Remove")
        }
        host.dropBar.visibility = View.VISIBLE
        host.pager.locked = true
        host.dragStarted(a.source)
        for (i in 0 until host.pager.childCount) host.pager.page(i)?.editing = true
    }

    private fun drag(rawX: Float, rawY: Float) {
        val a = armed ?: return
        val loc = IntArray(2); host.dragLayer.getLocationOnScreen(loc)
        dragView?.x = rawX - offX - loc[0]; dragView?.y = rawY - offY - loc[1]
        clearHints()
        val bar = host.dropBar.screenRect()
        if (bar.contains(rawX.toInt(), rawY.toInt())) { host.dropBar.hot = host.dropBar.indexAt(rawX - bar.left); return }
        host.dropBar.hot = -1
        val dockR = host.dock.screenRect()
        if (host.dock.visibility == View.VISIBLE && dockR.contains(rawX.toInt(), rawY.toInt()) && a.item?.type != Item.TYPE_WIDGET && a.item?.type != Item.TYPE_HOSTED) {
            val order = dockOrder()
            val own = if (a.source == DragSource.DOCK) order.indexOf(a.item) else -1
            val n = order.size - (if (own >= 0) 1 else 0)
            val full = own < 0 && n >= host.dock.slots
            val (m, ins) = host.dock.target(rawX - dockR.left, n)
            // a folder can't go into another folder, and pinned shortcuts don't go into folders
            val folder = a.item?.type == Item.TYPE_FOLDER || a.item?.type == Item.TYPE_SHORTCUT || order.filter { it !== a.item }.getOrNull(m)?.type == Item.TYPE_SHORTCUT
            when {
                m >= 0 && !folder -> host.dock.hint(m, -1, own)             // onto an icon: folder
                full -> host.dock.hint(-1, -1, own)                         // a full dock only takes folder drops
                else -> host.dock.hint(-1, if (m >= 0) m + 1 else ins, own) // between icons: a gap opens
            }
            return
        }
        val page = host.pager.page(host.pager.current) ?: return
        val pr = page.screenRect()
        // edge flip
        val edge = Theme.dp(28)
        val dir = when { rawX < pr.left + edge -> -1; rawX > pr.right - edge -> 1; else -> 0 }
        val now = System.currentTimeMillis()
        if (dir != flipDir) { flipDir = dir; flipAt = now }
        else if (dir != 0 && now - flipAt > 550) {
            flipAt = now
            var target = host.pager.current + dir
            if (target >= host.pager.homeCount && dir > 0) target = host.addPage()
            if (target in 0 until host.pager.homeCount) host.pager.snapTo(target)
            return
        }
        if (pr.contains(rawX.toInt(), rawY.toInt())) {
            val (w, h) = span(a)
            val (cx, cy) = page.cellAt(rawX - pr.left, rawY - pr.top)
            val x = (cx - (w - 1) / 2).coerceIn(0, host.cols - w); val y = (cy - (h - 1) / 2).coerceIn(0, host.rows - h)
            val under = host.layout.itemAt(page.page, cx, cy, ignore = a.item)
            val merge = w == 1 && h == 1 && under != null && (under.type == Item.TYPE_APP || under.type == Item.TYPE_FOLDER) && a.item?.type != Item.TYPE_FOLDER && a.item?.type != Item.TYPE_SHORTCUT && nearCentre(page, under, rawX - pr.left, rawY - pr.top)
            page.hintOk = merge || host.layout.fits(page.page, x, y, w, h, host.cols, host.rows, ignore = a.item)
            page.hint = if (merge) intArrayOf(under!!.x, under.y, 1, 1) else intArrayOf(x, y, w, h)
        }
    }

    private fun nearCentre(page: CellLayout, it: Item, x: Float, y: Float): Boolean {
        val r = page.cellRect(it.x, it.y, 1, 1)
        return abs(x - r.centerX()) < r.width() * 0.32f && abs(y - r.centerY()) < r.height() * 0.32f
    }

    private fun span(a: Armed): Pair<Int, Int> = a.item?.let { if (a.source == DragSource.PAGE) it.w to it.h else 1 to 1 } ?: (1 to 1)

    /** Dock items in their shown order. */
    private fun dockOrder() = host.layout.dock.sortedBy { it.x }

    private fun clearHints() {
        host.dock.clearHint()
        for (i in 0 until host.pager.childCount) host.pager.page(i)?.hint = null
    }

    fun up(rawX: Float, rawY: Float) {
        val a = armed
        if (a == null || !dragging) { armed = null; return }
        try { drop(a, rawX, rawY) } finally { finish(a) }
    }

    fun cancel() { val a = armed ?: return; if (dragging) finish(a) else armed = null }

    private fun finish(a: Armed) {
        clearHints()
        dragView?.let { host.dragLayer.removeView(it) }; dragView = null
        a.view.visibility = View.VISIBLE
        host.dropBar.visibility = View.GONE; host.dropBar.hot = -1
        host.pager.locked = false
        for (i in 0 until host.pager.childCount) host.pager.page(i)?.editing = false
        dragging = false; armed = null; flipDir = 0
        host.dragEnded()
    }

    private fun drop(a: Armed, rawX: Float, rawY: Float) {
        val L = host.layout
        val bar = host.dropBar.screenRect()
        if (bar.contains(rawX.toInt(), rawY.toInt())) {
            when (host.dropBar.targets.getOrNull(host.dropBar.indexAt(rawX - bar.left))?.first) {
                "remove" -> { removeFromSource(a); host.commit() }
                "info" -> a.entry?.let { host.appInfo(it) }
                "uninstall" -> a.entry?.let { host.uninstall(it) }
            }
            return
        }
        val moving: Item = when (a.source) {
            DragSource.PAGE, DragSource.DOCK -> a.item ?: return
            else -> Item.app(a.entry?.key ?: return)
        }
        val dockR = host.dock.screenRect()
        if (host.dock.visibility == View.VISIBLE && dockR.contains(rawX.toInt(), rawY.toInt()) && moving.type != Item.TYPE_WIDGET && moving.type != Item.TYPE_HOSTED) {
            val order = dockOrder().toMutableList()
            val own = if (a.source == DragSource.DOCK) order.indexOf(moving) else -1
            if (own >= 0) order.removeAt(own)
            val (m, ins) = host.dock.target(rawX - dockR.left, order.size)
            val target = order.getOrNull(m)
            if (target != null && moving.type == Item.TYPE_APP && target.type != Item.TYPE_SHORTCUT) {
                // Right onto an icon: folder (or add to that folder).
                if (!merge(a, moving, target, L.dock)) return
                L.dock.sortBy { it.x }; L.dock.forEachIndexed { i, it -> it.x = i }
            } else {
                if (own < 0 && order.size >= host.dock.slots) { me.khanamir.lifeos.ui.Snack.show(host.dragLayer, "The dock is full. Drop onto an icon to make a folder"); return }
                val at = (if (target != null) m + 1 else ins).coerceIn(0, order.size)
                removeFromSource(a)
                moving.y = 0; moving.w = 1; moving.h = 1
                order.add(at, moving)
                L.dock.clear(); L.dock.addAll(order)
                L.dock.forEachIndexed { i, it -> it.x = i }
            }
            host.commit(); return
        }
        val page = host.pager.page(host.pager.current) ?: return
        val pr = page.screenRect()
        if (!pr.contains(rawX.toInt(), rawY.toInt())) return
        val (w, h) = if (a.source == DragSource.PAGE) moving.w to moving.h else 1 to 1
        val (cx, cy) = page.cellAt(rawX - pr.left, rawY - pr.top)
        val under = L.itemAt(page.page, cx, cy, ignore = moving)
        if (w == 1 && h == 1 && under != null && (under.type == Item.TYPE_APP || under.type == Item.TYPE_FOLDER) && moving.type == Item.TYPE_APP && nearCentre(page, under, rawX - pr.left, rawY - pr.top)) {
            if (merge(a, moving, under, L.pages[page.page])) host.commit()
            return
        }
        var x = (cx - (w - 1) / 2).coerceIn(0, host.cols - w); var y = (cy - (h - 1) / 2).coerceIn(0, host.rows - h)
        if (!L.fits(page.page, x, y, w, h, host.cols, host.rows, ignore = moving)) {
            if (a.source == DragSource.PAGE || a.source == DragSource.DOCK) return   // springs back
            val s = L.findSpace(page.page, w, h, host.cols, host.rows) ?: return
            x = s.first; y = s.second
        }
        removeFromSource(a)
        moving.x = x; moving.y = y; moving.w = w; moving.h = h
        L.pages[page.page].add(moving)
        host.commit()
    }

    /** Drop an app onto an app (new folder) or onto a folder (add to it). */
    private fun merge(a: Armed, moving: Item, target: Item, list: MutableList<Item>): Boolean {
        val key = moving.app ?: return false
        if (target.type == Item.TYPE_FOLDER) {
            if (key in target.children) return false
            removeFromSource(a); target.children.add(key); return true
        }
        if (target.type == Item.TYPE_APP && target.app != key) {
            removeFromSource(a)
            val f = Item(LayoutStore.newId(), Item.TYPE_FOLDER, target.x, target.y, 1, 1, title = "", children = mutableListOf(target.app!!, key))
            val idx = list.indexOf(target); if (idx >= 0) list[idx] = f
            return true
        }
        return false
    }

    private fun removeFromSource(a: Armed) {
        when (a.source) {
            DragSource.PAGE, DragSource.DOCK -> a.item?.let { host.layout.remove(it) }
            DragSource.FOLDER -> {
                val f = a.folder ?: return; val key = a.entry?.key ?: return
                f.children.remove(key)
                if (f.children.size <= 1) {
                    val rest = f.children.firstOrNull()
                    for (list in host.layout.pages + listOf(host.layout.dock)) {
                        val i = list.indexOf(f)
                        if (i >= 0) { if (rest == null) list.removeAt(i) else list[i] = Item(f.id, Item.TYPE_APP, f.x, f.y, 1, 1, app = rest) }
                    }
                }
            }
            else -> {}
        }
    }
}

/** Resize frame for widgets: drag the edge handles; snaps to cells. Tap outside to finish. */
class ResizeFrame(ctx: Context, private val page: CellLayout, private val item: Item, private val layout: Layout,
                  private val cols: Int, private val rows: Int, private val done: (Boolean) -> Unit) : View(ctx) {
    private var x0 = item.x; private var y0 = item.y; private var w0 = item.w; private var h0 = item.h
    private var edge = -1   // 0 left 1 top 2 right 3 bottom
    private val handle = Theme.newFill(Theme.p.accent)
    private val line = Theme.stroke(Theme.p.accent, 2f)
    init { isClickable = true }

    private fun rect(): RectF {
        val loc = IntArray(2); page.getLocationOnScreen(loc); val me = IntArray(2); getLocationOnScreen(me)
        val r = page.cellRect(x0, y0, w0, h0); r.offset((loc[0] - me[0]).toFloat(), (loc[1] - me[1]).toFloat()); return r
    }

    override fun onDraw(c: Canvas) {
        val r = rect(); r.inset(Theme.dp(4), Theme.dp(4))
        c.drawRoundRect(r, Theme.r(20f), Theme.r(20f), line)
        val hs = Theme.dp(7)
        listOf(r.left to r.centerY(), r.centerX() to r.top, r.right to r.centerY(), r.centerX() to r.bottom).forEach { (x, y) -> c.drawCircle(x, y, hs, handle) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val r = rect()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val tol = Theme.dp(28)
                edge = when {
                    abs(e.x - r.left) < tol && e.y in r.top..r.bottom -> 0
                    abs(e.y - r.top) < tol && e.x in r.left..r.right -> 1
                    abs(e.x - r.right) < tol && e.y in r.top..r.bottom -> 2
                    abs(e.y - r.bottom) < tol && e.x in r.left..r.right -> 3
                    else -> -1
                }
                if (edge < 0) { commit(); return true }
            }
            MotionEvent.ACTION_MOVE -> if (edge >= 0) {
                val loc = IntArray(2); page.getLocationOnScreen(loc); val me = IntArray(2); getLocationOnScreen(me)
                val px = e.x + me[0] - loc[0]; val py = e.y + me[1] - loc[1]
                val cx = Math.round((px - page.paddingLeft) / page.cellW).coerceIn(0, cols)
                val cy = Math.round((py - page.paddingTop) / page.cellH).coerceIn(0, rows)
                var nx = x0; var ny = y0; var nw = w0; var nh = h0
                when (edge) {
                    0 -> { val right = x0 + w0; nx = cx.coerceAtMost(right - 1); nw = right - nx }
                    1 -> { val bottom = y0 + h0; ny = cy.coerceAtMost(bottom - 1); nh = bottom - ny }
                    2 -> nw = (cx - x0).coerceAtLeast(1)
                    3 -> nh = (cy - y0).coerceAtLeast(1)
                }
                if (layout.fits(page.page, nx, ny, nw, nh, cols, rows, ignore = item) && (nx != x0 || ny != y0 || nw != w0 || nh != h0)) {
                    x0 = nx; y0 = ny; w0 = nw; h0 = nh
                    performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); invalidate()
                }
            }
            MotionEvent.ACTION_UP -> edge = -1
        }
        return true
    }

    private fun commit() {
        val changed = x0 != item.x || y0 != item.y || w0 != item.w || h0 != item.h
        item.x = x0; item.y = y0; item.w = w0; item.h = h0
        done(changed)
    }
}

@Suppress("unused") private fun Rect.containsF(x: Float, y: Float) = contains(x.toInt(), y.toInt())

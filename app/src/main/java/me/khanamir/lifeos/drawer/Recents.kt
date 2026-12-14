package me.khanamir.lifeos.drawer

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import me.khanamir.lifeos.data.AppEntry
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.home.AppIconView
import me.khanamir.lifeos.home.DragSource
import me.khanamir.lifeos.home.HomeCallbacks
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type

/**
 * A row of recently used apps. Five fit across; more scroll sideways.
 * Used at the bottom or top of the drawer, and optionally above the dock.
 */
class RecentStrip(ctx: Context, private val cb: HomeCallbacks, private val onWallpaper: Boolean, private val afterLaunch: () -> Unit = {}) : LinearLayout(ctx) {
    private val repo = AppRepository.get(ctx)
    private val prefs = Prefs.get(ctx)
    private val row = LinearLayout(ctx)
    private val scroll = HorizontalScrollView(ctx)
    private val caption = TextView(ctx)
    var shown: List<AppEntry> = emptyList(); private set
    private var head: View? = null
    /** Landscape: one short row of icons without labels or header. */
    var compact = false
        set(v) { if (field != v) { field = v; head?.visibility = if (v) GONE else VISIBLE; refresh() } }

    init {
        orientation = VERTICAL
        val head = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(8), 0, Theme.dpi(8), 0) }
        val fg = if (onWallpaper) 0xCCFFFFFF.toInt() else Theme.p.text3
        Theme.style(caption, fg, 13f, Type.medium); caption.text = "Recent"
        head.addView(caption, LayoutParams(0, -2, 1f))
        if (!onWallpaper) head.addView(TextView(ctx).apply {
            Theme.style(this, Theme.p.text3, 13f); text = "Clear"; setPadding(Theme.dpi(12), Theme.dpi(6), 0, Theme.dpi(6))
            setOnClickListener { repo.clearRecents(); refresh() }
        })
        if (!onWallpaper) { addView(head, LayoutParams(-1, Theme.dpi(28))); this.head = head }
        row.orientation = HORIZONTAL
        scroll.isHorizontalScrollBarEnabled = false; scroll.overScrollMode = OVER_SCROLL_NEVER
        scroll.addView(row)
        addView(scroll, LayoutParams(-1, -2))
        refresh()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); if (w != ow && w > 0) post { refresh() } }

    fun refresh() {
        shown = repo.recentCached(prefs.recentCount) { post { refresh() } }
        row.removeAllViews()
        visibility = if (shown.isEmpty()) GONE else VISIBLE
        val land = me.khanamir.lifeos.home.Metrics.landscape(context)
        val perScreen = if (land) 10 else 5
        val avail = (if (width > 0) width - paddingLeft - paddingRight else resources.displayMetrics.widthPixels - Theme.dpi(48))
        val w = avail / perScreen
        val labels = prefs.recentLabels && !compact
        val h = Theme.dpi(if (labels) 92 else if (compact) 56 else 68)
        shown.forEach { e ->
            row.addView(AppIconView(context, e, null, cb, DragSource.DRAWER, showLabel = labels,
                labelColor = if (onWallpaper) null else Theme.p.text1).apply {
                contentDescription = e.label
                setOnClickListener { cb.launch(e, this); afterLaunch() }
            }, LayoutParams(w, h))
        }
        scroll.scrollTo(0, 0)
    }
}

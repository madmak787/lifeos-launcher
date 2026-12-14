package me.khanamir.lifeos.drawer

import android.content.Context
import android.view.Gravity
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
        if (!onWallpaper) addView(head, LayoutParams(-1, Theme.dpi(28)))
        row.orientation = HORIZONTAL
        scroll.isHorizontalScrollBarEnabled = false; scroll.overScrollMode = OVER_SCROLL_NEVER
        scroll.addView(row)
        addView(scroll, LayoutParams(-1, -2))
        refresh()
    }

    fun refresh() {
        shown = repo.recentApps(prefs.recentCount)
        row.removeAllViews()
        visibility = if (shown.isEmpty()) GONE else VISIBLE
        val perScreen = minOf(if (me.khanamir.lifeos.home.Metrics.landscape(context)) 8 else 5, prefs.recentCount)
        val w = ((resources.displayMetrics.widthPixels - Theme.dpi(40)) / perScreen)
        val h = Theme.dpi(if (prefs.recentLabels) 92 else 68)
        shown.forEach { e ->
            row.addView(AppIconView(context, e, null, cb, DragSource.DRAWER, showLabel = prefs.recentLabels,
                labelColor = if (onWallpaper) null else Theme.p.text1).apply {
                contentDescription = e.label
                setOnClickListener { cb.launch(e, this); afterLaunch() }
            }, LayoutParams(w, h))
        }
        scroll.scrollTo(0, 0)
    }
}

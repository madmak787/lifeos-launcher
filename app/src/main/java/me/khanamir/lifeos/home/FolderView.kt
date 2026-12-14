package me.khanamir.lifeos.home

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.roundBg

/** Open folder: a card over a scrim with the folder's apps. Title opens rename; long-press drags an app out. */
class FolderView(ctx: Context, val folder: Item, private val cb: HomeCallbacks, private val onRename: (Item) -> Unit,
                 private val onCoverToggle: (Item) -> Unit) : FrameLayout(ctx) {
    private val card = LinearLayout(ctx)
    val isOpen get() = parent != null

    init {
        setBackgroundColor(Theme.withAlpha(0xFF000000.toInt(), 0.35f))
        isClickable = true
        setOnClickListener { close() }
        val p = Theme.p
        card.orientation = LinearLayout.VERTICAL
        card.background = roundBg(Theme.withAlpha(p.surface, 0.97f), 28f)
        card.isClickable = true
        card.setPadding(Theme.dpi(20), Theme.dpi(16), Theme.dpi(20), Theme.dpi(20))
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(ctx).apply {
            Theme.style(this, p.text1, 20f, Type.semibold); text = folder.title.ifBlank { "Folder" }
            setOnClickListener { onRename(folder) }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(me.khanamir.lifeos.theme.GlyphButton(ctx, Glyphs.EDIT).apply { contentDescription = "Rename"; setOnClickListener { onRename(folder) } })
        head.addView(me.khanamir.lifeos.theme.GlyphButton(ctx, Glyphs.SWIPE, if (folder.cover) p.accent else p.text2).apply {
            contentDescription = "Cover: tap opens first app, swipe up opens folder"; setOnClickListener { onCoverToggle(folder) }
        })
        card.addView(head, LinearLayout.LayoutParams(-1, Theme.dpi(48)))
        val repo = AppRepository.get(ctx)
        val apps = folder.children.mapNotNull { repo.find(it) }
        apps.chunked(4).forEach { row ->
            val r = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            row.forEach { e ->
                r.addView(AppIconView(ctx, e, null, cb, DragSource.FOLDER, showLabel = true, labelColor = p.text1), LinearLayout.LayoutParams(0, Theme.dpi(92), 1f))
            }
            repeat(4 - row.size) { r.addView(View(ctx), LinearLayout.LayoutParams(0, Theme.dpi(92), 1f)) }
            card.addView(r)
        }
        if (folder.cover) card.addView(TextView(ctx).apply {
            Theme.style(this, p.text3, 12f); text = "Cover on: tapping the folder opens ${apps.firstOrNull()?.label ?: "its first app"}, swiping up opens it"
            setPadding(0, Theme.dpi(8), 0, 0)
        })
        addView(card, LayoutParams(minOf(ctx.resources.displayMetrics.widthPixels - Theme.dpi(48), Theme.dpi(380)), -2, Gravity.CENTER))
    }

    fun open(host: FrameLayout) {
        host.addView(this, LayoutParams(-1, -1))
        alpha = 0f; animate().alpha(1f).setDuration(Theme.FAST).setInterpolator(Theme.EASE).start()
        card.scaleX = 0.9f; card.scaleY = 0.9f
        card.animate().scaleX(1f).scaleY(1f).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).start()
    }

    fun close() { (parent as? FrameLayout)?.removeView(this) }
}

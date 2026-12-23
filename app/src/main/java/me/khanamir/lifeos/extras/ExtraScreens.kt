package me.khanamir.lifeos.extras

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import me.khanamir.lifeos.nesui.NesPage
import me.khanamir.lifeos.pals.PalsPage
import me.khanamir.lifeos.theme.GlyphButton
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.ui.roundBg

/**
 * Play and Characters used to be pages after the home pages. They're now their own screens, opened instantly from
 * their buttons in Notifications (like the music snake), over your wallpaper as before. Back or the close button
 * returns to where you were.
 */
abstract class ExtraScreen : Activity() {
    abstract fun page(): View
    /** True when the page has its own close button in its header (so the corner one doesn't cover its title). */
    open val ownClose = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Theme.init(this)
        window.setDecorFitsSystemWindows(false)
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        val root = FrameLayout(this)
        // A soft shade over the wallpaper so the page reads as its own screen.
        if (!ownClose) root.addView(View(this).apply { setBackgroundColor(0x59000000) }, FrameLayout.LayoutParams(-1, -1))
        root.addView(page(), FrameLayout.LayoutParams(-1, -1))
        if (!ownClose) root.addView(GlyphButton(this, Glyphs.CLOSE, 0xFFFFFFFF.toInt()).apply {
            background = roundBg(0x33000000, 18f); contentDescription = "Close"; setOnClickListener { finish() }
        }, FrameLayout.LayoutParams(Theme.dpi(36), Theme.dpi(36), Gravity.TOP or Gravity.START).apply { topMargin = Theme.dpi(42); leftMargin = Theme.dpi(14) })
        setContentView(root)
    }

    companion object {
        /** Opens a screen from the Notifications panel or anywhere else in LIFE.OS. */
        fun open(ctx: Context, cls: Class<out ExtraScreen>) {
            try { ctx.startActivity(Intent(ctx, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) } catch (e: Exception) {}
        }
    }
}

/** Play: the game shelf (NES, Game Boy) with your saves and recent games, on its own arcade backdrop. */
class PlayActivity : ExtraScreen() {
    private var shelf: NesPage? = null
    override val ownClose = true
    override fun page(): View = NesPage(this) { finish() }.also { shelf = it }
    override fun onResume() { super.onResume(); shelf?.arrived() }
    override fun onPause() { super.onPause(); shelf?.left() }
}

/** Characters: your chosen characters walking, playing and talking together. */
class PalsActivity : ExtraScreen() {
    private var pals: PalsPage? = null
    override fun page(): View = PalsPage(this).also { pals = it }
    override fun onResume() { super.onResume(); pals?.visibleNow = true }
    override fun onPause() { super.onPause(); pals?.visibleNow = false }
}

/** Planner: your day and year on one page (score, Top 3, habits, water, mood, tree, savings, reading, journal, goals). */
class PlannerActivity : ExtraScreen() {
    private var page: me.khanamir.lifeos.planner.PlannerPage? = null
    override fun page(): View = me.khanamir.lifeos.planner.PlannerPage(this).also { page = it }
    override fun onResume() { super.onResume(); page?.shown = true }
    override fun onPause() { super.onPause(); page?.shown = false }
}

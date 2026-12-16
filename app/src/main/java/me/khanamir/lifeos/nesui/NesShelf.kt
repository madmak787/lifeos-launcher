package me.khanamir.lifeos.nesui

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Popup
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.roundBg

/** The NES tab in the game list: included games, your games, Add game file and Help. */
class NesShelf(ctx: Context, private val host: ViewGroup) : LinearLayout(ctx) {
    private val p = Theme.p

    init { orientation = VERTICAL; render() }

    /** Back from playing or adding a file: show what changed. */
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) { super.onWindowFocusChanged(hasWindowFocus); if (hasWindowFocus) render() }

    private fun render() {
        removeAllViews()
        val intro = LinearLayout(context).apply { orientation = VERTICAL; background = roundBg(p.surface, 22f); setPadding(Theme.dpi(18), Theme.dpi(16), Theme.dpi(18), Theme.dpi(16)) }
        intro.addView(TextView(context).apply { Theme.style(this, p.text1, 17f, Type.semibold); text = "NES player" })
        intro.addView(TextView(context).apply {
            Theme.style(this, p.text2, 14f); setLineSpacing(Theme.dp(2), 1f); setPadding(0, Theme.dpi(4), 0, Theme.dpi(12))
            text = "Plays NES game files (.nes, or a .zip with one inside). The included games are free, and their makers allow sharing them. Add your own from your phone."
        })
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        row.addView(pill("Add game file", true) { NesActivity.addFiles(context) }, LayoutParams(-2, Theme.dpi(40)).apply { rightMargin = Theme.dpi(8) })
        row.addView(pill("Help", false) { help(context, host) }, LayoutParams(-2, Theme.dpi(40)))
        intro.addView(row)
        addView(intro, LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(14) })

        head("Included")
        Roms.BUNDLED.forEach { addView(romRow(it), LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(8) }) }
        head("Your games")
        val mine = Roms.user(context)
        if (mine.isEmpty()) addView(TextView(context).apply {
            Theme.style(this, p.text3, 14f); setLineSpacing(Theme.dp(2), 1f); setPadding(Theme.dpi(6), 0, Theme.dpi(6), Theme.dpi(8))
            text = "Nothing added yet. Tap Add game file and pick a .nes file, for example from Downloads."
        })
        mine.forEach { addView(romRow(it), LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(8) }) }
    }

    private fun head(t: String) = addView(TextView(context).apply { Theme.style(this, p.text2, 13f, Type.medium); text = t; setPadding(Theme.dpi(6), Theme.dpi(6), 0, Theme.dpi(8)) })

    private fun romRow(r: Rom): View {
        val info = Roms.info(context, r)
        val resume = Roms.resume(context, r).exists()
        val v = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = roundBg(p.surface, 20f); setPadding(Theme.dpi(14), Theme.dpi(12), Theme.dpi(14), Theme.dpi(12)); isClickable = true }
        v.addView(Cart(context, r.title), LayoutParams(Theme.dpi(44), Theme.dpi(50)).apply { rightMargin = Theme.dpi(14) })
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        col.addView(TextView(context).apply { Theme.style(this, p.text1, 16f, Type.semibold); text = r.title; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        val sub = when {
            info != null && !info.second -> "Board ${info.first} · LIFE.OS can't play this one yet"
            r.bundled -> r.blurb ?: "Included"
            else -> "Added · " + ((r.file?.length() ?: 0) / 1024) + " KB"
        }
        col.addView(TextView(context).apply { Theme.style(this, if (info != null && !info.second) p.text3 else p.text2, 13f); text = sub; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
        if (r.bundled) col.addView(TextView(context).apply { Theme.style(this, p.text3, 12f); text = "By ${r.by}"; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        v.addView(col, LayoutParams(0, -2, 1f))
        if (resume) v.addView(TextView(context).apply { Theme.style(this, p.accent, 12f, Type.semibold); text = "Resume"; gravity = Gravity.CENTER; setPadding(Theme.dpi(10), 0, Theme.dpi(10), 0); background = roundBg(p.accentSoft, 12f) }, LayoutParams(-2, Theme.dpi(26)).apply { leftMargin = Theme.dpi(8) })
        v.setOnClickListener { NesActivity.play(context, r.key) }
        v.setOnLongClickListener { menu(r, v); true }
        return v
    }

    private fun menu(r: Rom, anchor: View) {
        val pop = Popup(host)
        pop.row("Play", Glyphs.PLAY) { NesActivity.play(context, r.key) }
        if (Roms.resume(context, r).exists()) pop.row("Start over (forget where I left off)", Glyphs.REFRESH) { Roms.resume(context, r).delete(); render() }
        if (r.bundled) pop.row("About and licence", Glyphs.INFO) { about(r) }
        else pop.row("Delete", Glyphs.TRASH) {
            Sheet(host).title("Delete ${r.title}?", "Removes the file and its saves from LIFE.OS. The original on your phone isn't touched.")
                .button("Cancel") { Sheet.back(host) }.button("Delete", primary = true) { Sheet.back(host); Roms.delete(context, r); render() }.show()
        }
        pop.show(android.graphics.Rect().also { anchor.getGlobalVisibleRect(it) })
    }

    private fun about(r: Rom) {
        val lic = try { r.licenseAsset?.let { context.assets.open(it).use { s -> s.readBytes().toString(Charsets.UTF_8) } } } catch (e: Exception) { null }
        val s = Sheet(host).title(r.title, "By ${r.by}\n${r.license}")
        s.item("Source code", r.source) { try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.source)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {} }
        if (lic != null) s.custom(paragraphs(context, listOf("Licence" to lic.trim())), (context.resources.displayMetrics.heightPixels * 0.45f).toInt())
        s.button("Close", primary = true) { Sheet.back(host) }.show()
    }

    private fun pill(t: String, primary: Boolean, act: () -> Unit) = TextView(context).apply {
        Theme.style(this, if (primary) p.onAccent else p.text1, 14f, Type.medium); text = t; gravity = Gravity.CENTER
        setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0); background = roundBg(if (primary) p.accent else p.surface2, 20f); setOnClickListener { act() }
    }

    /** A little cartridge with the game's initial. */
    private class Cart(ctx: Context, val title: String) : View(ctx) {
        private val p = Theme.p
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            c.drawRoundRect(0f, 0f, w, h, Theme.dp(6), Theme.dp(6), Theme.fill(0xFF5D6475.toInt()))
            c.drawRect(w * 0.15f, 0f, w * 0.85f, h * 0.08f, Theme.fill(0xFF4A4E58.toInt()))
            c.drawRoundRect(w * 0.14f, h * 0.18f, w * 0.86f, h * 0.70f, Theme.dp(3), Theme.dp(3), Theme.fill(0xFFE84855.toInt()))
            val t = Theme.text(0xFFFFFFFF.toInt(), 16f, Type.semibold).apply { textAlign = android.graphics.Paint.Align.CENTER }
            val f = t.fontMetrics; c.drawText(title.take(1).uppercase(), w / 2, h * 0.44f - (f.ascent + f.descent) / 2, t)
            for (k in 0..4) c.drawRect(w * (0.2f + k * 0.13f), h * 0.80f, w * (0.27f + k * 0.13f), h * 0.94f, Theme.fill(0xFF3A3E48.toInt()))
        }
    }

    companion object {
        /** What works, how to add games, where to find free ones, and the rule about commercial games. */
        fun help(ctx: Context, host: ViewGroup) {
            val text = listOf(
                "Which files work" to ".nes game files (iNES). A .zip with .nes files inside works too. LIFE.OS plays cartridge boards 0, 1, 2, 3, 4, 7 and 66, which covers most NES games.",
                "How to add a game" to "Tap Add game file and pick it from your phone, for example Downloads. LIFE.OS keeps its own copy; you can delete it here any time (long-press a game).",
                "Where to find free games" to "Many free games are still being made for the NES. Look for \"NES homebrew\" on itch.io or the NESdev community, and download the ones whose makers offer them freely.",
                "Commercial games" to "LIFE.OS doesn't include or download commercial games such as Mario or Contra. Only play files you have the right to use.",
                "Controls" to "On-screen D-pad, A and B, Select and Start. Slide a finger between A and B to press both. Game controllers and keyboards work too (arrows or WASD, Z/X, Enter, Space).",
                "Saving" to "Games that save keep their saves. When you leave, LIFE.OS remembers where you were. In the menu: save and load a state, restart, sound and fast forward.",
            )
            Sheet(host).title("NES player help", "Everything stays on this phone")
                .custom(paragraphs(ctx, text), (ctx.resources.displayMetrics.heightPixels * 0.55f).toInt())
                .button("Got it", primary = true) { Sheet.back(host) }.show()
        }

        /** Headed paragraphs in a scroll view, for help and licence text. */
        fun paragraphs(ctx: Context, items: List<Pair<String, String>>): View {
            val p = Theme.p
            val col = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(Theme.dpi(20), 0, Theme.dpi(20), Theme.dpi(8)) }
            items.forEach { (t, b) ->
                col.addView(TextView(ctx).apply { Theme.style(this, p.text1, 15f, Type.semibold); text = t; setPadding(0, Theme.dpi(10), 0, Theme.dpi(2)) })
                col.addView(TextView(ctx).apply { Theme.style(this, p.text2, 14f); text = b; setLineSpacing(Theme.dp(3), 1f) })
            }
            return android.widget.ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(col) }
        }
    }
}

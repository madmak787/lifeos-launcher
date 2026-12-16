package me.khanamir.lifeos.nesui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Popup
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.roundBg

/**
 * The Play page: a shelf of NES, Game Boy and Game Boy Color games. Continue where you left off (with a screenshot), add your own
 * game files, sort and search, and long-press a game for more. Games open full screen in the player.
 */
class NesPage(ctx: Context) : FrameLayout(ctx) {
    private val p = Theme.p
    private val scroll = ScrollView(ctx)
    private val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(16), Theme.dpi(44), Theme.dpi(16), Theme.dpi(32)) }
    private val grid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private var sort: String get() = context.getSharedPreferences("nes", Context.MODE_PRIVATE).getString("sort", "recent")!!; set(v) { context.getSharedPreferences("nes", Context.MODE_PRIVATE).edit().putString("sort", v).apply() }
    private var query = ""
    private val thumbs = HashMap<String, Pair<Long, Bitmap?>>()

    init {
        scroll.isVerticalScrollBarEnabled = false; scroll.overScrollMode = OVER_SCROLL_NEVER
        scroll.addView(col)
        addView(scroll, LayoutParams(-1, -1))
        render()
    }

    /** Back from a game or the file picker, or swiped in: show what changed. */
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) { super.onWindowFocusChanged(hasWindowFocus); if (hasWindowFocus && isShown) render() }
    fun arrived() = render()
    fun left() {}
    fun back(): Boolean = false

    private fun render() {
        col.removeAllViews()
        val all = Roms.all(context)
        // Header
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val names = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        names.addView(TextView(context).apply { Theme.style(this, p.text1, 26f, Type.semibold); text = "Games" })
        names.addView(TextView(context).apply { Theme.style(this, p.text2, 13f, Type.medium); text = "NES and Game Boy · ${all.size} game" + (if (all.size == 1) "" else "s") + " · plays offline" })
        head.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(round(Glyphs.INFO, "Help") { help(context, this) }, LinearLayout.LayoutParams(Theme.dpi(44), Theme.dpi(44)).apply { rightMargin = Theme.dpi(8) })
        head.addView(TextView(context).apply {
            Theme.style(this, p.onAccent, 14f, Type.medium); text = "Add game"; gravity = Gravity.CENTER
            setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0); background = roundBg(p.accent, 20f); setOnClickListener { NesActivity.addFiles(context) }
        }, LinearLayout.LayoutParams(-2, Theme.dpi(40)))
        col.addView(head, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(16) })

        // Continue
        Roms.last(context)?.let { r -> col.addView(continueCard(r), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(18) }) }

        // Sort and search
        val bar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(TextView(context).apply { Theme.style(this, p.text2, 13f, Type.medium); text = "Library" }, LinearLayout.LayoutParams(0, -2, 1f))
        listOf("recent" to "Recent", "az" to "A–Z").forEach { (k, t) ->
            val on = sort == k
            bar.addView(TextView(context).apply {
                Theme.style(this, if (on) p.onAccent else p.text1, 13f, Type.medium); text = t; gravity = Gravity.CENTER
                setPadding(Theme.dpi(14), 0, Theme.dpi(14), 0); background = roundBg(if (on) p.accent else p.surface, 15f)
                setOnClickListener { sort = k; render() }
            }, LinearLayout.LayoutParams(-2, Theme.dpi(30)).apply { leftMargin = Theme.dpi(6) })
        }
        col.addView(bar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(10) })
        if (all.size > 8) col.addView(EditText(context).apply {
            Theme.style(this, p.text1, 15f); setHintTextColor(p.text3); hint = "Search your games"; setSingleLine(); setText(query)
            background = roundBg(p.surface, 20f); setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { query = s?.toString() ?: ""; fillGrid(all) }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }, LinearLayout.LayoutParams(-1, Theme.dpi(44)).apply { bottomMargin = Theme.dpi(10) })
        col.addView(grid)
        fillGrid(all)

        if (Roms.user(context).isEmpty()) col.addView(TextView(context).apply {
            Theme.style(this, p.text2, 14f); setLineSpacing(Theme.dp(3), 1f); background = roundBg(p.surface, 20f)
            setPadding(Theme.dpi(18), Theme.dpi(14), Theme.dpi(18), Theme.dpi(14))
            text = "Add your own games: tap Add game and pick .nes, .gb or .gbc files (or a .zip with them) from your phone, for example Downloads. They stay here, offline."
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(6) })
    }

    private fun fillGrid(all: List<Rom>) {
        grid.removeAllViews()
        val q = query.trim().lowercase()
        var list = all.filter { q.isEmpty() || it.title.lowercase().contains(q) }
        list = if (sort == "az") list.sortedBy { it.title.lowercase() } else list.sortedWith(compareByDescending<Rom> { Roms.played(context, it) }.thenBy { it.title.lowercase() })
        if (list.isEmpty()) { grid.addView(TextView(context).apply { Theme.style(this, p.text3, 14f); text = "No game called \"$query\""; setPadding(Theme.dpi(6), Theme.dpi(8), 0, Theme.dpi(8)) }); return }
        list.chunked(2).forEach { pair ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { i, r -> row.addView(card(r), LinearLayout.LayoutParams(0, -2, 1f).apply { if (i == 0) rightMargin = Theme.dpi(10) }) }
            if (pair.size == 1) row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            grid.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(10) })
        }
    }

    private fun thumb(r: Rom): Bitmap? {
        val f = Roms.thumb(context, r); val m = if (f.exists()) f.lastModified() else 0L
        thumbs[r.key]?.let { if (it.first == m) return it.second }
        val b = if (m > 0) try { BitmapFactory.decodeFile(f.path) } catch (e: Exception) { null } else null
        thumbs[r.key] = m to b; return b
    }

    private fun continueCard(r: Rom): View {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; background = roundBg(p.surface, 24f); setPadding(Theme.dpi(12), Theme.dpi(12), Theme.dpi(12), Theme.dpi(14)); clipToOutline = true }
        box.addView(Shot(context, r.title, thumb(r)), LinearLayout.LayoutParams(-1, Theme.dpi(190)))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(6), Theme.dpi(12), 0, 0) }
        val t = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        t.addView(TextView(context).apply { Theme.style(this, p.text3, 12f, Type.medium); text = "Continue · " + DateUtils.getRelativeTimeSpanString(Roms.played(context, r), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) })
        t.addView(TextView(context).apply { Theme.style(this, p.text1, 18f, Type.semibold); text = r.title; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(TextView(context).apply {
            Theme.style(this, p.onAccent, 15f, Type.medium); text = "Play"; gravity = Gravity.CENTER
            setPadding(Theme.dpi(26), 0, Theme.dpi(26), 0); background = roundBg(p.accent, 22f); setOnClickListener { NesActivity.play(context, r.key) }
        }, LinearLayout.LayoutParams(-2, Theme.dpi(44)))
        box.addView(row)
        box.isClickable = true; box.setOnClickListener { NesActivity.play(context, r.key) }
        box.setOnLongClickListener { menu(r, box); true }
        return box
    }

    private fun card(r: Rom): View {
        val info = Roms.info(context, r)
        val playable = info?.second != false
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; background = roundBg(p.surface, 20f); setPadding(Theme.dpi(10), Theme.dpi(10), Theme.dpi(10), Theme.dpi(12)); isClickable = true }
        box.addView(Shot(context, r.title, thumb(r)).apply { if (!playable) alpha = 0.45f }, LinearLayout.LayoutParams(-1, Theme.dpi(112)))
        box.addView(TextView(context).apply { Theme.style(this, p.text1, 15f, Type.semibold); text = r.title; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(Theme.dpi(4), Theme.dpi(10), Theme.dpi(4), 0) })
        val meta = when {
            !playable -> (if (r.isGb) "Cartridge type %02X".format(info!!.first) else "Board ${info!!.first}") + " · can't play yet"
            Roms.resume(context, r).exists() -> "Resume"
            r.bundled -> "Included"
            else -> "Not played yet"
        }.let { if (r.isGb && playable) "${r.system} · $it" else it }
        box.addView(TextView(context).apply { Theme.style(this, if (meta == "Resume") p.accent else p.text3, 12f, Type.medium); text = meta; maxLines = 1; setPadding(Theme.dpi(4), Theme.dpi(2), Theme.dpi(4), 0) })
        box.setOnClickListener { if (playable) NesActivity.play(context, r.key) else menu(r, box) }
        box.setOnLongClickListener { menu(r, box); true }
        return box
    }

    private fun menu(r: Rom, anchor: View) {
        val pop = Popup(this)
        pop.row("Play", Glyphs.PLAY) { NesActivity.play(context, r.key) }
        if (Roms.resume(context, r).exists()) pop.row("Start over", Glyphs.REFRESH) { Roms.resume(context, r).delete(); Roms.thumb(context, r).delete(); render() }
        if (r.bundled) pop.row("About and licence", Glyphs.INFO) { about(r) }
        else {
            pop.row("Rename", Glyphs.EDIT) {
                Sheet(this).title("Rename", r.title).input("Name", r.title) { n -> if (n.isNotBlank() && n != r.title) { if (!Roms.rename(context, r, n)) me.khanamir.lifeos.ui.Snack.show(this, "That name is taken"); render() } }.show()
            }
            pop.row("Delete", Glyphs.TRASH) {
                Sheet(this).title("Delete ${r.title}?", "Removes the game and its saves from LIFE.OS. The original file on your phone isn't touched.")
                    .button("Cancel") { Sheet.back(this) }.button("Delete", primary = true) { Sheet.back(this); Roms.delete(context, r); render() }.show()
            }
        }
        pop.show(android.graphics.Rect().also { anchor.getGlobalVisibleRect(it) })
    }

    private fun about(r: Rom) {
        val lic = try { r.licenseAsset?.let { context.assets.open(it).use { s -> s.readBytes().toString(Charsets.UTF_8) } } } catch (e: Exception) { null }
        val s = Sheet(this).title(r.title, "By ${r.by}\n${r.license}")
        s.item("Source code", r.source) { try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.source)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {} }
        if (lic != null) s.custom(paragraphs(context, listOf("Licence" to lic.trim())), (context.resources.displayMetrics.heightPixels * 0.45f).toInt())
        s.button("Close", primary = true) { Sheet.back(this) }.show()
    }

    private fun round(g: String, desc: String, act: () -> Unit) = object : View(context) {
        init { isClickable = true; contentDescription = desc; setOnClickListener { act() } }
        override fun onDraw(c: Canvas) { c.drawCircle(width / 2f, height / 2f, Theme.dp(20), Theme.fill(p.surface)); Glyphs.draw(c, g, width / 2f, height / 2f, Theme.dp(18), p.text1) }
    }

    /** A game's picture: the screenshot of where you left off, or a cartridge label with its initial. */
    private class Shot(ctx: Context, val title: String, val bmp: Bitmap?) : View(ctx) {
        private val paint = Paint().apply { isFilterBitmap = false }
        private val r = RectF()
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val rad = Theme.dp(14)
            val clip = android.graphics.Path().apply { addRoundRect(0f, 0f, w, h, rad, rad, android.graphics.Path.Direction.CW) }
            c.save(); c.clipPath(clip)
            if (bmp != null) {
                c.drawColor(0xFF000000.toInt())
                // Fill the card, keeping the picture's shape (cropped at the edges if needed). NES pixels are 8:7.
                val pa = if (bmp.width == 256) 8f / 7f else 1f
                val s = maxOf(w / (bmp.width * pa), h / bmp.height)
                val dw = bmp.width * pa * s; val dh = bmp.height * s
                r.set((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2); c.drawBitmap(bmp, null, r, paint)
            } else {
                val hue = (Math.abs(title.hashCode()) % 360).toFloat()
                c.drawColor(android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.45f, 0.38f)))
                val cw = minOf(w * 0.42f, h * 0.62f); val ch = cw * 1.08f; val x = (w - cw) / 2; val y = (h - ch) / 2
                c.drawRoundRect(x, y, x + cw, y + ch, Theme.dp(6), Theme.dp(6), Theme.fill(0xFF5D6475.toInt()))
                c.drawRoundRect(x + cw * 0.12f, y + ch * 0.14f, x + cw * 0.88f, y + ch * 0.68f, Theme.dp(4), Theme.dp(4), Theme.fill(android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.6f, 0.85f))))
                val t = Theme.text(0xFFFFFFFF.toInt(), 20f, Type.semibold).apply { textAlign = Paint.Align.CENTER }
                val f = t.fontMetrics; c.drawText(title.take(1).uppercase(), w / 2, y + ch * 0.41f - (f.ascent + f.descent) / 2, t)
                for (k in 0..4) c.drawRect(x + cw * (0.17f + k * 0.14f), y + ch * 0.80f, x + cw * (0.25f + k * 0.14f), y + ch * 0.93f, Theme.fill(0xFF3A3E48.toInt()))
            }
            c.restore()
        }
    }

    companion object {
        /** What works, how to add games, where to find free ones, controls, and the rule about commercial games. */
        fun help(ctx: Context, host: ViewGroup) {
            val text = listOf(
                "Which files work" to "NES: .nes files (iNES). LIFE.OS plays cartridge boards 0, 1, 2, 3, 4, 7, 66 and 227 (multi-game carts), which covers most NES games.\n\nGame Boy and Game Boy Color: .gb and .gbc files, on cartridges with no chip, MBC1, MBC2, MBC3 (with its clock) or MBC5, which covers nearly all games. Color games play in colour; original Game Boy games use the shades you pick in the menu (Colours).\n\nA .zip with games inside works too. A game LIFE.OS can't run yet shows \"can't play yet\".",
                "How to add a game" to "Tap Add game and pick it from your phone, for example Downloads. LIFE.OS keeps its own copy, so it plays offline and stays after updates. Long-press a game to rename or delete it.",
                "Where to find free games" to "Many free games are still being made for the NES and Game Boy. Look for \"NES homebrew\" or \"Game Boy homebrew\" on itch.io, the NESdev community or gbdev.io, and download the ones whose makers offer them freely.",
                "Commercial games" to "LIFE.OS doesn't include or download commercial games such as Mario, Contra or Pokémon. Only play files you have the right to use.",
                "Controls" to "The same controller for every console. 8-way D-pad (diagonals light up both arms), A and B (slide between them to press both), Turbo A and Turbo B, and the A+B combo button (jump and fire together, or a special move; set it to hold or rapid in the menu), Select and Start. The bar gives quick Save, Load and Fast forward. Change the button size in the menu. Game controllers and keyboards work too (arrows or WASD, Z/X, Enter, Space).",
                "Saving" to "Games that save keep their saves. When you leave, LIFE.OS remembers where you were and shows it under Continue. Save and Load keep one extra save per game.",
            )
            Sheet(host).title("Games help", "Everything stays on this phone")
                .custom(paragraphs(ctx, text), (ctx.resources.displayMetrics.heightPixels * 0.55f).toInt())
                .button("Got it", primary = true) { Sheet.back(host) }.show()
        }

        /** Headed paragraphs in a scroll view, for help and licence text. */
        fun paragraphs(ctx: Context, items: List<Pair<String, String>>): View {
            val p = Theme.p
            val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(20), 0, Theme.dpi(20), Theme.dpi(8)) }
            items.forEach { (t, b) ->
                col.addView(TextView(ctx).apply { Theme.style(this, p.text1, 15f, Type.semibold); text = t; setPadding(0, Theme.dpi(10), 0, Theme.dpi(2)) })
                col.addView(TextView(ctx).apply { Theme.style(this, p.text2, 14f); text = b; setLineSpacing(Theme.dp(3), 1f) })
            }
            return ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(col) }
        }
    }
}

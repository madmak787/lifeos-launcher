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
class NesPage(ctx: Context, private val onClose: (() -> Unit)? = null) : FrameLayout(ctx) {
    private val p = Theme.p
    private val backdrop = ArcadeBackdrop(ctx)
    private val scroll = ScrollView(ctx)
    private val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(16), Theme.dpi(44), Theme.dpi(16), Theme.dpi(32)) }
    private val grid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val sp get() = context.getSharedPreferences("nes", Context.MODE_PRIVATE)
    private var sort: String get() = sp.getString("sort", "recent")!!; set(v) { sp.edit().putString("sort", v).apply() }
    /** "grid" or "list". */
    private var view: String get() = sp.getString("view", "grid")!!; set(v) { sp.edit().putString("view", v).apply() }
    /** "all", "nes" or "gb". */
    private var system: String get() = sp.getString("system", "all")!!; set(v) { sp.edit().putString("system", v).apply() }
    private var query = ""
    private val thumbs = HashMap<String, Pair<Long, Bitmap?>>()
    /** Cards sit on near-solid panels so they read over the moving backdrop. */
    private val panel get() = (p.surface and 0x00FFFFFF) or 0xEE000000.toInt()

    init {
        addView(backdrop, LayoutParams(-1, -1))
        scroll.isVerticalScrollBarEnabled = false; scroll.overScrollMode = OVER_SCROLL_NEVER
        scroll.addView(col)
        addView(scroll, LayoutParams(-1, -1))
        // Below the status bar and above the gesture bar, whatever their size.
        setOnApplyWindowInsetsListener { _, ins ->
            val b = ins.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            col.setPadding(Theme.dpi(16) + b.left, b.top + Theme.dpi(10), Theme.dpi(16) + b.right, b.bottom + Theme.dpi(28)); ins
        }
        render()
    }

    /** Back from a game or the file picker, or swiped in: show what changed. */
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) { super.onWindowFocusChanged(hasWindowFocus); if (hasWindowFocus && isShown) render() }
    fun arrived() = render()
    fun left() {}
    fun back(): Boolean = false

    private fun chip(label: String, on: Boolean, go: () -> Unit) = TextView(context).apply {
        Theme.style(this, if (on) 0xFF1B1030.toInt() else 0xFFFFFFFF.toInt(), 13f, Type.medium); text = label; gravity = Gravity.CENTER
        setPadding(Theme.dpi(14), 0, Theme.dpi(14), 0); background = roundBg(if (on) 0xFFFFD23F.toInt() else 0x66000000, 16f)
        isClickable = true; setOnClickListener { go() }; contentDescription = label + if (on) ", selected" else ""
    }

    private fun render() {
        col.removeAllViews()
        val all = Roms.all(context)
        // Header: close (when it's its own screen), title, help and Add game. Nothing overlaps.
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        onClose?.let { close -> head.addView(round(Glyphs.BACK, "Close games") { close() }, LinearLayout.LayoutParams(Theme.dpi(44), Theme.dpi(44)).apply { rightMargin = Theme.dpi(8) }) }
        val names = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        names.addView(TextView(context).apply { Theme.style(this, 0xFFFFFFFF.toInt(), 28f, Type.semibold); text = "Games"; setShadowLayer(Theme.dp(8), 0f, Theme.dp(2), 0xAA000000.toInt()) })
        val gb = all.count { it.isGb }; val nes = all.size - gb
        names.addView(TextView(context).apply {
            Theme.style(this, 0xDDFFFFFF.toInt(), 13f, Type.medium); setShadowLayer(Theme.dp(6), 0f, Theme.dp(1), 0xAA000000.toInt())
            text = listOfNotNull(if (nes > 0) "$nes NES" else null, if (gb > 0) "$gb Game Boy" else null).joinToString(" · ").ifEmpty { "No games yet" } + " · plays offline"
        })
        head.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(round(Glyphs.INFO, "Help") { help(context, this) }, LinearLayout.LayoutParams(Theme.dpi(44), Theme.dpi(44)).apply { rightMargin = Theme.dpi(6) })
        head.addView(TextView(context).apply {
            Theme.style(this, 0xFF1B1030.toInt(), 14f, Type.semibold); text = "+ Add"; gravity = Gravity.CENTER; contentDescription = "Add game"
            setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0); background = roundBg(0xFFFFD23F.toInt(), 20f); setOnClickListener { NesActivity.addFiles(context) }
        }, LinearLayout.LayoutParams(-2, Theme.dpi(40)))
        col.addView(head, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(18) })

        // Continue: the last game, big.
        Roms.last(context)?.let { r -> col.addView(continueCard(r), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(20) }) }

        // Library bar: console filter, sort, and grid or list.
        val bar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(TextView(context).apply { Theme.style(this, 0xFFFFFFFF.toInt(), 17f, Type.semibold); text = "Library"; setShadowLayer(Theme.dp(6), 0f, Theme.dp(1), 0xAA000000.toInt()) }, LinearLayout.LayoutParams(0, -2, 1f))
        listOf("recent" to "Recent", "az" to "A–Z").forEach { (k, t) -> bar.addView(chip(t, sort == k) { sort = k; render() }, LinearLayout.LayoutParams(-2, Theme.dpi(32)).apply { leftMargin = Theme.dpi(6) }) }
        val grid0 = view == "grid"
        bar.addView(round(if (grid0) Glyphs.LIST else Glyphs.GRID, if (grid0) "Show as a list" else "Show as a grid") { view = if (grid0) "list" else "grid"; render() },
            LinearLayout.LayoutParams(Theme.dpi(40), Theme.dpi(40)).apply { leftMargin = Theme.dpi(6) })
        col.addView(bar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(10) })
        if (nes > 0 && gb > 0) {
            val f = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            listOf("all" to "All ${all.size}", "nes" to "NES $nes", "gb" to "Game Boy $gb").forEach { (k, t) -> f.addView(chip(t, system == k) { system = k; render() }, LinearLayout.LayoutParams(-2, Theme.dpi(32)).apply { rightMargin = Theme.dpi(6) }) }
            col.addView(f, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(12) })
        } else if (system != "all") system = "all"
        if (all.size > 8) col.addView(EditText(context).apply {
            Theme.style(this, p.text1, 15f); setHintTextColor(p.text3); hint = "Search your games"; setSingleLine(); setText(query)
            background = roundBg(panel, 20f); setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { query = s?.toString() ?: ""; fillGrid(all) }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }, LinearLayout.LayoutParams(-1, Theme.dpi(44)).apply { bottomMargin = Theme.dpi(12) })
        col.addView(grid)
        fillGrid(all)

        if (Roms.user(context).isEmpty()) col.addView(TextView(context).apply {
            Theme.style(this, p.text2, 14f); setLineSpacing(Theme.dp(3), 1f); background = roundBg(panel, 20f)
            setPadding(Theme.dpi(18), Theme.dpi(14), Theme.dpi(18), Theme.dpi(14))
            text = "Add your own games: tap + Add and pick .nes, .gb or .gbc files (or a .zip with them) from your phone, for example Downloads. They stay here, offline."
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(6) })
    }

    private fun fillGrid(all: List<Rom>) {
        grid.removeAllViews()
        val q = query.trim().lowercase()
        var list = all.filter { (q.isEmpty() || it.title.lowercase().contains(q)) && when (system) { "nes" -> !it.isGb; "gb" -> it.isGb; else -> true } }
        list = if (sort == "az") list.sortedBy { it.title.lowercase() } else list.sortedWith(compareByDescending<Rom> { Roms.played(context, it) }.thenBy { it.title.lowercase() })
        if (list.isEmpty()) { grid.addView(TextView(context).apply { Theme.style(this, 0xDDFFFFFF.toInt(), 14f); text = if (q.isNotEmpty()) "No game called \"$query\"" else "No games here yet"; setPadding(Theme.dpi(6), Theme.dpi(8), 0, Theme.dpi(8)) }); return }
        if (view == "list") {
            list.forEach { r -> grid.addView(listRow(r), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(8) }) }
            return
        }
        // Two across on a phone held upright, more on a wider screen.
        val wDp = (resources.displayMetrics.widthPixels / resources.displayMetrics.density)
        val cols = (wDp / 180f).toInt().coerceIn(2, 5)
        list.chunked(cols).forEach { group ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            group.forEachIndexed { i, r -> row.addView(card(r), LinearLayout.LayoutParams(0, -2, 1f).apply { if (i < cols - 1) rightMargin = Theme.dpi(10) }) }
            repeat(cols - group.size) { i -> row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { if (group.size + i < cols - 1) rightMargin = Theme.dpi(10) }) }
            grid.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(10) })
        }
    }

    private fun badge(r: Rom): Pair<String, Int> = when (r.system) { "Game Boy Color" -> "GBC" to 0xFFB38CFF.toInt(); "Game Boy" -> "GB" to 0xFF7CFFB2.toInt(); else -> "NES" to 0xFFFF4D6D.toInt() }
    private fun status(r: Rom, playable: Boolean, info: Pair<Int, Boolean>?): String = when {
        !playable -> (if (r.isGb) "Cartridge type %02X".format(info!!.first) else "Board ${info!!.first}") + " · can't play yet"
        Roms.resume(context, r).exists() -> "Resume" + Roms.played(context, r).takeIf { it > 0 }?.let { " · " + DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) }.orEmpty()
        r.bundled -> "Included"
        else -> "Not played yet"
    }

    /** List view: thumbnail, title, console and where you are, and a Play button. */
    private fun listRow(r: Rom): View {
        val info = Roms.info(context, r); val playable = info?.second != false
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = roundBg(panel, 20f); setPadding(Theme.dpi(10), Theme.dpi(10), Theme.dpi(12), Theme.dpi(10)); isClickable = true }
        val (b, bc) = badge(r)
        row.addView(Shot(context, r.title, thumb(r), b, bc).apply { if (!playable) alpha = 0.45f }, LinearLayout.LayoutParams(Theme.dpi(104), Theme.dpi(78)))
        val t = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(12), 0, Theme.dpi(8), 0) }
        t.addView(TextView(context).apply { Theme.style(this, p.text1, 16f, Type.semibold); text = r.title; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
        val st = status(r, playable, info)
        t.addView(TextView(context).apply { Theme.style(this, if (st.startsWith("Resume")) 0xFFFFD23F.toInt() else p.text3, 12.5f, Type.medium); text = st; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, Theme.dpi(3), 0, 0) })
        row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        if (playable) row.addView(round(Glyphs.PLAY, "Play ${r.title}", 0xFFFFD23F.toInt(), 0xFF1B1030.toInt()) { NesActivity.play(context, r.key) }, LinearLayout.LayoutParams(Theme.dpi(44), Theme.dpi(44)))
        row.setOnClickListener { if (playable) NesActivity.play(context, r.key) else menu(r, row) }
        row.setOnLongClickListener { menu(r, row); true }
        return row
    }

    private fun thumb(r: Rom): Bitmap? {
        val f = Roms.thumb(context, r); val m = if (f.exists()) f.lastModified() else 0L
        thumbs[r.key]?.let { if (it.first == m) return it.second }
        val b = if (m > 0) try { BitmapFactory.decodeFile(f.path) } catch (e: Exception) { null } else null
        thumbs[r.key] = m to b; return b
    }

    private fun continueCard(r: Rom): View {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; background = roundBg(panel, 24f); setPadding(Theme.dpi(12), Theme.dpi(12), Theme.dpi(12), Theme.dpi(14)); clipToOutline = true }
        val (b, bc) = badge(r)
        box.addView(Shot(context, r.title, thumb(r), b, bc, aspect = 0.62f), LinearLayout.LayoutParams(-1, -2))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(6), Theme.dpi(12), 0, 0) }
        val t = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        t.addView(TextView(context).apply { Theme.style(this, p.text3, 12f, Type.medium); text = "Continue · " + DateUtils.getRelativeTimeSpanString(Roms.played(context, r), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) })
        t.addView(TextView(context).apply { Theme.style(this, p.text1, 18f, Type.semibold); text = r.title; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(TextView(context).apply {
            Theme.style(this, 0xFF1B1030.toInt(), 15f, Type.semibold); text = "▶  Play"; gravity = Gravity.CENTER; contentDescription = "Play ${r.title}"
            setPadding(Theme.dpi(24), 0, Theme.dpi(24), 0); background = roundBg(0xFFFFD23F.toInt(), 22f); setOnClickListener { NesActivity.play(context, r.key) }
        }, LinearLayout.LayoutParams(-2, Theme.dpi(44)))
        box.addView(row)
        box.isClickable = true; box.setOnClickListener { NesActivity.play(context, r.key) }
        box.setOnLongClickListener { menu(r, box); true }
        return box
    }

    private fun card(r: Rom): View {
        val info = Roms.info(context, r)
        val playable = info?.second != false
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; background = roundBg(panel, 20f); setPadding(Theme.dpi(8), Theme.dpi(8), Theme.dpi(8), Theme.dpi(12)); isClickable = true }
        val (b, bc) = badge(r)
        // Every thumbnail the same shape, so the grid lines up.
        box.addView(Shot(context, r.title, thumb(r), b, bc, aspect = 0.75f).apply { if (!playable) alpha = 0.45f }, LinearLayout.LayoutParams(-1, -2))
        box.addView(TextView(context).apply { Theme.style(this, p.text1, 15f, Type.semibold); text = r.title; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(Theme.dpi(4), Theme.dpi(10), Theme.dpi(4), 0) })
        val meta = status(r, playable, info).let { if (it.startsWith("Resume")) "Resume" else it }
        box.addView(TextView(context).apply { Theme.style(this, if (meta == "Resume") 0xFFFFD23F.toInt() else p.text3, 12f, Type.medium); text = meta; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(Theme.dpi(4), Theme.dpi(2), Theme.dpi(4), 0) })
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

    private fun round(g: String, desc: String, bg: Int = 0x80000000.toInt(), fg: Int = 0xFFFFFFFF.toInt(), act: () -> Unit) = object : View(context) {
        init { isClickable = true; contentDescription = desc; setOnClickListener { act() } }
        override fun onDraw(c: Canvas) { c.drawCircle(width / 2f, height / 2f, minOf(width, height) / 2f - Theme.dp(1), Theme.fill(bg)); Glyphs.draw(c, g, width / 2f, height / 2f, Theme.dp(18), fg) }
    }

    /** A game's picture: the screenshot of where you left off, or a cartridge label with its initial. */
    private class Shot(ctx: Context, val title: String, val bmp: Bitmap?, val badge: String? = null, val badgeCol: Int = 0, val aspect: Float = 0f) : View(ctx) {
        private val paint = Paint().apply { isFilterBitmap = false }
        private val r = RectF(); private val clip = android.graphics.Path()
        private val bt = Theme.text(0xFF1B1030.toInt(), 10.5f, Type.semibold).apply { textAlign = Paint.Align.CENTER; letterSpacing = 0.04f }
        /** With an aspect (height ÷ width) it sizes itself to the width it's given. */
        override fun onMeasure(wm: Int, hm: Int) {
            if (aspect <= 0f) return super.onMeasure(wm, hm)
            val w = MeasureSpec.getSize(wm); setMeasuredDimension(w, (w * aspect).toInt())
        }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val rad = Theme.dp(14)
            clip.rewind(); clip.addRoundRect(0f, 0f, w, h, rad, rad, android.graphics.Path.Direction.CW)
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
            // Console badge in the corner.
            badge?.let { b ->
                val bw = bt.measureText(b) + Theme.dp(12); val bh = Theme.dp(18); val m = Theme.dp(7)
                r.set(m, m, m + bw, m + bh); c.drawRoundRect(r, bh / 2, bh / 2, Theme.fill(badgeCol))
                c.drawText(b, r.centerX(), r.centerY() - (bt.fontMetrics.ascent + bt.fontMetrics.descent) / 2, bt)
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
                "Controls" to "The player looks and feels like a pocket console: pick a shell (Midnight, Classic, Atomic, Crimson, or Minimal for the flat see-through buttons) in the menu. 8-way D-pad, or a thumb stick that appears where your thumb lands (Menu → Controls). A and B (slide between them to press both), Turbo A and Turbo B, the A+B combo button (hold or rapid, set in the menu), Select and Start. The keys under the screen give quick Save, Load, Fast forward and Menu. Change the button size in the menu. Game controllers and keyboards work too (arrows or WASD, Z/X, Enter, Space).",
                "Turning the screen" to "Tap the small turn key to play sideways or upright, even with your phone's auto-rotate off. A dot on the key means the turn is held. Long-press it (or Menu → Screen turn) to follow your phone again.",
                "Game rumble" to "The phone gives a short buzz for crashes and explosions, a thud for hits, a click for shots and a tick for jumps. Old consoles had no rumble, so LIFE.OS works these out from the game's sound effects and leaves out music drums. Set it to light, strong or off in the menu. It pauses during fast forward.",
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

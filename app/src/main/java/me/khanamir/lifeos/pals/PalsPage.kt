package me.khanamir.lifeos.pals

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Snack
import me.khanamir.lifeos.ui.roundBg

/**
 * The characters page: the ones you picked, together over your wallpaper. A "Characters" chip opens the
 * collection, where you choose who is on the page (up to [MAX] at once).
 */
class PalsPage(ctx: Context) : FrameLayout(ctx) {
    private val prefs = Prefs.get(ctx)
    private val view = PalsView(ctx)
    private val chip = TextView(ctx)

    init {
        addView(view, LayoutParams(-1, -1))
        Theme.style(chip, 0xFFFFFFFF.toInt(), 13f, Type.medium); chip.gravity = Gravity.CENTER
        chip.text = "Characters"
        chip.setPadding(Theme.dpi(14), 0, Theme.dpi(14), 0); chip.background = roundBg(0x33000000, 16f)
        chip.setOnClickListener { collection() }
        addView(chip, LayoutParams(-2, Theme.dpi(32), Gravity.TOP or Gravity.END).apply { topMargin = Theme.dpi(44); rightMargin = Theme.dpi(14) })
        view.setCast(cast(prefs))
    }

    private val faces = HashMap<String, Bitmap?>()
    // The pictures for the Characters list are made in the background once this page is on screen, so the list
    // opens without a pause (it used to decode all nine as it opened).
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val todo = PalDefs.ALL.filter { !faces.containsKey(it.id) }
        if (todo.isNotEmpty()) PalsView.io.execute {
            for (d in todo) { val b = decodeFace(d); post { if (!faces.containsKey(d.id)) faces[d.id] = b } }
        }
    }
    private fun decodeFace(d: PalDef): Bitmap? {
        val id = resources.getIdentifier("pal_${d.id}_idle", "raw", context.packageName)
        return if (id == 0) null else try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resources, id)) { dec, _, _ -> dec.setTargetSize(d.w / 2, d.h / 2) }
        } catch (e: Exception) { null }
    }
    /** The first frame of a character's idle clip, as its picture in the collection. */
    private fun face(d: PalDef): Bitmap? = faces.getOrPut(d.id) { decodeFace(d) }

    private fun collection() {
        val s = Sheet(this).title("Characters", "Choose who lives on this page, up to $MAX at once. Drag one to pick it up, throw it, tap to play, double-tap to pet. Tap the floor to call one over. Shake the phone and they all jump.")
        for (d in PalDefs.ALL) s.toggle(d.name, { d.id in cast(prefs) }, {
            val c = cast(prefs).toMutableList()
            when {
                d.id in c && c.size == 1 -> Snack.show(this, "Keep at least one character")
                d.id in c -> c.remove(d.id)
                c.size >= MAX -> Snack.show(this, "Up to $MAX at once. Remove one first")
                else -> c.add(d.id)
            }
            prefs.palCast = c.joinToString(","); view.setCast(c)
        }, icon = face(d))
        s.section("Made by")
        s.note(PalDefs.ALL.map { it.credit }.distinct().joinToString("\n\n"))
        s.button("Done", primary = true) { Sheet.back(this) }
        s.show()
    }

    private fun peekChip() {
        chip.animate().cancel(); chip.visibility = View.VISIBLE; chip.alpha = 1f
        chip.animate().alpha(0.35f).setStartDelay(2600).setDuration(500).start()
    }

    /** True while this page is the one on screen; the animation and the shake sensor run only then. */
    var visibleNow = false
        set(v) { if (field != v) { field = v; view.setActive(v); if (v) peekChip() } }

    companion object {
        const val MAX = 4
        fun cast(p: Prefs): List<String> {
            val ids = p.palCast.split(',').map { it.trim() }.filter { PalDefs.byId(it) != null }.distinct().take(MAX)
            return ids.ifEmpty { listOf("robot", "fox") }
        }
        fun names(p: Prefs) = cast(p).mapNotNull { PalDefs.byId(it)?.name }.joinToString(", ")
    }
}

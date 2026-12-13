package me.khanamir.lifeos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * The launcher's own bottom sheet. Used instead of system dialogs so nothing on screen
 * falls back to the stock Android look.
 */
class Sheet(val host: ViewGroup) {
    private val ctx: Context = host.context
    private val scrim = FrameLayout(ctx)
    private val panel = LinearLayout(ctx)
    private val body = LinearLayout(ctx)
    private val scroll = ScrollView(ctx)
    private val buttons = LinearLayout(ctx)
    private var input: EditText? = null
    private var onDismiss: (() -> Unit)? = null
    private val refreshers = mutableListOf<() -> Unit>()

    init {
        scrim.setBackgroundColor(Ui.withAlpha(0xFF000000.toInt(), 0.55f))
        scrim.isClickable = true
        scrim.setOnClickListener { dismiss() }
        panel.orientation = LinearLayout.VERTICAL
        panel.isClickable = true
        panel.background = GradientDrawable().apply {
            setColor(Ui.S1)
            val r = Ui.dp(16)
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            setStroke(Ui.dpi(1).coerceAtLeast(1), Ui.HAIR_STRONG)
        }
        panel.setPadding(Ui.dpi(24), Ui.dpi(20), Ui.dpi(24), Ui.dpi(24))
        body.orientation = LinearLayout.VERTICAL
        scroll.addView(body)
        scroll.isVerticalScrollBarEnabled = false
        buttons.orientation = LinearLayout.HORIZONTAL
        buttons.gravity = Gravity.END
    }

    fun title(t: String, sub: String? = null): Sheet {
        val tv = TextView(ctx); Ui.style(tv, Ui.T1, 18f, Fonts.uiMedium); tv.text = t
        panel.addView(tv)
        if (sub != null) {
            val s = TextView(ctx); Ui.style(s, Ui.T2, 14f); s.text = sub
            s.setLineSpacing(Ui.dp(4), 1f)
            s.setPadding(0, Ui.dpi(8), 0, 0)
            panel.addView(s)
        }
        return this
    }

    fun note(t: String, color: Int = Ui.T3): Sheet {
        val tv = TextView(ctx); Ui.style(tv, color, 13f); tv.text = t
        tv.setLineSpacing(Ui.dp(3), 1f)
        tv.setPadding(0, Ui.dpi(8), 0, Ui.dpi(8))
        body.addView(tv)
        return this
    }

    fun section(t: String): Sheet {
        val tv = TextView(ctx); Ui.style(tv, Ui.T3, 12f, Fonts.mono); tv.text = t
        tv.setPadding(0, Ui.dpi(16), 0, Ui.dpi(4))
        body.addView(tv)
        return this
    }

    /** A tappable row. Closes the sheet after the action unless keepOpen. */
    fun item(label: String, detail: String? = null, checked: Boolean = false, danger: Boolean = false,
             keepOpen: Boolean = false, glyph: String? = null, action: () -> Unit): Sheet {
        val row = Row(ctx, label, detail, glyph, danger)
        row.checked = checked
        row.setOnClickListener { if (!keepOpen) dismiss(); action() }
        body.addView(row, LinearLayout.LayoutParams(-1, Ui.dpi(48)))
        return this
    }

    /** A multi-select row that stays open and redraws its check from the source of truth. */
    fun toggle(label: String, detail: String? = null, isOn: () -> Boolean, flip: () -> Unit): Sheet {
        val row = Row(ctx, label, detail, null, false)
        row.checked = isOn()
        row.setOnClickListener { flip(); row.checked = isOn(); row.invalidate(); refreshers.forEach { it() } }
        body.addView(row, LinearLayout.LayoutParams(-1, Ui.dpi(48)))
        return this
    }

    fun input(hint: String, initial: String = "", numeric: Boolean = false, onSubmit: (String) -> Unit): Sheet {
        val et = EditText(ctx)
        Ui.style(et, Ui.T1, 16f, Fonts.mono)
        et.setHintTextColor(Ui.T3)
        et.hint = hint
        et.setText(initial)
        et.setSelection(initial.length)
        et.isSingleLine = true
        et.inputType = if (numeric) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        et.imeOptions = EditorInfo.IME_ACTION_DONE
        et.background = GradientDrawable().apply { setColor(Ui.S2); cornerRadius = Ui.dp(10); setStroke(Ui.dpi(1), Ui.HAIR_STRONG) }
        et.setPadding(Ui.dpi(12), Ui.dpi(12), Ui.dpi(12), Ui.dpi(12))
        et.setOnEditorActionListener { _, id, ev ->
            if (id == EditorInfo.IME_ACTION_DONE || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { submit(onSubmit); true } else false
        }
        val lp = LinearLayout.LayoutParams(-1, -2); lp.topMargin = Ui.dpi(12)
        body.addView(et, lp)
        input = et
        button("Save", primary = true) { submit(onSubmit) }
        return this
    }

    private fun submit(onSubmit: (String) -> Unit) {
        val v = input?.text?.toString() ?: ""
        dismiss(); onSubmit(v)
    }

    fun button(label: String, primary: Boolean = false, action: () -> Unit): Sheet {
        val b = TextView(ctx)
        Ui.style(b, if (primary) Ui.BG else Ui.T1, 15f, Fonts.uiMedium)
        b.text = label
        b.gravity = Gravity.CENTER
        b.setPadding(Ui.dpi(16), 0, Ui.dpi(16), 0)
        b.background = GradientDrawable().apply {
            cornerRadius = Ui.dp(10)
            if (primary) setColor(Ui.T1) else { setColor(Ui.S1); setStroke(Ui.dpi(1), Ui.HAIR_STRONG) }
        }
        b.isClickable = true
        b.setOnClickListener { action() }
        val lp = LinearLayout.LayoutParams(-2, Ui.dpi(44)); lp.leftMargin = Ui.dpi(8)
        buttons.addView(b, lp)
        return this
    }

    fun onDismiss(l: () -> Unit): Sheet { onDismiss = l; return this }

    fun show(): Sheet {
        val maxH = (host.height * 0.72f).toInt().coerceAtLeast(Ui.dpi(240))
        val slp = LinearLayout.LayoutParams(-1, -2); slp.topMargin = Ui.dpi(8)
        panel.addView(LimitedHeight(ctx, maxH).apply { addView(scroll) }, slp)
        if (buttons.childCount > 0) {
            val blp = LinearLayout.LayoutParams(-1, -2); blp.topMargin = Ui.dpi(16)
            panel.addView(buttons, blp)
        }
        val plp = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
        scrim.addView(panel, plp)
        host.addView(scrim, ViewGroup.LayoutParams(-1, -1))
        // Keep the sheet above the keyboard and the navigation bar.
        scrim.setOnApplyWindowInsetsListener { v, insets ->
            val bottom = if (android.os.Build.VERSION.SDK_INT >= 30)
                maxOf(insets.getInsets(android.view.WindowInsets.Type.ime()).bottom, insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom)
            else @Suppress("DEPRECATION") insets.systemWindowInsetBottom
            v.setPadding(0, 0, 0, bottom); insets
        }
        scrim.requestApplyInsets()
        open.add(this)
        scrim.alpha = 0f
        scrim.animate().alpha(1f).setDuration(Ui.FAST).setInterpolator(Ui.EASE).start()
        panel.translationY = Ui.dp(24)
        panel.animate().translationY(0f).setDuration(Ui.ENTER).setInterpolator(Ui.EASE).start()
        input?.let { et ->
            et.requestFocus()
            et.postDelayed({ ctx.getSystemService(InputMethodManager::class.java)?.showSoftInput(et, 0) }, 120)
        }
        return this
    }

    fun dismiss() {
        if (!open.remove(this)) return
        input?.let { ctx.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(it.windowToken, 0) }
        scrim.animate().alpha(0f).setDuration(Ui.FAST).setInterpolator(Ui.EASE).withEndAction { host.removeView(scrim) }.start()
        onDismiss?.invoke()
    }

    /** One list row: label, optional detail, optional check. 48 dp tall. */
    class Row(ctx: Context, var label: String, var detail: String?, val glyph: String?, val danger: Boolean) : View(ctx) {
        var checked = false
        private val lp = Ui.text(if (danger) Ui.DANGER else Ui.T1, 15f)
        private val dp = Ui.text(Ui.T2, 13f, Fonts.mono, tabular = true).apply { textAlign = Paint.Align.RIGHT }
        init { isClickable = true; isFocusable = true }
        override fun onDraw(c: Canvas) {
            if (isPressed) c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), Ui.fill(Ui.S2))
            val cy = height / 2f
            var x = 0f
            if (glyph != null) { Glyphs.draw(c, glyph, Ui.dp(10), cy, Ui.dp(18), Ui.T2); x = Ui.dp(32) }
            val fm = lp.fontMetrics
            val right = width - if (checked) Ui.dp(28) else 0f
            var label = this.label
            val dW = detail?.let { dp.measureText(it) + Ui.dp(12) } ?: 0f
            val avail = right - x - dW
            if (lp.measureText(label) > avail) {
                val n = lp.breakText(label, true, avail - lp.measureText("…"), null)
                label = label.take(n.coerceAtLeast(1)) + "…"
            }
            c.drawText(label, x, cy - (fm.ascent + fm.descent) / 2f, lp)
            detail?.let { val f = dp.fontMetrics; c.drawText(it, right, cy - (f.ascent + f.descent) / 2f, dp) }
            if (checked) Glyphs.draw(c, Glyphs.CHECK, width - Ui.dp(10), cy, Ui.dp(18), Ui.accent)
            c.drawLine(0f, height - 0.5f, width.toFloat(), height - 0.5f, Ui.stroke(Ui.HAIR, 1f))
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val r = super.onTouchEvent(e); invalidate(); return r
        }
    }

    private class LimitedHeight(ctx: Context, val maxH: Int) : FrameLayout(ctx) {
        override fun onMeasure(w: Int, h: Int) {
            super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
        }
    }

    companion object {
        val open = mutableListOf<Sheet>()
        /** Closes the top-most sheet. Returns true if one was open. */
        fun back(host: ViewGroup? = null): Boolean {
            val s = open.lastOrNull { host == null || it.host === host } ?: return false
            s.dismiss(); return true
        }
        fun closeAll() { open.toList().forEach { it.dismiss() } }
    }
}

/** Small round-free card helper for settings rows and overlays. */
fun panelBackground(bg: Int = Ui.S1, radiusDp: Float = 14f, stroke: Int = Ui.HAIR) = GradientDrawable().apply {
    setColor(bg); cornerRadius = Ui.dp(radiusDp); setStroke(Ui.dpi(1).coerceAtLeast(1), stroke)
}


package me.khanamir.lifeos.sms

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.telephony.SmsMessage
import android.text.Editable
import android.text.TextWatcher
import android.text.util.Linkify
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.phone.Avatar
import me.khanamir.lifeos.phone.PhoneBook
import me.khanamir.lifeos.phone.PhoneGlyphs
import me.khanamir.lifeos.phone.When
import me.khanamir.lifeos.theme.GlyphButton
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Snack
import me.khanamir.lifeos.ui.roundBg

/**
 * One conversation (or a new one): bubbles grouped by day, OTPs with a Copy chip, bank texts with the amount,
 * pictures, links, sent/delivered marks, retry for failed texts, a category filter inside the conversation, and
 * a composer with SIM choice, character count, quick texts and scheduling.
 */
class ThreadActivity : Activity() {
    companion object {
        fun intent(ctx: Context, thread: Long, focus: String? = null) = Intent(ctx, ThreadActivity::class.java).putExtra("threads", longArrayOf(thread)).apply { if (focus != null) putExtra("focus", focus) }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        fun intent(ctx: Context, c: Conv, cat: String?) = Intent(ctx, ThreadActivity::class.java).putExtra("threads", c.threads.toLongArray()).putExtra("key", c.key).apply { if (cat != null) putExtra("cat", cat) }
        fun compose(ctx: Context, to: List<String>, body: String?) = Intent(ctx, ThreadActivity::class.java).putExtra("to", to.toTypedArray()).apply { if (body != null) putExtra("body", body) }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private val p get() = Theme.p
    private val prefs by lazy { Prefs.get(this) }
    private val h = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    private lateinit var nameV: TextView; private lateinit var subV: TextView; private lateinit var avatar: Avatar; private lateinit var callB: View
    private lateinit var toBox: LinearLayout; private lateinit var toChips: LinearLayout; private lateinit var toInput: EditText; private lateinit var suggest: ListView
    private lateinit var catChips: LinearLayout; private lateinit var catScroll: HorizontalScrollView
    private lateinit var list: ListView; private lateinit var composer: LinearLayout; private lateinit var input: EditText
    private lateinit var countV: TextView; private lateinit var simV: TextView; private lateinit var noReply: TextView
    private val adapter = Bubbles()
    private var threads = LongArray(0); private var key: String? = null
    private var recipients = ArrayList<String>()
    private var msgs: List<Msg> = emptyList()
    private var catFilter: Cat? = null
    private var focus: String? = null
    private var sub = -1
    private var composeMode = false
    private val listener: () -> Unit = { load() }
    private val observer = object : ContentObserver(h) { override fun onChange(selfChange: Boolean) { h.removeCallbacks(loadRun); h.postDelayed(loadRun, 300) } }
    private val loadRun = Runnable { load() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Theme.init(this)
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        @Suppress("DEPRECATION") run { window.statusBarColor = 0; window.navigationBarColor = 0 }
        if (!p.dark && Build.VERSION.SDK_INT >= 30) window.insetsController?.setSystemBarsAppearance(
            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        sub = SmsSend.defaultSub(this)
        build()
        handle(intent)
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handle(intent) }

    private fun handle(i: Intent) {
        threads = i.getLongArrayExtra("threads") ?: LongArray(0)
        key = i.getStringExtra("key"); focus = i.getStringExtra("focus"); catFilter = Cat.of(i.getStringExtra("cat"))
        recipients.clear()
        // Other apps: "send a text to…" (sms:, smsto:) and "share to Messages".
        val data = i.data
        if (data != null && data.scheme in setOf("sms", "smsto", "mms", "mmsto")) recipients.addAll(data.schemeSpecificPart.substringBefore("?").split(";", ",").map { Uri.decode(it).trim() }.filter { it.isNotEmpty() })
        i.getStringArrayExtra("to")?.let { recipients.addAll(it) }
        val body = i.getStringExtra("sms_body") ?: i.getStringExtra("body") ?: if (i.action == Intent.ACTION_SEND) i.getStringExtra(Intent.EXTRA_TEXT) else null
        if (threads.isEmpty() && recipients.isNotEmpty()) existingThread(recipients)?.let { threads = longArrayOf(it) }
        composeMode = threads.isEmpty()
        if (body != null) { input.setText(body); input.setSelection(body.length) }
        showMode(); load()
    }

    /** The conversation you already have with these people, if any (never creates one). */
    private fun existingThread(to: List<String>): Long? {
        if (to.isEmpty()) return null
        if (to.size == 1) { val k = SmsStore.digits(to[0]); SmsStore.convs.firstOrNull { !it.group && (SmsStore.digits(it.primary) == k && k.isNotEmpty() || it.primary == to[0]) }?.let { return it.threads.first() } }
        val want = to.map { SmsStore.digits(it).ifEmpty { it } }.toSet()
        return SmsStore.convs.firstOrNull { c -> c.addresses.map { SmsStore.digits(it).ifEmpty { it } }.toSet() == want }?.threads?.firstOrNull()
    }

    override fun onResume() {
        super.onResume(); SmsStore.listen(listener)
        try { contentResolver.registerContentObserver(Uri.parse("content://mms-sms/"), true, observer) } catch (e: Exception) {}
        load()
    }
    override fun onPause() { super.onPause(); SmsStore.unlisten(listener); try { contentResolver.unregisterContentObserver(observer) } catch (e: Exception) {} }

    private fun conv(): Conv? = key?.let { k -> SmsStore.convs.firstOrNull { it.key == k } } ?: SmsStore.convs.firstOrNull { c -> threads.any { it in c.threads } }

    private fun load() {
        if (composeMode && threads.isEmpty()) { header(); return }
        val t = threads.toList()
        SmsStore.async({
            if (!SmsStore.loaded) SmsStore.load(this)
            msgs = SmsStore.messages(this, t)
            if (msgs.any { it.incoming && !it.read }) SmsStore.markRead(this, t)
        }) {
            if (isFinishing || isDestroyed) return@async
            header(); bindCats(); adapter.rebuild()
            focus?.let { f -> adapter.indexOf(f).takeIf { it >= 0 }?.let { list.setSelection(it); adapter.flash = f }; focus = null }
        }
    }

    // Layout --------------------------------------------------------------------------------------------
    private fun build() {
        root = FrameLayout(this).apply { setBackgroundColor(p.bg) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(4), 0, Theme.dpi(4), 0) }
        head.addView(GlyphButton(this, Glyphs.BACK, p.text1).apply { contentDescription = "Back"; setOnClickListener { finish() } }, LinearLayout.LayoutParams(Theme.dpi(48), Theme.dpi(48)))
        avatar = Avatar(this)
        head.addView(avatar, LinearLayout.LayoutParams(Theme.dpi(36), Theme.dpi(36)).apply { rightMargin = Theme.dpi(12) })
        val tcol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; isClickable = true; setOnClickListener { info() } }
        nameV = TextView(this).apply { Theme.style(this, p.text1, 17f, Type.semibold); setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END }
        subV = TextView(this).apply { Theme.style(this, p.text3, 12f); setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END }
        tcol.addView(nameV); tcol.addView(subV)
        head.addView(tcol, LinearLayout.LayoutParams(0, -2, 1f))
        callB = object : View(this) {
            init { isClickable = true; contentDescription = "Call" }
            override fun onDraw(c: Canvas) { if (isPressed) c.drawCircle(width / 2f, height / 2f, minOf(width, height) / 2f, Theme.fill(p.surface3)); PhoneGlyphs.draw(c, PhoneGlyphs.CALL, width / 2f, height / 2f, Theme.dp(22), p.text1) }
            override fun setPressed(pr: Boolean) { super.setPressed(pr); invalidate() }
        }.also { v -> v.setOnClickListener { recipients.firstOrNull()?.let { n -> me.khanamir.lifeos.phone.Dial.call(this, root, n, nameV.text.toString()) } } }
        head.addView(callB, LinearLayout.LayoutParams(Theme.dpi(48), Theme.dpi(48)))
        head.addView(GlyphButton(this, Glyphs.MORE, p.text1).apply { contentDescription = "More"; setOnClickListener { menu() } }, LinearLayout.LayoutParams(Theme.dpi(48), Theme.dpi(48)))
        col.addView(head, LinearLayout.LayoutParams(-1, Theme.dpi(60)))
        // New message: recipients.
        toBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(16), 0, Theme.dpi(16), Theme.dpi(8)); visibility = View.GONE }
        toChips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        toBox.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(toChips) })
        toInput = EditText(this).apply {
            Theme.style(this, p.text1, 16f); hint = "To: name or number"; setHintTextColor(p.text3); background = roundBg(p.surface2, 20f); setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0); setSingleLine()
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
            addTextChangedListener(object : TextWatcher { override fun afterTextChanged(s: Editable?) { suggestFor(s?.toString().orEmpty()) }; override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {} })
            setOnEditorActionListener { _, _, _ -> val t = text.toString().trim(); if (t.any { it.isDigit() }) { addRecipient(t); setText("") }; true }
        }
        toBox.addView(toInput, LinearLayout.LayoutParams(-1, Theme.dpi(44)).apply { topMargin = Theme.dpi(6) })
        col.addView(toBox)
        catChips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(Theme.dpi(16), 0, Theme.dpi(16), Theme.dpi(6)) }
        catScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(catChips); visibility = View.GONE }
        col.addView(catScroll)
        val body = FrameLayout(this)
        list = ListView(this).apply { divider = null; selector = android.graphics.drawable.ColorDrawable(0); isStackFromBottom = true; transcriptMode = AbsListView.TRANSCRIPT_MODE_NORMAL; clipToPadding = false; setPadding(0, Theme.dpi(8), 0, Theme.dpi(8)); isVerticalScrollBarEnabled = false; adapter = this@ThreadActivity.adapter }
        suggest = ListView(this).apply { divider = null; setBackgroundColor(p.bg); visibility = View.GONE; selector = android.graphics.drawable.ColorDrawable(0) }
        body.addView(list, FrameLayout.LayoutParams(-1, -1)); body.addView(suggest, FrameLayout.LayoutParams(-1, -1))
        col.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        noReply = TextView(this).apply { Theme.style(this, p.text3, 13f); gravity = Gravity.CENTER; text = "This sender doesn't take replies"; setPadding(Theme.dpi(16), Theme.dpi(14), Theme.dpi(16), Theme.dpi(14)); visibility = View.GONE }
        col.addView(noReply)
        // Composer.
        composer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM; setPadding(Theme.dpi(8), Theme.dpi(6), Theme.dpi(8), Theme.dpi(8)) }
        composer.addView(GlyphButton(this, Glyphs.TEXT, p.text2).apply { contentDescription = "Quick texts"; setOnClickListener { quickTexts() } }, LinearLayout.LayoutParams(Theme.dpi(44), Theme.dpi(48)))
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = roundBg(p.surface2, 22f); setPadding(Theme.dpi(14), Theme.dpi(4), Theme.dpi(8), Theme.dpi(4)) }
        input = EditText(this).apply {
            Theme.style(this, p.text1, 16f); hint = "Text message"; setHintTextColor(p.text3); background = null; minHeight = Theme.dpi(40); maxLines = 6
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            addTextChangedListener(object : TextWatcher { override fun afterTextChanged(s: Editable?) { count() }; override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {} })
        }
        val meta = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        simV = TextView(this).apply { Theme.style(this, p.accent, 12f, Type.medium); setPadding(0, 0, Theme.dpi(10), Theme.dpi(4)); setOnClickListener { pickSim() } }
        countV = TextView(this).apply { Theme.style(this, p.text3, 12f); fontFeatureSettings = "tnum"; setPadding(0, 0, 0, Theme.dpi(4)) }
        meta.addView(simV); meta.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)); meta.addView(countV)
        box.addView(input, LinearLayout.LayoutParams(-1, -2)); box.addView(meta)
        composer.addView(box, LinearLayout.LayoutParams(0, -2, 1f))
        composer.addView(object : View(this) {
            private val pt = Paint(Paint.ANTI_ALIAS_FLAG)
            init {
                isClickable = true; contentDescription = "Send (hold to schedule)"
                setOnClickListener { send() }; setOnLongClickListener { scheduleSheet(); true }
            }
            override fun onDraw(c: Canvas) { val r = minOf(width, height) / 2f - Theme.dp(2); pt.color = p.accent; pt.alpha = if (isPressed) 210 else 255; c.drawCircle(width / 2f, height / 2f, r, pt); Glyphs.draw(c, Glyphs.ARROW, width / 2f, height / 2f, Theme.dp(22), p.onAccent, 2f) }
            override fun setPressed(pr: Boolean) { super.setPressed(pr); invalidate() }
        }, LinearLayout.LayoutParams(Theme.dpi(52), Theme.dpi(52)).apply { leftMargin = Theme.dpi(6) })
        col.addView(composer)
        root.setOnApplyWindowInsetsListener { _, ins ->
            val top = if (Build.VERSION.SDK_INT >= 30) ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).top else @Suppress("DEPRECATION") ins.systemWindowInsetTop
            val bottom = if (Build.VERSION.SDK_INT >= 30) maxOf(ins.getInsets(WindowInsets.Type.ime()).bottom, ins.getInsets(WindowInsets.Type.navigationBars()).bottom) else @Suppress("DEPRECATION") ins.systemWindowInsetBottom
            col.setPadding(0, top, 0, bottom); ins
        }
        setContentView(root)
        count()
    }

    private fun showMode() {
        toBox.visibility = if (composeMode) View.VISIBLE else View.GONE
        if (composeMode) { renderChips(); toInput.requestFocus() } else suggest.visibility = View.GONE
        header()
    }

    private fun header() {
        val c = conv()
        if (c != null && !composeMode) {
            recipients.clear(); recipients.addAll(c.addresses)
            nameV.text = c.name
            subV.text = when {
                c.group -> c.addresses.joinToString { PhoneBook.lookup(this, it)?.name ?: it }
                c.business -> listOfNotNull("Business", Sender.suffixLabel(c.suffix), c.primary).joinToString(" · ")
                else -> listOfNotNull(PhoneBook.lookup(this, c.primary)?.label, c.primary.takeIf { it != c.name }).joinToString(" · ")
            }
            avatar.set(if (c.group) "${c.addresses.size}" else c.name, c.photo)
            callB.visibility = if (!c.group && c.canReply) View.VISIBLE else View.GONE
            noReply.visibility = if (c.canReply) View.GONE else View.VISIBLE
            composer.visibility = if (c.canReply) View.VISIBLE else View.GONE
        } else if (composeMode) {
            nameV.text = if (recipients.isEmpty()) "New message" else recipients.joinToString { PhoneBook.lookup(this, it)?.name ?: it }
            subV.text = if (recipients.size > 1) "Sent to each person separately" else recipients.firstOrNull() ?: ""
            avatar.set(if (recipients.size == 1) PhoneBook.lookup(this, recipients[0])?.name else null, recipients.singleOrNull()?.let { PhoneBook.lookup(this, it)?.photo })
            callB.visibility = if (recipients.size == 1) View.VISIBLE else View.GONE
            noReply.visibility = View.GONE; composer.visibility = View.VISIBLE
        } else {
            // Opened from a notification before the inbox loaded: show what the messages say.
            val a = msgs.firstOrNull()?.address
            if (a != null) { recipients.clear(); recipients.add(a); nameV.text = if (Sender.isBusiness(a)) Sender.display(a) else PhoneBook.lookup(this, a)?.name ?: a; subV.text = a; avatar.set(nameV.text.toString(), null) }
            val reply = a == null || !Sender.isBusiness(a)
            noReply.visibility = if (reply) View.GONE else View.VISIBLE; composer.visibility = if (reply) View.VISIBLE else View.GONE
        }
        val sims = SmsSend.sims(this)
        simV.visibility = if (sims.size > 1) View.VISIBLE else View.GONE
        simV.text = sims.firstOrNull { it.id == sub }?.label?.substringBefore(" ·") ?: "SIM"
    }

    private fun bindCats() {
        catChips.removeAllViews()
        val k = key ?: conv()?.key ?: ""
        val present = msgs.filter { it.incoming }.flatMap { SmsStore.cats(this, it, k) }.toSet()
        if (present.size < 2) { catScroll.visibility = View.GONE; catFilter = null; return }
        catScroll.visibility = View.VISIBLE
        (listOf<Cat?>(null) + Cat.values().filter { it in present }).forEach { c ->
            val on = c == catFilter
            catChips.addView(TextView(this).apply {
                Theme.style(this, if (on) p.onAccent else p.text1, 13f, Type.medium); text = c?.label ?: "All"; gravity = Gravity.CENTER; setPadding(Theme.dpi(12), 0, Theme.dpi(12), 0)
                background = roundBg(if (on) p.accent else p.surface2, 16f); setOnClickListener { catFilter = c; bindCats(); adapter.rebuild() }
            }, LinearLayout.LayoutParams(-2, Theme.dpi(32)).apply { rightMargin = Theme.dpi(6) })
        }
    }

    // New message ---------------------------------------------------------------------------------------
    private fun renderChips() {
        toChips.removeAllViews()
        recipients.forEach { r ->
            toChips.addView(TextView(this).apply {
                Theme.style(this, p.text1, 14f); text = (PhoneBook.lookup(this@ThreadActivity, r)?.name ?: r) + "  ×"; gravity = Gravity.CENTER; setPadding(Theme.dpi(12), 0, Theme.dpi(12), 0)
                background = roundBg(p.accentSoft, 16f); setOnClickListener { recipients.remove(r); renderChips(); header() }
            }, LinearLayout.LayoutParams(-2, Theme.dpi(32)).apply { rightMargin = Theme.dpi(6) })
        }
        toChips.visibility = if (recipients.isEmpty()) View.GONE else View.VISIBLE
    }
    private fun addRecipient(n: String) {
        if (recipients.none { SmsStore.digits(it) == SmsStore.digits(n) && SmsStore.digits(n).isNotEmpty() }) recipients.add(n)
        suggest.visibility = View.GONE; renderChips(); header()
        if (recipients.size == 1) existingThread(recipients)?.let { threads = longArrayOf(it); composeMode = false; showMode(); load() }
    }
    private fun suggestFor(q: String) {
        val t = q.trim()
        if (t.isEmpty()) { suggest.visibility = View.GONE; return }
        if (PhoneBook.people.isEmpty()) PhoneBook.async({ PhoneBook.loadPeople(this) }) { suggestFor(toInput.text.toString()) }
        val digits = t.all { it.isDigit() || it in "+ -()" }
        val hits = PhoneBook.search(t, false).take(20).map { (pp, n) -> Triple(pp.name, n.number, n.label + " · " + n.number) }.toMutableList()
        if (digits && t.count { it.isDigit() } >= 3) hits.add(0, Triple("Send to $t", t, "New number"))
        suggest.adapter = object : BaseAdapter() {
            override fun getCount() = hits.size
            override fun getItem(i: Int) = hits[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, cv: View?, parent: ViewGroup): View {
                val v = cv as? me.khanamir.lifeos.phone.RowView ?: me.khanamir.lifeos.phone.RowView(this@ThreadActivity).apply { layoutParams = AbsListView.LayoutParams(-1, Theme.dpi(64)) }
                val (name, num, d) = hits[i]
                v.bindSimple(name, d, null, !name.startsWith("Send to"), call = null)
                v.setOnClickListener { addRecipient(num); toInput.setText("") }
                return v
            }
        }
        suggest.visibility = if (hits.isEmpty()) View.GONE else View.VISIBLE
    }

    // Sending -------------------------------------------------------------------------------------------
    private fun count() {
        val t = input.text.toString()
        if (t.isEmpty()) { countV.text = ""; return }
        val r = try { SmsMessage.calculateLength(t, false) } catch (e: Exception) { intArrayOf(1, t.length, 160 - t.length, 1) }
        countV.text = if (r[0] > 1 || r[2] < 20) "${r[2]} left · ${r[0]} SMS" else ""
    }

    private fun pickSim() {
        val sims = SmsSend.sims(this); if (sims.size < 2) return
        val s = Sheet(root).title("Send with which SIM?")
        sims.forEach { sim -> s.item(sim.label, checked = sim.id == sub) { sub = sim.id; header() } }
        s.show()
    }

    private fun text(): String? {
        var t = input.text.toString().trim(); if (t.isEmpty()) return null
        prefs.smsSignature.takeIf { it.isNotBlank() }?.let { t += "\n" + it }
        return t
    }

    private fun send() {
        if (composeMode) { val pending = toInput.text.toString().trim(); if (pending.any { it.isDigit() } && pending.none { it.isLetter() }) { addRecipient(pending); toInput.setText("") } }
        val t = text() ?: return
        if (recipients.isEmpty()) { Snack.show(root, "Add who to send it to"); return }
        if (!SmsRole.has(this, android.Manifest.permission.SEND_SMS)) { @Suppress("DEPRECATION") requestPermissions(arrayOf(android.Manifest.permission.SEND_SMS, android.Manifest.permission.READ_PHONE_STATE), 63); return }
        val to = recipients.toList(); val s = sub
        input.setText("")
        SmsStore.async({ SmsSend.sendEach(this, to, t, s) }) {
            if (composeMode) {
                if (to.size == 1) { SmsStore.async({ SmsStore.load(this) }) { existingThread(to)?.let { threads = longArrayOf(it); composeMode = false; showMode() }; load() } }
                else { Snack.show(root, "Sent to ${to.size} people"); h.postDelayed({ finish() }, 900) }
            } else load()
        }
    }

    private fun scheduleSheet() {
        val t = text(); if (t == null) { Snack.show(root, "Type the message first, then hold send"); return }
        if (recipients.isEmpty()) { Snack.show(root, "Add who to send it to"); return }
        val cal = java.util.Calendar.getInstance()
        fun at(days: Int, hour: Int, min: Int = 0) = (cal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, days); set(java.util.Calendar.HOUR_OF_DAY, hour); set(java.util.Calendar.MINUTE, min); set(java.util.Calendar.SECOND, 0) }.timeInMillis
        val now = System.currentTimeMillis()
        val opts = listOf("In 1 hour" to now + 3_600_000L, "Tonight, 9 pm" to at(0, 21), "Tomorrow, 9 am" to at(1, 9), "Tomorrow, 6 pm" to at(1, 18)).filter { it.second > now + 60_000 }
        val s = Sheet(root).title("Schedule this text", "LIFE.OS sends it then, even if the app is closed")
        opts.forEach { (l, ms) -> s.item(l, When.full(ms)) { schedule(t, ms) } }
        s.item("Pick a date and time", glyph = Glyphs.CLOCK) {
            android.app.DatePickerDialog(this, { _, y, m, d ->
                android.app.TimePickerDialog(this, { _, hh, mm ->
                    val ms = java.util.Calendar.getInstance().apply { set(y, m, d, hh, mm, 0) }.timeInMillis
                    if (ms <= System.currentTimeMillis()) Snack.show(root, "Pick a time in the future") else schedule(t, ms)
                }, 9, 0, false).show()
            }, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH)).show()
        }
        s.show()
    }
    private fun schedule(t: String, at: Long) {
        SmsSend.schedule(this, recipients.toList(), t, at, sub); input.setText("")
        Snack.show(root, "Scheduled for " + When.full(at)); adapter.rebuild()
    }

    private fun quickTexts() {
        val s = Sheet(root).title("Quick texts", "Tap to add to your message")
        (me.khanamir.lifeos.phone.Replies.list(this) + listOfNotNull(prefs.smsSignature.takeIf { it.isNotBlank() })).forEach { q ->
            s.item(q) { val cur = input.text.toString(); input.setText(if (cur.isBlank()) q else "$cur $q"); input.setSelection(input.text.length) } }
        s.item("Edit quick texts", glyph = Glyphs.EDIT) { startActivity(Intent(this, me.khanamir.lifeos.SettingsActivity::class.java).putExtra("section", "phone")) }
        s.show()
    }

    // Menus ---------------------------------------------------------------------------------------------
    private fun menu() {
        val c = conv()
        val s = Sheet(root).title(nameV.text.toString())
        if (c != null) {
            s.item(if (c.pinned) "Unpin" else "Pin to top", glyph = Glyphs.STAR) { SmsStore.setFlag(this, listOf(c.key), SmsStore.PIN, !c.pinned); refreshInbox() }
            s.item(if (c.muted) "Turn notifications on" else "Mute", glyph = Glyphs.BELL) { SmsStore.setFlag(this, listOf(c.key), SmsStore.MUTE, !c.muted); refreshInbox() }
            s.item(if (c.archived) "Move back to inbox" else "Archive", glyph = Glyphs.FOLDER) { SmsStore.setFlag(this, listOf(c.key), SmsStore.ARCHIVE, !c.archived); refreshInbox(); if (!c.archived) finish() }
            s.item("Category", SmsStore.senderCats(this, c.key)?.joinToString { it.label } ?: "Automatic: " + c.cats.joinToString { it.label }, glyph = Glyphs.LIST) { categorySheet(c) }
            if (Cat.SPAM in c.cats) s.item("Not spam", glyph = Glyphs.CHECK) { SmsStore.setSenderCats(this, c.key, null); refreshInbox() }
            else s.item("Mark as spam", "Moves it to Spam, without notifications", glyph = Glyphs.LOCK, danger = true) { SmsStore.setSenderCats(this, c.key, setOf(Cat.SPAM)); refreshInbox(); finish() }
            if (!c.group && me.khanamir.lifeos.phone.Blocks.can(this)) s.item("Block ${c.name}", "No calls or texts from them", danger = true, glyph = Glyphs.LOCK) { me.khanamir.lifeos.phone.Blocks.block(this, c.primary); Snack.show(root, "Blocked") }
            if (!c.group && !c.business && PhoneBook.lookup(this, c.primary) == null) s.item("Add to contacts", glyph = Glyphs.PLUS) { me.khanamir.lifeos.phone.Dial.addContact(this, c.primary) }
            if (SmsRole.isDefault(this)) s.item("Delete conversation", danger = true, glyph = Glyphs.TRASH) {
                Sheet(root).title("Delete this conversation?", "All ${c.count} messages are removed from this phone.").button("Cancel") { Sheet.back(root) }
                    .button("Delete", primary = true) { Sheet.back(root); SmsStore.async({ SmsStore.deleteThreads(this, c.threads) }) { refreshInbox(); finish() } }.show() }
        }
        s.show()
    }
    private fun info() { val c = conv() ?: return; if (!c.group && !c.business) PhoneBook.lookup(this, c.primary)?.let { me.khanamir.lifeos.phone.Dial.openContact(this, it.id, it.lookup) } }
    private fun categorySheet(c: Conv) {
        val picked = LinkedHashSet<Cat>(SmsStore.senderCats(this, c.key) ?: c.cats)
        val s = Sheet(root).title("Category for ${c.name}", "Everything they send goes here from now on. Pick more than one if it fits.")
        Cat.values().forEach { cat -> s.toggle(cat.label, { cat in picked }, { if (!picked.remove(cat)) picked.add(cat) }) }
        s.button("Automatic") { Sheet.back(root); SmsStore.setSenderCats(this, c.key, null); refreshInbox() }
        s.button("Save", primary = true) { Sheet.back(root); SmsStore.setSenderCats(this, c.key, picked.toSet().ifEmpty { null }); refreshInbox() }
        s.show()
    }
    private fun refreshInbox() { SmsStore.async({ SmsStore.load(this) }) { load() } }

    private fun msgSheet(m: Msg) {
        val otp = Otp.find(m.body)
        val s = Sheet(root).title(if (m.incoming) "From " + nameFor(m.address) else "You", When.full(m.date) + (SmsSend.sims(this).takeIf { it.size > 1 }?.firstOrNull { it.id == m.sub }?.let { " · " + it.label } ?: ""))
        if (otp != null) s.item("Copy code $otp", glyph = Glyphs.CHECK) { copy(otp, "Code copied") }
        if (m.body.isNotBlank()) s.item("Copy text", glyph = Glyphs.TEXT) { copy(m.body, "Copied") }
        val starred = SmsStore.starred(this, m.key)
        s.item(if (starred) "Unstar" else "Star", "Starred messages are kept by clean-up rules", glyph = Glyphs.STAR) { SmsStore.star(this, m.key, !starred); adapter.notifyDataSetChanged() }
        s.item("Forward", glyph = Glyphs.ARROW) { startActivity(compose(this, emptyList(), m.body)) }
        s.item("Share", glyph = Glyphs.SHARE) { try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, m.body), "Share")) } catch (e: Exception) {} }
        s.item("Remind me", "Later today or tomorrow", glyph = Glyphs.ALARM) { remindSheet(m) }
        if (m.failed) s.item("Try sending again", glyph = Glyphs.REFRESH) { SmsStore.async({ SmsSend.send(this, m.address, m.body, if (m.sub >= 0) m.sub else sub, m.uri) }) { load() } }
        if (SmsRole.isDefault(this)) s.item("Delete", danger = true, glyph = Glyphs.TRASH) { SmsStore.async({ SmsStore.delete(this, m) }) { load() } }
        s.show()
    }
    private fun remindSheet(m: Msg) {
        val cal = java.util.Calendar.getInstance()
        fun at(days: Int, hour: Int) = (cal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, days); set(java.util.Calendar.HOUR_OF_DAY, hour); set(java.util.Calendar.MINUTE, 0) }.timeInMillis
        val now = System.currentTimeMillis()
        val s = Sheet(root).title("Remind me about this")
        listOf("In 1 hour" to now + 3_600_000L, "This evening, 7 pm" to at(0, 19), "Tomorrow, 9 am" to at(1, 9)).filter { it.second > now + 60_000 }.forEach { (l, ms) ->
            s.item(l, When.full(ms)) {
                val i = Intent(this, SmsActionReceiver::class.java).setAction(SmsActionReceiver.ACT_REMIND).putExtra("text", m.body.take(300)).putExtra("who", nameFor(m.address)).putExtra("thread", m.thread)
                val pi = android.app.PendingIntent.getBroadcast(this, (m.key + ms).hashCode(), i, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
                try { getSystemService(android.app.AlarmManager::class.java)?.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, ms, pi); Snack.show(root, "I'll remind you " + When.full(ms)) } catch (e: Exception) {}
            }
        }
        s.show()
    }
    private fun copy(t: String, msg: String) { try { getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Message", t)) } catch (e: Exception) {}; Snack.show(root, msg) }
    private fun nameFor(a: String) = if (Sender.isBusiness(a)) Sender.display(a) else PhoneBook.lookup(this, a)?.name ?: a

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (Sheet.back(root)) return
        if (suggest.visibility == View.VISIBLE) { suggest.visibility = View.GONE; return }
        @Suppress("DEPRECATION") super.onBackPressed()
    }

    // Bubbles -------------------------------------------------------------------------------------------
    inner class Bubbles : BaseAdapter() {
        private val rows = ArrayList<Any>()
        var flash: String? = null
        fun rebuild() {
            rows.clear()
            val k = key ?: conv()?.key ?: ""
            var lastDay = 0L
            msgs.filter { m -> catFilter?.let { c -> m.incoming && c in SmsStore.cats(this@ThreadActivity, m, k) } ?: true }.forEach { m ->
                if (lastDay == 0L || !PhoneBook.sameDay(lastDay, m.date)) { rows.add(dayLabel(m.date)); lastDay = m.date }
                rows.add(m)
            }
            val mine = recipients.map { SmsStore.digits(it).ifEmpty { it } }.toSet()
            SmsSend.scheduled(this@ThreadActivity).filter { sc -> sc.to.map { SmsStore.digits(it).ifEmpty { it } }.toSet() == mine && mine.isNotEmpty() }.forEach { rows.add(it) }
            notifyDataSetChanged()
        }
        fun indexOf(key: String) = rows.indexOfFirst { it is Msg && it.key == key }
        private fun dayLabel(t: Long): String { val now = System.currentTimeMillis(); return when { PhoneBook.sameDay(t, now) -> "Today"; PhoneBook.sameDay(t, now - 86_400_000) -> "Yesterday"; else -> java.text.SimpleDateFormat("EEE, d MMM yyyy", java.util.Locale.getDefault()).format(t) } }
        override fun getCount() = rows.size
        override fun getItem(i: Int) = rows[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 3
        override fun getItemViewType(i: Int) = when (rows[i]) { is String -> 0; is Msg -> 1; else -> 2 }
        override fun isEnabled(i: Int) = rows[i] !is String
        override fun getView(i: Int, cv: View?, parent: ViewGroup): View {
            val r = rows[i]
            if (r is String) return (cv as? TextView ?: TextView(this@ThreadActivity).apply { Theme.style(this, p.text3, 12f, Type.medium); gravity = Gravity.CENTER; setPadding(0, Theme.dpi(14), 0, Theme.dpi(6)) }).apply { text = r }
            val v = cv as? BubbleRow ?: BubbleRow(this@ThreadActivity)
            if (r is SmsSend.Sched) {
                v.bindScheduled(r)
                v.setOnClickListener { Sheet(root).title("Scheduled for " + When.full(r.at), r.text).item("Send now") { SmsStore.async({ SmsSend.fire(this@ThreadActivity, r.id) }) { load() } }
                    .item("Cancel it", danger = true) { SmsSend.cancel(this@ThreadActivity, r.id); rebuild() }.show() }
                v.setOnLongClickListener(null); return v
            }
            val m = r as Msg
            val group = conv()?.group == true
            v.bind(m, group, if (group && m.incoming) nameFor(m.address) else null, SmsStore.starred(this@ThreadActivity, m.key), m.key == flash)
            v.setOnClickListener { if (m.failed) msgSheet(m) }
            v.setOnLongClickListener { msgSheet(m); true }
            return v
        }
    }

    /** A message bubble: text with links, pictures, OTP and money chips, and a small status line. */
    inner class BubbleRow(ctx: Context) : LinearLayout(ctx) {
        private val who = TextView(ctx).apply { Theme.style(this, p.text3, 12f, Type.medium); setPadding(Theme.dpi(14), 0, Theme.dpi(14), Theme.dpi(2)) }
        private val bubble = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(Theme.dpi(14), Theme.dpi(10), Theme.dpi(14), Theme.dpi(10)) }
        private val pics = LinearLayout(ctx).apply { orientation = VERTICAL }
        private val body = TextView(ctx).apply { Theme.style(this, p.text1, 16f); setLineSpacing(Theme.dp(2), 1f); autoLinkMask = Linkify.WEB_URLS or Linkify.PHONE_NUMBERS or Linkify.EMAIL_ADDRESSES; linksClickable = true }
        private val chips = LinearLayout(ctx).apply { orientation = HORIZONTAL }
        private val meta = TextView(ctx).apply { Theme.style(this, p.text3, 11f); fontFeatureSettings = "tnum"; setPadding(Theme.dpi(4), Theme.dpi(3), Theme.dpi(4), 0) }
        private val maxW = (resources.displayMetrics.widthPixels * 0.78f).toInt()
        init {
            orientation = VERTICAL; setPadding(Theme.dpi(12), Theme.dpi(3), Theme.dpi(12), Theme.dpi(3))
            bubble.addView(pics); bubble.addView(body); bubble.addView(chips)
            addView(who); addView(bubble, LayoutParams(-2, -2)); addView(meta)
            body.maxWidth = maxW - Theme.dpi(28)
            layoutParams = AbsListView.LayoutParams(-1, -2)
        }
        private fun side(incoming: Boolean) {
            val g = if (incoming) Gravity.START else Gravity.END
            (bubble.layoutParams as LayoutParams).gravity = g; (meta.layoutParams as LayoutParams).gravity = g; gravity = g
        }
        fun bind(m: Msg, group: Boolean, sender: String?, starred: Boolean, flash: Boolean) {
            side(m.incoming)
            who.text = sender ?: ""; who.visibility = if (sender != null) View.VISIBLE else View.GONE
            bubble.background = roundBg(if (m.incoming) p.surface2 else p.accentSoft, 20f, if (flash) p.accent else 0)
            body.text = listOfNotNull(m.subject?.let { "$it\n" }, m.body).joinToString("").ifEmpty { if (m.parts.isEmpty()) "(empty)" else "" }
            body.visibility = if (body.text.isEmpty()) View.GONE else View.VISIBLE
            body.setLinkTextColor(p.accent)
            pics.removeAllViews()
            m.parts.forEach { part -> pics.addView(partView(part), LayoutParams(-2, -2).apply { bottomMargin = Theme.dpi(6) }) }
            chips.removeAllViews()
            if (m.incoming) {
                Otp.find(m.body)?.let { code -> chips.addView(chip("Copy $code") { copy(code, "$code copied") }) }
                Money.parse(m.body)?.let { t -> chips.addView(chip((if (t.debit) "− " else "+ ") + Money.format(t.amount) + (t.account?.let { " · ··$it" } ?: "") + (t.balance?.let { " · Bal " + Money.format(it) } ?: ""), null)) }
            }
            chips.visibility = if (chips.childCount > 0) View.VISIBLE else View.GONE
            val status = when {
                m.incoming -> null
                m.failed -> "Not sent · tap to retry"
                m.sending -> "Sending…"
                m.status == android.provider.Telephony.Sms.STATUS_COMPLETE -> "Delivered"
                m.status == android.provider.Telephony.Sms.STATUS_FAILED -> "Not delivered"
                else -> "Sent"
            }
            meta.text = listOfNotNull(if (starred) "★" else null, java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(m.date).lowercase(), status).joinToString(" · ")
            meta.setTextColor(if (m.failed) p.danger else p.text3)
        }
        fun bindScheduled(s: SmsSend.Sched) {
            side(false); who.visibility = View.GONE
            bubble.background = roundBg(p.surface, 20f, p.outlineStrong)
            body.text = s.text; body.visibility = View.VISIBLE; pics.removeAllViews(); chips.removeAllViews(); chips.visibility = View.GONE
            meta.text = "Scheduled · " + When.full(s.at); meta.setTextColor(p.accent)
        }
        private fun chip(t: String, act: (() -> Unit)?) = TextView(context).apply {
            Theme.style(this, if (act != null) p.accent else p.text2, 13f, Type.medium); text = t; setPadding(Theme.dpi(10), Theme.dpi(6), Theme.dpi(10), Theme.dpi(6))
            background = roundBg(p.surface, 14f); if (act != null) setOnClickListener { act() }
            layoutParams = LayoutParams(-2, -2).apply { topMargin = Theme.dpi(8); rightMargin = Theme.dpi(6) }
        }
        private fun partView(part: MmsPart): View {
            val uri = Uri.parse("content://mms/part/${part.id}")
            val open = View.OnClickListener { try { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, part.contentType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } catch (e: Exception) { Snack.show(root, "No app to open this") } }
            if (part.contentType.startsWith("image/")) return ImageView(context).apply {
                adjustViewBounds = true; maxWidth = maxW - Theme.dpi(28); maxHeight = Theme.dpi(320); scaleType = ImageView.ScaleType.FIT_CENTER; setOnClickListener(open)
                val tag = part.id; setTag(tag)
                SmsStore.io.execute {
                    val b = decode(uri, maxW)
                    post { if (getTag() == tag) setImageBitmap(b) }
                }
            }
            return TextView(context).apply { Theme.style(this, p.accent, 14f, Type.medium); text = "Attachment · " + (part.name ?: part.contentType); setOnClickListener(open) }
        }
        private fun decode(uri: Uri, w: Int): Bitmap? = try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            var s = 1; while (o.outWidth / s > w * 1.5) s *= 2
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }
        } catch (e: Exception) { null }
    }
}

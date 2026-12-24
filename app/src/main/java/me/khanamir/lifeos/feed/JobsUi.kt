package me.khanamir.lifeos.feed

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Snack
import me.khanamir.lifeos.ui.roundBg

/** The Jobs tab: a short ranked list, one-tap searches for the Gulf and LinkedIn, and a tracker. */
class JobsTab(private val host: FrameLayout, private val start: (Intent) -> Unit, private val openJob: (Job) -> Unit, private val rerender: () -> Unit) {
    private val ctx: Context = host.context
    private val p = Theme.p
    private val prefs = Prefs.get(ctx)
    var filter = "Top"
    private var showAll = false

    fun render(into: LinearLayout) {
        Jobs.loadCache(ctx)
        // Filters
        val names = listOf("Top", "Remote", "Gulf", "With perks", "Tracker")
        into.addView(chips(names, filter) { filter = it; showAll = false; rerender() }, LinearLayout.LayoutParams(-1, Theme.dpi(52)))

        if (filter == "Tracker") { tracker(into); return }

        // One-tap searches into LinkedIn and the Gulf boards
        into.addView(title("Search Dubai, the Gulf and LinkedIn", "Opens the app when installed, already signed in"))
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        Jobs.searches(ctx).forEach { s ->
            row.addView(TextView(ctx).apply {
                Theme.style(this, p.text1, 14f, Type.medium); text = s.name; gravity = Gravity.CENTER
                setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0); background = roundBg(p.surface, 20f)
                setOnClickListener { Jobs.open(ctx, s.url, s.pkg, start) }
            }, LinearLayout.LayoutParams(-2, Theme.dpi(40)).apply { rightMargin = Theme.dpi(8) })
        }
        into.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(row) }, LinearLayout.LayoutParams(-1, Theme.dpi(44)))

        val where = when (filter) { "Remote" -> "remote"; "Gulf" -> "gulf"; "With perks" -> "perks"; else -> "all" }
        val list = Jobs.matches(ctx, where)
        val pay = list.maxOfOrNull { maxOf(it.minUsd, it.maxUsd) } ?: 0
        val sub = buildString {
            append("${list.size} matches")
            if (pay > 0) append(" · top pay $${pay / 1000}k")
            if (Jobs.fetchedAt > 0) append(" · " + DateUtils.getRelativeTimeSpanString(Jobs.fetchedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS))
            if (Jobs.loading) append(" · refreshing")
        }
        into.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM; setPadding(Theme.dpi(4), Theme.dpi(20), Theme.dpi(4), Theme.dpi(12))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(ctx).apply { Theme.style(this, p.text1, 22f, Type.semibold); text = if (filter == "Top") "Today's best matches" else filter })
                addView(TextView(ctx).apply { Theme.style(this, p.text3, 13f); text = sub })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(ctx).apply {
                Theme.style(this, p.text1, 14f, Type.medium); text = "Preferences"; gravity = Gravity.CENTER
                setPadding(Theme.dpi(14), 0, Theme.dpi(14), 0); background = roundBg(p.surface, 18f); setOnClickListener { settings() }
            }, LinearLayout.LayoutParams(-2, Theme.dpi(36)))
        })
        when {
            Jobs.loading && Jobs.all.isEmpty() -> into.addView(me.khanamir.lifeos.ui.Skeleton(ctx, 4, withThumb = false))
            Jobs.error != null && Jobs.all.isEmpty() -> {
                into.addView(note(Jobs.error!!))
                into.addView(me.khanamir.lifeos.ui.ProgressButton(ctx, "Try again") { done -> if (Jobs.loading || !me.khanamir.lifeos.feed.News.available(ctx)) done(false) else Jobs.refresh(ctx, true) { done(Jobs.error == null); host.postDelayed({ rerender() }, 1400) } },
                    LinearLayout.LayoutParams(Theme.dpi(160), Theme.dpi(44)).apply { topMargin = Theme.dpi(8) })
            }
            list.isEmpty() -> into.addView(note("Nothing matches yet. Try a lower minimum pay or fewer filters in Preferences."))
        }
        val cap = if (showAll) list.size else 10
        list.take(cap).forEach { j -> into.addView(JobCard(ctx, j, Jobs.statusOf(ctx, j)).apply { setOnClickListener { openJob(j) } }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(12) }) }
        if (!showAll && list.size > cap) into.addView(TextView(ctx).apply {
            Theme.style(this, p.text1, 15f, Type.medium); gravity = Gravity.CENTER; background = roundBg(p.surface, 24f)
            text = "Show ${list.size - cap} more"; setOnClickListener { showAll = true; rerender() }
        }, LinearLayout.LayoutParams(-1, Theme.dpi(48)))
        into.addView(note("Listings from ${Jobs.SOURCES.filterKeys { it in prefs.jobSources }.values.joinToString(", ")}. Perk tags are read from the listing text, so check the details before applying."))
    }

    private fun tracker(into: LinearLayout) {
        val all = Jobs.tracked(ctx)
        if (all.isEmpty()) { into.addView(note("Open a job and mark it Saved or Applied to track it here. Your tracker stays on this phone.")); return }
        Jobs.STATUSES.forEachIndexed { i, st ->
            val l = all.filter { it.status == i }; if (l.isEmpty()) return@forEachIndexed
            into.addView(title("$st · ${l.size}", null))
            l.forEach { t -> into.addView(JobCard(ctx, t.job, t.status, t.note).apply { setOnClickListener { openJob(t.job) } }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(12) }) }
        }
    }

    private fun settings() {
        val s = Sheet(host).title("Job preferences", "Used only on your phone to rank listings")
        s.section("Role for searches")
        s.input("full stack developer", prefs.jobRole) { prefs.jobRole = it.trim(); rerender() }
        s.section("Skills to match (comma separated)")
        s.input("react, laravel, node", prefs.jobKeywords, multiline = true) { prefs.jobKeywords = it; rerender() }
        val pays = listOf(0, 20000, 30000, 40000, 60000, 80000, 100000, 150000)
        s.item("Minimum pay", if (prefs.jobMinSalary == 0) "Any" else "$${prefs.jobMinSalary / 1000}k a year (USD)", keepOpen = true) {
            val c = Sheet(host).title("Minimum pay", "Converted to USD per year")
            pays.forEach { v -> c.item(if (v == 0) "Any" else "$${v / 1000}k", checked = v == prefs.jobMinSalary) { prefs.jobMinSalary = v; rerender() } }
            c.show()
        }
        s.toggle("Hide jobs that don't list pay", { prefs.jobNeedSalary }, { prefs.jobNeedSalary = !prefs.jobNeedSalary })
        s.toggle("Only jobs open to India, worldwide or the Gulf", { prefs.jobOpenToIndia }, { prefs.jobOpenToIndia = !prefs.jobOpenToIndia })
        val sorts = listOf("Best match", "Highest pay", "Newest")
        s.item("Sort", sorts[prefs.jobSort], keepOpen = true) {
            val c = Sheet(host).title("Sort jobs"); sorts.forEachIndexed { i, n -> c.item(n, checked = i == prefs.jobSort) { prefs.jobSort = i; rerender() } }; c.show()
        }
        s.section("Prefer")
        s.toggle("Remote", { "remote" in prefs.jobWhere }, { prefs.jobWhere = flip(prefs.jobWhere, "remote") })
        s.toggle("Dubai and the Gulf", { "gulf" in prefs.jobWhere }, { prefs.jobWhere = flip(prefs.jobWhere, "gulf") })
        s.section("Perks that matter to you")
        Jobs.PERKS.forEach { k -> s.toggle(k, { k in prefs.jobPerks }, { prefs.jobPerks = flip(prefs.jobPerks, k) }) }
        s.section("Daily alert")
        s.toggle("Notify me about new matching jobs", { prefs.jobAlerts }, {
            prefs.jobAlerts = !prefs.jobAlerts
            if (prefs.jobAlerts && !JobAlerts.canNotify(ctx)) (ctx as? android.app.Activity)?.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 61)
            me.khanamir.lifeos.widgets.Utility.scheduleAlerts(ctx)
        })
        val hours = listOf(7, 9, 12, 18, 21)
        s.item("Alert time", "From ${hours.firstOrNull { it == prefs.jobAlertHour }?.let { h -> if (h < 12) "$h AM" else if (h == 12) "12 PM" else "${h - 12} PM" } ?: "${prefs.jobAlertHour}:00"}, once a day", keepOpen = true) {
            val c = Sheet(host).title("Alert time", "Android may deliver it up to a few hours later to save battery")
            hours.forEach { h -> c.item(if (h < 12) "$h AM" else if (h == 12) "12 PM" else "${h - 12} PM", checked = h == prefs.jobAlertHour) { prefs.jobAlertHour = h } }
            c.show()
        }
        s.item("Send a test alert now", "Uses today's top matches", keepOpen = true) {
            if (!JobAlerts.canNotify(ctx)) { (ctx as? android.app.Activity)?.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 61); return@item }
            me.khanamir.lifeos.ui.Snack.show(host, "Checking job boards…")
            me.khanamir.lifeos.feed.Net.async({ JobAlerts.run(ctx, force = true) }) { n -> me.khanamir.lifeos.ui.Snack.show(host, if ((n ?: 0) > 0) "Sent: $n jobs" else "No matching jobs right now") }
        }
        s.section("Job boards")
        Jobs.SOURCES.forEach { (k, n) -> s.toggle(n, { k in prefs.jobSources }, { prefs.jobSources = flip(prefs.jobSources, k) }) }
        s.onDismiss { rerender() }.button("Done", primary = true) { Sheet.back(host) }.show()
    }
    private fun flip(set: Set<String>, k: String) = if (k in set) set - k else set + k

    private fun title(t: String, sub: String?) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(4), Theme.dpi(16), Theme.dpi(4), Theme.dpi(10))
        addView(TextView(ctx).apply { Theme.style(this, p.text1, 17f, Type.semibold); text = t })
        sub?.let { addView(TextView(ctx).apply { Theme.style(this, p.text3, 13f); text = it }) }
    }
    private fun note(t: String) = TextView(ctx).apply { Theme.style(this, p.text3, 14f); text = t; setPadding(Theme.dpi(4), Theme.dpi(16), Theme.dpi(4), Theme.dpi(8)); setLineSpacing(Theme.dp(2), 1f) }

    companion object {
        fun chips(ctx: Context, names: List<String>, sel: String, pick: (String) -> Unit): View {
            val p = Theme.p
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            names.forEach { n -> val on = n == sel
                row.addView(TextView(ctx).apply {
                    Theme.style(this, if (on) p.onAccent else p.text1, 15f, Type.medium); text = n; gravity = Gravity.CENTER
                    setPadding(Theme.dpi(18), 0, Theme.dpi(18), 0); background = roundBg(if (on) p.accent else p.surface, 22f); setOnClickListener { pick(n) }
                }, LinearLayout.LayoutParams(-2, Theme.dpi(42)).apply { rightMargin = Theme.dpi(8) })
            }
            return HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(row) }
        }
        fun perkChips(ctx: Context, perks: List<String>, size: Float = 12f): View {
            val p = Theme.p
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            perks.forEach { k -> row.addView(TextView(ctx).apply {
                Theme.style(this, p.accent, size, Type.medium); text = k; gravity = Gravity.CENTER
                setPadding(Theme.dpi(10), 0, Theme.dpi(10), 0); background = roundBg(p.accentSoft, 12f)
            }, LinearLayout.LayoutParams(-2, Theme.dpi(26)).apply { rightMargin = Theme.dpi(6) }) }
            return HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(row) }
        }
    }
    private fun chips(names: List<String>, sel: String, pick: (String) -> Unit) = chips(ctx, names, sel, pick)
}

/** Logo or initials on a tinted square. */
class CompanyMark(ctx: Context, private val j: Job) : FrameLayout(ctx) {
    init {
        val img = NetImage(ctx, 12f).apply {
            fallback = { c, r ->
                val p = Theme.p
                c.drawRoundRect(r, Theme.dp(12), Theme.dp(12), Theme.fill(p.surface2))
                val t = Theme.text(p.text1, 16f, Type.semibold).apply { textAlign = android.graphics.Paint.Align.CENTER }
                val f = t.fontMetrics; c.drawText(j.company.take(1).uppercase().ifBlank { "?" }, r.centerX(), r.centerY() - (f.ascent + f.descent) / 2, t)
            }
        }
        addView(img, LayoutParams(-1, -1)); img.post { img.load(j.logo) }
    }
}

class JobCard(ctx: Context, j: Job, status: Int, note: String = "") : LinearLayout(ctx) {
    private val p = Theme.p
    init {
        orientation = VERTICAL; background = roundBg(p.surface, 24f); setPadding(Theme.dpi(16), Theme.dpi(14), Theme.dpi(16), Theme.dpi(14)); isClickable = true
        val top = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(CompanyMark(ctx, j), LayoutParams(Theme.dpi(44), Theme.dpi(44)))
        val names = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(Theme.dpi(12), 0, 0, 0) }
        names.addView(TextView(ctx).apply { Theme.style(this, p.text1, 16f, Type.semibold); text = j.title; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
        names.addView(TextView(ctx).apply { Theme.style(this, p.text2, 14f); text = listOf(j.company, j.location.take(48)).filter { it.isNotBlank() }.joinToString(" · "); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        top.addView(names, LayoutParams(0, -2, 1f))
        addView(top)
        val meta = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, Theme.dpi(12), 0, 0) }
        val pay = j.salaryLabel()
        if (pay.isNotEmpty()) meta.addView(TextView(ctx).apply {
            Theme.style(this, p.text1, 14f, Type.semibold); text = pay; gravity = Gravity.CENTER
            setPadding(Theme.dpi(10), 0, Theme.dpi(10), 0); background = roundBg(p.surface2, 12f)
        }, LayoutParams(-2, Theme.dpi(28)).apply { rightMargin = Theme.dpi(8) })
        if (j.remote) meta.addView(TextView(ctx).apply { Theme.style(this, p.text2, 13f); text = "Remote"; setPadding(0, 0, Theme.dpi(10), 0) })
        if (status >= 0) meta.addView(TextView(ctx).apply {
            Theme.style(this, p.onAccent, 12f, Type.medium); text = Jobs.STATUSES[status]; gravity = Gravity.CENTER
            setPadding(Theme.dpi(10), 0, Theme.dpi(10), 0); background = roundBg(p.accent, 12f)
        }, LayoutParams(-2, Theme.dpi(26)).apply { rightMargin = Theme.dpi(8) })
        meta.addView(View(ctx), LayoutParams(0, 1, 1f))
        meta.addView(TextView(ctx).apply {
            Theme.style(this, p.text3, 12f)
            text = j.source + if (j.time > 0) " · " + DateUtils.getRelativeTimeSpanString(j.time, System.currentTimeMillis(), DateUtils.HOUR_IN_MILLIS) else ""
        })
        addView(meta)
        if (j.perks.isNotEmpty()) addView(JobsTab.perkChips(ctx, j.perks), LayoutParams(-1, Theme.dpi(26)).apply { topMargin = Theme.dpi(10) })
        if (note.isNotBlank()) addView(TextView(ctx).apply { Theme.style(this, p.text2, 13f); text = note; maxLines = 2; setPadding(0, Theme.dpi(8), 0, 0) })
    }
    override fun setPressed(pr: Boolean) { super.setPressed(pr); animate().scaleX(if (pr) 0.985f else 1f).scaleY(if (pr) 0.985f else 1f).setDuration(Theme.FAST).start() }
}

/** Full job, read in the app: pay, perks, tracker, notes and the description. Applying opens the listing's own page. */
@SuppressLint("ViewConstructor")
class JobView(ctx: Context, private val j: Job, private val start: (Intent) -> Unit, private val onClose: () -> Unit) : FrameLayout(ctx) {
    private val p = Theme.p
    private val col = LinearLayout(ctx)
    private val bar = LinearLayout(ctx)
    private val statusRow = LinearLayout(ctx)
    private val noteView = TextView(ctx)

    init {
        setBackgroundColor(p.bg); isClickable = true
        col.orientation = LinearLayout.VERTICAL; col.setPadding(Theme.dpi(20), Theme.dpi(72), Theme.dpi(20), Theme.dpi(48))
        col.addView(CompanyMark(ctx, j), LinearLayout.LayoutParams(Theme.dpi(64), Theme.dpi(64)))
        col.addView(TextView(ctx).apply { Theme.style(this, p.text1, 26f, Type.semibold); text = j.title; setPadding(0, Theme.dpi(16), 0, Theme.dpi(6)); setLineSpacing(Theme.dp(3), 1f) })
        col.addView(TextView(ctx).apply { Theme.style(this, p.text2, 15f); text = listOf(j.company, j.location, if (j.remote) "Remote" else "").filter { it.isNotBlank() }.distinct().joinToString(" · ") })
        val facts = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, Theme.dpi(16), 0, 0) }
        fun fact(label: String, value: String) = facts.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; background = roundBg(p.surface, 18f); setPadding(Theme.dpi(14), Theme.dpi(10), Theme.dpi(14), Theme.dpi(10))
            addView(TextView(ctx).apply { Theme.style(this, p.text3, 12f); text = label })
            addView(TextView(ctx).apply { Theme.style(this, p.text1, 16f, Type.semibold); text = value })
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = Theme.dpi(8) })
        fact("Pay (USD/yr)", j.salaryLabel().ifBlank { j.salaryText.ifBlank { "Not listed" } })
        fact("Posted", if (j.time > 0) DateUtils.getRelativeTimeSpanString(j.time, System.currentTimeMillis(), DateUtils.HOUR_IN_MILLIS).toString() else "—")
        col.addView(facts)
        if (j.perks.isNotEmpty()) {
            col.addView(TextView(ctx).apply { Theme.style(this, p.text3, 13f); text = "Mentioned in the listing"; setPadding(0, Theme.dpi(16), 0, Theme.dpi(6)) })
            col.addView(JobsTab.perkChips(ctx, j.perks, 13f), LinearLayout.LayoutParams(-1, Theme.dpi(28)))
        }
        // Primary actions
        val acts = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, Theme.dpi(20), 0, 0) }
        acts.addView(TextView(ctx).apply {
            Theme.style(this, p.onAccent, 16f, Type.semibold); text = "Apply"; gravity = Gravity.CENTER; background = roundBg(p.accent, 26f)
            setOnClickListener { if (Jobs.statusOf(context, j) < 1) { Jobs.setStatus(context, j, 1); buildStatus() }; Jobs.open(context, j.applyUrl, null, start) }
        }, LinearLayout.LayoutParams(0, Theme.dpi(52), 1f).apply { rightMargin = Theme.dpi(8) })
        acts.addView(TextView(ctx).apply {
            Theme.style(this, p.text1, 16f, Type.medium); text = "On LinkedIn"; gravity = Gravity.CENTER; background = roundBg(p.surface, 26f)
            setOnClickListener { Jobs.open(context, Jobs.linkedInFor(j), "com.linkedin.android", start) }
        }, LinearLayout.LayoutParams(0, Theme.dpi(52), 1f))
        col.addView(acts)
        col.addView(TextView(ctx).apply { Theme.style(this, p.text3, 12f); text = "Apply marks it Applied in your tracker. You can change that below."; setPadding(0, Theme.dpi(8), 0, 0) })
        // Tracker
        col.addView(TextView(ctx).apply { Theme.style(this, p.text1, 17f, Type.semibold); text = "Tracker"; setPadding(0, Theme.dpi(24), 0, Theme.dpi(10)) })
        col.addView(statusRow, LinearLayout.LayoutParams(-1, Theme.dpi(44)))
        Theme.style(noteView, p.text2, 15f); noteView.background = roundBg(p.surface, 18f); noteView.setPadding(Theme.dpi(16), Theme.dpi(12), Theme.dpi(16), Theme.dpi(12))
        noteView.setOnClickListener {
            Sheet(this).title("Note", "Recruiter, follow-up date, what to prepare").input("Add a note", Jobs.noteOf(context, j), multiline = true) { Jobs.setNote(context, j, it); buildStatus() }.show()
        }
        col.addView(noteView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(10) })
        buildStatus()
        // Description
        col.addView(View(ctx).apply { setBackgroundColor(p.outline) }, LinearLayout.LayoutParams(-1, Theme.dpi(1)).apply { topMargin = Theme.dpi(24); bottomMargin = Theme.dpi(20) })
        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        HtmlRender.render(ctx, body, j.html.ifBlank { "<p>No description in this listing. Use Apply to see the original.</p>" }, j.url, Prefs.get(ctx).readerSize.toFloat()) { u ->
            Jobs.open(context, u, null, start) }
        col.addView(body)
        addView(ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(col) }, LayoutParams(-1, -1))

        bar.orientation = LinearLayout.HORIZONTAL; bar.gravity = Gravity.CENTER_VERTICAL; bar.setPadding(Theme.dpi(12), 0, Theme.dpi(12), 0)
        bar.addView(round(Glyphs.BACK) { close() })
        bar.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(round(Glyphs.SHARE) { start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${j.title} at ${j.company}\n${j.url}"), null)) })
        addView(bar, LayoutParams(-1, Theme.dpi(64), Gravity.TOP))
    }

    private val swipe = me.khanamir.lifeos.ui.SwipeBack(this, +1, { close() })
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean = swipe.dispatch(e) { super.dispatchTouchEvent(it) }

    fun setInsets(top: Int, bottom: Int) {
        (bar.layoutParams as LayoutParams).topMargin = top; bar.requestLayout()
        col.setPadding(Theme.dpi(20), top + Theme.dpi(72), Theme.dpi(20), bottom + Theme.dpi(48))
    }

    private fun buildStatus() {
        statusRow.removeAllViews()
        val cur = Jobs.statusOf(context, j)
        statusRow.addView(JobsTab.chips(context, Jobs.STATUSES, if (cur >= 0) Jobs.STATUSES[cur] else "") { n ->
            val i = Jobs.STATUSES.indexOf(n); Jobs.setStatus(context, j, if (i == cur) -1 else i); buildStatus()
            Snack.show(this, if (i == cur) "Removed from tracker" else "Marked $n")
        }, LinearLayout.LayoutParams(-1, -1))
        val n = Jobs.noteOf(context, j)
        noteView.text = n.ifBlank { "Add a note" }; noteView.setTextColor(if (n.isBlank()) p.text3 else p.text1)
    }

    private fun round(g: String, act: () -> Unit): View = object : View(context) {
        init { isClickable = true; setOnClickListener { act() } }
        override fun onDraw(c: Canvas) {
            c.drawCircle(width / 2f, height / 2f, Theme.dp(21), Theme.fill(Theme.withAlpha(p.surface, 0.94f)))
            Glyphs.draw(c, g, width / 2f, height / 2f, Theme.dp(20), p.text1)
        }
    }.also { it.layoutParams = LinearLayout.LayoutParams(Theme.dpi(48), Theme.dpi(48)) }

    fun close() {
        animate().translationX(width.toFloat()).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).withEndAction { (parent as? ViewGroup)?.removeView(this); onClose() }.start()
    }
}

package me.khanamir.lifeos.feed

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.Html
import me.khanamir.lifeos.data.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale
import java.util.concurrent.Executors

class Job(
    val source: String, val id: String, val title: String, val company: String, val logo: String?, val url: String, val applyUrl: String,
    val location: String, val remote: Boolean, val minUsd: Int, val maxUsd: Int, val salaryText: String, val tags: List<String>,
    val time: Long, val html: String
) {
    val key get() = "$source:$id"
    val perks: List<String> by lazy { Jobs.perks(html + " " + title + " " + tags.joinToString(" ")) }
    var score = 0.0
    fun json(): JSONObject = JSONObject().put("s", source).put("id", id).put("t", title).put("c", company).put("l", logo ?: "").put("u", url).put("a", applyUrl)
        .put("loc", location).put("r", remote).put("mn", minUsd).put("mx", maxUsd).put("st", salaryText).put("g", JSONArray(tags)).put("ts", time).put("h", html)
    companion object {
        fun from(o: JSONObject): Job { val g = o.optJSONArray("g") ?: JSONArray()
            return Job(o.getString("s"), o.getString("id"), o.getString("t"), o.optString("c"), o.optString("l").ifBlank { null }, o.getString("u"), o.optString("a").ifBlank { o.getString("u") },
                o.optString("loc"), o.optBoolean("r"), o.optInt("mn"), o.optInt("mx"), o.optString("st"), List(g.length()) { g.getString(it) }, o.optLong("ts"), o.optString("h")) }
    }
    fun salaryLabel(): String = when {
        minUsd > 0 && maxUsd > minUsd -> "${k(minUsd)}–${k(maxUsd)}"
        minUsd > 0 || maxUsd > 0 -> k(maxOf(minUsd, maxUsd))
        else -> ""
    }
    private fun k(v: Int) = "$" + if (v >= 1000) "${v / 1000}k" else "$v"
}

/**
 * Real job listings from free public job-board APIs. No account, no keys, no tracking.
 * Ranking, salary conversion and perk detection all happen on the phone.
 */
object Jobs {
    val HOSTS = setOf("remotive.com", "remoteok.com", "jobicy.com", "himalayas.app", "www.arbeitnow.com", "hn.algolia.com")
    val SOURCES = linkedMapOf("remotive" to "Remotive", "remoteok" to "RemoteOK", "jobicy" to "Jobicy", "himalayas" to "Himalayas", "arbeitnow" to "Arbeitnow", "hnhiring" to "HN Who's hiring")
    val PERKS = listOf("Housing", "Food", "Visa", "Flights", "Relocation", "Tax-free", "Health", "Equity")
    val STATUSES = listOf("Saved", "Applied", "Interview", "Offer", "Closed")

    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile var all: List<Job> = emptyList(); private set
    @Volatile var fetchedAt = 0L; private set
    @Volatile var loading = false; private set
    @Volatile var error: String? = null; private set

    private fun cache(ctx: Context) = File(ctx.filesDir, "jobs.json")
    fun loadCache(ctx: Context) {
        if (all.isNotEmpty()) return
        try { val o = JSONObject(cache(ctx).readText()); val a = o.getJSONArray("j"); all = List(a.length()) { Job.from(a.getJSONObject(it)) }; fetchedAt = o.optLong("at") } catch (_: Exception) {}
    }

    fun refresh(ctx: Context, force: Boolean, done: () -> Unit) {
        if (!News.available(ctx) || loading) return
        if (!force && all.isNotEmpty() && System.currentTimeMillis() - fetchedAt < 3 * 3600_000L) return
        loading = true; error = null
        exec.execute {
            val (dedup, fails) = fetchAll(ctx)
            main.post {
                loading = false
                if (dedup.isNotEmpty()) {
                    all = dedup; fetchedAt = System.currentTimeMillis()
                    try { cache(ctx).writeText(JSONObject().put("at", fetchedAt).put("j", JSONArray(dedup.map { it.json() })).toString()) } catch (_: Exception) {}
                }
                error = if (dedup.isEmpty() && fails > 0) "Couldn't reach the job boards. Check your connection." else null
                done()
            }
        }
    }

    /** Every enabled board, de-duplicated. Blocking; returns the jobs and how many boards failed. */
    private fun fetchAll(ctx: Context): Pair<List<Job>, Int> {
        val on = Prefs.get(ctx).jobSources
        val out = ArrayList<Job>(); var fails = 0
        fun run(k: String, f: () -> List<Job>) { if (k in on) try { out.addAll(f()) } catch (e: Exception) { fails++ } }
        run("remotive") { remotive() }; run("remoteok") { remoteok() }; run("jobicy") { jobicy() }
        run("himalayas") { himalayas() }; run("arbeitnow") { arbeitnow() }; run("hnhiring") { hnHiring() }
        return out.distinctBy { (it.title.lowercase().take(40) + "|" + it.company.lowercase()).replace(Regex("\\s+"), " ") } to fails
    }

    /** For the background alert job: fetch now (unless fresh in the last hour) and keep the cache, off the main thread. */
    fun refreshBlocking(ctx: Context): Boolean {
        if (!News.available(ctx)) return false
        loadCache(ctx)
        if (all.isNotEmpty() && System.currentTimeMillis() - fetchedAt < 3600_000L) return true
        if (loading) return all.isNotEmpty()
        val (jobs, _) = fetchAll(ctx)
        if (jobs.isEmpty()) return all.isNotEmpty()
        all = jobs; fetchedAt = System.currentTimeMillis()
        try { cache(ctx).writeText(JSONObject().put("at", fetchedAt).put("j", JSONArray(jobs.map { it.json() })).toString()) } catch (_: Exception) {}
        return true
    }

    // Matching ---------------------------------------------------------------------------

    private val openToYou = Regex("(?i)worldwide|anywhere|global|india|asia|apac|emea|remote\\s*$|^remote|international|uae|dubai|gulf|middle east|gcc")
    private val gulf = Regex("(?i)dubai|abu dhabi|uae|united arab emirates|qatar|doha|saudi|riyadh|jeddah|kuwait|bahrain|oman|muscat|gcc|middle east")

    fun isGulf(j: Job) = gulf.containsMatchIn(j.location) || gulf.containsMatchIn(j.title)
    fun openToIndia(j: Job): Boolean = j.location.isBlank() || openToYou.containsMatchIn(j.location)

    /** Filtered and ranked by your keywords, pay, perks and freshness. */
    fun matches(ctx: Context, where: String = "all"): List<Job> {
        val p = Prefs.get(ctx)
        val kws = p.jobKeywords.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val wantPerks = p.jobPerks
        val now = System.currentTimeMillis()
        return all.asSequence()
            .filter { now - it.time < 45L * 86_400_000L || it.time == 0L }
            .filter { !p.jobOpenToIndia || openToIndia(it) || isGulf(it) }
            .filter { j -> val top = maxOf(j.minUsd, j.maxUsd); if (top == 0) !p.jobNeedSalary else top >= p.jobMinSalary }
            .filter { when (where) { "remote" -> it.remote; "gulf" -> isGulf(it); "perks" -> it.perks.any { k -> k in wantPerks }; else -> true } }
            .onEach { j ->
                val t = j.title.lowercase(); val tg = j.tags.joinToString(" ").lowercase(); val body = plain(j.html).lowercase()
                var s = 0.0
                kws.forEach { k -> if (t.contains(k)) s += 4; if (tg.contains(k)) s += 2; if (body.contains(k)) s += 0.5 }
                if (Regex("(?i)senior|lead|staff|principal|architect").containsMatchIn(j.title)) s += 1.5
                val pay = maxOf(j.minUsd, j.maxUsd); if (pay > 0) s += (pay / 40_000.0).coerceAtMost(5.0)
                s += j.perks.count { it in wantPerks } * 1.5
                if (isGulf(j)) s += if ("gulf" in p.jobWhere) 2.0 else 0.0
                if (j.remote && "remote" in p.jobWhere) s += 1.0
                val days = (now - j.time) / 86_400_000.0; s += (3 - days / 5).coerceIn(0.0, 3.0)
                j.score = s
            }
            .filter { kws.isEmpty() || it.score >= 4 }
            .sortedWith(when (p.jobSort) { 1 -> compareByDescending { maxOf(it.minUsd, it.maxUsd) }; 2 -> compareByDescending { it.time }; else -> compareByDescending { it.score } })
            .toList()
    }

    fun plain(html: String) = Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT).toString()

    /** Perks the listing mentions. Heuristic, from the text alone, so always check the listing. */
    fun perks(text: String): List<String> {
        val t = plain(text).lowercase()
        val out = ArrayList<String>()
        if (Regex("accommodation|housing (is )?provided|housing allowance|free housing|furnished|lodging|room and board|staff housing").containsMatchIn(t)) out.add("Housing")
        if (Regex("meals? (are )?(provided|included)|free (meals|food|lunch)|food allowance|meal allowance|catered|lunch provided|board and lodging").containsMatchIn(t)) out.add("Food")
        if (Regex("visa sponsorship|sponsor(ship)? (your |a |the )?visa|work visa|employment visa|visa (is )?provided|visa support").containsMatchIn(t)) out.add("Visa")
        if (Regex("air ?ticket|flight ticket|annual ticket|airfare|return ticket|flights? (are )?(paid|covered|provided)").containsMatchIn(t)) out.add("Flights")
        if (Regex("relocation (package|support|assistance|bonus|allowance)|we (will )?relocate|relocation provided").containsMatchIn(t)) out.add("Relocation")
        if (Regex("tax[- ]free").containsMatchIn(t)) out.add("Tax-free")
        if (Regex("health insurance|medical insurance|medical cover").containsMatchIn(t)) out.add("Health")
        if (Regex("equity|stock options|esop").containsMatchIn(t)) out.add("Equity")
        return out
    }

    // Salary ------------------------------------------------------------------------------

    fun usd(v: Double, cur: String?): Int = Salary.usd(v, cur)
    fun parseSalary(text: String): Pair<Int, Int>? = Salary.parse(text)

    // Sources -----------------------------------------------------------------------------

    private fun get(url: String, max: Int = 14_000_000): String {
        require(java.net.URL(url).host in HOSTS) { "host not allowed" }
        return String(Net.get(url, maxBytes = max))
    }
    private fun iso(s: String?): Long = try { Instant.parse(s).toEpochMilli() } catch (e: Exception) {
        try { OffsetDateTime.parse(s).toInstant().toEpochMilli() } catch (e2: Exception) {
            try { LocalDateTime.parse(s?.replace(" ", "T")).toInstant(ZoneOffset.UTC).toEpochMilli() } catch (e3: Exception) { 0L } } }
    private fun arr(o: JSONObject, k: String): List<String> = when (val v = o.opt(k)) { is JSONArray -> List(v.length()) { v.optString(it) }; is String -> v.split(",").map { it.trim() }.filter { it.isNotEmpty() }; else -> emptyList() }
    private fun https(s: String?) = s?.takeIf { it.startsWith("https://") }

    private fun remotive(): List<Job> {
        val a = JSONObject(get("https://remotive.com/api/remote-jobs?category=software-dev&limit=150")).getJSONArray("jobs")
        return List(a.length()) { i -> val o = a.getJSONObject(i)
            val sal = o.optString("salary"); val s = parseSalary(sal)
            Job("Remotive", o.optString("id"), o.optString("title"), o.optString("company_name"), https(o.optString("company_logo")), o.optString("url"), o.optString("url"),
                o.optString("candidate_required_location"), true, s?.first ?: 0, s?.second ?: 0, sal, arr(o, "tags").take(6), iso(o.optString("publication_date")), o.optString("description"))
        }
    }

    private fun remoteok(): List<Job> {
        val a = JSONArray(get("https://remoteok.com/api"))
        val out = ArrayList<Job>()
        for (i in 0 until a.length()) { val o = a.getJSONObject(i); if (!o.has("position")) continue
            val mn = o.optInt("salary_min"); val mx = o.optInt("salary_max")
            out.add(Job("RemoteOK", o.optString("id"), o.optString("position"), o.optString("company"), https(o.optString("company_logo").ifBlank { o.optString("logo") }),
                o.optString("url"), https(o.optString("apply_url")) ?: o.optString("url"), o.optString("location").ifBlank { "Remote" }, true, mn, mx, "",
                arr(o, "tags").take(6), o.optLong("epoch") * 1000, o.optString("description")))
        }
        return out
    }

    private fun jobicy(): List<Job> {
        val a = JSONObject(get("https://jobicy.com/api/v2/remote-jobs?count=80&industry=dev")).getJSONArray("jobs")
        return List(a.length()) { i -> val o = a.getJSONObject(i)
            val cur = o.optString("salaryCurrency", "USD")
            val mn = if (o.has("annualSalaryMin")) usd(o.optDouble("annualSalaryMin", 0.0), cur) else 0
            val mx = if (o.has("annualSalaryMax")) usd(o.optDouble("annualSalaryMax", 0.0), cur) else 0
            Job("Jobicy", o.optString("id"), Html.fromHtml(o.optString("jobTitle"), 0).toString(), o.optString("companyName"), https(o.optString("companyLogo")), o.optString("url"), o.optString("url"),
                o.optString("jobGeo"), true, mn, mx, "", (arr(o, "jobIndustry") + arr(o, "jobLevel")).take(5), iso(o.optString("pubDate")), o.optString("jobDescription"))
        }
    }

    private fun himalayas(): List<Job> {
        val a = JSONObject(get("https://himalayas.app/jobs/api?limit=100")).getJSONArray("jobs")
        return List(a.length()) { i -> val o = a.getJSONObject(i)
            val cur = o.optString("currency", "USD").ifBlank { "USD" }
            val loc = arr(o, "locationRestrictions").joinToString(", ").ifBlank { "Worldwide" }
            val ts = o.optLong("pubDate").let { if (it in 1..9_999_999_999) it * 1000 else it }
            val link = o.optString("applicationLink").ifBlank { o.optString("guid") }
            Job("Himalayas", o.optString("guid").ifBlank { o.optString("title") + i }, o.optString("title"), o.optString("companyName"), https(o.optString("companyLogo")),
                o.optString("guid").ifBlank { link }, link, loc, true, usd(o.optDouble("minSalary", 0.0), cur), usd(o.optDouble("maxSalary", 0.0), cur), "",
                (arr(o, "categories") + arr(o, "seniority")).take(5), ts, o.optString("description").ifBlank { o.optString("excerpt") })
        }
    }

    private fun arbeitnow(): List<Job> {
        val a = JSONObject(get("https://www.arbeitnow.com/api/job-board-api")).getJSONArray("data")
        return List(a.length()) { i -> val o = a.getJSONObject(i)
            val d = o.optString("description"); val s = parseSalary(plain(d).take(3000).let { Regex("(?i).{0,40}(salary|gehalt|€|eur).{0,60}").find(it)?.value ?: "" })
            Job("Arbeitnow", o.optString("slug"), o.optString("title"), o.optString("company_name"), null, o.optString("url"), o.optString("url"),
                o.optString("location"), o.optBoolean("remote"), s?.first ?: 0, s?.second ?: 0, "", (arr(o, "tags") + arr(o, "job_types")).take(5), o.optLong("created_at") * 1000, d)
        }
    }

    /** The monthly "Ask HN: Who is hiring?" thread: one job per top-level comment. */
    private fun hnHiring(): List<Job> {
        val hits = JSONObject(get("https://hn.algolia.com/api/v1/search_by_date?tags=story,author_whoishiring&hitsPerPage=5")).getJSONArray("hits")
        var id = ""
        for (i in 0 until hits.length()) { val h = hits.getJSONObject(i); if (h.optString("title").contains("Who is hiring", true)) { id = h.optString("objectID"); break } }
        if (id.isEmpty()) return emptyList()
        val kids = JSONObject(get("https://hn.algolia.com/api/v1/items/$id", 30_000_000)).optJSONArray("children") ?: return emptyList()
        val out = ArrayList<Job>()
        for (i in 0 until kids.length()) { val c = kids.getJSONObject(i); val html = c.optString("text"); if (html.isBlank() || html == "null") continue
            val first = plain(html.substringBefore("<p>")).trim().replace(Regex("\\s+"), " ")
            if (!first.contains("|")) continue
            val parts = first.split("|").map { it.trim() }
            val company = parts.first().take(60)
            val role = parts.drop(1).firstOrNull { Regex("(?i)engineer|developer|dev|stack|frontend|backend|lead|architect|cto|programmer").containsMatchIn(it) } ?: parts.getOrElse(1) { "" }
            val loc = parts.drop(1).filter { Regex("(?i)remote|onsite|on-site|hybrid|[A-Z][a-z]+,? ?[A-Z]{2}|london|berlin|nyc|san francisco|dubai|india|europe|us").containsMatchIn(it) && it != role }.joinToString(", ")
            val s = parseSalary(parts.firstOrNull { Regex("[$€£]|\\d+k").containsMatchIn(it) } ?: "")
            out.add(Job("HN Who's hiring", c.optString("id"), role.ifBlank { company }, company, null, "https://news.ycombinator.com/item?id=${c.optString("id")}",
                "https://news.ycombinator.com/item?id=${c.optString("id")}", loc, first.contains("remote", true), s?.first ?: 0, s?.second ?: 0, "",
                emptyList(), c.optLong("created_at_i") * 1000, html))
        }
        return out
    }

    // Searches that open other apps -------------------------------------------------------

    class Search(val name: String, val url: String, val pkg: String?)

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun slug(s: String) = s.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "-").trim('-')

    /** One-tap searches with your role and place filled in. They open the site's app when it's installed, where you're already signed in. */
    fun searches(ctx: Context): List<Search> {
        val p = Prefs.get(ctx)
        val role = p.jobRole.ifBlank { "full stack developer" }
        return listOf(
            Search("LinkedIn · Dubai", "https://www.linkedin.com/jobs/search/?keywords=${enc(role)}&location=${enc("Dubai, United Arab Emirates")}&f_TPR=r604800&sortBy=DD", "com.linkedin.android"),
            Search("LinkedIn · Remote", "https://www.linkedin.com/jobs/search/?keywords=${enc(role)}&f_WT=2&f_TPR=r604800&sortBy=DD", "com.linkedin.android"),
            Search("LinkedIn · Gulf", "https://www.linkedin.com/jobs/search/?keywords=${enc(role)}&location=${enc("Middle East")}&f_TPR=r604800", "com.linkedin.android"),
            Search("Naukrigulf", "https://www.naukrigulf.com/${slug(role)}-jobs-in-dubai", "com.naukrigulf.app"),
            Search("Bayt UAE", "https://www.bayt.com/en/uae/jobs/${slug(role)}-jobs/", "com.bayt"),
            Search("Indeed UAE", "https://ae.indeed.com/jobs?q=${enc(role)}&l=Dubai&fromage=7", "com.indeed.android.jobsearch"),
            Search("GulfTalent", "https://www.gulftalent.com/jobs/search?keywords=${enc(role)}", null),
            Search("Naukri · Remote", "https://www.naukri.com/${slug(role)}-jobs?wfhType=2", "naukriApp.appModules.login"),
        )
    }

    fun linkedInFor(j: Job) = "https://www.linkedin.com/jobs/search/?keywords=${enc(j.title + " " + j.company)}"

    /** Open a link in its own app when installed (LinkedIn, Indeed, Bayt…), else the browser. */
    fun open(ctx: Context, url: String, pkg: String?, start: (Intent) -> Unit) {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (pkg != null && try { ctx.packageManager.getPackageInfo(pkg, 0); true } catch (e: Exception) { false }) {
            val inApp = Intent(i).setPackage(pkg)
            if (inApp.resolveActivity(ctx.packageManager) != null) { start(inApp); return }
        }
        start(i)
    }

    // Tracker -----------------------------------------------------------------------------

    class Tracked(val job: Job, var status: Int, var note: String, var updated: Long)
    private fun trackFile(ctx: Context) = File(ctx.filesDir, "jobs_tracked.json")
    fun tracked(ctx: Context): MutableList<Tracked> = try {
        val a = JSONArray(trackFile(ctx).readText())
        MutableList(a.length()) { val o = a.getJSONObject(it); Tracked(Job.from(o.getJSONObject("j")), o.optInt("st"), o.optString("n"), o.optLong("u")) }
    } catch (e: Exception) { mutableListOf() }
    private fun saveTracked(ctx: Context, l: List<Tracked>) = trackFile(ctx).writeText(JSONArray(l.map { JSONObject().put("j", it.job.json()).put("st", it.status).put("n", it.note).put("u", it.updated) }).toString())
    fun statusOf(ctx: Context, j: Job): Int = tracked(ctx).firstOrNull { it.job.key == j.key }?.status ?: -1
    fun noteOf(ctx: Context, j: Job): String = tracked(ctx).firstOrNull { it.job.key == j.key }?.note ?: ""
    fun setStatus(ctx: Context, j: Job, status: Int) {
        val l = tracked(ctx); val t = l.firstOrNull { it.job.key == j.key }
        if (status < 0) l.removeAll { it.job.key == j.key }
        else if (t == null) l.add(0, Tracked(j, status, "", System.currentTimeMillis())) else { t.status = status; t.updated = System.currentTimeMillis() }
        saveTracked(ctx, l)
    }
    fun setNote(ctx: Context, j: Job, note: String) {
        val l = tracked(ctx); val t = l.firstOrNull { it.job.key == j.key } ?: Tracked(j, 0, "", System.currentTimeMillis()).also { l.add(0, it) }
        t.note = note; t.updated = System.currentTimeMillis(); saveTracked(ctx, l)
    }
}


/** Reads pay out of free text and converts it to USD per year. Pure Kotlin, unit-tested. */
object Salary {
    private val toUsd = mapOf("USD" to 1.0, "EUR" to 1.08, "GBP" to 1.27, "CAD" to 0.73, "AUD" to 0.66, "AED" to 0.272, "SAR" to 0.267, "QAR" to 0.275, "INR" to 0.012, "CHF" to 1.13, "SGD" to 0.74, "PLN" to 0.25, "SEK" to 0.095, "NZD" to 0.6)
    fun usd(v: Double, cur: String?): Int = (v * (toUsd[(cur ?: "USD").uppercase()] ?: 1.0)).toInt()

    /** Reads pay out of free text like "$120k – $150k", "€70,000/yr", "AED 25,000 per month", "$60/hr". Returns USD per year. */
    fun parse(text: String): Pair<Int, Int>? {
        val t = text.replace(",", "").replace(" ", " ")
        val cur = when {
            t.contains("€") || Regex("(?i)\\beur\\b").containsMatchIn(t) -> "EUR"; t.contains("£") || Regex("(?i)\\bgbp\\b").containsMatchIn(t) -> "GBP"
            Regex("(?i)\\baed\\b|dirham").containsMatchIn(t) -> "AED"; Regex("(?i)\\bsar\\b").containsMatchIn(t) -> "SAR"; Regex("(?i)\\bqar\\b").containsMatchIn(t) -> "QAR"
            t.contains("₹") || Regex("(?i)\\binr\\b|lpa|lakh").containsMatchIn(t) -> "INR"; Regex("(?i)\\bcad\\b|c\\$").containsMatchIn(t) -> "CAD"; Regex("(?i)\\baud\\b|a\\$").containsMatchIn(t) -> "AUD"
            else -> "USD"
        }
        val m = Regex("(?i)(?:[$€£₹]|usd|eur|gbp|aed|sar|qar|inr|cad|aud)?\\s?(\\d{2,7}(?:\\.\\d+)?)\\s?(k|lpa|lakhs?)?").findAll(t)
            .mapNotNull { r ->
                var v = r.groupValues[1].toDoubleOrNull() ?: return@mapNotNull null
                when (r.groupValues[2].lowercase()) { "k" -> v *= 1000; "lpa", "lakh", "lakhs" -> v *= 100_000 }
                v
            }.filter { it >= 10 }.toList()
        if (m.isEmpty()) return null
        var lo = m.first(); var hi = m.getOrElse(1) { lo }.let { if (it < lo) lo else it }
        if (lo * 100 < hi) lo *= 1000        // "40-60k"
        val per = when {
            Regex("(?i)/\\s?h(ou)?r|per hour|hourly|an hour").containsMatchIn(t) -> 2000.0
            Regex("(?i)/\\s?mo|per month|monthly|a month|p\\.m\\.").containsMatchIn(t) -> 12.0
            Regex("(?i)/\\s?day|per day|daily").containsMatchIn(t) -> 230.0
            else -> 1.0
        }
        lo *= per; hi *= per
        if (hi < 8000 && per == 1.0) return null      // probably not a salary
        if (hi > 2_000_000 && cur != "INR") return null
        return usd(lo, cur) to usd(hi, cur)
    }

}

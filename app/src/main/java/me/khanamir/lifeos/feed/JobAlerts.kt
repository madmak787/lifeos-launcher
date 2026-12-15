package me.khanamir.lifeos.feed

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import me.khanamir.lifeos.LauncherActivity
import me.khanamir.lifeos.data.Diag
import me.khanamir.lifeos.data.Prefs
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.LocalTime

/**
 * One notification a day with new jobs that match your Discover → Jobs preferences (skills, minimum pay,
 * Remote / Gulf, perks). Off until you turn it on. Runs as a background job every 3 hours with a network
 * condition; it notifies at most once a day, at or after the hour you pick, and only for jobs it hasn't
 * shown you before. Matching happens on the phone; the only network calls are to the same job boards
 * Discover already reads.
 */
object JobAlerts {
    const val CH = "job_alerts"
    const val ID = 4712   // the music player uses 4711
    const val ACTION_OPEN = "me.khanamir.lifeos.OPEN_JOBS"

    private fun seenFile(ctx: Context) = File(ctx.filesDir, "jobs_alert_seen.json")
    private fun seen(ctx: Context): JSONObject = try { JSONObject(seenFile(ctx).readText()) } catch (e: Exception) { JSONObject() }

    fun canNotify(ctx: Context) = Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Background check. [force] ignores the once-a-day rule and the seen list (for "Send a test alert"). Returns how many jobs it notified. */
    fun run(ctx: Context, force: Boolean = false): Int {
        val p = Prefs.get(ctx)
        if (!force && !p.jobAlerts) return 0
        if (!News.available(ctx) || !canNotify(ctx)) return 0
        val today = LocalDate.now().toString()
        val state = p.json("jobAlertState")
        if (!force && (state.optString("day") == today || LocalTime.now().hour < p.jobAlertHour)) return 0
        if (!Jobs.refreshBlocking(ctx)) return 0
        val seen = seen(ctx)
        val best = Jobs.matches(ctx, "all").sortedByDescending { it.score }.take(40)
        val fresh = if (force) best.take(5) else best.filter { !seen.has(it.key) }.take(5)
        // Mark the whole top list as seen so tomorrow only brings genuinely new ones.
        val now = System.currentTimeMillis()
        best.forEach { seen.put(it.key, now) }
        if (seen.length() > 3000) { val old = seen.keys().asSequence().sortedBy { seen.optLong(it) }.take(seen.length() - 3000).toList(); old.forEach { seen.remove(it) } }
        try { seenFile(ctx).writeText(seen.toString()) } catch (e: Exception) { Diag.caught("job alerts", e) }
        state.put("day", today).put("count", fresh.size); p.setJson("jobAlertState", state)
        if (fresh.isEmpty()) return 0
        notify(ctx, fresh)
        return fresh.size
    }

    private fun notify(ctx: Context, jobs: List<Job>) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CH, "Job alerts", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "New jobs that match your preferences, once a day" })
        fun line(j: Job) = listOf(j.title, j.company.ifBlank { null }, j.salaryLabel().ifBlank { null }, j.perks.take(2).joinToString(", ").ifBlank { null }).filterNotNull().joinToString(" · ")
        val open = PendingIntent.getActivity(ctx, 1, Intent(ctx, LauncherActivity::class.java).setAction(ACTION_OPEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val style = Notification.InboxStyle().setBigContentTitle(if (jobs.size == 1) "1 new job for you" else "${jobs.size} new jobs for you")
        jobs.forEach { style.addLine(line(it)) }
        style.setSummaryText("Discover → Jobs")
        val icon = ctx.resources.getIdentifier("ic_launcher_mono", "drawable", ctx.packageName).takeIf { it != 0 } ?: android.R.drawable.ic_dialog_info
        val n = Notification.Builder(ctx, CH)
            .setSmallIcon(icon)
            .setContentTitle(if (jobs.size == 1) "New job: ${jobs[0].title}" else "${jobs.size} new jobs match you")
            .setContentText(line(jobs[0]))
            .setStyle(style).setContentIntent(open).setAutoCancel(true)
            .setCategory(Notification.CATEGORY_RECOMMENDATION)
            .build()
        try { nm.notify(ID, n) } catch (e: SecurityException) { Diag.caught("job alerts notify", e) }
    }
}

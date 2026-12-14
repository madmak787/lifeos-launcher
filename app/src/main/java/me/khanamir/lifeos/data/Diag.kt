package me.khanamir.lifeos.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.LocalDateTime

/**
 * On-phone error log. Crashes and caught drawing errors are written to a small file that never leaves the phone
 * unless you share it from Config → About. Keeps the last 30 entries.
 */
object Diag {
    private var file: File? = null
    private var version = "?"

    fun install(ctx: Context) {
        file = File(ctx.filesDir, "errors.log")
        version = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?" } catch (e: Exception) { "?" }
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        val app = ctx.applicationContext
        val rescueProcess = android.app.Application.getProcessName().endsWith(":rescue")
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            val report = write("CRASH in ${t.name}", e)
            // Second crash in three minutes: open the rescue screen (separate process) instead of looping into Android's home chooser.
            if (!rescueProcess && report != null && me.khanamir.lifeos.Rescue.onCrash(app, report)) {
                try {
                    app.startActivity(Intent(app, me.khanamir.lifeos.RescueActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                    android.os.Process.killProcess(android.os.Process.myPid()); kotlin.system.exitProcess(10)
                } catch (_: Throwable) {}
            }
            prev?.uncaughtException(t, e)
        }
    }

    /** Record a problem that was caught (the screen kept working). Same message is logged at most once a minute. */
    private val lastSeen = HashMap<String, Long>()
    fun caught(where: String, e: Throwable) {
        val k = where + e.javaClass.name + (e.message ?: "")
        val now = System.currentTimeMillis()
        if (now - (lastSeen[k] ?: 0) < 60_000) return
        lastSeen[k] = now; write("Caught in $where", e)
    }

    @Synchronized private fun write(title: String, e: Throwable): String? {
        val f = file ?: return null
        return try {
            val sw = StringWriter(); e.printStackTrace(PrintWriter(sw))
            val entry = "=== ${LocalDateTime.now().withNano(0)} · LIFE.OS $version · Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}\n$title\n${sw.toString().lines().take(40).joinToString("\n")}\n"
            val old = if (f.exists()) f.readText() else ""
            val entries = (old.split("=== ").filter { it.isNotBlank() }.map { "=== $it" } + entry).takeLast(30)
            f.writeText(entries.joinToString(""))
            entry
        } catch (_: Exception) { null }
    }

    fun read(ctx: Context): String = try { File(ctx.filesDir, "errors.log").takeIf { it.exists() }?.readText() ?: "" } catch (e: Exception) { "" }
    fun count(ctx: Context) = read(ctx).split("=== ").count { it.isNotBlank() }
    fun clear(ctx: Context) { File(ctx.filesDir, "errors.log").delete() }
}

/** Battery saver for animations: calm them when the battery is low or Android's power saving is on. */
object Power {
    @Volatile private var at = 0L
    @Volatile private var low = false
    fun calm(ctx: Context): Boolean {
        if (!Prefs.get(ctx).calmOnLowBattery) return false
        val now = System.currentTimeMillis()
        if (now - at > 30_000) {
            at = now
            val pm = ctx.getSystemService(PowerManager::class.java)
            val b = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val pct = b?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) } ?: 100
            val charging = (b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            low = pm?.isPowerSaveMode == true || (pct < 20 && !charging)
        }
        return low
    }
}

package me.khanamir.lifeos

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

/**
 * Crash loop protection.
 *  - Every crash is counted. Two crashes within three minutes open [RescueActivity], which runs in its own
 *    process (":rescue") so the crashing launcher can't take it down, and shows the error with Copy and Share.
 *  - Safe mode (a flag file, readable from both processes) starts the home screen without widgets, the morning
 *    moments, the living background and background jobs, so the phone stays usable while the cause is fixed.
 * Plain files only, no preferences: SharedPreferences don't sync between processes.
 */
object Rescue {
    private fun streakFile(ctx: Context) = File(ctx.filesDir, "crash_streak")
    private fun lastFile(ctx: Context) = File(ctx.filesDir, "crash_last.txt")
    private fun safeFile(ctx: Context) = File(ctx.filesDir, "safe_mode")

    /** Called from the crash handler. Returns true when the rescue screen should open instead of Android's dialog. */
    fun onCrash(ctx: Context, report: String): Boolean = try {
        lastFile(ctx).writeText(report)
        val now = System.currentTimeMillis()
        val parts = try { streakFile(ctx).readText().trim().split(" ") } catch (e: Exception) { emptyList() }
        val first = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        val count = if (now - first < 3 * 60_000L) (parts.getOrNull(0)?.toIntOrNull() ?: 0) + 1 else 1
        streakFile(ctx).writeText("$count ${if (count == 1) now else first}")
        count >= 2
    } catch (e: Exception) { false }

    fun lastReport(ctx: Context): String = try { lastFile(ctx).readText() } catch (e: Exception) { "" }
    fun resetStreak(ctx: Context) { streakFile(ctx).delete() }

    fun safe(ctx: Context) = safeFile(ctx).exists()
    fun setSafe(ctx: Context, on: Boolean) { if (on) safeFile(ctx).writeText("1") else safeFile(ctx).delete() }
}

/** Shown after two crashes in a row. Built from plain Android views, so it can't hit the bug that crashed the launcher. */
class RescueActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val report = Rescue.lastReport(this).ifBlank { "No error text was saved." }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF111214.toInt()); setPadding(px(20), px(36), px(20), px(20)) }
        root.addView(TextView(this).apply { text = "LIFE.OS stopped twice"; setTextColor(Color.WHITE); textSize = 24f; typeface = Typeface.DEFAULT_BOLD })
        root.addView(TextView(this).apply {
            text = "Your phone is fine. Copy the error below and send it, so it can be fixed. Meanwhile, start in safe mode (widgets and extras paused) or use another launcher."
            setTextColor(0xFFB9BCC2.toInt()); textSize = 15f; setPadding(0, px(8), 0, px(12))
        })
        val log = TextView(this).apply {
            text = report; setTextColor(0xFFE6E7EA.toInt()); textSize = 11f; typeface = Typeface.MONOSPACE; setTextIsSelectable(true)
            setPadding(px(12), px(12), px(12), px(12)); setBackgroundColor(0xFF1C1D21.toInt())
        }
        root.addView(ScrollView(this).apply { addView(log) }, LinearLayout.LayoutParams(-1, 0, 1f))
        fun button(t: String, primary: Boolean = false, act: () -> Unit) = Button(this).apply {
            text = t; isAllCaps = false; textSize = 15f
            setTextColor(if (primary) Color.BLACK else Color.WHITE); setBackgroundColor(if (primary) 0xFF3DDCB4.toInt() else 0xFF2A2C30.toInt())
            setOnClickListener { act() }
        }
        val lp = { LinearLayout.LayoutParams(-1, px(48)).apply { topMargin = px(8) } }
        root.addView(button("Copy error", primary = true) {
            getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("LIFE.OS error", report))
            android.widget.Toast.makeText(this, "Copied", android.widget.Toast.LENGTH_SHORT).show()
        }, lp().apply { topMargin = px(12) })
        root.addView(button("Share error") {
            try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report).putExtra(Intent.EXTRA_SUBJECT, "LIFE.OS error"), "Share error")) } catch (_: Exception) {}
        }, lp())
        root.addView(button("Start in safe mode") { Rescue.setSafe(this, true); Rescue.resetStreak(this); home() }, lp())
        root.addView(button("Try again normally") { Rescue.setSafe(this, false); Rescue.resetStreak(this); home() }, lp())
        root.addView(button("Use another launcher") {
            Rescue.resetStreak(this)
            try { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) } catch (e: Exception) { try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (_: Exception) {} }
        }, lp())
        setContentView(root, ViewGroup.LayoutParams(-1, -1))
        @Suppress("UNUSED_VARIABLE") val g = Gravity.CENTER
    }

    private fun home() {
        startActivity(Intent(this, LauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
        // This process only hosted the rescue screen; the launcher runs in the main process.
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    @Deprecated("Back leaves the rescue screen for the home chooser")
    override fun onBackPressed() { Rescue.resetStreak(this); @Suppress("DEPRECATION") super.onBackPressed() }
}

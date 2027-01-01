package me.khanamir.lifeos

import android.app.Application
import me.khanamir.lifeos.data.Diag

/** Starts before anything else so every crash, in any screen or service, is written to the on-phone error log. */
class LifeApp : Application() {
    override fun onCreate() { super.onCreate(); Diag.install(this); me.khanamir.lifeos.data.AppCtx.ctx = this; me.khanamir.lifeos.widgets.SystemWidgets.watchBattery(this); watchScreen()
        // Equalizer: presets per output, and "all music" if you turned it on.
        try { me.khanamir.lifeos.media.EqStore.load(this); me.khanamir.lifeos.media.EqEngine.watchOutputs(this); if (me.khanamir.lifeos.media.EqStore.everywhere) me.khanamir.lifeos.media.EqEngine.applyAll(this) } catch (e: Exception) { Diag.caught("eq start", e) } }

    /** Screen off: music snake on lock (if turned on) and tidy on lock. Battery changes: the "until about…" history. */
    private fun watchScreen() {
        try {
            registerReceiver(object : android.content.BroadcastReceiver() {
                override fun onReceive(c: android.content.Context, i: android.content.Intent) {
                    if (i.action == android.content.Intent.ACTION_SCREEN_OFF) { me.khanamir.lifeos.standby.SnakeOnLock.onScreenOff(c); Tidy.onLock(c) }
                    else me.khanamir.lifeos.data.BatteryLog.record(c, i)
                }
            }, android.content.IntentFilter().apply { addAction(android.content.Intent.ACTION_SCREEN_OFF); addAction(android.content.Intent.ACTION_BATTERY_CHANGED) })
        } catch (e: Exception) { Diag.caught("screen watch", e) }
    }

    /** Android asks every app to give memory back when it runs low; LIFE.OS lets go of everything it can rebuild. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        Tidy.light(this)
        // Icons are only dropped when memory is really short. (Leaving the home screen also sends a trim
        // signal, and re-rendering every icon on each return made the launcher slow for nothing.)
        @Suppress("DEPRECATION")
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
            me.khanamir.lifeos.data.AppRepository.get(this).clearIcons()
    }
}

/**
 * "Tidy on lock": when the screen turns off, LIFE.OS frees its own caches (decoded images, lyrics) so the
 * launcher stays small in memory. It doesn't kill other apps: Android restarts them straight away, which
 * costs more battery and makes them slower to open, so no well-behaved launcher does that.
 */
object Tidy {
    @Volatile var lastFreedKb = 0L; private set
    fun light(ctx: android.content.Context) {
        try {
            val rt = Runtime.getRuntime(); val before = rt.totalMemory() - rt.freeMemory()
            me.khanamir.lifeos.feed.Net.trimImages()
            me.khanamir.lifeos.media.Lyrics.clear()
            System.gc()
            lastFreedKb = ((before - (rt.totalMemory() - rt.freeMemory())) / 1024).coerceAtLeast(0)
        } catch (e: Exception) { Diag.caught("tidy", e) }
    }
    fun onLock(ctx: android.content.Context) { if (me.khanamir.lifeos.data.Prefs.get(ctx).tidyOnLock) light(ctx) }
}

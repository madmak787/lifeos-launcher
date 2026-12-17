package me.khanamir.lifeos.data

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import java.text.Collator
import java.util.Locale

class AppEntry(
    val key: String,
    val component: ComponentName,
    val user: UserHandle,
    val info: LauncherActivityInfo,
    val originalLabel: String,
    var label: String,
    val isWork: Boolean,
    val category: Int,
    val installed: Long,
    val isPrivate: Boolean = false
) {
    val pkg: String get() = component.packageName
}

/**
 * App list from LauncherApps (no QUERY_ALL_PACKAGES needed).
 * Keys look like "pkg/cls#userSerial" so work-profile apps stay distinct.
 */
class AppRepository private constructor(private val ctx: Context) {
    private val la = ctx.getSystemService(LauncherApps::class.java)!!
    private val um = ctx.getSystemService(UserManager::class.java)!!
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()
    private val iconCache = HashMap<String, Bitmap>()

    var apps: List<AppEntry> = emptyList()
        private set
    private var byKey: Map<String, AppEntry> = emptyMap()

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(p: String, u: UserHandle) = changed(p)
        override fun onPackageAdded(p: String, u: UserHandle) = changed(p)
        override fun onPackageChanged(p: String, u: UserHandle) = changed(p)
        override fun onPackagesAvailable(p: Array<out String>, u: UserHandle, r: Boolean) = changed(null)
        override fun onPackagesUnavailable(p: Array<out String>, u: UserHandle, r: Boolean) = changed(null)
        override fun onShortcutsChanged(p: String, s: MutableList<ShortcutInfo>, u: UserHandle) {}
    }

    /** Profiles turning on or off (work profile paused, Private space locked) change what can be launched. */
    private val profiles = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: android.content.Intent) { iconCache.clear(); reload(); notifyListeners() }
    }

    init {
        la.registerCallback(callback, main)
        val f = android.content.IntentFilter().apply {
            listOf("android.intent.action.PROFILE_AVAILABLE", "android.intent.action.PROFILE_UNAVAILABLE", "android.intent.action.PROFILE_ADDED",
                "android.intent.action.PROFILE_REMOVED", "android.intent.action.MANAGED_PROFILE_AVAILABLE", "android.intent.action.MANAGED_PROFILE_UNAVAILABLE",
                "android.intent.action.MANAGED_PROFILE_ADDED", "android.intent.action.MANAGED_PROFILE_REMOVED").forEach { addAction(it) }
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(profiles, f, Context.RECEIVER_NOT_EXPORTED) else ctx.registerReceiver(profiles, f)
        reload()
    }

    /** The Android 15 Private space profile, if this launcher is allowed to see it. */
    fun privateProfile(): UserHandle? = if (android.os.Build.VERSION.SDK_INT >= 35) la.profiles.firstOrNull { isPrivate(it) } else null
    private fun isPrivate(u: UserHandle): Boolean = android.os.Build.VERSION.SDK_INT >= 35 &&
        try { la.getLauncherUserInfo(u)?.userType == UserManager.USER_TYPE_PROFILE_PRIVATE } catch (e: Exception) { false }
    fun isLocked(u: UserHandle) = try { um.isQuietModeEnabled(u) } catch (e: Exception) { false }
    /** Ask Android to lock or unlock a profile. Unlocking shows the system's own credential prompt. */
    fun setLocked(u: UserHandle, locked: Boolean) { try { um.requestQuietModeEnabled(locked, u) } catch (_: Exception) {} }

    private fun changed(pkg: String?) {
        if (pkg != null) invalidateIcons(pkg) else iconCache.clear()
        reload(); notifyListeners()
    }

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    fun notifyListeners() = listeners.toList().forEach { it() }

    fun reload() { val l = build(); apps = l; byKey = l.associateBy { it.key } }

    /** Rescan off the main thread; publish only if the app list actually changed. */
    @Volatile private var scanning = false
    private var scannedAt = 0L; private var scannedLoc: String? = null
    /** A full rescan, at most once a minute: installs, updates and removals already arrive live through
     *  LauncherApps, so this is only a safety net (it used to run every time you came back to the home screen). */
    fun reloadAsync(force: Boolean = false) {
        val now = android.os.SystemClock.uptimeMillis()
        val loc = ctx.resources.configuration.locales[0]?.toLanguageTag()   // app names change with the phone's language
        if (!force && scannedAt != 0L && now - scannedAt < 60_000 && loc == scannedLoc) return
        scannedLoc = loc
        scannedAt = now
        if (scanning) return
        scanning = true
        me.khanamir.lifeos.feed.Net.io.execute {
            val l = try { build() } catch (e: Exception) { null }
            main.post {
                scanning = false
                if (l != null && (l.size != apps.size || l.map { it.key + it.label } != apps.map { it.key + it.label })) { apps = l; byKey = l.associateBy { it.key }; notifyListeners() }
            }
        }
    }

    private fun build(): List<AppEntry> {
        val renames = Prefs.get(ctx).renames()
        val me = Process.myUserHandle()
        val list = ArrayList<AppEntry>()
        for (user in la.profiles) {
            val serial = um.getSerialNumberForUser(user)
            val priv = user != me && isPrivate(user)
            for (info in la.getActivityList(null, user)) {
                if (info.componentName.packageName == ctx.packageName && user == me && !info.componentName.className.endsWith(".phone.DialerActivity") && !info.componentName.className.endsWith(".sms.MessagesActivity")) continue   // Life Call and Life Text are listed like any app
                val key = "${info.componentName.flattenToString()}#$serial"
                val orig = info.label?.toString() ?: info.componentName.packageName
                val ai = info.applicationInfo
                val cat = if (android.os.Build.VERSION.SDK_INT >= 26) ai.category else -1
                val inst = info.firstInstallTime
                list.add(AppEntry(key, info.componentName, user, info, orig, renames.optString(key, orig), user != me && !priv, cat, inst, priv))
            }
        }
        val col = Collator.getInstance(Locale.getDefault())
        list.sortWith { a, b -> col.compare(a.label, b.label) }
        return list
    }

    fun find(key: String?): AppEntry? = key?.let { byKey[it] }
    fun findByPackage(pkg: String): AppEntry? = apps.firstOrNull { it.pkg == pkg && !it.isWork && !it.isPrivate }

    fun visible(): List<AppEntry> {
        val hidden = Prefs.get(ctx).hidden
        return apps.filter { it.key !in hidden }
    }
    fun hiddenApps(): List<AppEntry> {
        val hidden = Prefs.get(ctx).hidden
        return apps.filter { it.key in hidden }
    }

    /** Launch times kept on the phone: app key to last launch from LIFE.OS. */
    private fun noteLaunch(e: AppEntry) {
        val p = Prefs.get(ctx); val o = p.json("recents")
        o.put(e.key, System.currentTimeMillis())
        if (o.length() > 60) { val keys = o.keys().asSequence().sortedBy { o.optLong(it) }.take(o.length() - 60).toList(); keys.forEach { o.remove(it) } }
        p.setJson("recents", o)
        Suggest.log(ctx, e.pkg)
    }

    fun clearRecents() { Prefs.get(ctx).setJson("recents", org.json.JSONObject()); recentsCleared = System.currentTimeMillis() }
    private var recentsCleared = 0L

    /**
     * Most recently used apps, newest first. Uses this launcher's own launch history,
     * plus Android's usage data when you've allowed usage access (covers apps opened from
     * notifications or other apps). Hidden and Private space apps are left out.
     */
    fun recentApps(n: Int): List<AppEntry> {
        val p = Prefs.get(ctx)
        val own = p.json("recents")
        val since = maxOf(recentsCleared, System.currentTimeMillis() - 7L * 86_400_000L)
        val used = if (p.recentUsage && hasUsageAccess()) try {
            val usm = ctx.getSystemService(UsageStatsManager::class.java)!!
            usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, since, System.currentTimeMillis())
                .groupBy { it.packageName }.mapValues { (_, l) -> l.filter { it.totalTimeInForeground > 0 }.maxOfOrNull { it.lastTimeUsed } ?: 0L }
        } catch (e: Exception) { emptyMap() } else emptyMap()
        val home = (ctx.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName)
        return visible().asSequence().filter { !it.isPrivate && it.pkg != home }
            .map { it to maxOf(own.optLong(it.key), if (it.isWork) 0L else used[it.pkg] ?: 0L) }
            .filter { it.second > since }
            .sortedByDescending { it.second }
            .distinctBy { it.first.pkg }
            .take(n).map { it.first }.toList()
    }

    // Recent apps read Android's usage history, which is slow: keep a cached list and refresh it in the background.
    @Volatile private var recentCache: List<AppEntry> = emptyList()
    @Volatile private var recentAt = 0L
    @Volatile private var recentBusy = false
    /** Instant: returns the last known recent apps and refreshes them off the main thread; onUpdate runs if they changed. */
    fun recentCached(n: Int, onUpdate: (() -> Unit)? = null): List<AppEntry> {
        if (!recentBusy && System.currentTimeMillis() - recentAt > 4000) {
            recentBusy = true
            me.khanamir.lifeos.feed.Net.io.execute {
                val l = try { recentApps(12) } catch (e: Exception) { recentCache }
                main.post { recentBusy = false; recentAt = System.currentTimeMillis(); val changed = l.map { it.key } != recentCache.map { it.key }; recentCache = l; if (changed) onUpdate?.invoke() }
            }
        }
        return recentCache.take(n)
    }

    fun launch(e: AppEntry, bounds: Rect? = null, opts: Bundle? = null) {
        recentAt = 0L
        noteLaunch(e)
        try { la.startMainActivity(e.component, e.user, bounds, opts) } catch (ex: Exception) {
            try { ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(e.pkg)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
        }
    }

    fun openInfo(e: AppEntry) {
        try { la.startAppDetailsActivity(e.component, e.user, null, null) } catch (_: Exception) {}
    }

    fun shortcuts(e: AppEntry): List<ShortcutInfo> {
        if (!la.hasShortcutHostPermission()) return emptyList()
        return try {
            val q = LauncherApps.ShortcutQuery().setPackage(e.pkg).setActivity(e.component)
                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
            (la.getShortcuts(q, e.user) ?: emptyList()).sortedBy { it.rank }.take(5)
        } catch (ex: Exception) { emptyList() }
    }

    fun startShortcut(s: ShortcutInfo) {
        try { la.startShortcut(s, null, null) } catch (_: Exception) {}
    }

    fun rawIcon(e: AppEntry): Drawable =
        me.khanamir.lifeos.icons.IconPacks.get(ctx).iconFor(e.component) ?: e.info.getIcon(ctx.resources.displayMetrics.densityDpi)

    fun icon(e: AppEntry, sizePx: Int): Bitmap {
        val p = Prefs.get(ctx)
        val k = "${e.key}|$sizePx|${p.iconShape}|${p.themedIcons}|${p.iconPack}|${p.rev}"
        return iconCache.getOrPut(k) {
            if (iconCache.size > 600) iconCache.clear()
            me.khanamir.lifeos.icons.IconEngine.render(ctx, rawIcon(e), sizePx)
        }
    }

    fun clearIcons() = iconCache.clear()
    private fun invalidateIcons(pkg: String) {
        val it = iconCache.keys.iterator()
        while (it.hasNext()) if (it.next().startsWith("$pkg/")) it.remove()
    }

    /** Apps installed in the last 7 days, newest first. */
    fun recent(): List<AppEntry> {
        val cut = System.currentTimeMillis() - 7L * 86_400_000L
        return visible().filter { it.installed > cut }.sortedByDescending { it.installed }.take(8)
    }

    /** Android's own app category, as Smart Launcher-style drawer tabs. */
    fun categoryName(c: Int): String = when (c) {
        0 -> "Games"; 1 -> "Audio"; 2 -> "Video"; 3 -> "Photos"; 4 -> "Social"; 5 -> "News"; 6 -> "Maps"
        7 -> "Productivity"; 8 -> "Accessibility"; else -> "Other"
    }

    // Usage access ------------------------------------------------------------

    fun hasUsageAccess(): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)!!
        val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Foreground minutes per package between two times. Empty when usage access is off. */
    fun usage(from: Long, to: Long): Map<String, Long> {
        if (!hasUsageAccess()) return emptyMap()
        return try {
            val usm = ctx.getSystemService(UsageStatsManager::class.java)!!
            usm.queryAndAggregateUsageStats(from, to).mapValues { it.value.totalTimeInForeground }
        } catch (e: Exception) { emptyMap() }
    }

    /**
     * Exact foreground time per package inside [from, to], computed from resume/pause events.
     * Aggregated stats use whole-day buckets, which would make "yesterday by this time" wrong.
     */
    fun usageExact(from: Long, to: Long): Map<String, Long> {
        if (!hasUsageAccess()) return emptyMap()
        val out = HashMap<String, Long>()
        try {
            val usm = ctx.getSystemService(UsageStatsManager::class.java)!!
            val events = usm.queryEvents(from, to)
            val ev = android.app.usage.UsageEvents.Event()
            val resumed = HashMap<String, Long>()
            while (events.hasNextEvent()) {
                events.getNextEvent(ev)
                val pkg = ev.packageName ?: continue
                when (ev.eventType) {
                    android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED -> resumed[pkg] = ev.timeStamp
                    android.app.usage.UsageEvents.Event.ACTIVITY_PAUSED,
                    android.app.usage.UsageEvents.Event.ACTIVITY_STOPPED -> {
                        val s = resumed.remove(pkg) ?: continue
                        out[pkg] = (out[pkg] ?: 0L) + (ev.timeStamp - s).coerceAtLeast(0L)
                    }
                }
            }
            for ((pkg, s) in resumed) out[pkg] = (out[pkg] ?: 0L) + (to - s).coerceAtLeast(0L)
        } catch (e: Exception) {}
        return out
    }

    fun defaultPackageFor(intent: Intent): String? = try {
        ctx.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            ?.takeIf { it != "android" }
    } catch (e: Exception) { null }

    companion object {
        @Volatile private var inst: AppRepository? = null
        fun get(ctx: Context): AppRepository = inst ?: synchronized(this) { inst ?: AppRepository(ctx.applicationContext).also { inst = it } }
    }
}

package me.khanamir.lifeos.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/**
 * All settings, in one private SharedPreferences file on the device.
 * Nothing is synced or uploaded (no INTERNET permission, allowBackup=false).
 */
class Prefs private constructor(ctx: Context) {
    val sp: SharedPreferences = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun put(block: SharedPreferences.Editor.() -> Unit) { sp.edit().apply(block).apply() }
    private fun i(k: String, d: Int) = object : ReadWriteProperty<Any?, Int> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getInt(k, d)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) = put { putInt(k, value) }
    }
    private fun b(k: String, d: Boolean) = object : ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getBoolean(k, d)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) = put { putBoolean(k, value) }
    }
    private fun f(k: String, d: Float) = object : ReadWriteProperty<Any?, Float> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getFloat(k, d)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Float) = put { putFloat(k, value) }
    }
    private fun s(k: String, d: String) = object : ReadWriteProperty<Any?, String> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = sp.getString(k, d) ?: d
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) = put { putString(k, value) }
    }

    // Theme
    var theme by i("theme", 0)            // 0 auto (graphite/paper), 1 graphite, 2 paper, 3 amoled, 4 signal
    var wallpaperColors by b("wpColors", true)
    var accent by i("accent2", 0)         // index in Theme.ACCENTS; 0 = from wallpaper / system
    var font by i("font2", 0)             // 0 Inter, 1 system, 2 mono
    var corners by i("corners", 2)        // 0 square .. 4 round
    var scrim by i("scrim", 30)           // wallpaper dim 0..80
    var wallpaper by b("showWallpaper", true)

    // Home
    var homeMode by i("homeMode", 0)      // 0 grid, 1 list, 2 minimal
    var cols by i("cols2", 5)
    var rows by i("rows2", 6)
    var dockCount by i("dock2", 5)
    var dockBg by b("dockBg", true)
    var glance by b("glance", true)
    var searchBar by b("searchBar", true)
    var infiniteScroll by b("infinite", false)
    var transition by i("transition", 0)  // 0 slide, 1 depth, 2 fade
    var locked by b("locked", false)
    var lockNeedsAuth by b("lockAuth", false)
    var autoAddNew by b("autoAdd", false)
    var statusBar by i("statusBar2", 0)   // 0 system, 1 LIFE.OS bar, 2 hidden

    // Icons
    var iconShape by i("shape", 2)        // see IconEngine.SHAPES
    var themedIcons by b("themedIcons", false)
    var iconLook by i("iconLook", 0)            // IconEngine.LOOKS: 0 original, 1 glass, 2 duotone, 3 line, 4 ink, 5 pastel
    var iconFollowCorners by b("iconCorners", false)
    var cornersFine by i("cornersFine", -1)     // 0..100 from the roundness slider; -1 = use the Corners preset
    var accentCustom by i("accentCustom", 0xFF7AA7FF.toInt())
    var iconPack by s("iconPack", "")
    var iconSize by i("iconSize2", 100)   // percent of default
    var labels by b("labels2", true)
    var badge by i("badge", 1)            // 0 off, 1 dot, 2 count

    // Gestures (Actions.*)
    var gUp by i("gUp2", Actions.DRAWER)
    var gDown by i("gDown2", Actions.NOTIFICATIONS)
    // Control Center (the LIFE.OS pull-down)
    var libraryOn by b("libraryOn", true)
    var snakeOnLock by b("snakeOnLock", false)
    var musicStyle by i("musicStyle", 0)   // 0 Groove, 1 Snake, 2.. the Viz screens (standby/Viz.kt)
    var vizAuto by b("vizAuto", false)      // music screen changes style by itself every 32 beats
    var snakeRealBars by b("snakeRealBars", false)
    var snakeMic by b("snakeMic", true)       // dance to room music when the phone plays nothing
    var tidyOnLock by b("tidyOnLock", true)   // free LIFE.OS's own caches when the screen turns off
    var speedEveryHours by i("speedEvery", 2) // 0 = only when tapped
    var speedWifiOnly by b("speedWifiOnly", true)
    var useFahrenheit by b("useF", false)
    var keypadSound by s("keypadSound", "soft")   // dialer keypad: "soft" (LIFE.OS taps) or "classic" (phone beeps)
    var palCast by s("palCast", "robot,fox")  // characters on the Characters page, in order (pals.PalDefs ids)
    var autoBackupUri by s("autoBackupUri", "")   // file picked for the weekly backup (content:// URI)
    var lyricsAnyScript by b("lyricsAnyScript", false)   // false: only Hindi (Devanagari) and English/Roman lyrics
    var djMode by i("djMode", 1)              // 0 off, 1 full-screen flood (the screen is the light), 2 beams
    var snakeLyrics by b("snakeLyrics", true) // synced lyrics on the visualizer
    var snakeDream by b("snakeDream", true)
    var snakeAuto by b("snakeAuto", true)
    var snakeIdle by i("snakeIdle", 30)   // seconds untouched on home while music plays before the snake opens; 0 = off
    var snakeClock by b("snakeClock", true)
    var mediaSplit by f("mediaSplit", 0.52f)
    var mediaSwap by b("mediaSwap", false)
    var mediaHome by s("mediaHome", "https://m.youtube.com/")
    var jamendoKey by s("jamendoKey", "")
    var librarySize by i("librarySize", 0)   // 0 compact (4 across), 1 medium (3), 2 large (2)
    var rotation by i("rotation", 0)   // 0 follow Android's auto-rotate, 1 portrait, 2 landscape
    var ccTiles by s("ccTiles", "torch,ringer,dnd,rotate,location,hotspot,snake,alarm")
    /** Tiles shown wide (name and state); the rest are small. */
    var ccWide by s("ccWide", "ringer,dnd,focus")
    var ccV2 by b("ccV2", false)
    var snakeLockV2 by b("snakeLockV2", false)
    var extrasToTiles by b("extrasToTiles", false)
    var plannerTile by b("plannerTile", false)
    /** Battery buddy: a character beside the battery in the LIFE.OS status bar ("" = none, else a pal id like "knight"). */
    var statusBuddy by s("statusBuddy", "")
    /** LIFE.OS status bar: height and side margins in dp. */
    var statusHeight by i("statusHeight", 32)
    /** Interface style: 0 = from the theme, 1 flat, 2 soft, 3 glass, 4 paper. */
    var uiStyle by i("uiStyle", 0)
    /** Reel counter: show the floating pill, and the daily limit after which the pill turns red and the brain tires. */
    var reelPill by b("reelPill", true)
    var reelLimit by i("reelLimit", 100)
    /** Show the battery buddy over every app too (in the status-bar row), and its distance from the right edge in dp. */
    var buddyEverywhere by b("buddyEverywhere", false)
    var buddyOffset by i("buddyOffset", 96)
    var statusMargin by i("statusMargin", 12)   // Planner button added to Notifications once
    var intruder by b("intruder", false)   // intruder photo on wrong unlock attempts (off unless turned on)   // Play / Characters buttons added to Notifications once
    var snakeButton by s("snakeButton", "open")   // Snake button: "open" (snake on screen, no lock) or "lock" (locks the phone and shows it over the lock screen)   // v2.43.3: automatic snake-on-lock switched off once; you turn it on if you want it
    var ccSliders by b("ccSliders", true)
    var ccCritters by b("ccCritters", true)
    var calmOnLowBattery by b("calmOnLowBattery", true)
    var moments by b("moments", true)
    // Live wallpaper: 0..3 scenes, 4 flip cards, 5 video.
    var wpMode by i("wpMode", 0)
    var intentKey by s("intentKey", "")   // private key for LIFE.OS's own "call now" requests (never shown or shared)
    var wpLockMode by i("wpLockMode", -1)   // live wallpaper while locked: -1 same as home, else a style (not Video)
    var wpCards by s("wpCards", "[]")
    var wpVideo by s("wpVideo", "res:call_robot")
    var wpMotion by b("wpMotion", true)
    /** Live wallpaper frames per second: 30 smooth, 20 balanced, 12 battery saver. */
    var wpFps by i("wpFps", 30)
    // Caller screen (off until turned on; see call/CallScreen.kt).
    var callScreen by b("callScreen", false)
    var callTorch by b("callTorch", false)
    var callPhotoStyle by i("callPhotoStyle", 1)        // caller photo look for every call: 0 Off, 1 Poster, 2 Card, 3 Duotone, 4 Halo
    var callPhotoContacts by b("callPhotoContacts", true) // use the contact card's full-size photo when you haven't picked one
    var callSpeak by b("callSpeak", false)
    var callMix by s("callMix", me.khanamir.lifeos.call.CallLooks.DEFAULT_MIX)
    var callVideos by s("callVideos", "[]")
    var callContacts by s("callContacts", "{}")
    var callLast by s("callLast", "")
    var callDefault by s("callDefault", "")   // "" = random from the mix, else one clip for every call
    // LIFE.OS Phone (phone/), used once LIFE.OS is the default phone app.
    var phoneSim by s("phoneSim", "")              // "" = ask when there are two SIMs, else a phone account id
    var phoneVideo by i("phoneVideo", 2)           // clip on the call screen: 0 never, 1 while ringing, 2 ringing and talking
    /** Where LIFE.OS calls start: 0 automatic (Android decides), 1 phone earpiece, 2 speaker, 3 Bluetooth. */
    var phoneRoute by i("phoneRoute", 0)
    /** Show names your caller ID app (Truecaller…) gave unknown callers, read from its notifications. */
    var callerIdNames by b("callerIdNames", true)
    /** With phoneRoute 3: the Bluetooth device's name to prefer ("" = whichever is connected). */
    var phoneBt by s("phoneBt", "")
    var phoneIncoming by i("phoneIncoming", 0)     // 0 full screen always, 1 pop-up while you're using the phone
    var phoneBlockHidden by b("phoneBlockHidden", false)
    var phoneBlockUnknown by b("phoneBlockUnknown", false)
    var phoneBlockPromo by b("phoneBlockPromo", false)
    var phoneBlockedCount by i("phoneBlockedCount", 0)
    var phoneReplies by s("phoneReplies", "")      // one per line; empty = the built-in four
    var phoneTab by i("phoneTab", 1)
    var phoneBannerHidden by b("phoneBannerHidden", false)
    var phoneKeypadOpen by b("phoneKeypadOpen", true)   // keypad docked open on the first screen
    var homePage by i("homePage", 0)               // the home page LIFE.OS opens on and Home goes back to
    // LIFE.OS Messages (sms/), used once LIFE.OS is the default SMS app.
    var smsImportant by s("smsImportant", "PERSONAL,OTP,BANK,BILLS,ORDERS,TRAVEL")   // categories shown in "Important"
    var smsTab by s("smsTab", "unread")
    /** Messages up to this time count as read in LIFE.OS ("Mark everything read"). */
    var smsSeenAll: Long get() = sp.getLong("smsSeenAll", 0L); set(v) = put { putLong("smsSeenAll", v) }
    var smsUnreadFirst by b("smsUnreadFirst", false)   // switched the inbox to open on Unread once
    var smsSort by i("smsSort", 0)                 // 0 newest, 1 oldest, 2 unread first, 3 name A–Z
    var smsMerge by b("smsMerge", true)            // one conversation per company across operator codes
    var smsNotifyOffers by b("smsNotifyOffers", false)
    var smsNotifyUpdates by b("smsNotifyUpdates", true)
    var smsOtpDelete by i("smsOtpDelete", 0)       // hours; 0 = keep
    var smsOfferDelete by i("smsOfferDelete", 0)   // days; 0 = keep
    var smsDelivery by b("smsDelivery", false)
    var smsSignature by s("smsSignature", "")
    var smsSim by s("smsSim", "")                  // "" = phone's default SMS SIM, else a subscription id
    var smsBannerHidden by b("smsBannerHidden", false)
    var smsPreview by b("smsPreview", true)        // message text in notifications
    var userName by s("userName", "")
    var livingBg by i("livingBg", 0)   // 0 off, 1 glow over wallpaper, 2 replace wallpaper
    var focusRestFolders: Set<String> get() = sp.getStringSet("focusRestFolders", setOf("social", "entertainment", "games"))!!.toSet(); set(v) = put { putStringSet("focusRestFolders", v) }
    var focusDnd by b("focusDnd", false)
    var ccVolumes by b("ccVolumes", true)
    var ccPullShade by b("ccPullShade", true)
    var ccGroupApps by b("ccGroupApps", true)
    var gDouble by i("gDouble2", Actions.NONE)
    var gPinchIn by i("gPinchIn", Actions.CONFIG)
    var gPinchOut by i("gPinchOut", Actions.NONE)
    var gTwoUp by i("gTwoUp", Actions.STANDBY)
    var gTwoDown by i("gTwoDown", Actions.SHADE)
    var gHome by i("gHome", Actions.FIRST_PAGE)
    /** App key used when a gesture's action is OPEN_APP, stored per gesture name. */
    fun gestureApp(name: String) = sp.getString("gApp_$name", "") ?: ""
    fun setGestureApp(name: String, key: String) = put { putString("gApp_$name", key) }

    // Drawer
    var drawerGrid by b("drawerGrid2", true)
    var drawerCols by i("drawerCols", 5)
    var drawerSort by i("drawerSort2", 0) // 0 A–Z, 1 most used
    var drawerTabs by b("drawerTabs", true)
    var drawerSearchBottom by b("drawerSearchBottom", false)
    var recentDrawer by i("recentDrawer", 1)   // 0 off, 1 bottom of drawer (thumb), 2 top of drawer
    var recentHome by b("recentHome", false)    // row above the dock
    var recentCount by i("recentCount", 5)
    var recentMode by i("recentMode", 1)        // 0 recent apps, 1 suggested for now (falls back to recent until there's enough history)
    var jobAlerts by b("jobAlerts", false)
    var jobAlertHour by i("jobAlertHour", 9)
    var recentLabels by b("recentLabels", true)
    var recentUsage by b("recentUsage", true)   // include apps opened elsewhere, when usage access is on
    var drawerKeyboard by b("drawerKb2", false)

    // Standby / always-on
    var standbyStyle by i("standbyStyle", 0) // 0 digital, 1 analog, 2 stacked, 3 word clock
    var standbyNotifs by b("standbyNotifs", true)
    var standbyDate by b("sbDate", true)
    var standbyBattery by b("sbBattery", true)
    var standbyAlarm by b("sbAlarm", true)
    var standbyMedia by b("sbMedia", true)
    var standbyLife by b("sbLife", false)
    var standbyFocus by b("sbFocus", true)
    var standbyAccentClock by b("sbAccent", false)
    var standbyBrightness by i("sbBright", 8)   // percent
    var standbyCharging by b("sbCharging", false) // open standby automatically while charging (when home is on screen)

    // Unlock animation around Android's biometric prompt: 0 off, 1 fingerprint scan, 2 face scan
    var unlockFx by i("unlockFx", 1)

    // News feed (only in the build with internet access)
    var feedOn by b("feedOn", true)
    var readerSize by i("readerSize", 17)
    var feedTags by s("feedTags", "nextjs, react, typescript, javascript, laravel, php, wordpress, ai, webdev")
    var feedSources: Set<String> get() = sp.getStringSet("feedSources", setOf("devto", "hn", "github", "lobsters", "reddit"))!!.toSet(); set(v) = put { putStringSet("feedSources", v) }
    var trendsGeo by s("trendsGeo", "IN")
    var trendsWorld by b("trendsWorld", true)
    var feedTechAdded by b("feedTechAdded", false)
    /** When Discover was last closed; stories first fetched after it are marked New. */
    var feedLastVisit: Long get() = sp.getLong("feedLastVisit", 0L); set(v) = put { putLong("feedLastVisit", v) }
    var feedSubs by s("feedSubs", "programming, webdev, reactjs, nextjs, laravel, cscareerquestions")
    // Jobs
    var jobRole by s("jobRole", "full stack developer")
    var jobKeywords by s("jobKeywords", "react, next.js, nextjs, laravel, node, full stack, fullstack, typescript, php, javascript, wordpress, frontend, backend")
    var jobMinSalary by i("jobMinSalary", 40000)
    var jobNeedSalary by b("jobNeedSalary", false)
    var jobOpenToIndia by b("jobOpenToIndia", true)
    var jobSort by i("jobSort", 0) // 0 best match, 1 highest pay, 2 newest
    var jobPerks: Set<String> get() = sp.getStringSet("jobPerks", setOf("Housing", "Food", "Visa", "Flights", "Relocation"))!!.toSet(); set(v) = put { putStringSet("jobPerks", v) }
    var jobWhere: Set<String> get() = sp.getStringSet("jobWhere", setOf("remote", "gulf"))!!.toSet(); set(v) = put { putStringSet("jobWhere", v) }
    var jobSources: Set<String> get() = sp.getStringSet("jobSources", setOf("remotive", "remoteok", "jobicy", "himalayas", "arbeitnow", "hnhiring"))!!.toSet(); set(v) = put { putStringSet("jobSources", v) }

    // Lifespan widget
    var birthEpochDay: Long get() = sp.getLong("birth", -1L); set(v) = put { putLong("birth", v) }
    var horizonYears by i("horizon", 80)

    var onboarded by b("onboarded2", false)
    var seenVersion by s("seenVersion", "")
    var layoutVersion by i("layoutV", 1)

    /** Apps that need fingerprint or PIN when opened from LIFE.OS. */
    var lockedApps: Set<String> get() = sp.getStringSet("lockedApps", emptySet())!!.toSet(); set(v) = put { putStringSet("lockedApps", v) }

    var hidden: Set<String> get() = sp.getStringSet("hidden", emptySet())!!.toSet(); set(v) = put { putStringSet("hidden", v) }

    fun renames(): JSONObject = try { JSONObject(sp.getString("renames", "{}")!!) } catch (e: Exception) { JSONObject() }
    fun setRename(key: String, label: String?) {
        val o = renames(); if (label.isNullOrBlank()) o.remove(key) else o.put(key, label.trim())
        put { putString("renames", o.toString()) }
    }

    /** Per-app swipe-up action on home icons: app key -> target app key. */
    fun swipeActions(): JSONObject = try { JSONObject(sp.getString("swipeActions", "{}")!!) } catch (e: Exception) { JSONObject() }
    fun setSwipeAction(key: String, target: String?) {
        val o = swipeActions(); if (target.isNullOrBlank()) o.remove(key) else o.put(key, target)
        put { putString("swipeActions", o.toString()) }
    }

    /** List-home favourites (app keys, ordered). */
    fun favorites(): MutableList<String> = try {
        val a = JSONArray(sp.getString("favorites", "[]")!!); MutableList(a.length()) { a.getString(it) }
    } catch (e: Exception) { mutableListOf() }
    fun setFavorites(l: List<String>) = put { putString("favorites", JSONArray(l).toString()) }

    fun json(key: String): JSONObject = try { JSONObject(sp.getString("j_$key", "{}")!!) } catch (e: Exception) { JSONObject() }
    fun setJson(key: String, o: JSONObject) = put { putString("j_$key", o.toString()) }

    /** Settings revision: the home screen rebuilds when it changes. */
    fun bump() = put { putInt("rev", sp.getInt("rev", 0) + 1) }
    val rev get() = sp.getInt("rev", 0)

    companion object {
        const val FILE = "lifeos"
        @Volatile private var inst: Prefs? = null
        fun get(ctx: Context): Prefs = inst ?: synchronized(this) { inst ?: Prefs(ctx.applicationContext).also { inst = it } }
    }
}

object Actions {
    const val NONE = 0; const val DRAWER = 1; const val SEARCH = 2; const val NOTIFICATIONS = 3; const val SHADE = 4
    const val QUICK_SETTINGS = 5; const val STANDBY = 6; const val LOCK = 7; const val OPEN_APP = 8; const val TORCH = 9
    const val CONFIG = 10; const val VAULT = 11; const val EDIT = 12; const val FIRST_PAGE = 13; const val TOGGLE_STATUS = 14; const val FEED = 15; const val LIBRARY = 16; const val MEDIA = 17; const val SNAKE = 18
    val NAMES = arrayOf("Nothing", "App drawer", "Search", "Control Center (LIFE.OS)", "Android's notification shade",
        "Quick settings", "Standby screen", "Lock screen", "Open an app", "Torch", "Config", "Vault", "Edit home",
        "First page", "Show or hide status bar", "News feed", "App Library", "Media", "Music snake (lock + snake)")
}

package me.khanamir.lifeos.phone

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.BlockedNumberContract
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.telephony.TelephonyManager
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import me.khanamir.lifeos.call.CallLooks
import me.khanamir.lifeos.data.Diag
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Snack
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.min

/**
 * LIFE.OS Phone. When you make LIFE.OS your default phone app (Android asks you; you can switch back any time
 * in Settings → Apps → Default apps), Android hands every call to [LifeInCallService] and this app draws the
 * whole call screen, keypad, recents and contacts. Until then nothing changes: your phone's own app handles
 * calls and the optional caller screen (call/CallScreen.kt) keeps working as before.
 * If LIFE.OS ever fails while a call is connecting, Android falls back to the phone's own app by itself.
 */
object PhoneRole {
    fun isDefault(ctx: Context): Boolean = try { ctx.getSystemService(TelecomManager::class.java)?.defaultDialerPackage == ctx.packageName } catch (e: Exception) { false }
    private fun rm(ctx: Context) = ctx.getSystemService(RoleManager::class.java)
    fun available(ctx: Context) = try { rm(ctx)?.isRoleAvailable(RoleManager.ROLE_DIALER) == true } catch (e: Exception) { false }
    /** Android's own "Set LIFE.OS as your default phone app?" dialog. */
    fun ask(act: Activity, req: Int): Boolean = try {
        val i = rm(act)?.createRequestRoleIntent(RoleManager.ROLE_DIALER) ?: return false
        @Suppress("DEPRECATION") act.startActivityForResult(i, req); true
    } catch (e: Exception) { false }
    /** To switch back: Android's default-apps screen. */
    fun defaultsScreen(ctx: Context) = Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    val PERMS: Array<String> get() = buildList {
        add(Manifest.permission.CALL_PHONE); add(Manifest.permission.READ_PHONE_STATE); add(Manifest.permission.READ_CALL_LOG)
        add(Manifest.permission.WRITE_CALL_LOG); add(Manifest.permission.READ_CONTACTS); add(Manifest.permission.WRITE_CONTACTS)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()
    fun has(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    fun missing(ctx: Context) = PERMS.filter { !has(ctx, it) }
}

/** Every call Android has handed to LIFE.OS, and the actions on them. Main thread only. */
object CallCenter {
    private val main = Handler(Looper.getMainLooper())
    var service: LifeInCallService? = null
    val calls = ArrayList<Call>()
    var audio: CallAudioState? = null
    /** Ringer silenced (volume key or the notification): stops the torch and the spoken name. */
    var silenced = false
    /** When each call started ringing or dialing, for the "Call ended" card. */
    private val ended = HashMap<String, Long>()
    var lastEnded: Ended? = null
    class Ended(val number: String?, val name: String?, val seconds: Long, val incomingMissed: Boolean, val at: Long)

    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    fun changed() { main.post { listeners.forEach { try { it() } catch (e: Exception) { Diag.caught("call ui", e) } } } }

    private val cb = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            if (state == Call.STATE_ACTIVE) silenced = true
            if (state == Call.STATE_ACTIVE || state == Call.STATE_DIALING) preferRoute(call)
            service?.let { CallNotify.update(it) }; changed()
        }
        override fun onDetailsChanged(call: Call, details: Call.Details) { changed() }
        override fun onChildrenChanged(call: Call, children: MutableList<Call>) { changed() }
        override fun onParentChanged(call: Call, parent: Call?) { changed() }
        override fun onConferenceableCallsChanged(call: Call, c: MutableList<Call>) { changed() }
        override fun onCallDestroyed(call: Call) { changed() }
        /** A number with a ";" wait in it: carry on sending the rest of the tones. */
        override fun onPostDialWait(call: Call, remaining: String?) { try { call.postDialContinue(true) } catch (e: Exception) {} }
    }

    fun added(svc: LifeInCallService, call: Call) {
        calls.add(call); call.registerCallback(cb)
        if (stateOf(call) == Call.STATE_RINGING) {
            silenced = false
            // Spam settings again, for phones where Android doesn't ask LIFE.OS to screen the call before it rings.
            val v = Spam.check(svc, number(call), call.details.handlePresentation)
            if (v != null && v.action == Spam.BLOCK && calls.count { it.parent == null } == 1) { Spam.log(svc, number(call), v); call.reject(false, null); return }
            if (v != null && v.action == Spam.SILENCE) {
                @Suppress("MissingPermission") try { svc.getSystemService(TelecomManager::class.java)?.silenceRinger() } catch (e: Exception) {}
                silenced = true
            }
        }
        CallNotify.update(svc)
        val ring = stateOf(call) == Call.STATE_RINGING
        val waiting = ring && top().size > 1   // a second call while you talk: the call screen shows it as a banner
        // Outgoing calls always open the call screen. Incoming: full screen, or (if you chose it) a pop-up while
        // you're using the phone; when it's locked or the screen is off the notification opens full screen anyway.
        val full = !ring || (!waiting && (Prefs.get(svc).phoneIncoming == 0 || !svc.inUse()))
        if (full) InCallActivity.open(svc)
        if (ring && !waiting && !svc.inUse()) {
            // Locked or screen off: light the screen, and if the call screen still isn't up shortly after (some
            // phones hold back the first start while locked), open it again, until it shows or the call stops ringing.
            wake(svc)
            for (d in longArrayOf(900, 2200, 4500)) main.postDelayed({ if (stateOf(call) == Call.STATE_RINGING && !InCallActivity.showing) { wake(svc); InCallActivity.open(svc) } }, d)
        }
        changed()
    }

    @Suppress("DEPRECATION")
    private fun wake(svc: LifeInCallService) {
        try {
            val pm = svc.getSystemService(android.os.PowerManager::class.java) ?: return
            if (pm.isInteractive) return
            pm.newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP or android.os.PowerManager.ON_AFTER_RELEASE, "lifeos:ring").acquire(3000)
        } catch (e: Exception) {}
    }

    fun removed(svc: LifeInCallService, call: Call) {
        val n = number(call)
        val connect = call.details.connectTimeMillis
        val secs = if (connect > 0) (System.currentTimeMillis() - connect) / 1000 else 0
        val missed = call.details.callDirection == Call.Details.DIRECTION_INCOMING && connect <= 0
        lastEnded = Ended(n, PhoneBook.lookup(svc, n)?.name, secs, missed, System.currentTimeMillis())
        call.unregisterCallback(cb); calls.remove(call)
        CallNotify.update(svc); changed()
    }

    fun clear() { calls.forEach { try { it.unregisterCallback(cb) } catch (e: Exception) {} }; calls.clear(); changed() }

    @Suppress("DEPRECATION")
    fun stateOf(c: Call): Int = if (Build.VERSION.SDK_INT >= 31) c.details.state else c.state
    fun number(c: Call?): String? = c?.details?.handle?.schemeSpecificPart
    fun top() = calls.filter { it.parent == null }
    fun ringing() = top().firstOrNull { stateOf(it) == Call.STATE_RINGING }
    /** The call you're talking on (or dialing). */
    fun foreground() = top().firstOrNull { stateOf(it) in FG } ?: top().firstOrNull { stateOf(it) == Call.STATE_HOLDING }
    fun held() = top().filter { stateOf(it) == Call.STATE_HOLDING }.firstOrNull { it !== foreground() }
    private val FG = setOf(Call.STATE_ACTIVE, Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_PULLING_CALL, Call.STATE_SELECT_PHONE_ACCOUNT)
    val any get() = calls.isNotEmpty()

    fun answer(c: Call?) { try { c?.answer(VideoProfile.STATE_AUDIO_ONLY) } catch (e: Exception) { Diag.caught("answer", e) } }
    /** Decline. With [text], Android itself sends the caller that text message. */
    fun reject(c: Call?, text: String? = null) { try { c?.reject(text != null, text) } catch (e: Exception) { Diag.caught("decline", e) } }
    fun hangup(c: Call?) { try { if (c != null && stateOf(c) == Call.STATE_RINGING) c.reject(false, null) else c?.disconnect() } catch (e: Exception) { Diag.caught("hang up", e) } }
    fun hold(c: Call?) { try { if (c == null) return; if (stateOf(c) == Call.STATE_HOLDING) c.unhold() else c.hold() } catch (e: Exception) { Diag.caught("hold", e) } }
    fun canHold(c: Call?) = c != null && (c.details.can(Call.Details.CAPABILITY_HOLD) || c.details.can(Call.Details.CAPABILITY_SUPPORT_HOLD) || stateOf(c) == Call.STATE_HOLDING)
    val muted get() = audio?.isMuted == true
    fun mute(on: Boolean) { try { service?.setMuted(on) } catch (e: Exception) {} }
    val route get() = audio?.route ?: CallAudioState.ROUTE_EARPIECE
    val routes get() = audio?.supportedRouteMask ?: (CallAudioState.ROUTE_EARPIECE or CallAudioState.ROUTE_SPEAKER)
    @Suppress("DEPRECATION")
    private val routed = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Call, Boolean>())
    /**
     * Sends a call to the audio device chosen in Settings → Phone → Start calls on, once per call (you can still
     * switch during the call). Automatic leaves it to Android.
     */
    fun preferRoute(call: Call) {
        val svc = service ?: return
        val pr = Prefs.get(svc); val want = pr.phoneRoute
        if (want == 0 || !routed.add(call)) return
        main.postDelayed({
            try {
                val mask = routes
                when (want) {
                    1 -> if (mask and CallAudioState.ROUTE_EARPIECE != 0) setRoute(CallAudioState.ROUTE_EARPIECE)
                    2 -> setRoute(CallAudioState.ROUTE_SPEAKER)
                    3 -> if (mask and CallAudioState.ROUTE_BLUETOOTH != 0) {
                        val devs = try { audio?.supportedBluetoothDevices?.toList() ?: emptyList() } catch (e: Exception) { emptyList() }
                        @Suppress("MissingPermission")
                        val d = devs.firstOrNull { pr.phoneBt.isNotBlank() && (try { it.name } catch (e: SecurityException) { null }) == pr.phoneBt }
                        if (d != null) bluetooth(d) else setRoute(CallAudioState.ROUTE_BLUETOOTH)
                    }
                }
            } catch (e: Exception) {}
        }, 400)
    }
    fun setRoute(r: Int) { try { service?.setAudioRoute(r) } catch (e: Exception) {} }
    @Suppress("DEPRECATION")
    fun bluetooth(d: android.bluetooth.BluetoothDevice) { try { service?.requestBluetoothAudio(d) } catch (e: Exception) {} }
    /** Tone held while the key is pressed, like a real phone (menus that need a longer "#" press work). */
    fun dtmfStart(c: Call?, k: Char) { try { c?.playDtmfTone(k) } catch (e: Exception) {} }
    fun dtmfStop(c: Call?) { try { c?.stopDtmfTone() } catch (e: Exception) {} }
    fun dtmf(c: Call?, k: Char) { try { c?.playDtmfTone(k); main.postDelayed({ try { c?.stopDtmfTone() } catch (e: Exception) {} }, 160) } catch (e: Exception) {} }
    /** Merge two calls into a conference (where the network allows it). */
    fun merge() {
        val a = foreground() ?: return
        try {
            val other = a.conferenceableCalls.firstOrNull() ?: held()
            if (a.details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE)) a.mergeConference()
            else if (other != null) a.conference(other)
        } catch (e: Exception) { Diag.caught("merge", e) }
    }
    fun canMerge(): Boolean { val a = foreground() ?: return false; return a.conferenceableCalls.isNotEmpty() || a.details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE) }
    /** Switch to the call on hold (Android holds the current one). */
    fun swap() {
        val a = foreground() ?: return
        try { if (a.details.can(Call.Details.CAPABILITY_SWAP_CONFERENCE)) a.swapConference() else held()?.unhold() } catch (e: Exception) { Diag.caught("swap", e) }
    }

    fun simLabel(ctx: Context, c: Call?): String? {
        val h = c?.details?.accountHandle ?: return null
        val sims = Sims.list(ctx); if (sims.size < 2) return null
        return sims.firstOrNull { it.handle == h }?.label
    }
}

/** SIM cards that can make calls. */
object Sims {
    class Sim(val handle: PhoneAccountHandle, val label: String, val slot: Int)
    @Suppress("MissingPermission")
    fun list(ctx: Context): List<Sim> = try {
        val t = ctx.getSystemService(TelecomManager::class.java)!!
        if (!PhoneRole.has(ctx, Manifest.permission.READ_PHONE_STATE)) emptyList()
        else t.callCapablePhoneAccounts.mapIndexed { i, h -> Sim(h, "SIM ${i + 1}" + (t.getPhoneAccount(h)?.label?.toString()?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), i) }
    } catch (e: Exception) { emptyList() }
    fun byId(ctx: Context, id: String) = list(ctx).firstOrNull { it.handle.id == id }
    /** Short "SIM 1" tag for a call-log entry. */
    fun tag(ctx: Context, accountId: String?, cache: List<Sim>): String? = if (cache.size < 2 || accountId == null) null else cache.firstOrNull { it.handle.id == accountId }?.let { "SIM ${it.slot + 1}" }
}

/** Starts calls, with the right SIM. */
object Dial {
    /** Call [number]. With two SIMs: the contact's remembered SIM, else your default, else a quick choice. */
    @Suppress("MissingPermission")
    fun call(act: Activity, host: ViewGroup?, number: String, name: String? = null, forceAsk: Boolean = false) {
        val n = number.trim(); if (n.isEmpty()) return
        if (!PhoneRole.has(act, Manifest.permission.CALL_PHONE)) { @Suppress("DEPRECATION") act.requestPermissions(arrayOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE), 41); return }
        // Android's hidden test codes (*#*#…#*#*) go to the phone's own handlers, as in the built-in dialer.
        Regex("^\\*#\\*#(\\d+)#\\*#\\*$").find(n)?.let { m ->
            try { act.getSystemService(TelephonyManager::class.java)?.sendDialerSpecialCode(m.groupValues[1]); return } catch (e: Exception) {}
        }
        val sims = Sims.list(act)
        val prefs = Prefs.get(act)
        val remembered = SimMemory.get(act, n)?.let { Sims.byId(act, it) }
        val def = prefs.phoneSim.takeIf { it.isNotBlank() }?.let { Sims.byId(act, it) }
        val pick = if (forceAsk) null else remembered ?: def
        if (sims.size > 1 && pick == null && host != null) {
            val s = Sheet(host).title("Call with which SIM?", name ?: n)
            sims.forEach { sim -> s.item(sim.label, null) { place(act, n, sim.handle) } }
            sims.forEach { sim -> s.item("${sim.label.substringBefore(" ·")}, always for this number", "Remembered; change it in the number's details", glyph = Glyphs.CHECK) { SimMemory.set(act, n, sim.handle.id); place(act, n, sim.handle) } }
            s.show(); return
        }
        place(act, n, pick?.handle ?: sims.firstOrNull()?.takeIf { sims.size == 1 }?.handle)
    }

    @Suppress("MissingPermission")
    fun place(ctx: Context, number: String, sim: PhoneAccountHandle?) {
        val scheme = if (number == "voicemail") "voicemail" else "tel"
        val uri = Uri.fromParts(scheme, if (scheme == "voicemail") "" else number, null)
        val extras = Bundle().apply { if (sim != null) putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, sim) }
        try { ctx.getSystemService(TelecomManager::class.java)!!.placeCall(uri, extras) }
        catch (e: Exception) {
            Diag.caught("place call", e)
            try { ctx.startActivity(Intent(Intent.ACTION_CALL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e2: Exception) {}
        }
    }

    fun sms(ctx: Context, number: String, body: String? = null) = try {
        ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number))).apply { if (body != null) putExtra("sms_body", body) }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {}

    /** WhatsApp chat; a 10-digit Indian number gets +91. */
    fun whatsapp(ctx: Context, number: String): Boolean {
        var d = number.filter { it.isDigit() }
        if (number.trim().startsWith("0") && d.length == 11) d = d.drop(1)
        if (d.length == 10) d = "91$d"
        return try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$d")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (e: Exception) { false }
    }
    fun hasWhatsapp(ctx: Context) = listOf("com.whatsapp", "com.whatsapp.w4b").any { try { ctx.packageManager.getPackageInfo(it, 0); true } catch (e: Exception) { false } }

    fun addContact(ctx: Context, number: String) = try {
        ctx.startActivity(Intent(Intent.ACTION_INSERT_OR_EDIT).setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE).putExtra(ContactsContract.Intents.Insert.PHONE, number).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {}
    fun newContact(ctx: Context, number: String? = null) = try {
        ctx.startActivity(Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI).apply { if (number != null) putExtra(ContactsContract.Intents.Insert.PHONE, number) }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {}
    fun openContact(ctx: Context, id: Long, lookup: String) = try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.getLookupUri(id, lookup)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {}
    fun copy(ctx: Context, host: ViewGroup, number: String) {
        try { ctx.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Number", number)); Snack.show(host, "Number copied") } catch (e: Exception) {}
    }
}

/** Small per-number memories, kept in LIFE.OS's private settings: notes and SIM choice. Keyed by the last 10 digits. */
object Notes {
    fun get(ctx: Context, number: String?): String? = CallLooks.key(number).takeIf { it.isNotEmpty() }?.let { Prefs.get(ctx).json("phoneNotes").optString(it).takeIf { s -> s.isNotBlank() } }
    fun set(ctx: Context, number: String?, note: String?) {
        val k = CallLooks.key(number); if (k.isEmpty()) return
        val o = Prefs.get(ctx).json("phoneNotes"); if (note.isNullOrBlank()) o.remove(k) else o.put(k, note.trim()); Prefs.get(ctx).setJson("phoneNotes", o)
    }
    fun edit(host: ViewGroup, number: String, title: String, after: () -> Unit = {}) {
        val ctx = host.context
        Sheet(host).title("Note for $title", "Shows on the call screen when they call, and in their details. Stays on this phone.")
            .input("Anything to remember", get(ctx, number) ?: "", multiline = true) { t -> set(ctx, number, t); after() }.show()
    }
}
object SimMemory {
    fun get(ctx: Context, number: String?): String? = CallLooks.key(number).takeIf { it.isNotEmpty() }?.let { Prefs.get(ctx).json("phoneSimFor").optString(it).takeIf { s -> s.isNotBlank() } }
    fun set(ctx: Context, number: String?, id: String?) {
        val k = CallLooks.key(number); if (k.isEmpty()) return
        val o = Prefs.get(ctx).json("phoneSimFor"); if (id == null) o.remove(k) else o.put(k, id); Prefs.get(ctx).setJson("phoneSimFor", o)
    }
}
/** Long-press 2–9 on the keypad to call someone. */
object SpeedDial {
    fun get(ctx: Context, d: Int): Pair<String, String>? = Prefs.get(ctx).json("phoneSpeed").optJSONObject("$d")?.let { it.optString("n") to it.optString("p") }?.takeIf { it.second.isNotBlank() }
    fun set(ctx: Context, d: Int, name: String?, number: String?) {
        val o = Prefs.get(ctx).json("phoneSpeed"); if (number.isNullOrBlank()) o.remove("$d") else o.put("$d", JSONObject().put("n", name ?: "").put("p", number)); Prefs.get(ctx).setJson("phoneSpeed", o)
    }
}
object Replies {
    val DEFAULT = listOf("Can't talk right now. I'll call you back.", "In a meeting, will call later.", "Driving, call you soon.", "What's up? Text me.")
    fun list(ctx: Context): List<String> = Prefs.get(ctx).phoneReplies.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { DEFAULT }
}

/** Blocking: Android's own blocked-numbers list (shared with the system, kept if you switch phone apps) plus a few rules. */
object Blocks {
    fun can(ctx: Context) = try { BlockedNumberContract.canCurrentUserBlockNumbers(ctx) } catch (e: Exception) { false }
    fun isBlocked(ctx: Context, n: String?) = !n.isNullOrBlank() && try { BlockedNumberContract.isBlocked(ctx, n) } catch (e: Exception) { false }
    fun block(ctx: Context, n: String) = try {
        ctx.contentResolver.insert(BlockedNumberContract.BlockedNumbers.CONTENT_URI, ContentValues().apply { put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, n) }) != null
    } catch (e: Exception) { Diag.caught("block", e); false }
    fun unblock(ctx: Context, n: String) = try { BlockedNumberContract.unblock(ctx, n) > 0 } catch (e: Exception) { false }
    fun list(ctx: Context): List<String> = try {
        ctx.contentResolver.query(BlockedNumberContract.BlockedNumbers.CONTENT_URI, arrayOf(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER), null, null, null)?.use { c ->
            val l = ArrayList<String>(); while (c.moveToNext()) c.getString(0)?.let { l.add(it) }; l
        } ?: emptyList()
    } catch (e: Exception) { emptyList() }
}

object Rules {
    /**
     * India's 140xxxxxxx series is for registered promotional calls (TRAI). 1600/1601 numbers are banks', government
     * and service calls, which apps may not tag or block, so they're never touched.
     */
    fun isPromo(n: String?): Boolean {
        var d = n.orEmpty().filter { it.isDigit() }
        if (n.orEmpty().trim().startsWith("+91") || (d.length == 12 && d.startsWith("91"))) d = d.drop(2) else if (d.length == 11 && d.startsWith("0")) d = d.drop(1)
        return d.length == 10 && d.startsWith("140")
    }
    fun isService(n: String?): Boolean { val d = n.orEmpty().filter { it.isDigit() }.takeLast(10); return d.length == 10 && (d.startsWith("1600") || d.startsWith("1601")) }

}

/** Contacts and call history, read on a background thread. */
object PhoneBook {
    val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    class Num(val number: String, val label: String) { val key = CallLooks.key(number) }
    class Person(val id: Long, val lookup: String, val name: String, val photo: String?, val starred: Boolean, val numbers: List<Num>) {
        val words = name.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        val t9Words = words.map { t9(it) }
        val t9Initials = t9Words.joinToString("") { it.take(1) }
        val digits = numbers.map { it.number.filter { c -> c.isDigit() } }
        val letter: String get() = name.firstOrNull()?.uppercaseChar()?.let { if (it.isLetter()) it.toString() else "#" } ?: "#"
    }
    class Entry(val ids: MutableList<Long>, val number: String, var name: String?, val types: MutableList<Int>, val date: Long, val duration: Long, val account: String?, var photo: String? = null, var label: String? = null) {
        /** Talk time of every call in the row (duration is the newest call's). */
        var talk: Long = duration
        val type get() = types.first()
        val missed get() = type == CallLog.Calls.MISSED_TYPE || type == CallLog.Calls.REJECTED_TYPE
        val key = CallLooks.key(number)
        /** Extra words for the row ("3 missed", a call's length). */
        var note: String? = null
        val missedCount get() = types.count { it == CallLog.Calls.MISSED_TYPE || it == CallLog.Calls.REJECTED_TYPE }
        fun sameCaller(o: Entry) = key == o.key && (key.isNotEmpty() || number == o.number)
    }

    /** How recents are grouped: 0 by day (calls in a row on one day are one row), 1 by person, 2 every call. */
    const val BY_DAY = 0; const val BY_PERSON = 1; const val EVERY_CALL = 2

    /** Groups single calls (newest first). Each row takes the newest call's details; lengths add up. */
    fun group(raw: List<Entry>, mode: Int): List<Entry> {
        if (mode == EVERY_CALL) return raw
        val out = ArrayList<Entry>()
        val byKey = HashMap<String, Entry>()
        for (c in raw) {
            // By person: one row per person per day, so "Tauheed (12)" under Today counts only today's calls.
            val pk = (c.key.ifEmpty { "#" + c.number }) + "|" + dayIndex(c.date)
            val into = if (mode == BY_PERSON) byKey[pk]
                else out.lastOrNull()?.takeIf { it.sameCaller(c) && sameDay(it.date, c.date) && it.types.size < 99 }
            if (into != null) { into.ids.addAll(c.ids); into.types.addAll(c.types); into.talk += c.duration; continue }
            val e = Entry(c.ids.toMutableList(), c.number, c.name, c.types.toMutableList(), c.date, c.duration, c.account, c.photo, c.label)
            e.talk = c.duration
            out.add(e); if (mode == BY_PERSON) byKey[pk] = e
        }
        return out
    }

    /** Single calls as last read (newest first); [log] groups them by day. */
    @Volatile var raw: List<Entry> = emptyList(); private set
    class Who(val name: String, val label: String?, val photo: String?, val id: Long, val lookup: String)

    @Volatile var people: List<Person> = emptyList(); private set
    @Volatile var log: List<Entry> = emptyList(); private set
    private val whoCache = LruCache<String, Any>(300)
    private val NONE = Any()

    fun t9(s: String) = T9.of(s)

    /** Contact for a number (name, label, photo), or null. Cached. */
    fun lookup(ctx: Context, number: String?): Who? {
        if (number.isNullOrBlank() || !PhoneRole.has(ctx, Manifest.permission.READ_CONTACTS)) return null
        val k = CallLooks.key(number).ifEmpty { number }
        whoCache.get(k)?.let { return if (it === NONE) null else it as Who }
        val w = try {
            ctx.contentResolver.query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME, ContactsContract.PhoneLookup.TYPE, ContactsContract.PhoneLookup.LABEL, ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI, ContactsContract.PhoneLookup._ID, ContactsContract.PhoneLookup.LOOKUP_KEY), null, null, null)?.use { c ->
                if (c.moveToFirst()) Who(c.getString(0) ?: number, ContactsContract.CommonDataKinds.Phone.getTypeLabel(ctx.resources, c.getInt(1), c.getString(2)).toString(), c.getString(3), c.getLong(4), c.getString(5) ?: "") else null
            }
        } catch (e: Exception) { null }
        whoCache.put(k, w ?: NONE); return w
    }
    fun forget() { whoCache.evictAll() }

    fun loadPeople(ctx: Context): List<Person> {
        if (!PhoneRole.has(ctx, Manifest.permission.READ_CONTACTS)) return emptyList()
        val map = LinkedHashMap<Long, MutableList<Array<Any?>>>()
        try {
            ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY, ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.LABEL, ContactsContract.CommonDataKinds.Phone.STARRED,
                    ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI, ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY, ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY),
                null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY + " COLLATE LOCALIZED ASC")?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    map.getOrPut(id) { ArrayList() }.add(arrayOf(c.getString(1), c.getString(2), ContactsContract.CommonDataKinds.Phone.getTypeLabel(ctx.resources, c.getInt(3), c.getString(4)).toString(), c.getInt(5) == 1, c.getString(6), c.getString(7), c.getInt(8) == 1))
                }
            }
        } catch (e: Exception) { Diag.caught("contacts", e) }
        return map.mapNotNull { (id, rows) ->
            val first = rows.first(); val name = (first[0] as? String)?.takeIf { it.isNotBlank() } ?: (first[1] as? String) ?: return@mapNotNull null
            // One entry per number (the same number saved twice in different formats shows once); the default number first.
            val nums = rows.sortedByDescending { it[6] as Boolean }.mapNotNull { r -> (r[1] as? String)?.let { Num(it, r[2] as String) } }.distinctBy { it.key.ifEmpty { it.number } }
            Person(id, first[5] as? String ?: "", name, first[4] as? String, rows.any { it[3] as Boolean }, nums)
        }.also { people = it }
    }

    fun loadLog(ctx: Context, limit: Int = 800): List<Entry> { val r = queryLog(ctx, limit, null, null); raw = r; val out = group(r, BY_DAY); log = out; return out }

    /** Single calls in [from, to), newest first. For searching by date beyond what recents holds. */
    fun logBetween(ctx: Context, from: Long, to: Long): List<Entry> =
        queryLog(ctx, 3000, CallLog.Calls.DATE + " >= ? AND " + CallLog.Calls.DATE + " < ?", arrayOf("$from", "$to"))

    private fun queryLog(ctx: Context, limit: Int, sel: String?, args: Array<String>?): List<Entry> {
        if (!PhoneRole.has(ctx, Manifest.permission.READ_CALL_LOG)) return emptyList()
        val out = ArrayList<Entry>()
        try {
            ctx.contentResolver.query(CallLog.Calls.CONTENT_URI.buildUpon().appendQueryParameter(CallLog.Calls.LIMIT_PARAM_KEY, "$limit").build(),
                arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.PHONE_ACCOUNT_ID, CallLog.Calls.CACHED_PHOTO_URI, CallLog.Calls.CACHED_NUMBER_LABEL, CallLog.Calls.CACHED_NUMBER_TYPE),
                sel, args, CallLog.Calls.DATE + " DESC")?.use { c ->
                while (c.moveToNext()) {
                    val num = c.getString(1) ?: ""; val type = c.getInt(3); val date = c.getLong(4)
                    val label = c.getString(8)?.takeIf { it.isNotBlank() } ?: if (!c.isNull(9) && c.getInt(9) != 0) ContactsContract.CommonDataKinds.Phone.getTypeLabel(ctx.resources, c.getInt(9), "").toString() else null
                    out.add(Entry(mutableListOf(c.getLong(0)), num, c.getString(2)?.takeIf { it.isNotBlank() }, mutableListOf(type), date, c.getLong(5), c.getString(6), c.getString(7), label))
                }
            }
        } catch (e: Exception) { Diag.caught("call log", e) }
        // Names the call log hasn't cached yet (looked up once per number).
        val seen = HashMap<String, Who?>()
        out.filter { it.name == null && it.number.isNotBlank() }.forEach { e -> seen.getOrPut(e.number) { lookup(ctx, e.number) }?.let { e.name = it.name; e.photo = it.photo; e.label = it.label } }
        return out
    }

    /** Every call with this number (newest first), looking through the last 5,000 calls. */
    fun history(ctx: Context, number: String, max: Int = 2000): List<CallHistory.Call> {
        if (!PhoneRole.has(ctx, Manifest.permission.READ_CALL_LOG)) return emptyList()
        val k = CallLooks.key(number)
        val out = ArrayList<CallHistory.Call>()
        try {
            ctx.contentResolver.query(CallLog.Calls.CONTENT_URI.buildUpon().appendQueryParameter(CallLog.Calls.LIMIT_PARAM_KEY, "5000").build(),
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION), null, null, CallLog.Calls.DATE + " DESC")?.use { c ->
                while (c.moveToNext() && out.size < max) if (CallLooks.key(c.getString(0) ?: "") == k) out.add(CallHistory.Call(c.getInt(1), c.getLong(2), c.getLong(3)))
            }
        } catch (e: Exception) { Diag.caught("number history", e) }
        return out
    }

    fun deleteLog(ctx: Context, ids: List<Long>) = try {
        ctx.contentResolver.delete(CallLog.Calls.CONTENT_URI, CallLog.Calls._ID + " IN (" + ids.joinToString(",") + ")", null) > 0
    } catch (e: Exception) { Diag.caught("delete log", e); false }
    fun clearLog(ctx: Context) = try { ctx.contentResolver.delete(CallLog.Calls.CONTENT_URI, null, null) } catch (e: Exception) { 0 }

    /** Marks missed calls seen (and clears Android's missed-call badge). */
    @Suppress("MissingPermission")
    fun markSeen(ctx: Context) {
        io.execute {
            try { ctx.contentResolver.update(CallLog.Calls.CONTENT_URI, ContentValues().apply { put(CallLog.Calls.NEW, 0); put(CallLog.Calls.IS_READ, 1) }, CallLog.Calls.NEW + "=1 AND " + CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE, null) } catch (e: Exception) {}
            try { ctx.getSystemService(TelecomManager::class.java)?.cancelMissedCallsNotification() } catch (e: Exception) {}
            CallNotify.cancelMissed(ctx)
        }
    }
    fun unseenMissed(ctx: Context): Int = if (!PhoneRole.has(ctx, Manifest.permission.READ_CALL_LOG)) 0 else try {
        ctx.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls._ID), CallLog.Calls.NEW + "=1 AND " + CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE, null, null)?.use { it.count } ?: 0
    } catch (e: Exception) { 0 }

    fun star(ctx: Context, id: Long, on: Boolean) = try {
        ctx.contentResolver.update(ContactsContract.Contacts.CONTENT_URI, ContentValues().apply { put(ContactsContract.Contacts.STARRED, if (on) 1 else 0) }, ContactsContract.Contacts._ID + "=?", arrayOf("$id")) > 0
    } catch (e: Exception) { false }

    /** Keypad and search matching: names by letters or T9 (name start, word start, initials), numbers by digits. */
    fun search(query: String, digitsOnly: Boolean): List<Pair<Person, Num>> {
        val q = query.trim().lowercase(); if (q.isEmpty()) return emptyList()
        val qd = q.filter { it.isDigit() }
        val scored = ArrayList<Triple<Int, Person, Num>>()
        for (p in people) {
            var best = 0; var num = p.numbers.firstOrNull() ?: continue
            if (digitsOnly) {
                if (p.t9Words.isNotEmpty() && p.t9Words[0].startsWith(qd)) best = 100
                else if (p.t9Words.any { it.startsWith(qd) }) best = 80
                else if (qd.length >= 2 && p.t9Initials.startsWith(qd)) best = 70
                else if (p.t9Words.joinToString("").startsWith(qd)) best = 60
            } else {
                if (p.name.lowercase().startsWith(q)) best = 100
                else if (p.words.any { it.startsWith(q) }) best = 80
                else if (p.name.lowercase().contains(q)) best = 50
            }
            if (qd.length >= 3) p.numbers.forEachIndexed { i, n -> if (p.digits[i].contains(qd)) { if (best < 40) { best = 40; num = n } } }
            if (best > 0) scored.add(Triple(best + (if (p.starred) 5 else 0), p, num))
        }
        return scored.sortedWith(compareByDescending<Triple<Int, Person, Num>> { it.first }.thenBy { it.second.name.lowercase() }).take(40).map { it.second to it.third }
    }

    fun async(work: () -> Unit, then: () -> Unit) { io.execute { try { work() } catch (e: Exception) { Diag.caught("phone data", e) }; main.post(then) } }

    /** Local calendar day number, for grouping. */
    fun dayIndex(t: Long): Long { val tz = java.util.TimeZone.getDefault(); return Math.floorDiv(t + tz.getOffset(t), 86_400_000L) }
    private val cal = java.util.Calendar.getInstance()
    fun sameDay(a: Long, b: Long): Boolean { synchronized(cal) { cal.timeInMillis = a; val y = cal.get(java.util.Calendar.YEAR); val d = cal.get(java.util.Calendar.DAY_OF_YEAR); cal.timeInMillis = b; return y == cal.get(java.util.Calendar.YEAR) && d == cal.get(java.util.Calendar.DAY_OF_YEAR) } }
}

/** Letters to keypad digits (abc = 2 … wxyz = 9), so typing 625 finds "MAK". Pure, tested in CI. */
object T9 {
    fun of(s: String): String = buildString { s.lowercase().forEach { c -> append(when (c) {
        in "abc" -> '2'; in "def" -> '3'; in "ghi" -> '4'; in "jkl" -> '5'; in "mno" -> '6'; in "pqrs" -> '7'; in "tuv" -> '8'; in "wxyz" -> '9'
        in '0'..'9' -> c; else -> '1' }) } }
}

/** "Just now", "12 min", "3:40 pm", "Yesterday", "Mon", "12 Mar". */
object When {
    fun short(t: Long, now: Long = System.currentTimeMillis()): String {
        val d = now - t
        if (d < 60_000) return "Just now"
        if (d < 3_600_000) return "${d / 60_000} min ago"
        if (PhoneBook.sameDay(t, now)) return java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(t).lowercase()
        if (PhoneBook.sameDay(t, now - 86_400_000)) return "Yesterday"
        if (d < 6 * 86_400_000L) return java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(t)
        return java.text.SimpleDateFormat(if (d < 300 * 86_400_000L) "d MMM" else "d MMM yyyy", java.util.Locale.getDefault()).format(t)
    }
    fun full(t: Long) = java.text.SimpleDateFormat("d MMM, h:mm a", java.util.Locale.getDefault()).format(t)
    fun duration(s: Long) = if (s <= 0) "0s" else if (s < 60) "${s}s" else if (s < 3600) "${s / 60}m ${s % 60}s" else "${s / 3600}h ${(s % 3600) / 60}m"
    fun clock(s: Long) = if (s >= 3600) String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60) else String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60)
    fun day(t: Long, now: Long = System.currentTimeMillis()) = when {
        PhoneBook.sameDay(t, now) -> "Today"; PhoneBook.sameDay(t, now - 86_400_000) -> "Yesterday"
        now - t < 7 * 86_400_000L -> "This week"; else -> "Earlier" }
}

/** Round contact picture: their photo, or initials on a colour chosen from their name. */
class Avatar(ctx: Context) : View(ctx) {
    private var name = ""; private var bmp: Bitmap? = null; private var unknown = false; private var uri: String? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val tp = Theme.text(0xFFFFFFFF.toInt(), 16f, Type.medium).apply { textAlign = Paint.Align.CENTER }
    var ring = 0
    fun set(name: String?, photo: String?) {
        this.name = name?.trim().orEmpty(); unknown = this.name.isEmpty() || this.name.firstOrNull()?.let { it.isDigit() || it == '+' } == true
        if (photo != uri) { uri = photo; bmp = null; if (photo != null) load(photo) }
        invalidate()
    }
    private fun load(u: String) {
        cache.get(u)?.let { bmp = it; return }
        val want = u
        PhoneBook.io.execute {
            val b = try { context.contentResolver.openInputStream(Uri.parse(u))?.use { BitmapFactory.decodeStream(it) } } catch (e: Exception) { null }
            if (b != null) { cache.put(u, b); post { if (uri == want) { bmp = b; invalidate() } } }
        }
    }
    override fun onDraw(c: Canvas) {
        val r = min(width, height) / 2f; val cx = width / 2f; val cy = height / 2f
        val b = bmp
        if (b != null) {
            val s = 2 * r / min(b.width, b.height)
            p.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(android.graphics.Matrix().apply { setScale(s, s); postTranslate(cx - b.width * s / 2, cy - b.height * s / 2) }) }
            c.drawCircle(cx, cy, r, p); p.shader = null
        } else {
            p.color = colorFor(name); c.drawCircle(cx, cy, r, p)
            if (unknown) PhoneGlyphs.draw(c, PhoneGlyphs.PERSON, cx, cy, r * 1.05f, 0xEEFFFFFF.toInt())
            else { tp.textSize = r * 0.82f; c.drawText(initials(name), cx, cy - (tp.descent() + tp.ascent()) / 2, tp) }
        }
        if (ring != 0) { p.style = Paint.Style.STROKE; p.strokeWidth = Theme.dp(2); p.color = ring; c.drawCircle(cx, cy, r - Theme.dp(1), p); p.style = Paint.Style.FILL }
    }
    companion object {
        val cache = LruCache<String, Bitmap>(80)
        private val COLORS = intArrayOf(0xFF5B7DB1.toInt(), 0xFF6A9A7B.toInt(), 0xFFB07A5B.toInt(), 0xFF8C6FB0.toInt(), 0xFFB0606F.toInt(), 0xFF5E9AA8.toInt(), 0xFF9A8B4F.toInt(), 0xFF6F7C8C.toInt())
        fun colorFor(s: String) = if (s.isEmpty()) 0xFF6F7C8C.toInt() else COLORS[abs(s.lowercase().hashCode()) % COLORS.size]
        fun initials(s: String): String { val w = s.split(Regex("\\s+")).filter { it.isNotEmpty() && it[0].isLetterOrDigit() }; return (w.take(1) + w.drop(1).takeLast(1)).joinToString("") { it.take(1).uppercase() }.ifEmpty { s.take(1).uppercase() } }
    }
}

/** Line icons for the phone, in the same 24-grid, 1.5-stroke style as theme/Glyphs. */
object PhoneGlyphs {
    const val CALL = "p_call"; const val END = "p_end"; const val MIC_OFF = "p_micoff"; const val SPEAKER = "p_speaker"; const val KEYPAD = "p_keypad"
    const val HOLD = "p_hold"; const val ADD = "p_add"; const val MERGE = "p_merge"; const val SWAP = "p_swap"; const val NOTE = "p_note"; const val MSG = "p_msg"
    const val BACKSPACE = "p_back"; const val PERSON = "p_person"; const val RECENT = "p_recent"; const val STAR = "p_star"; const val BLOCK = "p_block"
    const val IN = "p_in"; const val OUT = "p_out"; const val MISSED = "p_missed"; const val EARPIECE = "p_ear"; const val BT = "p_bt"; const val HEADSET = "p_headset"; const val ALARM = "p_alarm"; const val HOME = "p_home"

    private val pt = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private fun handset(p: Path) {
        p.moveTo(6.5f, 3.5f); p.lineTo(9.5f, 3.5f); p.lineTo(11f, 7.8f); p.lineTo(9f, 9.4f)
        p.cubicTo(10f, 11.6f, 12.4f, 14f, 14.6f, 15f); p.lineTo(16.2f, 13f); p.lineTo(20.5f, 14.5f); p.lineTo(20.5f, 17.5f)
        p.cubicTo(20.5f, 19.2f, 19.2f, 20.5f, 17.5f, 20.5f); p.cubicTo(10f, 20f, 4f, 14f, 3.5f, 6.5f); p.cubicTo(3.5f, 4.8f, 4.8f, 3.5f, 6.5f, 3.5f); p.close()
    }
    fun draw(c: Canvas, name: String, cx: Float, cy: Float, size: Float, color: Int, fill: Boolean = false) {
        when (name) {
            STAR -> if (!fill) { Glyphs.draw(c, Glyphs.STAR, cx, cy, size, color); return }
            BT -> { Glyphs.draw(c, Glyphs.BLUETOOTH, cx, cy, size, color); return }
            SPEAKER -> { Glyphs.draw(c, Glyphs.VOLUME, cx, cy, size, color); return }
            HOLD -> { Glyphs.draw(c, Glyphs.PAUSE, cx, cy, size, color); return }
            ADD -> { Glyphs.draw(c, Glyphs.PLUS, cx, cy, size, color); return }
            NOTE -> { Glyphs.draw(c, Glyphs.EDIT, cx, cy, size, color); return }
            RECENT -> { Glyphs.draw(c, Glyphs.CLOCK, cx, cy, size, color); return }
            ALARM -> { Glyphs.draw(c, Glyphs.ALARM, cx, cy, size, color); return }
            HOME -> { Glyphs.draw(c, Glyphs.HOME, cx, cy, size, color); return }
        }
        val s = size / 24f
        c.save(); c.translate(cx - 12f * s, cy - 12f * s); c.scale(s, s)
        pt.color = color; pt.strokeWidth = Theme.dp(1.5f) / s; pt.style = Paint.Style.STROKE
        path.rewind()
        when (name) {
            CALL -> { handset(path); if (fill) pt.style = Paint.Style.FILL }
            END -> { c.rotate(135f, 12f, 12f); handset(path); pt.style = Paint.Style.FILL }
            MIC_OFF -> {
                c.drawRoundRect(RectF(9f, 3f, 15f, 14f), 3f, 3f, pt)
                path.moveTo(6f, 11f); path.cubicTo(6f, 18f, 18f, 18f, 18f, 11f); path.moveTo(12f, 17f); path.lineTo(12f, 21f); path.moveTo(4f, 4f); path.lineTo(20f, 20f)
            }
            KEYPAD -> { pt.style = Paint.Style.FILL; for (r in 0..3) for (k in 0..2) if (r < 3 || k == 1) c.drawCircle(6f + k * 6f, 4f + r * 5.5f, 1.4f, pt) }
            MERGE -> { path.moveTo(6f, 4f); path.lineTo(6f, 9f); path.cubicTo(6f, 13f, 12f, 13f, 12f, 17f); path.lineTo(12f, 21f); path.moveTo(18f, 4f); path.lineTo(18f, 9f); path.cubicTo(18f, 13f, 12f, 13f, 12f, 17f); path.moveTo(9f, 18f); path.lineTo(12f, 21f); path.lineTo(15f, 18f) }
            SWAP -> { path.moveTo(4f, 8f); path.lineTo(18f, 8f); path.moveTo(15f, 5f); path.lineTo(18f, 8f); path.lineTo(15f, 11f); path.moveTo(20f, 16f); path.lineTo(6f, 16f); path.moveTo(9f, 13f); path.lineTo(6f, 16f); path.lineTo(9f, 19f) }
            MSG -> { path.moveTo(4f, 5f); path.lineTo(20f, 5f); path.lineTo(20f, 16f); path.lineTo(10f, 16f); path.lineTo(6f, 20f); path.lineTo(6f, 16f); path.lineTo(4f, 16f); path.close() }
            BACKSPACE -> { path.moveTo(9f, 5f); path.lineTo(20f, 5f); path.lineTo(20f, 19f); path.lineTo(9f, 19f); path.lineTo(3f, 12f); path.close(); path.moveTo(12f, 9f); path.lineTo(17f, 15f); path.moveTo(17f, 9f); path.lineTo(12f, 15f) }
            PERSON -> { c.drawCircle(12f, 8.5f, 4f, pt); path.moveTo(4.5f, 20.5f); path.cubicTo(5f, 15.5f, 8f, 14f, 12f, 14f); path.cubicTo(16f, 14f, 19f, 15.5f, 19.5f, 20.5f) }
            STAR -> { pt.style = Paint.Style.FILL; for (i in 0 until 10) { val a = Math.toRadians(-90.0 + i * 36); val r = if (i % 2 == 0) 9f else 3.8f; val x = 12f + (r * Math.cos(a)).toFloat(); val y = 12.5f + (r * Math.sin(a)).toFloat(); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }; path.close() }
            BLOCK -> { c.drawCircle(12f, 12f, 8.5f, pt); path.moveTo(6f, 6f); path.lineTo(18f, 18f) }
            IN -> { path.moveTo(18f, 6f); path.lineTo(7f, 17f); path.moveTo(7f, 9f); path.lineTo(7f, 17f); path.lineTo(15f, 17f) }
            OUT -> { path.moveTo(6f, 18f); path.lineTo(17f, 7f); path.moveTo(9f, 7f); path.lineTo(17f, 7f); path.lineTo(17f, 15f) }
            MISSED -> { path.moveTo(4f, 8f); path.lineTo(11f, 15f); path.lineTo(20f, 6f); path.moveTo(14f, 6f); path.lineTo(20f, 6f); path.lineTo(20f, 12f) }
            EARPIECE -> { path.moveTo(8f, 20f); path.cubicTo(4f, 17f, 6f, 13f, 7f, 10f); path.cubicTo(8f, 5f, 12f, 3f, 15f, 4f); path.cubicTo(19f, 5f, 20f, 10f, 17f, 13f); path.cubicTo(15f, 15f, 14f, 16f, 14f, 18f); path.cubicTo(14f, 20f, 11f, 21f, 9f, 20f) }
            HEADSET -> { path.moveTo(4f, 15f); path.lineTo(4f, 12f); path.cubicTo(4f, 1.5f, 20f, 1.5f, 20f, 12f); path.lineTo(20f, 15f); c.drawRoundRect(RectF(3.5f, 13f, 7.5f, 20f), 1.5f, 1.5f, pt); c.drawRoundRect(RectF(16.5f, 13f, 20.5f, 20f), 1.5f, 1.5f, pt) }
        }
        c.drawPath(path, pt)
        c.restore()
    }
}

/** Android's blocked numbers: unblock any, or add one. */
fun blockedSheet(host: ViewGroup, after: () -> Unit = {}) {
    val ctx = host.context
    val list = Blocks.list(ctx)
    val s = Sheet(host).title("Blocked numbers", if (list.isEmpty()) "None yet. Block from a number's details in Phone, or add one here." else "No calls or texts from these. Tap one to unblock.")
    list.forEach { n -> s.item(PhoneBook.lookup(ctx, n)?.name ?: n, if (PhoneBook.lookup(ctx, n) != null) n else null, glyph = Glyphs.LOCK) {
        Blocks.unblock(ctx, n); Snack.show(host, "Unblocked $n"); after() } }
    s.item("Block a number", glyph = Glyphs.PLUS) {
        Sheet(host).title("Block a number").input("Phone number", numeric = true) { n -> if (n.isNotBlank() && Blocks.block(ctx, n.trim())) { Snack.show(host, "Blocked"); after() } }.show()
    }
    s.show()
}

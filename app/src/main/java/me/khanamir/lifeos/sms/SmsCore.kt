package me.khanamir.lifeos.sms

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.role.RoleManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import me.khanamir.lifeos.call.CallLooks
import me.khanamir.lifeos.data.Diag
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.phone.PhoneBook
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/**
 * LIFE.OS Messages. Make LIFE.OS your default SMS app (Android asks; switch back any time in Settings → Apps →
 * Default apps) and it receives, sorts, notifies and sends your texts. Until then it can read and send, while your
 * current messages app keeps receiving. Everything stays in Android's own message store on the phone.
 */
object SmsRole {
    /** Life Text is only in the Messages build (LifeOS-Launcher-Messages.apk); see src/messages/AndroidManifest.xml. */
    fun included(ctx: Context) = try { ctx.packageManager.getActivityInfo(android.content.ComponentName(ctx, MessagesActivity::class.java), 0); true } catch (e: Exception) { false }
    fun isDefault(ctx: Context) = try { Telephony.Sms.getDefaultSmsPackage(ctx) == ctx.packageName } catch (e: Exception) { false }
    fun available(ctx: Context) = try { ctx.getSystemService(RoleManager::class.java)?.isRoleAvailable(RoleManager.ROLE_SMS) == true } catch (e: Exception) { false }
    fun ask(act: Activity, req: Int): Boolean = try {
        val i = act.getSystemService(RoleManager::class.java)?.createRequestRoleIntent(RoleManager.ROLE_SMS) ?: return false
        @Suppress("DEPRECATION") act.startActivityForResult(i, req); true
    } catch (e: Exception) { false }
    fun has(ctx: Context, p: String) = ctx.checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED
    fun canRead(ctx: Context) = has(ctx, Manifest.permission.READ_SMS)
    val PERMS: Array<String> get() = buildList {
        add(Manifest.permission.READ_SMS); add(Manifest.permission.SEND_SMS); add(Manifest.permission.READ_CONTACTS); add(Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()
    fun missing(ctx: Context) = PERMS.filter { !has(ctx, it) }
}

class MmsPart(val id: Long, val contentType: String, val name: String?)
class Msg(val id: Long, val thread: Long, val address: String, val body: String, val date: Long, val box: Int, val read: Boolean,
          val status: Int, val sub: Int, val mms: Boolean = false, val parts: List<MmsPart> = emptyList(), val subject: String? = null, val error: Int = 0) {
    val incoming get() = box == Telephony.Sms.MESSAGE_TYPE_INBOX
    val key get() = (if (mms) "m" else "s") + id
    val failed get() = box == Telephony.Sms.MESSAGE_TYPE_FAILED
    val sending get() = box == Telephony.Sms.MESSAGE_TYPE_OUTBOX || box == Telephony.Sms.MESSAGE_TYPE_QUEUED
    val uri: Uri get() = Uri.parse((if (mms) "content://mms/" else "content://sms/") + id)
}

/** One row in the inbox: a person, a group, or one company across its operator codes (several Android threads). */
class Conv(val key: String) {
    val threads = LinkedHashSet<Long>()
    var addresses: List<String> = emptyList()
    var name = ""; var photo: String? = null; var snippet = ""; var date = 0L; var unread = 0; var count = 0
    val cats = LinkedHashSet<Cat>()
    var business = false; var group = false; var lastOut = false; var suffix: Char? = null
    var pinned = false; var archived = false; var muted = false
    val primary get() = addresses.firstOrNull() ?: ""
    /** Businesses with letter headers can't receive replies. */
    val canReply get() = !business || primary.any { it.isDigit() } && primary.none { it.isLetter() }
}

object SmsStore {
    val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile var convs: List<Conv> = emptyList(); private set
    @Volatile var recent: List<Msg> = emptyList(); private set
    @Volatile var loaded = false; private set
    private val catCache = HashMap<String, Set<Cat>>()

    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    fun changed() { main.post { listeners.forEach { try { it() } catch (e: Exception) { Diag.caught("sms ui", e) } } } }

    fun digits(a: String?) = CallLooks.key(a)
    fun convKey(addrs: List<String>, merge: Boolean, threadId: Long): String =
        if (addrs.size > 1) "g:" + addrs.map { digits(it).ifEmpty { it } }.sorted().joinToString(",")
        else if (merge || !Sender.isBusiness(addrs.firstOrNull())) Sender.groupKey(addrs.firstOrNull(), ::digits) else "t:$threadId"

    // Your choices, kept in LIFE.OS's private settings -------------------------------------------------
    private fun flags(ctx: Context) = Prefs.get(ctx).json("smsFlags")
    fun flag(ctx: Context, key: String, f: Char) = flags(ctx).optString(key).contains(f)
    fun setFlag(ctx: Context, keys: Collection<String>, f: Char, on: Boolean) {
        val p = Prefs.get(ctx); val o = p.json("smsFlags")
        keys.forEach { k -> val cur = o.optString(k).replace(f.toString(), ""); val v = if (on) cur + f else cur; if (v.isEmpty()) o.remove(k) else o.put(k, v) }
        p.setJson("smsFlags", o)
    }
    const val PIN = 'p'; const val ARCHIVE = 'a'; const val MUTE = 'm'

    /** "Move to category" for a sender: replaces the automatic sorting for everything they send. */
    fun senderCats(ctx: Context, key: String): Set<Cat>? = Prefs.get(ctx).json("smsSenderCats").optString(key).takeIf { it.isNotEmpty() }?.split(",")?.mapNotNull { Cat.of(it) }?.toSet()
    fun setSenderCats(ctx: Context, key: String, cats: Set<Cat>?) {
        val p = Prefs.get(ctx); val o = p.json("smsSenderCats"); if (cats.isNullOrEmpty()) o.remove(key) else o.put(key, cats.joinToString(",") { it.name }); p.setJson("smsSenderCats", o)
        synchronized(catCache) { catCache.clear() }
    }

    fun starred(ctx: Context, key: String) = Prefs.get(ctx).json("smsStars").has(key)
    fun star(ctx: Context, key: String, on: Boolean) { val p = Prefs.get(ctx); val o = p.json("smsStars"); if (on) o.put(key, System.currentTimeMillis()) else o.remove(key); p.setJson("smsStars", o) }
    fun starredKeys(ctx: Context): Set<String> = Prefs.get(ctx).json("smsStars").keys().asSequence().toSet()

    fun important(ctx: Context): Set<Cat> = Prefs.get(ctx).smsImportant.split(",").mapNotNull { Cat.of(it.trim()) }.toSet().ifEmpty { Cat.IMPORTANT_DEFAULT }

    // Your rules, read once per load instead of once per message.
    private val senderMemo = HashMap<String, Set<Cat>?>()
    @Volatile private var reportedMemo: Set<String>? = null
    private var rulesSig = ""
    /** New load: re-read your rules; if they changed anywhere (here or from Life Call's spam list), re-sort everything. */
    private fun rulesFresh(ctx: Context) {
        val p = Prefs.get(ctx)
        val sig = p.json("smsSenderCats").toString() + "|" + p.json("spamList").toString()
        synchronized(catCache) { senderMemo.clear(); reportedMemo = null; if (sig != rulesSig) { catCache.clear(); rulesSig = sig } }
    }
    private fun senderCatsFast(ctx: Context, key: String): Set<Cat>? = synchronized(catCache) { if (senderMemo.containsKey(key)) senderMemo[key] else senderCats(ctx, key).also { senderMemo[key] = it } }
    private fun reported(ctx: Context, a: String): Boolean {
        val set = reportedMemo ?: me.khanamir.lifeos.phone.Spam.reported(ctx).map { it.first }.toSet().also { reportedMemo = it }
        val k = digits(a); return k.isNotEmpty() && k in set
    }

    /** Categories of one message: your choice for the sender, Spam if you reported them, else automatic. */
    fun cats(ctx: Context, m: Msg, convKey: String): Set<Cat> {
        synchronized(catCache) { catCache[m.key]?.let { return it } }
        val r = senderCatsFast(ctx, convKey) ?: if (reported(ctx, m.address)) setOf(Cat.SPAM) else {
            val i = Sender.info(m.address)
            if (!m.incoming) setOf(if (i.business) Cat.UPDATES else Cat.PERSONAL) else Classify.of(m.body, i.business, i.suffix)
        }
        synchronized(catCache) { if (catCache.size > 20000) catCache.clear(); catCache[m.key] = r }
        return r
    }
    fun forgetCats() { synchronized(catCache) { catCache.clear(); senderMemo.clear(); reportedMemo = null } }

    // Reading ------------------------------------------------------------------------------------------
    private fun canonical(ctx: Context): Map<Long, String> {
        val m = HashMap<Long, String>()
        try { ctx.contentResolver.query(Uri.parse("content://mms-sms/canonical-addresses"), arrayOf("_id", "address"), null, null, null)?.use { c -> while (c.moveToNext()) m[c.getLong(0)] = c.getString(1) ?: "" } } catch (e: Exception) { Diag.caught("sms addresses", e) }
        return m
    }

    private fun mmsTexts(ctx: Context, where: String?): Map<Long, String> {
        val m = HashMap<Long, String>()
        try {
            ctx.contentResolver.query(Uri.parse("content://mms/part"), arrayOf("mid", "text"), "ct='text/plain'" + (where?.let { " AND $it" } ?: ""), null, null)?.use { c ->
                while (c.moveToNext()) { val id = c.getLong(0); val t = c.getString(1) ?: continue; m[id] = (m[id]?.let { "$it\n" } ?: "") + t }
            }
        } catch (e: Exception) {}
        return m
    }

    private fun readSms(ctx: Context, where: String?, args: Array<String>?, order: String): List<Msg> {
        val out = ArrayList<Msg>()
        try {
            ctx.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf("_id", "thread_id", "address", "body", "date", "type", "read", "status", "sub_id", "error_code"), where, args, order)?.use { c ->
                while (c.moveToNext()) out.add(Msg(c.getLong(0), c.getLong(1), c.getString(2) ?: "", c.getString(3) ?: "", c.getLong(4), c.getInt(5), c.getInt(6) == 1, c.getInt(7), if (c.isNull(8)) -1 else c.getInt(8), error = if (c.isNull(9)) 0 else c.getInt(9)))
            }
        } catch (e: Exception) { Diag.caught("read sms", e) }
        return out
    }

    private fun readMms(ctx: Context, where: String?, order: String, withParts: Boolean, threadAddr: Map<Long, String>): List<Msg> {
        val rows = ArrayList<Array<Any?>>()
        try {
            ctx.contentResolver.query(Telephony.Mms.CONTENT_URI, arrayOf("_id", "thread_id", "date", "msg_box", "read", "sub_id", "sub"), "(m_type=128 OR m_type=132)" + (where?.let { " AND ($it)" } ?: ""), null, order)?.use { c ->
                while (c.moveToNext()) rows.add(arrayOf(c.getLong(0), c.getLong(1), c.getLong(2) * 1000, c.getInt(3), c.getInt(4) == 1, if (c.isNull(5)) -1 else c.getInt(5), c.getString(6)))
            }
        } catch (e: Exception) { Diag.caught("read mms", e); return emptyList() }
        if (rows.isEmpty()) return emptyList()
        val ids = rows.joinToString(",") { (it[0] as Long).toString() }
        val texts = mmsTexts(ctx, "mid IN ($ids)")
        val parts = HashMap<Long, MutableList<MmsPart>>()
        if (withParts) try {
            ctx.contentResolver.query(Uri.parse("content://mms/part"), arrayOf("_id", "mid", "ct", "name", "cl"), "mid IN ($ids) AND ct!='text/plain' AND ct!='application/smil'", null, null)?.use { c ->
                while (c.moveToNext()) parts.getOrPut(c.getLong(1)) { ArrayList() }.add(MmsPart(c.getLong(0), c.getString(2) ?: "", c.getString(3) ?: c.getString(4)))
            }
        } catch (e: Exception) {}
        return rows.map { r ->
            val id = r[0] as Long; val box = r[3] as Int
            val from = if (withParts && box == 1) sender(ctx, id) ?: threadAddr[r[1] as Long] else threadAddr[r[1] as Long]
            Msg(id, r[1] as Long, from ?: "", texts[id] ?: "", r[2] as Long, if (box == 1) 1 else if (box == 2) 2 else box, r[4] as Boolean, -1, r[5] as Int, true, parts[id] ?: emptyList(), (r[6] as String?)?.let { decodeSubject(it) })
        }
    }
    private fun decodeSubject(s: String) = try { String(s.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8).takeIf { !it.contains('�') } ?: s } catch (e: Exception) { s }
    /** Who sent a group picture message. */
    private fun sender(ctx: Context, id: Long): String? = try {
        ctx.contentResolver.query(Uri.parse("content://mms/$id/addr"), arrayOf("address"), "type=137", null, null)?.use { c -> if (c.moveToFirst()) c.getString(0)?.takeIf { it != "insert-address-token" } else null }
    } catch (e: Exception) { null }

    /** Builds the inbox. Call from [io]. */
    fun load(ctx: Context) {
        if (!SmsRole.canRead(ctx)) { convs = emptyList(); recent = emptyList(); loaded = true; return }
        rulesFresh(ctx)
        val p = Prefs.get(ctx)
        val canon = canonical(ctx)
        class T(val id: Long, val date: Long, val count: Int, val addrs: List<String>, val snippet: String)
        val threads = ArrayList<T>()
        try {
            ctx.contentResolver.query(Uri.parse("content://mms-sms/conversations?simple=true"), arrayOf("_id", "date", "message_count", "recipient_ids", "snippet"), null, null, "date DESC")?.use { c ->
                while (c.moveToNext()) {
                    val addrs = (c.getString(3) ?: "").split(" ").mapNotNull { it.toLongOrNull()?.let { id -> canon[id] } }.filter { it.isNotBlank() }
                    if (c.getInt(2) == 0) continue
                    threads.add(T(c.getLong(0), c.getLong(1), c.getInt(2), addrs, c.getString(4) ?: ""))
                }
            }
        } catch (e: Exception) { Diag.caught("sms threads", e) }
        val threadAddr = threads.associate { it.id to (it.addrs.firstOrNull() ?: "") }
        val sms = readSms(ctx, null, null, "date DESC LIMIT 6000")
        val mms = readMms(ctx, null, "date DESC LIMIT 800", false, threadAddr)
        val all = (sms + mms).sortedByDescending { it.date }
        val byThread = all.groupBy { it.thread }
        val map = LinkedHashMap<String, Conv>()
        val keyOf = HashMap<Long, String>()
        val seen = p.json("smsSeen"); val seenAll = p.smsSeenAll
        for (t in threads) {
            val key = convKey(t.addrs, p.smsMerge, t.id); keyOf[t.id] = key
            val seenAt = maxOf(seen.optLong(key), seenAll)
            val c = map.getOrPut(key) { Conv(key) }
            c.threads.add(t.id)
            if (c.addresses.isEmpty()) c.addresses = t.addrs
            val msgs = byThread[t.id].orEmpty()
            c.count += t.count
            // Unread = not read in the inbox AND newer than when you last opened this conversation here.
            c.unread += msgs.count { it.incoming && !it.read && it.date > seenAt }
            val latest = msgs.firstOrNull()
            val d = maxOf(t.date, latest?.date ?: 0)
            if (d > c.date) { c.date = d; c.snippet = latest?.let { m -> m.body.ifBlank { m.subject ?: if (m.parts.isNotEmpty() || m.mms) "Picture message" else "" } } ?: t.snippet; c.lastOut = latest?.incoming == false }
            if (msgs.isEmpty()) { val i = Sender.info(t.addrs.firstOrNull()); c.cats.addAll(senderCats(ctx, key) ?: Classify.of(t.snippet, i.business, i.suffix)) }
            else msgs.forEach { m -> c.cats.addAll(cats(ctx, m, key)) }
        }
        for (c in map.values) {
            val i = Sender.info(c.primary)
            c.group = c.addresses.size > 1; c.business = !c.group && i.business; c.suffix = i.suffix
            c.name = when {
                c.group -> c.addresses.map { a -> PhoneBook.lookup(ctx, a)?.name?.substringBefore(" ") ?: a }.let { n -> n.take(3).joinToString(", ") + if (n.size > 3) " +${n.size - 3}" else "" }
                c.business -> Sender.display(c.primary)
                else -> PhoneBook.lookup(ctx, c.primary)?.name ?: c.primary.ifBlank { "Unknown" }
            }
            if (!c.group && !c.business) c.photo = PhoneBook.lookup(ctx, c.primary)?.photo
            val f = flags(ctx).optString(c.key)
            c.pinned = f.contains(PIN); c.archived = f.contains(ARCHIVE); c.muted = f.contains(MUTE)
            // Your own and sent-only conversations still count as personal; a spam sender is only spam.
            if (c.cats.contains(Cat.SPAM)) { c.cats.clear(); c.cats.add(Cat.SPAM) }
            if (c.cats.isEmpty()) c.cats.add(if (c.business) Cat.UPDATES else Cat.PERSONAL)
        }
        convs = map.values.toList()
        recent = all
        loaded = true
        autoClean(ctx, all, keyOf)
    }

    /** Messages of these threads, oldest first, with pictures. */
    fun messages(ctx: Context, threads: Collection<Long>): List<Msg> {
        if (threads.isEmpty() || !SmsRole.canRead(ctx)) return emptyList()
        val ids = threads.joinToString(",")
        val canon = canonical(ctx)
        val threadAddr = HashMap<Long, String>()
        try {
            ctx.contentResolver.query(Uri.parse("content://mms-sms/conversations?simple=true"), arrayOf("_id", "recipient_ids"), "_id IN ($ids)", null, null)?.use { c ->
                while (c.moveToNext()) threadAddr[c.getLong(0)] = (c.getString(1) ?: "").split(" ").firstOrNull()?.toLongOrNull()?.let { canon[it] } ?: ""
            }
        } catch (e: Exception) {}
        return (readSms(ctx, "thread_id IN ($ids)", null, "date ASC") + readMms(ctx, "thread_id IN ($ids)", "date ASC", true, threadAddr)).sortedBy { it.date }
    }

    /** Full-text search over every message (not only the recent ones). */
    fun search(ctx: Context, q: String, max: Int = 150): List<Msg> {
        if (q.isBlank() || !SmsRole.canRead(ctx)) return emptyList()
        val like = "%" + q.replace("%", "\\%").replace("_", "\\_") + "%"
        return readSms(ctx, "body LIKE ? ESCAPE '\\'", arrayOf(like), "date DESC LIMIT $max")
    }

    // Changing (only the default SMS app may write) ---------------------------------------------------
    /**
     * Marks these threads read. LIFE.OS also remembers, in its own settings, when you last opened each
     * conversation, so it counts as read here even when Android won't let it change the inbox (when LIFE.OS isn't
     * the default SMS app, or the phone refuses the write).
     */
    fun markRead(ctx: Context, threads: Collection<Long>) {
        if (threads.isEmpty()) return
        val now = System.currentTimeMillis()
        val p = Prefs.get(ctx); val o = p.json("smsSeen")
        convs.filter { c -> c.threads.any { it in threads } }.forEach { c -> o.put(c.key, now); c.unread = 0 }
        if (o.length() > 3000) { o.keys().asSequence().toList().sortedBy { o.optLong(it) }.take(o.length() - 3000).forEach { o.remove(it) } }
        p.setJson("smsSeen", o)
        threads.forEach { SmsNotify.cancel(ctx, it) }
        if (SmsNotify.otpThread in threads) SmsNotify.cancelOtp(ctx)
        changed()
        if (!SmsRole.isDefault(ctx)) return
        val ids = threads.joinToString(",")
        val v = ContentValues().apply { put("read", 1); put("seen", 1) }
        try { ctx.contentResolver.update(Telephony.Sms.CONTENT_URI, v, "thread_id IN ($ids) AND read=0", null) } catch (e: Exception) {}
        try { ctx.contentResolver.update(Telephony.Mms.CONTENT_URI, v, "thread_id IN ($ids) AND read=0", null) } catch (e: Exception) {}
    }
    /** Everything up to now counts as read (Mark everything read). */
    fun markAllRead(ctx: Context) { Prefs.get(ctx).smsSeenAll = System.currentTimeMillis(); convs.forEach { it.unread = 0 }; markRead(ctx, convs.flatMap { it.threads }) }
    /**
     * Marks read every unread message of the conversation [address] belongs to, across all its threads (a company's
     * VM-/AD-/JD- headers are separate threads but one conversation), and clears its notification.
     */
    fun markReadConv(ctx: Context, address: String, thread: Long) {
        val merge = Prefs.get(ctx).smsMerge
        val key = convKey(listOf(address), merge, thread)
        val ts = HashSet<Long>(); ts.add(thread)
        try { ctx.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf("thread_id", "address"), "read=0", null, null)?.use { c ->
            while (c.moveToNext()) { val t = c.getLong(0); if (convKey(listOf(c.getString(1) ?: ""), merge, t) == key) ts.add(t) } } } catch (e: Exception) {}
        markRead(ctx, ts)
        SmsNotify.cancelOtp(ctx)
    }
    fun markUnread(ctx: Context, threads: Collection<Long>) {
        if (!SmsRole.isDefault(ctx)) return
        threads.forEach { t ->
            try { ctx.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf("_id"), "thread_id=$t AND type=1", null, "date DESC LIMIT 1")?.use { c ->
                if (c.moveToFirst()) ctx.contentResolver.update(Uri.parse("content://sms/" + c.getLong(0)), ContentValues().apply { put("read", 0) }, null, null) } } catch (e: Exception) {}
        }
    }
    fun deleteThreads(ctx: Context, threads: Collection<Long>) = threads.sumOf { t -> try { ctx.contentResolver.delete(Uri.parse("content://mms-sms/conversations/$t"), null, null) } catch (e: Exception) { 0 } }
    fun delete(ctx: Context, m: Msg) = try { ctx.contentResolver.delete(m.uri, null, null) > 0 } catch (e: Exception) { false }

    /** Your clean-up rules: OTPs after some hours, offers after some days. Only as the default SMS app. */
    private fun autoClean(ctx: Context, all: List<Msg>, keyOf: Map<Long, String>) {
        if (!SmsRole.isDefault(ctx)) return
        val p = Prefs.get(ctx); val now = System.currentTimeMillis()
        val otpH = p.smsOtpDelete; val offD = p.smsOfferDelete
        if (otpH <= 0 && offD <= 0) return
        val stars = starredKeys(ctx)
        val gone = all.filter { m ->
            if (!m.incoming || m.key in stars) return@filter false
            val c = cats(ctx, m, keyOf[m.thread] ?: "")
            (otpH > 0 && c.contains(Cat.OTP) && c.size == 1 && now - m.date > otpH * 3_600_000L) ||
            (offD > 0 && c.contains(Cat.OFFERS) && Cat.PERSONAL !in c && Cat.BANK !in c && now - m.date > offD * 86_400_000L)
        }
        if (gone.isEmpty()) return
        gone.chunked(400).forEach { ch ->
            val sms = ch.filter { !it.mms }.joinToString(",") { it.id.toString() }
            val mms = ch.filter { it.mms }.joinToString(",") { it.id.toString() }
            try { if (sms.isNotEmpty()) ctx.contentResolver.delete(Telephony.Sms.CONTENT_URI, "_id IN ($sms)", null) } catch (e: Exception) {}
            try { if (mms.isNotEmpty()) ctx.contentResolver.delete(Telephony.Mms.CONTENT_URI, "_id IN ($mms)", null) } catch (e: Exception) {}
        }
        recent = recent.filter { m -> gone.none { it.key == m.key } }
    }

    fun async(work: () -> Unit, then: () -> Unit) { io.execute { try { work() } catch (e: Exception) { Diag.caught("sms data", e) }; main.post(then) } }

    /** Latest OTP in the last 10 minutes, for the card at the top. */
    fun latestOtp(ctx: Context): Pair<String, Msg>? {
        val since = System.currentTimeMillis() - 10 * 60_000L
        return recent.asSequence().takeWhile { it.date > since }.filter { it.incoming }.mapNotNull { m -> Otp.find(m.body)?.let { it to m } }.firstOrNull()
    }

    /** This month's money in and out, from bank messages. */
    class MonthMoney(val spent: Double, val received: Double, val items: List<Pair<Msg, Money.Txn>>)
    fun month(ctx: Context): MonthMoney {
        val cal = java.util.Calendar.getInstance().apply { set(java.util.Calendar.DAY_OF_MONTH, 1); set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0) }
        val since = cal.timeInMillis
        val items = recent.asSequence().takeWhile { it.date >= since }.filter { it.incoming && Sender.isBusiness(it.address) }.mapNotNull { m -> Money.parse(m.body)?.let { m to it } }.toList()
        return MonthMoney(items.filter { it.second.debit }.sumOf { it.second.amount }, items.filter { !it.second.debit }.sumOf { it.second.amount }, items)
    }
}

/** Sending, with the right SIM, sent/delivered status and scheduled texts. */
object SmsSend {
    class Sim(val id: Int, val label: String)
    @Suppress("MissingPermission")
    fun sims(ctx: Context): List<Sim> = try {
        if (!SmsRole.has(ctx, Manifest.permission.READ_PHONE_STATE)) emptyList()
        else ctx.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList.orEmpty().sortedBy { it.simSlotIndex }
            .map { Sim(it.subscriptionId, "SIM ${it.simSlotIndex + 1}" + (it.displayName?.toString()?.takeIf { n -> n.isNotBlank() }?.let { n -> " · $n" } ?: "")) }
    } catch (e: Exception) { emptyList() }
    fun defaultSub(ctx: Context): Int = Prefs.get(ctx).smsSim.toIntOrNull() ?: SubscriptionManager.getDefaultSmsSubscriptionId()

    @Suppress("DEPRECATION")
    fun manager(ctx: Context, sub: Int): SmsManager = if (Build.VERSION.SDK_INT >= 31) {
        val m = ctx.getSystemService(SmsManager::class.java)!!; if (sub >= 0) m.createForSubscriptionId(sub) else m
    } else if (sub >= 0) SmsManager.getSmsManagerForSubscriptionId(sub) else SmsManager.getDefault()

    /** Sends one text to one number. As the default SMS app, LIFE.OS writes it to your sent messages itself. */
    fun send(ctx: Context, to: String, text: String, sub: Int = defaultSub(ctx), retry: Uri? = null): Uri? {
        val p = Prefs.get(ctx)
        val body = text.trimEnd()
        if (to.isBlank() || body.isEmpty()) return null
        val def = SmsRole.isDefault(ctx)
        var uri: Uri? = retry
        if (def) try {
            if (retry != null) ctx.contentResolver.update(retry, ContentValues().apply { put("type", Telephony.Sms.MESSAGE_TYPE_OUTBOX); put("date", System.currentTimeMillis()) }, null, null)
            else uri = ctx.contentResolver.insert(Telephony.Sms.CONTENT_URI, ContentValues().apply {
                put("address", to); put("body", body); put("date", System.currentTimeMillis()); put("read", 1); put("seen", 1)
                put("type", Telephony.Sms.MESSAGE_TYPE_OUTBOX); put("status", if (p.smsDelivery) Telephony.Sms.STATUS_PENDING else Telephony.Sms.STATUS_NONE)
                if (sub >= 0) put("sub_id", sub)
            })
        } catch (e: Exception) { Diag.caught("save sent", e) }
        val ref = uri ?: Uri.parse("lifeos-sms://sent/" + System.nanoTime())
        return try {
            val m = manager(ctx, sub)
            val parts = m.divideMessage(body)
            fun pi(action: String, k: Int) = PendingIntent.getBroadcast(ctx, (ref.toString() + action + k).hashCode(),
                Intent(ctx, SmsStatusReceiver::class.java).setAction(action).setData(ref).putExtra("part", k).putExtra("parts", parts.size).putExtra("to", to).putExtra("body", body).putExtra("sub", sub),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val sent = ArrayList(parts.indices.map { pi(SmsStatusReceiver.ACT_SENT, it) })
            val delivered = if (p.smsDelivery) ArrayList(parts.indices.map { pi(SmsStatusReceiver.ACT_DELIVERED, it) }) else null
            if (parts.size > 1) m.sendMultipartTextMessage(to, null, parts, sent, delivered) else m.sendTextMessage(to, null, body, sent[0], delivered?.get(0))
            SmsStore.changed(); uri
        } catch (e: Exception) {
            Diag.caught("send sms", e)
            if (uri != null) try { ctx.contentResolver.update(uri, ContentValues().apply { put("type", Telephony.Sms.MESSAGE_TYPE_FAILED) }, null, null) } catch (e2: Exception) {}
            SmsNotify.failed(ctx, to, body, uri); null
        }
    }

    /** Same text to several people, each as their own message (group texts without picture messaging). */
    fun sendEach(ctx: Context, to: List<String>, text: String, sub: Int = defaultSub(ctx)) { to.distinct().forEach { send(ctx, it, text, sub) } }

    // Scheduled -----------------------------------------------------------------------------------------
    class Sched(val id: Long, val to: List<String>, val text: String, val at: Long, val sub: Int)
    fun scheduled(ctx: Context): List<Sched> = try {
        val a = JSONArray(Prefs.get(ctx).sp.getString("smsScheduled", "[]"))
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { o -> Sched(o.getLong("id"), o.getString("to").split(";").filter { it.isNotBlank() }, o.getString("text"), o.getLong("at"), o.optInt("sub", -1)) }.sortedBy { it.at }
    } catch (e: Exception) { emptyList() }
    private fun save(ctx: Context, l: List<Sched>) {
        val a = JSONArray(); l.forEach { a.put(JSONObject().put("id", it.id).put("to", it.to.joinToString(";")).put("text", it.text).put("at", it.at).put("sub", it.sub)) }
        Prefs.get(ctx).sp.edit().putString("smsScheduled", a.toString()).apply()
    }
    private fun alarmPi(ctx: Context, id: Long) = PendingIntent.getBroadcast(ctx, id.toInt(), Intent(ctx, SmsActionReceiver::class.java).setAction(SmsActionReceiver.ACT_SCHEDULED).putExtra("id", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    fun schedule(ctx: Context, to: List<String>, text: String, at: Long, sub: Int) {
        val s = Sched(System.currentTimeMillis(), to, text, at, sub)
        save(ctx, scheduled(ctx) + s); arm(ctx, s)
    }
    /** Exactly on time when Android allows exact alarms for LIFE.OS, otherwise within a few minutes. */
    fun arm(ctx: Context, s: Sched) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        try { if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.at, alarmPi(ctx, s.id)) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.at, alarmPi(ctx, s.id)) }
        catch (e: Exception) { try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.at, alarmPi(ctx, s.id)) } catch (e2: Exception) {} }
    }
    fun cancel(ctx: Context, id: Long) { save(ctx, scheduled(ctx).filter { it.id != id }); try { ctx.getSystemService(AlarmManager::class.java)?.cancel(alarmPi(ctx, id)) } catch (e: Exception) {} }
    fun fire(ctx: Context, id: Long) {
        val s = scheduled(ctx).firstOrNull { it.id == id } ?: return
        save(ctx, scheduled(ctx).filter { it.id != id })
        sendEach(ctx, s.to, s.text, s.sub)
    }
    /** Alarms are cleared on reboot; LIFE.OS (the home app) re-arms them when it starts. Overdue ones go now. */
    fun rearm(ctx: Context) { scheduled(ctx).forEach { if (it.at <= System.currentTimeMillis()) fire(ctx, it.id) else arm(ctx, it) } }
}

/** New-message notifications, by category: OTPs with Copy, people with Reply, offers silent unless you want them. */
object SmsNotify {
    private const val CH_PEOPLE = "sms_people"; private const val CH_OTP = "sms_otp"; private const val CH_INFO = "sms_info"
    private const val CH_UPDATES = "sms_updates"; private const val CH_OFFERS = "sms_offers"; private const val CH_FAIL = "sms_fail"
    private fun nm(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)
    fun icon(ctx: Context) = ctx.resources.getIdentifier("ic_stat_sms", "drawable", ctx.packageName).takeIf { it != 0 } ?: android.R.drawable.sym_action_email
    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    fun id(thread: Long) = ("sms$thread").hashCode()

    fun channels(ctx: Context) {
        val m = nm(ctx) ?: return
        if (m.getNotificationChannel(CH_PEOPLE) != null) return
        m.createNotificationChannel(NotificationChannel(CH_PEOPLE, "Messages from people", NotificationManager.IMPORTANCE_HIGH))
        m.createNotificationChannel(NotificationChannel(CH_OTP, "One-time codes", NotificationManager.IMPORTANCE_HIGH))
        m.createNotificationChannel(NotificationChannel(CH_INFO, "Banking, bills, orders and travel", NotificationManager.IMPORTANCE_DEFAULT))
        m.createNotificationChannel(NotificationChannel(CH_UPDATES, "Updates from services", NotificationManager.IMPORTANCE_LOW))
        m.createNotificationChannel(NotificationChannel(CH_OFFERS, "Offers", NotificationManager.IMPORTANCE_MIN))
        m.createNotificationChannel(NotificationChannel(CH_FAIL, "Messages not sent", NotificationManager.IMPORTANCE_HIGH))
    }

    /** A new message arrived in [thread]. Shows every unread message of that conversation, newest last. */
    fun incoming(ctx: Context, address: String, body: String, thread: Long) {
        try {
            channels(ctx)
            val p = Prefs.get(ctx)
            val key = SmsStore.convKey(listOf(address), p.smsMerge, thread)
            val i = Sender.info(address)
            val cats = SmsStore.senderCats(ctx, key) ?: if (me.khanamir.lifeos.phone.Spam.isReported(ctx, address)) setOf(Cat.SPAM) else Classify.of(body, i.business, i.suffix)
            if (Cat.SPAM in cats || SmsStore.flag(ctx, key, SmsStore.MUTE)) return
            val ch = when {
                Cat.OTP in cats -> CH_OTP
                Cat.PERSONAL in cats -> CH_PEOPLE
                cats.any { it == Cat.BANK || it == Cat.BILLS || it == Cat.ORDERS || it == Cat.TRAVEL } -> CH_INFO
                Cat.UPDATES in cats -> if (p.smsNotifyUpdates) CH_UPDATES else return
                else -> if (p.smsNotifyOffers) CH_OFFERS else return
            }
            val name = if (i.business) Sender.display(address) else PhoneBook.lookup(ctx, address)?.name ?: address
            val me = android.app.Person.Builder().setName("You").build()
            val from = android.app.Person.Builder().setName(name).setKey(address).build()
            val style = Notification.MessagingStyle(me)
            // Unread messages of this conversation (up to 6), so a burst of texts reads as one conversation.
            val unread = ArrayList<Pair<String, Long>>()
            try { ctx.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf("body", "date"), "thread_id=$thread AND read=0 AND type=1", null, "date DESC LIMIT 6")?.use { c -> while (c.moveToNext()) unread.add((c.getString(0) ?: "") to c.getLong(1)) } } catch (e: Exception) {}
            // Leave out what you already read in LIFE.OS, then always show the message that just came last (newest).
            val seenAt = maxOf(p.json("smsSeen").optLong(key), p.smsSeenAll)
            unread.removeAll { it.second <= seenAt }
            val now = System.currentTimeMillis()
            if (unread.none { it.first == body }) unread.add(0, body to now)
            val otp = Otp.find(body) != null
            // A new one-time code replaces older ones: only the newest code is shown, so you never copy a stale OTP.
            val shown = if (otp) listOf(body to now) else unread.sortedBy { it.second }.takeLast(6)
            shown.forEach { (t, d) -> style.addMessage(Notification.MessagingStyle.Message(if (p.smsPreview || otp) t else "New message", d, from)) }
            val open = PendingIntent.getActivity(ctx, id(thread), ThreadActivity.intent(ctx, thread), FLAGS)
            val b = Notification.Builder(ctx, ch).setSmallIcon(icon(ctx)).setStyle(style).setContentIntent(open).setAutoCancel(true)
                .setCategory(Notification.CATEGORY_MESSAGE).setShowWhen(true).setWhen(System.currentTimeMillis())
                .setDeleteIntent(null).setGroup("sms").setOnlyAlertOnce(false)
            fun action(act: String, extra: Intent.() -> Unit = {}) = PendingIntent.getBroadcast(ctx, (act + thread).hashCode(), Intent(ctx, SmsActionReceiver::class.java).setAction(act).putExtra("thread", thread).putExtra("address", address).apply(extra), FLAGS)
            val code = Otp.find(body)
            if (code != null) {
                b.addAction(Notification.Action.Builder(null, "Copy $code", action(SmsActionReceiver.ACT_COPY) { putExtra("code", code) }).build())
                b.addAction(Notification.Action.Builder(null, "Copy and delete", action(SmsActionReceiver.ACT_COPY_DELETE) { putExtra("code", code) }).build())
            } else if (!i.business) {
                val ri = RemoteInput.Builder(SmsActionReceiver.KEY_REPLY).setLabel("Reply").build()
                val reply = PendingIntent.getBroadcast(ctx, ("reply$thread").hashCode(), Intent(ctx, SmsActionReceiver::class.java).setAction(SmsActionReceiver.ACT_REPLY).putExtra("thread", thread).putExtra("address", address),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)   // mutable: Android adds your typed reply to it
                b.addAction(Notification.Action.Builder(null, "Reply", reply).addRemoteInput(ri).setAllowGeneratedReplies(true).build())
            }
            b.addAction(Notification.Action.Builder(null, "Mark as read", action(SmsActionReceiver.ACT_READ)).build())
            if (code != null) {
                // One notification for codes, whichever sender: the new code replaces the old one.
                b.setGroup("sms_otp").setSortKey("0")
                nm(ctx)?.cancel(id(thread)); nm(ctx)?.notify(OTP_ID, b.build()); otpThread = thread
            } else nm(ctx)?.notify(id(thread), b.build())
        } catch (e: Throwable) { Diag.caught("sms notification", e) }
    }

    private val OTP_ID = "sms_otp_latest".hashCode()
    /** Thread of the code now showing, so reading that conversation clears it. */
    @Volatile var otpThread = -1L
    fun cancel(ctx: Context, thread: Long) { try { nm(ctx)?.cancel(id(thread)) } catch (e: Exception) {} }
    fun cancelOtp(ctx: Context) { try { nm(ctx)?.cancel(OTP_ID) } catch (e: Exception) {} }

    fun failed(ctx: Context, to: String, body: String, uri: Uri?) {
        try {
            channels(ctx)
            val name = PhoneBook.lookup(ctx, to)?.name ?: to
            val retry = PendingIntent.getBroadcast(ctx, ("retry$to$body").hashCode(), Intent(ctx, SmsActionReceiver::class.java).setAction(SmsActionReceiver.ACT_RETRY).putExtra("to", to).putExtra("body", body).apply { if (uri != null) putExtra("uri", uri.toString()) }, FLAGS)
            val b = Notification.Builder(ctx, CH_FAIL).setSmallIcon(icon(ctx)).setContentTitle("Not sent to $name").setContentText(body).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(ctx, ("open$to").hashCode(), ThreadActivity.compose(ctx, listOf(to), null), FLAGS))
                .addAction(Notification.Action.Builder(null, "Try again", retry).build())
            nm(ctx)?.notify(("fail$to").hashCode(), b.build())
        } catch (e: Throwable) { Diag.caught("sms failed notification", e) }
    }

    fun simple(ctx: Context, id: Int, title: String, text: String, open: Intent?) {
        try {
            channels(ctx)
            val b = Notification.Builder(ctx, CH_INFO).setSmallIcon(icon(ctx)).setContentTitle(title).setContentText(text).setAutoCancel(true).setStyle(Notification.BigTextStyle().bigText(text))
            if (open != null) b.setContentIntent(PendingIntent.getActivity(ctx, id, open, FLAGS))
            nm(ctx)?.notify(id, b.build())
        } catch (e: Throwable) {}
    }
}

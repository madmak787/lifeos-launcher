package me.khanamir.lifeos.sms

import android.app.Activity
import android.app.RemoteInput
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.provider.Telephony
import android.telephony.SmsMessage
import android.telephony.SubscriptionManager
import android.widget.Toast
import me.khanamir.lifeos.data.Diag
import java.io.File

/** Android hands new texts to the default SMS app only; LIFE.OS saves them to your inbox, then notifies. */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val app = ctx.applicationContext; val pr = goAsync()
        SmsStore.io.execute {
            try {
                val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return@execute
                if (msgs.isEmpty()) return@execute
                val sub = intent.getIntExtra("subscription", intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, -1))
                // A long text arrives in parts: join them per sender.
                msgs.filterNotNull().groupBy { it.displayOriginatingAddress ?: it.originatingAddress ?: "" }.forEach { (addr, parts) ->
                    val body = parts.joinToString("") { it.displayMessageBody ?: it.messageBody ?: "" }
                    val first = parts.first()
                    var thread = -1L
                    if (SmsRole.isDefault(app)) try {
                        val uri = app.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, ContentValues().apply {
                            put("address", addr); put("body", body); put("date", System.currentTimeMillis()); put("date_sent", first.timestampMillis)
                            put("read", 0); put("seen", 0); put("type", Telephony.Sms.MESSAGE_TYPE_INBOX); put("protocol", first.protocolIdentifier)
                            put("reply_path_present", if (first.isReplyPathPresent) 1 else 0); first.serviceCenterAddress?.let { put("service_center", it) }
                            if (sub >= 0) put("sub_id", sub)
                        })
                        if (uri != null) app.contentResolver.query(uri, arrayOf("thread_id"), null, null, null)?.use { c -> if (c.moveToFirst()) thread = c.getLong(0) }
                    } catch (e: Exception) { Diag.caught("save sms", e) }
                    if (thread < 0) thread = try { Telephony.Threads.getOrCreateThreadId(app, addr) } catch (e: Exception) { addr.hashCode().toLong() }
                    SmsNotify.incoming(app, addr, body, thread)
                }
                SmsStore.forgetCats(); SmsStore.changed()
            } catch (e: Throwable) { Diag.caught("sms received", e) } finally { pr.finish() }
        }
    }
}

/** A picture or group message is waiting: Android's MMS service downloads it into a file LIFE.OS shares with it. */
class MmsPushReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val data = intent.getByteArrayExtra("data") ?: return
        val n = Pdu.notice(data) ?: return
        if (n.type != Pdu.TYPE_NOTIFICATION || n.location.isNullOrBlank()) return   // delivery and read reports aren't shown
        val sub = intent.getIntExtra("subscription", intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, SubscriptionManager.getDefaultSmsSubscriptionId()))
        Mms.download(ctx.applicationContext, n.location!!, sub, n.from, n.transactionId)
    }
}

object Mms {
    fun dir(ctx: Context) = File(ctx.cacheDir, "mms").apply { mkdirs() }
    fun download(ctx: Context, location: String, sub: Int, from: String?, tr: String?) {
        // The same notice can arrive twice; download once.
        val p = me.khanamir.lifeos.data.Prefs.get(ctx)
        val seen = p.sp.getStringSet("mmsSeen", emptySet())!!.toMutableSet()
        val tag = tr ?: location
        if (tag in seen) return
        seen.add(tag); if (seen.size > 50) seen.remove(seen.first())
        p.sp.edit().putStringSet("mmsSeen", seen).apply()
        try {
            val name = "dl_" + System.nanoTime() + ".pdu"
            File(dir(ctx), name).createNewFile()
            val uri = Uri.parse("content://" + ctx.packageName + ".mms/" + name)
            for (pkg in listOf("com.android.phone", "com.android.mms.service")) try { ctx.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) {}
            val done = android.app.PendingIntent.getBroadcast(ctx, name.hashCode(), Intent(ctx, MmsDownloadedReceiver::class.java).putExtra("file", name).putExtra("location", location).putExtra("sub", sub).putExtra("from", from).putExtra("tr", tr),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            SmsSend.manager(ctx, sub).downloadMultimediaMessage(ctx, location, uri, null, done)
        } catch (e: Exception) { Diag.caught("mms download", e); failed(ctx, location, sub, from, tr) }
    }

    fun failed(ctx: Context, location: String, sub: Int, from: String?, tr: String?) {
        val who = from?.let { me.khanamir.lifeos.phone.PhoneBook.lookup(ctx, it)?.name ?: it } ?: "someone"
        val retry = Intent(ctx, SmsActionReceiver::class.java).setAction(SmsActionReceiver.ACT_MMS_RETRY).putExtra("location", location).putExtra("sub", sub).putExtra("from", from).putExtra("tr", tr)
        try {
            val m = ctx.getSystemService(android.app.NotificationManager::class.java)
            SmsNotify.channels(ctx)
            val pi = android.app.PendingIntent.getBroadcast(ctx, location.hashCode(), retry, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            val n = android.app.Notification.Builder(ctx, "sms_info").setSmallIcon(SmsNotify.icon(ctx)).setContentTitle("Picture message from $who")
                .setContentText("Couldn't download it. Mobile data must be on for picture messages.").setAutoCancel(true)
                .addAction(android.app.Notification.Action.Builder(null, "Try again", pi).build()).build()
            m?.notify(location.hashCode(), n)
        } catch (e: Exception) {}
    }

    /** Saves a downloaded message into Android's message store, in the right conversation (a group if several people). */
    fun save(ctx: Context, m: Pdu.Message, sub: Int): Pair<Long, String>? {
        val own = ownNumbers(ctx)
        fun mine(a: String) = own.any { it.isNotEmpty() && me.khanamir.lifeos.call.CallLooks.key(a) == it }
        val from = m.from ?: "Unknown"
        val others = (m.to + m.cc).filter { !mine(it) }.toMutableList()
        // Without your own number known, a message to exactly one address was sent just to you.
        val recipients = LinkedHashSet<String>().apply { add(from); if (m.to.size + m.cc.size > 1) addAll(others) }
        recipients.removeAll { mine(it) }
        val thread = try { Telephony.Threads.getOrCreateThreadId(ctx, recipients) } catch (e: Exception) { return null }
        val now = System.currentTimeMillis() / 1000
        val uri = try {
            ctx.contentResolver.insert(Telephony.Mms.Inbox.CONTENT_URI, ContentValues().apply {
                put("thread_id", thread); put("date", now); put("date_sent", if (m.date > 0) m.date else now); put("msg_box", 1); put("read", 0); put("seen", 0)
                put("m_type", 132); put("v", 18); put("ct_t", m.contentType ?: "application/vnd.wap.multipart.related"); put("m_cls", "personal")
                m.messageId?.let { put("m_id", it) }; m.transactionId?.let { put("tr_id", it) }
                m.subject?.let { put("sub", it); put("sub_cs", 106) }
                put("text_only", if (m.parts.all { it.isText || it.contentType == "application/smil" }) 1 else 0)
                if (sub >= 0) put("sub_id", sub)
            })
        } catch (e: Exception) { Diag.caught("save mms", e); null } ?: return null
        val id = uri.lastPathSegment ?: return null
        fun addr(a: String, type: Int) = try { ctx.contentResolver.insert(Uri.parse("content://mms/$id/addr"), ContentValues().apply { put("address", a); put("type", type); put("charset", 106); put("msg_id", id) }) } catch (e: Exception) { null }
        addr(from, 137); m.to.forEach { addr(it, 151) }; m.cc.forEach { addr(it, 130) }
        m.parts.forEachIndexed { k, part ->
            try {
                val text = part.isText || part.contentType == "application/smil"
                val pu = ctx.contentResolver.insert(Uri.parse("content://mms/$id/part"), ContentValues().apply {
                    put("mid", id); put("ct", part.contentType); put("seq", k)
                    put("name", part.name ?: "part$k"); put("cl", part.name ?: "part$k"); put("chset", 106)
                    if (text) put("text", part.text())
                })
                if (!text && pu != null) ctx.contentResolver.openOutputStream(pu)?.use { it.write(part.data) }
            } catch (e: Exception) { Diag.caught("save mms part", e) }
        }
        val preview = m.text.ifBlank { m.subject ?: if (m.parts.any { it.contentType.startsWith("image/") }) "Photo" else "Picture message" }
        return thread to preview
    }

    @Suppress("MissingPermission")
    private fun ownNumbers(ctx: Context): List<String> = try {
        val sm = ctx.getSystemService(SubscriptionManager::class.java)
        sm?.activeSubscriptionInfoList.orEmpty().mapNotNull { info ->
            val n = if (android.os.Build.VERSION.SDK_INT >= 33) try { sm!!.getPhoneNumber(info.subscriptionId) } catch (e: Exception) { null } else @Suppress("DEPRECATION") info.number
            me.khanamir.lifeos.call.CallLooks.key(n).takeIf { it.isNotEmpty() }
        }
    } catch (e: Exception) { emptyList() }
}

class MmsDownloadedReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val app = ctx.applicationContext; val ok = resultCode == Activity.RESULT_OK; val pr = goAsync()
        SmsStore.io.execute {
            val file = File(Mms.dir(app), i.getStringExtra("file") ?: "")
            try {
                val bytes = if (ok && file.length() > 0) file.readBytes() else null
                val m = bytes?.let { Pdu.message(it) }
                val saved = m?.let { Mms.save(app, it, i.getIntExtra("sub", -1)) }
                if (saved == null) Mms.failed(app, i.getStringExtra("location") ?: "", i.getIntExtra("sub", -1), i.getStringExtra("from"), i.getStringExtra("tr"))
                else { SmsNotify.incoming(app, m.from ?: "", saved.second, saved.first); SmsStore.changed() }
            } catch (e: Throwable) { Diag.caught("mms saved", e) } finally { file.delete(); pr.finish() }
        }
    }
}

/** Sent and delivered reports for texts LIFE.OS sends. */
class SmsStatusReceiver : BroadcastReceiver() {
    companion object { const val ACT_SENT = "me.khanamir.lifeos.sms.SENT"; const val ACT_DELIVERED = "me.khanamir.lifeos.sms.DELIVERED" }
    override fun onReceive(ctx: Context, i: Intent) {
        val uri = i.data ?: return
        val stored = uri.scheme == "content"
        when (i.action) {
            ACT_SENT -> {
                val ok = resultCode == Activity.RESULT_OK
                val last = i.getIntExtra("part", 0) >= i.getIntExtra("parts", 1) - 1
                if (stored && SmsRole.isDefault(ctx)) try {
                    if (!ok) ctx.contentResolver.update(uri, ContentValues().apply { put("type", Telephony.Sms.MESSAGE_TYPE_FAILED); put("error_code", resultCode) }, null, null)
                    else if (last) ctx.contentResolver.update(uri, ContentValues().apply { put("type", Telephony.Sms.MESSAGE_TYPE_SENT) }, "type!=" + Telephony.Sms.MESSAGE_TYPE_FAILED, null)
                } catch (e: Exception) {}
                if (!ok && i.getIntExtra("part", 0) == 0) SmsNotify.failed(ctx, i.getStringExtra("to") ?: "", i.getStringExtra("body") ?: "", if (stored) uri else null)
                SmsStore.changed()
            }
            ACT_DELIVERED -> {
                val pdu = i.getByteArrayExtra("pdu") ?: return
                val st = try { SmsMessage.createFromPdu(pdu, i.getStringExtra("format")).status } catch (e: Exception) { return }
                // GSM status: below 0x20 delivered, 0x20–0x3F still trying, from 0x40 failed.
                val v = when { st < 0x20 -> Telephony.Sms.STATUS_COMPLETE; st >= 0x40 -> Telephony.Sms.STATUS_FAILED; else -> Telephony.Sms.STATUS_PENDING }
                if (stored && SmsRole.isDefault(ctx)) try { ctx.contentResolver.update(uri, ContentValues().apply { put("status", v) }, null, null) } catch (e: Exception) {}
                SmsStore.changed()
            }
        }
    }
}

/** Notification buttons and scheduled texts (not exported: only LIFE.OS's own notifications and alarms send these). */
class SmsActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACT_REPLY = "me.khanamir.lifeos.sms.REPLY"; const val ACT_READ = "me.khanamir.lifeos.sms.READ"; const val ACT_COPY = "me.khanamir.lifeos.sms.COPY"
        const val ACT_COPY_DELETE = "me.khanamir.lifeos.sms.COPY_DELETE"; const val ACT_SCHEDULED = "me.khanamir.lifeos.sms.SCHEDULED"; const val ACT_RETRY = "me.khanamir.lifeos.sms.RETRY"
        const val ACT_MMS_RETRY = "me.khanamir.lifeos.sms.MMS_RETRY"; const val ACT_REMIND = "me.khanamir.lifeos.sms.REMIND"
        const val KEY_REPLY = "reply"
    }
    override fun onReceive(ctx: Context, i: Intent) {
        val app = ctx.applicationContext
        val thread = i.getLongExtra("thread", -1)
        when (i.action) {
            ACT_REPLY -> {
                val text = RemoteInput.getResultsFromIntent(i)?.getCharSequence(KEY_REPLY)?.toString()?.trim().orEmpty()
                val to = i.getStringExtra("address") ?: return
                if (text.isEmpty()) return
                val pr = goAsync()
                SmsStore.io.execute { try { SmsSend.send(app, to, text); SmsStore.markRead(app, listOf(thread)) } finally { pr.finish() } }
            }
            ACT_READ -> { val pr = goAsync(); val a = i.getStringExtra("address") ?: ""; SmsStore.io.execute { try { SmsStore.markReadConv(app, a, thread); SmsStore.changed() } finally { pr.finish() } } }
            ACT_COPY, ACT_COPY_DELETE -> {
                val code = i.getStringExtra("code") ?: return
                try { app.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("OTP", code)) } catch (e: Exception) {}
                try { Toast.makeText(app, "$code copied", Toast.LENGTH_SHORT).show() } catch (e: Exception) {}
                val pr = goAsync()
                SmsStore.io.execute {
                    try {
                        if (i.action == ACT_COPY_DELETE && SmsRole.isDefault(app)) app.contentResolver.delete(Telephony.Sms.CONTENT_URI, "thread_id=$thread AND type=1 AND body LIKE ?", arrayOf("%$code%"))
                        else SmsStore.markRead(app, listOf(thread))
                        SmsNotify.cancel(app, thread); SmsNotify.cancelOtp(app); SmsStore.changed()
                    } catch (e: Exception) {} finally { pr.finish() }
                }
            }
            ACT_SCHEDULED -> { val id = i.getLongExtra("id", 0); val pr = goAsync(); SmsStore.io.execute { try { SmsSend.fire(app, id) } finally { pr.finish() } } }
            ACT_RETRY -> {
                val to = i.getStringExtra("to") ?: return; val body = i.getStringExtra("body") ?: return
                try { app.getSystemService(android.app.NotificationManager::class.java)?.cancel(("fail$to").hashCode()) } catch (e: Exception) {}
                val pr = goAsync(); SmsStore.io.execute { try { SmsSend.send(app, to, body, retry = i.getStringExtra("uri")?.let { Uri.parse(it) }) } finally { pr.finish() } }
            }
            ACT_MMS_RETRY -> {
                val loc = i.getStringExtra("location") ?: return
                val p = me.khanamir.lifeos.data.Prefs.get(app); val seen = p.sp.getStringSet("mmsSeen", emptySet())!!.toMutableSet()
                seen.remove(i.getStringExtra("tr") ?: loc); p.sp.edit().putStringSet("mmsSeen", seen).apply()
                Mms.download(app, loc, i.getIntExtra("sub", -1), i.getStringExtra("from"), i.getStringExtra("tr"))
            }
            ACT_REMIND -> SmsNotify.simple(app, i.getStringExtra("text").hashCode(), "Reminder: " + (i.getStringExtra("who") ?: "message"), i.getStringExtra("text") ?: "", if (thread >= 0) ThreadActivity.intent(app, thread) else null)
        }
    }
}

/** "Respond via message" (declining a call with a text from any phone app): Android asks the default SMS app to send it. */
class SmsRespondService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
        val to = intent?.data?.schemeSpecificPart?.split(";", ",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        if (text.isEmpty() || to.isEmpty()) { stopSelf(startId); return START_NOT_STICKY }
        SmsStore.io.execute { try { SmsSend.sendEach(applicationContext, to, text) } finally { stopSelf(startId) } }
        return START_NOT_STICKY
    }
}

/** A file Android's MMS service writes a downloaded picture message into. Not exported; access is granted per file. */
class MmsFiles : ContentProvider() {
    override fun onCreate() = true
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        val f = File(Mms.dir(ctx), uri.lastPathSegment ?: return null)
        if (f.parentFile?.canonicalPath != Mms.dir(ctx).canonicalPath) return null
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode))
    }
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri) = "application/vnd.wap.mms-message"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}

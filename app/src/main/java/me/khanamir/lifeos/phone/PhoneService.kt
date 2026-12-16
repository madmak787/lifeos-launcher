package me.khanamir.lifeos.phone

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.CallLog
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallScreeningService
import android.telecom.InCallService
import android.telecom.TelecomManager
import me.khanamir.lifeos.data.Diag

/**
 * Android binds this only while LIFE.OS is your default phone app and a call exists. Everything is wrapped:
 * if anything here threw while a call was connecting, Android would hand the call to the phone's own app.
 */
class LifeInCallService : InCallService() {
    override fun onCreate() { super.onCreate(); CallCenter.service = this }
    override fun onDestroy() { if (CallCenter.service === this) CallCenter.service = null; super.onDestroy() }

    override fun onCallAdded(call: Call) {
        CallCenter.service = this
        try { CallCenter.added(this, call) } catch (e: Throwable) { Diag.caught("call added", e); try { InCallActivity.open(this) } catch (e2: Throwable) {} }
    }
    override fun onCallRemoved(call: Call) {
        try { CallCenter.removed(this, call) } catch (e: Throwable) { Diag.caught("call removed", e) }
    }
    override fun onCallAudioStateChanged(audioState: CallAudioState?) { CallCenter.audio = audioState; CallCenter.changed() }
    override fun onSilenceRinger() { CallCenter.silenced = true; CallCenter.changed() }
    override fun onBringToForeground(showDialpad: Boolean) { try { InCallActivity.open(this, showDialpad) } catch (e: Throwable) {} }
    override fun onUnbind(intent: Intent?): Boolean {
        try { CallCenter.clear(); CallNotify.cancel(this) } catch (e: Throwable) {}
        return super.onUnbind(intent)
    }

    /** Screen on and unlocked: you're using the phone. */
    fun inUse(): Boolean = try {
        getSystemService(PowerManager::class.java)!!.isInteractive && !getSystemService(KeyguardManager::class.java)!!.isKeyguardLocked
    } catch (e: Exception) { false }
}

/** Asked by Android before an incoming call rings: blocks or silences it by your spam settings (phone/Spam.kt). */
class LifeScreening : CallScreeningService() {
    override fun onScreenCall(d: Call.Details) {
        val r = CallResponse.Builder()
        try {
            if (d.callDirection == Call.Details.DIRECTION_INCOMING) {
                val n = d.handle?.schemeSpecificPart
                val v = Spam.check(this, n, d.handlePresentation)
                when (v?.action) {
                    Spam.BLOCK -> { r.setDisallowCall(true).setRejectCall(true).setSkipNotification(true).setSkipCallLog(false); Spam.log(this, n, v) }
                    Spam.SILENCE -> { r.setSilenceCall(true); Spam.log(this, n, v) }
                }
            }
        } catch (e: Throwable) { Diag.caught("screening", e) }
        try { respondToCall(d, r.build()) } catch (e: Throwable) {}
    }
}

/** Notifications: the ringing call (opens full screen when locked), the ongoing call, missed calls, call-back reminders. */
object CallNotify {
    private const val CH_IN = "phone_in2"; private const val CH_ON = "phone_on"; private const val CH_MISSED = "phone_missed"; private const val CH_REMIND = "phone_remind"
    const val ID = 7701; const val ID_MISSED = 7702
    private fun nm(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)
    fun icon(ctx: Context) = ctx.resources.getIdentifier("ic_stat_call", "drawable", ctx.packageName).takeIf { it != 0 } ?: android.R.drawable.sym_action_call
    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    private fun channels(ctx: Context) {
        val m = nm(ctx) ?: return
        if (m.getNotificationChannel(CH_IN) != null) return
        // Android's phone service plays your ringtone; the notification itself stays silent.
        m.createNotificationChannel(NotificationChannel(CH_IN, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false); setShowBadge(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC })
        m.createNotificationChannel(NotificationChannel(CH_ON, "Ongoing call", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC })
        m.createNotificationChannel(NotificationChannel(CH_MISSED, "Missed calls", NotificationManager.IMPORTANCE_DEFAULT))
        m.createNotificationChannel(NotificationChannel(CH_REMIND, "Call-back reminders", NotificationManager.IMPORTANCE_HIGH))
    }

    private fun action(ctx: Context, what: String, code: Int) = PendingIntent.getBroadcast(ctx, code, Intent(ctx, CallActionReceiver::class.java).setAction(what), FLAGS)
    private fun screen(ctx: Context, code: Int, act: String? = null) = PendingIntent.getActivity(ctx, code, Intent(ctx, InCallActivity::class.java).setAction(act).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), FLAGS)

    fun update(ctx: Context) {
        try {
            channels(ctx)
            val ring = CallCenter.ringing(); val fg = CallCenter.foreground()
            val c = ring ?: fg
            if (c == null) { cancel(ctx); return }
            val n = CallCenter.number(c); val who = PhoneBook.lookup(ctx, n)
            val name = who?.name ?: n?.takeIf { it.isNotBlank() } ?: "Private number"
            val sim = CallCenter.simLabel(ctx, c)?.let { " · " + it.substringBefore(" ·") } ?: ""
            val person = android.app.Person.Builder().setName(name).setImportant(true).build()
            val b: Notification.Builder
            if (ring != null) {
                val spam = Spam.check(ctx, n, c.details.handlePresentation)?.takeIf { it.action != Spam.ALLOW }?.let { " · Likely spam" } ?: ""
                b = Notification.Builder(ctx, CH_IN).setContentTitle(name).setContentText((if (fg != null) "Waiting call" else "Incoming call") + sim + spam)
                    .setFullScreenIntent(screen(ctx, 11), true).setContentIntent(screen(ctx, 12))
                val answer = screen(ctx, 13, InCallActivity.ACT_ANSWER); val decline = action(ctx, ACT_DECLINE, 14)
                if (Build.VERSION.SDK_INT >= 31) b.setStyle(Notification.CallStyle.forIncomingCall(person, decline, answer))
                else { b.addAction(Notification.Action.Builder(null, "Decline", decline).build()); b.addAction(Notification.Action.Builder(null, "Answer", answer).build()) }
            } else {
                val st = CallCenter.stateOf(c)
                val connect = c.details.connectTimeMillis
                b = Notification.Builder(ctx, CH_ON).setContentTitle(name)
                    .setContentText(when (st) { Call.STATE_HOLDING -> "On hold"; Call.STATE_DIALING, Call.STATE_CONNECTING -> "Calling…"; else -> "Ongoing call" } + sim)
                    .setContentIntent(screen(ctx, 15)).setFullScreenIntent(screen(ctx, 16), false)   // low-importance channel: never pops, just marks it as a call
                if (connect > 0 && st == Call.STATE_ACTIVE) b.setUsesChronometer(true).setWhen(connect).setShowWhen(true)
                val hang = action(ctx, ACT_HANGUP, 17)
                if (Build.VERSION.SDK_INT >= 31) b.setStyle(Notification.CallStyle.forOngoingCall(person, hang))
                else b.addAction(Notification.Action.Builder(null, "Hang up", hang).build())
            }
            b.setSmallIcon(icon(ctx)).setOngoing(true).setCategory(Notification.CATEGORY_CALL).setVisibility(Notification.VISIBILITY_PUBLIC).setOnlyAlertOnce(ring == null)
            try { nm(ctx)?.notify(ID, b.build()) } catch (e: Exception) {
                // Some phones refuse the call style; a plain notification still lets you get back to the call.
                b.setStyle(null); try { nm(ctx)?.notify(ID, b.build()) } catch (e2: Exception) { Diag.caught("call notification", e2) }
            }
        } catch (e: Throwable) { Diag.caught("call notification", e) }
    }
    fun cancel(ctx: Context) { try { nm(ctx)?.cancel(ID) } catch (e: Exception) {} }

    /** Missed calls, as Android asks the default phone app to show them. Checked against the call log first. */
    fun missed(ctx: Context) {
        try {
            channels(ctx)
            val count = PhoneBook.unseenMissed(ctx)
            if (count <= 0) { cancelMissed(ctx); return }
            var number: String? = null; var date = System.currentTimeMillis()
            try {
                ctx.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE), CallLog.Calls.NEW + "=1 AND " + CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE, null, CallLog.Calls.DATE + " DESC")?.use { c ->
                    if (c.moveToFirst()) { number = c.getString(0); date = c.getLong(1) }
                }
            } catch (e: Exception) {}
            val who = PhoneBook.lookup(ctx, number)
            val name = who?.name ?: number?.takeIf { it.isNotBlank() } ?: "Private number"
            val open = PendingIntent.getActivity(ctx, 21, Intent(ctx, DialerActivity::class.java).putExtra(DialerActivity.EXTRA_TAB, DialerActivity.TAB_RECENTS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), FLAGS)
            val b = Notification.Builder(ctx, CH_MISSED).setSmallIcon(icon(ctx)).setCategory(Notification.CATEGORY_MISSED_CALL)
                .setContentTitle(if (count == 1) "Missed call" else "$count missed calls").setContentText(if (count == 1) name else "Latest: $name")
                .setWhen(date).setShowWhen(true).setContentIntent(open).setAutoCancel(true).setNumber(count)
                .setDeleteIntent(PendingIntent.getBroadcast(ctx, 22, Intent(ctx, CallActionReceiver::class.java).setAction(ACT_SEEN), FLAGS))
            val n = number
            if (!n.isNullOrBlank()) {
                b.addAction(Notification.Action.Builder(null, "Call back", PendingIntent.getActivity(ctx, 23, Intent(ctx, DialerActivity::class.java).putExtra(DialerActivity.EXTRA_CALL, n).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), FLAGS)).build())
                b.addAction(Notification.Action.Builder(null, "Message", PendingIntent.getActivity(ctx, 24, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(n))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), FLAGS)).build())
            }
            nm(ctx)?.notify(ID_MISSED, b.build())
        } catch (e: Throwable) { Diag.caught("missed notification", e) }
    }
    fun cancelMissed(ctx: Context) { try { nm(ctx)?.cancel(ID_MISSED) } catch (e: Exception) {} }

    /** "Remind me to call back" from the ringing screen. */
    fun remindLater(ctx: Context, number: String, name: String, minutes: Int) {
        try {
            val i = Intent(ctx, CallActionReceiver::class.java).setAction(ACT_REMIND).putExtra("n", number).putExtra("name", name)
            val pi = PendingIntent.getBroadcast(ctx, number.hashCode(), i, FLAGS)
            ctx.getSystemService(AlarmManager::class.java)?.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + minutes * 60_000L, pi)
        } catch (e: Exception) { Diag.caught("remind", e) }
    }
    fun showReminder(ctx: Context, number: String, name: String) {
        channels(ctx)
        val call = PendingIntent.getActivity(ctx, number.hashCode() + 1, Intent(ctx, DialerActivity::class.java).putExtra(DialerActivity.EXTRA_CALL, number).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), FLAGS)
        val b = Notification.Builder(ctx, CH_REMIND).setSmallIcon(icon(ctx)).setContentTitle("Call back $name").setContentText(if (name != number) number else "You asked to be reminded")
            .setContentIntent(call).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER)
            .addAction(Notification.Action.Builder(null, "Call now", call).build())
        try { nm(ctx)?.notify(number.hashCode(), b.build()) } catch (e: Exception) {}
    }

    const val ACT_DECLINE = "me.khanamir.lifeos.phone.DECLINE"; const val ACT_HANGUP = "me.khanamir.lifeos.phone.HANGUP"
    const val ACT_SEEN = "me.khanamir.lifeos.phone.SEEN"; const val ACT_REMIND = "me.khanamir.lifeos.phone.REMIND"
}

/** Buttons on the call notifications (not exported: only LIFE.OS's own notifications can send these). */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        when (i.action) {
            CallNotify.ACT_DECLINE -> CallCenter.reject(CallCenter.ringing())
            CallNotify.ACT_HANGUP -> CallCenter.hangup(CallCenter.foreground())
            CallNotify.ACT_SEEN -> PhoneBook.markSeen(ctx.applicationContext)
            CallNotify.ACT_REMIND -> { val n = i.getStringExtra("n") ?: return; CallNotify.showReminder(ctx, n, i.getStringExtra("name") ?: n) }
        }
    }
}

/**
 * Android asks the default phone app to show missed calls. Anyone could send this message, so it only triggers a
 * re-check of the real call log; nothing in the message itself is shown.
 */
class MissedCallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        if (i.action != TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION) return
        val app = ctx.applicationContext; val pr = goAsync()
        PhoneBook.io.execute { try { if (i.getIntExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 1) <= 0) CallNotify.cancelMissed(app) else CallNotify.missed(app) } finally { pr.finish() } }
    }
}

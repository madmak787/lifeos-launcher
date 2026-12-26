package me.khanamir.lifeos.feed

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context

/** A notification copied into memory. Never written to disk, never sent anywhere. */
class Signal(
    val key: String,
    val pkg: String,
    val title: String,
    val text: String,
    val time: Long,
    val intent: PendingIntent?,
    val clearable: Boolean,
    val autoCancel: Boolean,
    val actions: List<SignalAction> = emptyList(),
    val conversation: Boolean = false,
    val silent: Boolean = false,
    val ongoing: Boolean = false,
    val largeIcon: android.graphics.drawable.Icon? = null,
    val user: android.os.UserHandle? = null,
    /** Something happening right now that wants quick buttons: a call, a ringing alarm, a running timer. */
    val live: Live = Live.NONE,
    /** Elapsed or count-down clock the app shows (its "when" time), 0 if none. */
    val chrono: Long = 0L,
    val countDown: Boolean = false,
    /** Progress bar: max 0 means none. */
    val progress: Int = 0, val progressMax: Int = 0, val indeterminate: Boolean = false,
    /** The app's own full-screen screen (incoming call, ringing alarm), if it has one. */
    val full: PendingIntent? = null,
    /** Call buttons. Android keeps these apart from the usual buttons for apps using its call style. */
    val answer: PendingIntent? = null, val decline: PendingIntent? = null, val hangUp: PendingIntent? = null
)

enum class Live { NONE, CALL_IN, CALL_ON, ALARM, TIMER }

/** Which notifications are live (calls, ringing alarms, timers) and which buttons are which. Plain Kotlin, tested. */
object LiveRules {
    private val ANSWER = Regex("answer|accept|pick up|join", RegexOption.IGNORE_CASE)
    private val DECLINE = Regex("decline|reject|ignore|dismiss", RegexOption.IGNORE_CASE)
    private val HANG = Regex("hang ?up|end call|^end$|leave", RegexOption.IGNORE_CASE)

    /**
     * What kind of live item a notification is. Call style says so directly (1 incoming, 2 ongoing, 3 screening);
     * other call notifications are a call in progress if they show a running clock or only a hang-up button,
     * otherwise incoming. Alarms count while ringing (full-screen or ongoing); a running clock that stays put is
     * a timer or stopwatch. An "upcoming alarm" reminder stays an ordinary notification with its buttons.
     */
    fun kind(callType: Int, category: String?, ongoing: Boolean, ringing: Boolean, chronoOn: Boolean, hasAnswer: Boolean, hasHang: Boolean): Live = when {
        callType == 1 || callType == 3 -> Live.CALL_IN
        callType == 2 -> Live.CALL_ON
        category == Notification.CATEGORY_CALL -> if (chronoOn || (hasHang && !hasAnswer)) Live.CALL_ON else if (ongoing || ringing || hasAnswer) Live.CALL_IN else Live.NONE
        category == Notification.CATEGORY_ALARM && ringing -> Live.ALARM
        chronoOn && ongoing -> Live.TIMER
        category == Notification.CATEGORY_ALARM && ongoing -> Live.ALARM
        category == "stopwatch" && ongoing -> Live.TIMER
        else -> Live.NONE
    }
    fun isAnswer(t: String) = ANSWER.containsMatchIn(t)
    fun isDecline(t: String) = DECLINE.containsMatchIn(t)
    fun isHangUp(t: String) = HANG.containsMatchIn(t)
}


/** A notification button. reply is set when it takes typed text (quick reply). */
class SignalAction(val title: String, val intent: PendingIntent, val reply: android.app.RemoteInput?)

/**
 * LIFE.OS no longer reads other apps' notifications. Notification access (a notification listener) is one of the
 * permissions Google Play Protect blocks in sideloaded apps, and banking and UPI apps refuse to run beside it, so
 * every LIFE.OS build leaves it out. This object keeps the old call sites working with nothing to show: no signals,
 * no counts, access always off. Android's own notification shade shows notifications as usual.
 */
object SignalService {
    val signals: List<Signal> = emptyList()
    fun addListener(l: () -> Unit) {}
    fun removeListener(l: () -> Unit) {}
    fun counts(): Map<String, Int> = emptyMap()
    fun live(): Signal? = null

    /**
     * Sends a PendingIntent the way the system shade does. On Android 14+ LIFE.OS (in front) must say the app may
     * open its screen, or the intent would silently do nothing.
     */
    fun fire(ctx: Context, pi: PendingIntent?, fill: android.content.Intent? = null): Boolean {
        pi ?: return false
        return try {
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                val o = android.app.ActivityOptions.makeBasic()
                @Suppress("DEPRECATION") o.setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                pi.send(ctx, 0, fill, null, null, null, o.toBundle())
            } else pi.send(ctx, 0, fill)
            true
        } catch (e: Exception) { false }
    }

    fun dismiss(s: Signal) {}
    fun dismissAll() {}
    fun dismissMany(l: List<Signal>) {}
    fun snooze(s: Signal, ms: Long) {}
    fun reply(ctx: Context, a: SignalAction, text: String): Boolean = false

    /** No such service is declared, so media-session lookups that pass it are refused (and caught) by Android. */
    fun component(ctx: Context) = ComponentName(ctx.packageName, "me.khanamir.lifeos.feed.SignalService")
    fun isEnabled(ctx: Context): Boolean = false
}

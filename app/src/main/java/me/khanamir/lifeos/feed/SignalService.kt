package me.khanamir.lifeos.feed

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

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
 * Optional notification listener. Powers the signal feed, icon counts and the media card.
 * Only active when the user turns on notification access for LIFE.OS.
 */
class SignalService : NotificationListenerService() {

    private val screenOff = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: android.content.Intent) { me.khanamir.lifeos.standby.SnakeOnLock.onScreenOff(c); me.khanamir.lifeos.Tidy.onLock(c) }
    }
    private var screenReg = false

    // The notification listener stays running, so it also notes battery changes for the "until about…" estimate
    // while LIFE.OS isn't on screen.
    private val batteryRx = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context, i: android.content.Intent) { me.khanamir.lifeos.data.BatteryLog.record(c, i) }
    }
    private var batteryOn = false
    override fun onListenerConnected() {
        try { me.khanamir.lifeos.status.BuddyOverlay.sync(this) } catch (_: Exception) {}
        if (!batteryOn) try { registerReceiver(batteryRx, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)); batteryOn = true } catch (e: Exception) {}
        instance = this
        refresh()
        // Music snake on lock: only listens for "screen turned off"; does nothing unless you turned the feature on.
        if (!screenReg) try { registerReceiver(screenOff, android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF)); screenReg = true } catch (_: Exception) {}
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        signals = emptyList(); publish()
    }

    override fun onDestroy() {
        if (batteryOn) try { unregisterReceiver(batteryRx) } catch (_: Exception) {}
        batteryOn = false
        if (screenReg) try { unregisterReceiver(screenOff) } catch (_: Exception) {}
        screenReg = false
        if (instance === this) instance = null
        super.onDestroy()
    }

    // Updates are gathered for a moment before re-reading: a download or timer can post many times a second.
    // Calls and alarms (and anything removed) are read at once so their buttons appear without delay.
    private val h = Handler(Looper.getMainLooper())
    private val refreshSoon = Runnable { refresh() }
    private fun later(urgent: Boolean) { h.removeCallbacks(refreshSoon); if (urgent) refresh() else h.postDelayed(refreshSoon, 250) }
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val n = sbn.notification
        if (sbn.packageName in me.khanamir.lifeos.phone.CallerNames.APPS && me.khanamir.lifeos.data.Prefs.get(this).callerIdNames) {
            val t = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(); val x = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            val app = applicationContext; val pkg = sbn.packageName
            Thread { try { me.khanamir.lifeos.phone.CallerNames.learn(app, pkg, t, x); me.khanamir.lifeos.phone.CallCenter.changed() } catch (_: Exception) {} }.start()
        }
        later(n.category == Notification.CATEGORY_CALL || n.category == Notification.CATEGORY_ALARM || n.fullScreenIntent != null || n.extras.getInt(EXTRA_CALL_TYPE, 0) != 0)
    }
    override fun onNotificationRemoved(sbn: StatusBarNotification) = later(true)

    private fun refresh() {
        val list = try { activeNotifications?.toList() ?: emptyList() } catch (e: Exception) { emptyList() }
        signals = list.filter { keep(it) }.map { toSignal(it) }.sortedByDescending { it.time }
        publish()
    }

    private fun keep(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        // LIFE.OS's own notifications are left out, except its calls (it can be your phone app): those get the live
        // card and pill too, so you can get back to a call after leaving its screen.
        if (sbn.packageName == packageName && n.category != Notification.CATEGORY_CALL) return false
        val e = n.extras
        // Calls and alarms are kept even without a title (call-style notifications may only name a person).
        if (n.category == Notification.CATEGORY_CALL || n.category == Notification.CATEGORY_ALARM || e.getInt(EXTRA_CALL_TYPE, 0) != 0) return true
        return e.getCharSequence(Notification.EXTRA_TITLE) != null || e.getCharSequence(Notification.EXTRA_TEXT) != null
    }

    private fun toSignal(sbn: StatusBarNotification): Signal {
        val n = sbn.notification
        val e = n.extras
        @Suppress("DEPRECATION") val person = try { e.getParcelable<android.app.Person>(EXTRA_CALL_PERSON) } catch (ex: Exception) { null }
        val title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: person?.name?.toString() ?: ""
        // Messaging apps: show the last few lines of the conversation.
        val msgs = e.getParcelableArray(Notification.EXTRA_MESSAGES)
        val convo = msgs?.takeLast(3)?.mapNotNull { (it as? android.os.Bundle)?.let { b -> val who = b.getCharSequence("sender"); val t = b.getCharSequence("text"); if (t == null) null else if (who != null && msgs.size > 1) "$who: $t" else t.toString() } }?.joinToString("\n")
        val lines = e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.takeLast(4)?.joinToString("\n")
        val text = (convo?.takeIf { it.isNotBlank() } ?: lines ?: (e.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: e.getCharSequence(Notification.EXTRA_TEXT))?.toString()) ?: ""
        val r = Ranking()
        val ranked = try { currentRanking?.getRanking(sbn.key, r) == true } catch (ex: Exception) { false }
        val silent = ranked && r.importance in 1..android.app.NotificationManager.IMPORTANCE_LOW
        val convoFlag = (ranked && android.os.Build.VERSION.SDK_INT >= 30 && r.isConversation) || n.category == Notification.CATEGORY_MESSAGE || msgs != null
        val acts = (n.actions ?: emptyArray()).filter { it.actionIntent != null && !it.title.isNullOrBlank() }.take(3).map { a ->
            SignalAction(a.title.toString(), a.actionIntent, a.remoteInputs?.firstOrNull { it.allowFreeFormInput })
        }
        // Live things. Android's call style (WhatsApp, Meet, Teams, the phone app) keeps Answer / Decline / Hang up
        // in extras rather than in the button list; older apps put them in the buttons, matched by name here.
        @Suppress("DEPRECATION") fun pi(k: String) = try { e.getParcelable<PendingIntent>(k) } catch (ex: Exception) { null }
        fun act(rx: (String) -> Boolean) = acts.firstOrNull { rx(it.title) && it.reply == null }?.intent
        val callType = e.getInt(EXTRA_CALL_TYPE, 0)
        val chronoOn = e.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        val isCall = callType != 0 || n.category == Notification.CATEGORY_CALL
        val ringing = n.fullScreenIntent != null
        val live = LiveRules.kind(callType, n.category, sbn.isOngoing, ringing, chronoOn, act(LiveRules::isAnswer) != null, act(LiveRules::isHangUp) != null)
        val answer = if (isCall) pi(EXTRA_ANSWER) ?: act(LiveRules::isAnswer) else null
        val decline = if (isCall) pi(EXTRA_DECLINE) ?: act(LiveRules::isDecline) else null
        val hang = if (isCall) pi(EXTRA_HANG_UP) ?: act(LiveRules::isHangUp) else null
        val icon = n.getLargeIcon() ?: if (android.os.Build.VERSION.SDK_INT >= 28) person?.icon else null
        return Signal(sbn.key, sbn.packageName, title, text, sbn.postTime, n.contentIntent,
            sbn.isClearable, n.flags and Notification.FLAG_AUTO_CANCEL != 0,
            acts, convoFlag && live == Live.NONE, silent && live == Live.NONE, sbn.isOngoing, icon, sbn.user,
            live, if (chronoOn && n.`when` > 0) n.`when` else 0L, e.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN),
            e.getInt(Notification.EXTRA_PROGRESS, 0), e.getInt(Notification.EXTRA_PROGRESS_MAX, 0), e.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE),
            n.fullScreenIntent, answer, decline, hang)
    }

    companion object {
        @Volatile var instance: SignalService? = null
            private set
        @Volatile var signals: List<Signal> = emptyList()
            private set
        private val listeners = mutableSetOf<() -> Unit>()
        private val main = Handler(Looper.getMainLooper())

        fun addListener(l: () -> Unit) { listeners.add(l) }
        fun removeListener(l: () -> Unit) { listeners.remove(l) }
        private fun publish() = main.post { listeners.toList().forEach { it() } }

        fun counts(): Map<String, Int> = signals.groupingBy { it.pkg }.eachCount()

        // Call-style extras (Notification.CallStyle, Android 12+), read by name so older phones simply find nothing.
        private const val EXTRA_CALL_TYPE = "android.callType"
        private const val EXTRA_CALL_PERSON = "android.callPerson"
        private const val EXTRA_ANSWER = "android.answerIntent"
        private const val EXTRA_DECLINE = "android.declineIntent"
        private const val EXTRA_HANG_UP = "android.hangUpIntent"
        /** The most urgent live item: incoming call, then ringing alarm, then a call in progress, then a timer. */
        fun live(): Signal? = signals.filter { it.live != Live.NONE }.minByOrNull { listOf(Live.CALL_IN, Live.ALARM, Live.CALL_ON, Live.TIMER).indexOf(it.live) }

        /**
         * Sends a notification's intent the way the system shade does. On Android 14+ LIFE.OS (in front) must say
         * the app may open its screen, or buttons like Answer or Open would silently do nothing.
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

        fun dismiss(s: Signal) { try { instance?.cancelNotification(s.key) } catch (_: Exception) {} }
        fun dismissAll() { try { instance?.cancelAllNotifications() } catch (_: Exception) {} }
        fun dismissMany(l: List<Signal>) { try { instance?.cancelNotifications(l.filter { it.clearable }.map { it.key }.toTypedArray()) } catch (_: Exception) {} }
        fun snooze(s: Signal, ms: Long) { try { instance?.snoozeNotification(s.key, ms) } catch (_: Exception) {} }

        /** Quick reply: fills the app's own reply field and sends its intent, the same as the system shade does. */
        fun reply(ctx: Context, a: SignalAction, text: String): Boolean = try {
            val ri = a.reply ?: return false
            val fill = android.content.Intent()
            android.app.RemoteInput.addResultsToIntent(arrayOf(ri), fill, android.os.Bundle().apply { putCharSequence(ri.resultKey, text) })
            fire(ctx, a.intent, fill)
        } catch (e: Exception) { false }

        fun component(ctx: Context) = ComponentName(ctx, SignalService::class.java)

        fun isEnabled(ctx: Context): Boolean = try {
            ctx.getSystemService(android.app.NotificationManager::class.java)!!.isNotificationListenerAccessGranted(component(ctx))
        } catch (e: Exception) { false }
    }
}

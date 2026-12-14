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
    val user: android.os.UserHandle? = null
)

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

    override fun onListenerConnected() {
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
        if (screenReg) try { unregisterReceiver(screenOff) } catch (_: Exception) {}
        screenReg = false
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = refresh()
    override fun onNotificationRemoved(sbn: StatusBarNotification) = refresh()

    private fun refresh() {
        val list = try { activeNotifications?.toList() ?: emptyList() } catch (e: Exception) { emptyList() }
        signals = list.filter { keep(it) }.map { toSignal(it) }.sortedByDescending { it.time }
        publish()
    }

    private fun keep(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        if (sbn.packageName == packageName) return false
        val hasText = n.extras.getCharSequence(Notification.EXTRA_TITLE) != null || n.extras.getCharSequence(Notification.EXTRA_TEXT) != null
        return hasText
    }

    private fun toSignal(sbn: StatusBarNotification): Signal {
        val n = sbn.notification
        val e = n.extras
        val title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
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
        return Signal(sbn.key, sbn.packageName, title, text, sbn.postTime, n.contentIntent,
            sbn.isClearable, n.flags and Notification.FLAG_AUTO_CANCEL != 0,
            acts, convoFlag, silent, sbn.isOngoing, n.getLargeIcon(), sbn.user)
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

        fun dismiss(s: Signal) { try { instance?.cancelNotification(s.key) } catch (_: Exception) {} }
        fun dismissAll() { try { instance?.cancelAllNotifications() } catch (_: Exception) {} }
        fun dismissMany(l: List<Signal>) { try { instance?.cancelNotifications(l.filter { it.clearable }.map { it.key }.toTypedArray()) } catch (_: Exception) {} }
        fun snooze(s: Signal, ms: Long) { try { instance?.snoozeNotification(s.key, ms) } catch (_: Exception) {} }

        /** Quick reply: fills the app's own reply field and sends its intent, the same as the system shade does. */
        fun reply(ctx: Context, a: SignalAction, text: String): Boolean = try {
            val ri = a.reply ?: return false
            val fill = android.content.Intent()
            android.app.RemoteInput.addResultsToIntent(arrayOf(ri), fill, android.os.Bundle().apply { putCharSequence(ri.resultKey, text) })
            a.intent.send(ctx, 0, fill); true
        } catch (e: Exception) { false }

        fun component(ctx: Context) = ComponentName(ctx, SignalService::class.java)

        fun isEnabled(ctx: Context): Boolean = try {
            ctx.getSystemService(android.app.NotificationManager::class.java)!!.isNotificationListenerAccessGranted(component(ctx))
        } catch (e: Exception) { false }
    }
}

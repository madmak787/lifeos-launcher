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
    val autoCancel: Boolean
)

/**
 * Optional notification listener. Powers the signal feed, icon counts and the media card.
 * Only active when the user turns on notification access for LIFE.OS.
 */
class SignalService : NotificationListenerService() {

    override fun onListenerConnected() {
        instance = this
        refresh()
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        signals = emptyList(); publish()
    }

    override fun onDestroy() {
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
        val text = (e.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: e.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: ""
        return Signal(sbn.key, sbn.packageName, title, text, sbn.postTime, n.contentIntent,
            sbn.isClearable, n.flags and Notification.FLAG_AUTO_CANCEL != 0)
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

        fun component(ctx: Context) = ComponentName(ctx, SignalService::class.java)

        fun isEnabled(ctx: Context): Boolean = try {
            ctx.getSystemService(android.app.NotificationManager::class.java)!!.isNotificationListenerAccessGranted(component(ctx))
        } catch (e: Exception) { false }
    }
}

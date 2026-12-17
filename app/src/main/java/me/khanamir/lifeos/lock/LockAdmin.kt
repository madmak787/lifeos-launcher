package me.khanamir.lifeos.lock

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * Optional, off by default. Lets a gesture lock the screen, the same way Nova and Lawnchair do (force-lock; Android
 * then asks for your PIN, not fingerprint, on the next unlock), and hears about wrong unlock attempts (watch-login)
 * for the intruder photo, which is also off unless you turn it on.
 * Turn it off in Config before uninstalling LIFE.OS.
 */
class LockAdmin : DeviceAdminReceiver() {
    /** A wrong PIN, pattern or password on the lock screen: the intruder photo, if it's on. */
    override fun onPasswordFailed(ctx: Context, intent: Intent, user: android.os.UserHandle) {
        val n = try { ctx.getSystemService(DevicePolicyManager::class.java)?.currentFailedPasswordAttempts ?: 1 } catch (e: Exception) { 1 }
        Intruder.failed(ctx, n)
    }
}

object Locker {
    fun component(ctx: Context) = ComponentName(ctx, LockAdmin::class.java)
    fun isActive(ctx: Context) = ctx.getSystemService(DevicePolicyManager::class.java)?.isAdminActive(component(ctx)) == true

    /** Locks now, or returns an intent asking the user to allow it first. */
    fun lock(ctx: Context): Intent? {
        val dpm = ctx.getSystemService(DevicePolicyManager::class.java) ?: return null
        if (dpm.isAdminActive(component(ctx))) { try { dpm.lockNow() } catch (_: Exception) {}; return null }
        return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component(ctx))
            .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Lets LIFE.OS lock the screen from a gesture, and notice wrong PIN, pattern or password attempts for the intruder photo (if you turn it on). It can't wipe, read or change anything else. Your next unlock after a gesture lock will ask for your PIN.")
    }

    fun disable(ctx: Context) { try { ctx.getSystemService(DevicePolicyManager::class.java)?.removeActiveAdmin(component(ctx)) } catch (_: Exception) {} }
}

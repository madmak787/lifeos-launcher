package me.khanamir.lifeos.lock

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.admin.DeviceAdminInfo
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.View
import me.khanamir.lifeos.data.Diag
import me.khanamir.lifeos.data.Prefs
import java.io.File

/**
 * Intruder photo: when someone enters a wrong PIN, pattern or password on the lock screen, the front camera takes
 * one photo (no sound). The next time you unlock and come to the home screen, LIFE.OS shows who it was, with Delete
 * (gone at once) or Keep. Photos stay in LIFE.OS's private storage on the phone and are never sent anywhere.
 *
 * Android tells apps about wrong PINs, patterns and passwords (the device admin "watch login" policy), not about
 * failed fingerprint or face attempts.
 */
object Intruder {
    private const val CH = "intruder"; private const val NID = 7701
    fun dir(ctx: Context) = File(ctx.filesDir, "intruders").apply { mkdirs() }
    /** Photos waiting for you to look at them, newest first. */
    fun pending(ctx: Context) = (dir(ctx).listFiles { f -> f.name.startsWith("p_") } ?: emptyArray()).sortedByDescending { it.name }
    /** Photos you chose to keep, newest first. */
    fun kept(ctx: Context) = (dir(ctx).listFiles { f -> f.name.startsWith("k_") } ?: emptyArray()).sortedByDescending { it.name }
    fun keep(ctx: Context, f: File) { f.renameTo(File(f.parentFile, "k_" + f.name.removePrefix("p_"))) }
    fun delete(f: File) { f.delete() }
    /** When it was taken and how many wrong tries there had been, from the file name. */
    fun info(f: File): Pair<Long, Int> = f.nameWithoutExtension.split('_').let { (it.getOrNull(1)?.toLongOrNull() ?: f.lastModified()) to (it.getOrNull(2)?.toIntOrNull() ?: 1) }

    fun cameraOk(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    /** Whether LIFE.OS may hear about wrong unlock attempts (its lock admin with the "watch login" part). */
    fun watching(ctx: Context): Boolean {
        val dpm = ctx.getSystemService(DevicePolicyManager::class.java) ?: return false
        val c = Locker.component(ctx)
        return dpm.isAdminActive(c) && try { dpm.hasGrantedPolicy(c, DeviceAdminInfo.USES_POLICY_WATCH_LOGIN) } catch (e: Exception) { false }
    }
    /** Asks you to allow it (Android's device admin screen; also needed again after this update adds the part). */
    fun adminIntent(ctx: Context): Intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, Locker.component(ctx))
        .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Lets LIFE.OS lock the screen from a gesture, and notice wrong PIN, pattern or password attempts so it can take an intruder photo (if you turn that on). It can't wipe, read or change anything else.")
    fun ready(ctx: Context) = Prefs.get(ctx).intruder && cameraOk(ctx) && watching(ctx)

    private var lastShot = 0L
    /** A wrong attempt: take a photo (at most one every 20 seconds). */
    fun failed(ctx: Context, attempts: Int) {
        if (!ready(ctx)) return
        val now = System.currentTimeMillis(); if (now - lastShot < 20_000) return
        lastShot = now
        val i = Intent(ctx, IntruderActivity::class.java).putExtra("attempts", attempts).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        // Straight away if Android allows it (LIFE.OS can draw over other apps); otherwise through a full-screen
        // alert, which is how alarm and phone apps open over the lock screen.
        try { ctx.startActivity(i) } catch (e: Exception) {}
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CH) == null) nm.createNotificationChannel(NotificationChannel(CH, "Intruder photo", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null); enableVibration(false); lockscreenVisibility = Notification.VISIBILITY_SECRET; description = "Used only to open the camera over the lock screen for a moment" })
            val pi = PendingIntent.getActivity(ctx, 77, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            nm.notify(NID, Notification.Builder(ctx, CH).setSmallIcon(android.R.drawable.ic_lock_idle_lock).setContentTitle("LIFE.OS")
                .setFullScreenIntent(pi, true).setCategory(Notification.CATEGORY_SYSTEM).setVisibility(Notification.VISIBILITY_SECRET).setTimeoutAfter(8000).setAutoCancel(true).build())
        } catch (e: Exception) { Diag.caught("intruder alert", e) }
    }
    fun cancelAlert(ctx: Context) { try { ctx.getSystemService(NotificationManager::class.java)?.cancel(NID) } catch (_: Exception) {} }
}

/**
 * Opens over the lock screen for about a second, invisible, takes one front-camera photo and closes. Nothing is
 * shown and no shutter sound plays (Android still shows its camera dot while the camera is on).
 */
class IntruderActivity : Activity() {
    companion object { @Volatile private var busy = false }
    private val thread = HandlerThread("lifeos-intruder").apply { start() }
    private val bg = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private var cam: CameraDevice? = null; private var session: CameraCaptureSession? = null
    private var preview: ImageReader? = null; private var still: ImageReader? = null
    private var done = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Intruder.cancelAlert(this)
        if (busy || !Intruder.cameraOk(this)) { finish(); return }
        busy = true
        setShowWhenLocked(true)
        main.postDelayed({ end() }, 7000)   // never stays longer than this
        try { open(intent.getIntExtra("attempts", 1)) } catch (e: Exception) { Diag.caught("intruder", e); end() }
    }

    @Suppress("MissingPermission", "DEPRECATION")
    private fun open(attempts: Int) {
        val cm = getSystemService(CameraManager::class.java) ?: run { end(); return }
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT } ?: run { end(); return }
        val ch = cm.getCameraCharacteristics(id)
        val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: run { end(); return }
        val big = map.getOutputSizes(ImageFormat.JPEG).filter { maxOf(it.width, it.height) <= 1920 }.maxByOrNull { it.width * it.height } ?: map.getOutputSizes(ImageFormat.JPEG).first()
        val small = map.getOutputSizes(ImageFormat.YUV_420_888).filter { it.width >= 320 }.minByOrNull { it.width * it.height } ?: map.getOutputSizes(ImageFormat.YUV_420_888).first()
        val sensor = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
        preview = ImageReader.newInstance(small.width, small.height, ImageFormat.YUV_420_888, 3).apply { setOnImageAvailableListener({ r -> try { r.acquireLatestImage()?.close() } catch (_: Exception) {} }, bg) }
        still = ImageReader.newInstance(big.width, big.height, ImageFormat.JPEG, 1).apply {
            setOnImageAvailableListener({ r ->
                try {
                    r.acquireLatestImage()?.use { img ->
                        val buf = img.planes[0].buffer; val bytes = ByteArray(buf.remaining()); buf.get(bytes)
                        val f = File(Intruder.dir(this@IntruderActivity), "p_${System.currentTimeMillis()}_$attempts.jpg")
                        val tmp = File(f.parentFile, f.name + ".tmp"); tmp.writeBytes(bytes); tmp.renameTo(f)
                    }
                } catch (e: Exception) { Diag.caught("intruder save", e) }
                main.post { end() }
            }, bg)
        }
        cm.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(c: CameraDevice) {
                cam = c
                try {
                    c.createCaptureSession(listOf(preview!!.surface, still!!.surface), object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: CameraCaptureSession) {
                            session = s
                            try {
                                // Let exposure settle on a small preview first, so the photo isn't dark.
                                val rq = c.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                    addTarget(preview!!.surface); set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                                }
                                s.setRepeatingRequest(rq.build(), null, bg)
                                bg.postDelayed({
                                    try {
                                        val cap = c.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                            addTarget(still!!.surface); set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                                            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                                            set(CaptureRequest.JPEG_ORIENTATION, sensor)   // phone upright on the lock screen
                                            set(CaptureRequest.JPEG_QUALITY, 88.toByte())
                                        }
                                        s.capture(cap.build(), null, bg)
                                    } catch (e: Exception) { main.post { end() } }
                                }, 900)
                            } catch (e: Exception) { main.post { end() } }
                        }
                        override fun onConfigureFailed(s: CameraCaptureSession) { main.post { end() } }
                    }, bg)
                } catch (e: Exception) { main.post { end() } }
            }
            override fun onDisconnected(c: CameraDevice) { c.close(); main.post { end() } }
            override fun onError(c: CameraDevice, e: Int) { c.close(); main.post { end() } }
        }, bg)
    }

    private fun end() {
        if (done) return
        done = true
        try { session?.close() } catch (_: Exception) {}
        try { cam?.close() } catch (_: Exception) {}
        try { preview?.close(); still?.close() } catch (_: Exception) {}
        thread.quitSafely(); busy = false
        finish(); overridePendingTransition(0, 0)
    }
    override fun onDestroy() { if (!done) end(); super.onDestroy() }
}

/** The "someone tried to unlock your phone" sheet: the photos, with Delete (at once) and Keep. */
object IntruderSheet {
    var showing = false; private set
    fun show(host: android.view.ViewGroup, files: List<File>, kept: Boolean) {
        val ctx = host.context; if (files.isEmpty()) return
        val (newest, tries) = Intruder.info(files.first())
        val fmt = java.text.SimpleDateFormat(if (android.text.format.DateFormat.is24HourFormat(ctx)) "EEE d MMM, HH:mm" else "EEE d MMM, h:mm a", java.util.Locale.getDefault())
        val sh = me.khanamir.lifeos.ui.Sheet(host).title(
            if (kept) "Kept intruder photos" else if (files.size == 1) "Someone tried to unlock your phone" else "Someone tried to unlock your phone ${files.size} times",
            if (kept) "${files.size} photo${if (files.size == 1) "" else "s"}" else "Latest: ${fmt.format(java.util.Date(newest))} · $tries wrong attempt${if (tries == 1) "" else "s"}")
        val row = android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        val dp = ctx.resources.displayMetrics.density
        for (f in files.take(12)) {
            val col = android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(0, 0, (10 * dp).toInt(), 0) }
            val iv = android.widget.ImageView(ctx).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, 16 * dp) } } }
            val bm = try { android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }) } catch (e: Exception) { null }
            if (bm != null) iv.setImageBitmap(bm)
            col.addView(iv, android.widget.LinearLayout.LayoutParams((150 * dp).toInt(), (200 * dp).toInt()))
            col.addView(android.widget.TextView(ctx).apply { me.khanamir.lifeos.theme.Theme.style(this, me.khanamir.lifeos.theme.Theme.p.text3, 12f); text = fmt.format(java.util.Date(Intruder.info(f).first)); setPadding(0, (4 * dp).toInt(), 0, 0) })
            row.addView(col)
        }
        sh.custom(android.widget.HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(row) })
        if (!kept) sh.note("Delete removes them from the phone right away. Keep saves them in Settings → Screen lock. If you close this, they'll be shown again next time.")
        sh.button(if (files.size == 1) "Delete" else "Delete all") { files.forEach { Intruder.delete(it) }; sh.dismiss(); me.khanamir.lifeos.ui.Snack.show(host, "Deleted") }
        if (!kept) sh.button("Keep", primary = true) { files.forEach { Intruder.keep(ctx, it) }; sh.dismiss() }
        else sh.button("Done", primary = true) { sh.dismiss() }
        sh.onDismiss { showing = false }
        showing = true
        sh.show()
    }
}

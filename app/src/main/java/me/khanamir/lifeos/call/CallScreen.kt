package me.khanamir.lifeos.call

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Picture
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Caller screen: when a call rings, LIFE.OS shows dancers (or your own video) full screen with the caller's
 * name, answer and decline. Off until you turn it on in Settings, and it needs "Display over other apps"
 * (Android's only way to show a screen when a call arrives without replacing your phone app) plus phone
 * access to see that a call is ringing and to answer or decline it. Nothing is recorded or sent anywhere.
 */
object CallLooks {
    const val MAN = "0"; const val WOMAN = "1"; const val COUPLE = "2"; const val GROUP = "3"; const val RANDOM = "random"; const val VIDEOS = "v"
    /** Basic drawn dancers: a fallback only, off in the random mix by default. */
    val NAMES = linkedMapOf(MAN to "Drawn dancer (man)", WOMAN to "Drawn dancer (woman)", COUPLE to "Drawn couple", GROUP to "Drawn group")

    /** A clip. [random]: part of the random list (off = plays only for contacts it's given to). */
    class Video(val uri: String, val name: String, val random: Boolean = true)

    /** Clips that come with LIFE.OS ("res:" + raw resource name). */
    val BUILTIN = listOf(Video("res:call_robot", "Robot buddy"), Video("res:call_monster", "Purple monster"))
    const val DEFAULT_MIX = "res:call_robot,res:call_monster,v"
    fun uriOf(ctx: Context, u: String): Uri = if (u.startsWith("res:")) {
        val id = ctx.resources.getIdentifier(u.removePrefix("res:"), "raw", ctx.packageName)   // kept by res/raw/keep.xml
        Uri.parse("android.resource://${ctx.packageName}/$id")
    } else Uri.parse(u)
    fun allVideos(ctx: Context) = BUILTIN + videos(ctx)
    /** Is this clip in the random list? Built-ins by the mix setting, your videos by their own switch. */
    fun inRandom(ctx: Context, v: Video) = if (v.uri.startsWith("res:")) v.uri in mix(ctx) else v.random
    fun setRandom(ctx: Context, v: Video, on: Boolean) {
        if (v.uri.startsWith("res:")) { val m = mix(ctx).toMutableSet(); if (on) m.add(v.uri) else m.remove(v.uri); Prefs.get(ctx).callMix = m.joinToString(",") }
        else setVideos(ctx, videos(ctx).map { if (it.uri == v.uri) Video(it.uri, it.name, on) else it })
    }
    /** Contacts this clip is given to. */
    fun contactsFor(ctx: Context, v: Video) = contacts(ctx).filter { it.style == "v:" + v.uri }

    fun videos(ctx: Context): List<Video> = try {
        val a = JSONArray(Prefs.get(ctx).callVideos); (0 until a.length()).map { a.getJSONObject(it).let { o -> Video(o.getString("u"), o.optString("n", "Video"), o.optBoolean("r", true)) } }
    } catch (e: Exception) { emptyList() }
    fun setVideos(ctx: Context, l: List<Video>) { Prefs.get(ctx).callVideos = JSONArray().apply { l.forEach { put(JSONObject().put("u", it.uri).put("n", it.name).put("r", it.random)) } }.toString() }

    class Assign(val key: String, val name: String, val number: String, val style: String)
    fun contacts(ctx: Context): List<Assign> = try {
        val o = JSONObject(Prefs.get(ctx).callContacts)
        o.keys().asSequence().map { k -> o.getJSONObject(k).let { Assign(k, it.optString("n"), it.optString("p"), it.optString("s", RANDOM)) } }.sortedBy { it.name.lowercase() }.toList()
    } catch (e: Exception) { emptyList() }
    fun assign(ctx: Context, name: String, number: String, style: String?) {
        val o = try { JSONObject(Prefs.get(ctx).callContacts) } catch (e: Exception) { JSONObject() }
        val k = key(number); if (k.isEmpty()) return
        if (style == null) o.remove(k) else o.put(k, JSONObject().put("n", name).put("p", number).put("s", style))
        Prefs.get(ctx).callContacts = o.toString()
    }
    /** Phone numbers compared by their last 10 digits, so +91 98…, 098… and 98… all match. */
    fun key(number: String?): String = number.orEmpty().filter { it.isDigit() }.takeLast(10)
    fun forNumber(ctx: Context, number: String?): Assign? = key(number).takeIf { it.isNotEmpty() }?.let { k -> contacts(ctx).firstOrNull { it.key == k } }

    fun mix(ctx: Context): Set<String> = Prefs.get(ctx).callMix.split(",").filter { it.isNotBlank() }.toSet()

    /** What plays for this call: the contact's own pick, else something random from the mix. */
    fun pick(ctx: Context, number: String?): String {
        val own = forNumber(ctx, number)?.style
        if (own != null && own != RANDOM) {
            if (!own.startsWith("v:") || allVideos(ctx).any { "v:" + it.uri == own }) return own
        }
        val fixed = Prefs.get(ctx).callDefault
        if (fixed.isNotBlank() && (!fixed.startsWith("v:") || allVideos(ctx).any { "v:" + it.uri == fixed })) return fixed
        val pool = ArrayList<String>()
        val m = mix(ctx)
        BUILTIN.filter { it.uri in m }.forEach { pool.add("v:" + it.uri) }
        videos(ctx).filter { it.random }.forEach { pool.add("v:" + it.uri) }   // each of your videos has its own on/off
        NAMES.keys.filter { it in m }.forEach { pool.add(it) }
        if (pool.isEmpty()) BUILTIN.forEach { pool.add("v:" + it.uri) }
        // Avoid the same clip twice in a row when there's a choice.
        val last = Prefs.get(ctx).callLast
        val choices = if (pool.size > 1) pool.filter { it != last } else pool
        return choices[abs((System.nanoTime() / 1000 % choices.size).toInt())].also { Prefs.get(ctx).callLast = it }
    }

    fun label(ctx: Context, style: String): String = when {
        style == RANDOM -> "Random"
        style.startsWith("v:") -> allVideos(ctx).firstOrNull { "v:" + it.uri == style }?.name ?: "Video (removed)"
        else -> NAMES[style] ?: style
    }

    // Permissions ---------------------------------------------------------------------------------------
    val PHONE_PERMS = arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG, Manifest.permission.ANSWER_PHONE_CALLS)
    fun has(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    fun phoneOk(ctx: Context) = PHONE_PERMS.all { has(ctx, it) }
    fun overlayOk(ctx: Context) = Settings.canDrawOverlays(ctx)
    fun contactsOk(ctx: Context) = has(ctx, Manifest.permission.READ_CONTACTS)
    fun ready(ctx: Context) = Prefs.get(ctx).callScreen && overlayOk(ctx) && has(ctx, Manifest.permission.READ_PHONE_STATE)
}

/** Android tells every app with phone access when a call starts ringing, is picked up or ends. */
class CallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        if (i.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        // This receiver has to be open to the system's broadcast, so any app could send a fake "ringing". Only act
        // when the phone itself says a call is ringing.
        if (i.getStringExtra(TelephonyManager.EXTRA_STATE) == TelephonyManager.EXTRA_STATE_RINGING) {
            val real = try {
                @Suppress("DEPRECATION")
                ctx.getSystemService(TelephonyManager::class.java)?.callState == TelephonyManager.CALL_STATE_RINGING
            } catch (e: SecurityException) { true }    // can't check without the permission: keep the old behaviour
            if (!real) return
        }
        @Suppress("DEPRECATION")
        CallFlow.onState(ctx.applicationContext, i.getStringExtra(TelephonyManager.EXTRA_STATE), i.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER), goAsync())
    }
}

object CallFlow {
    private val main = Handler(Looper.getMainLooper())
    private var last: String? = TelephonyManager.EXTRA_STATE_IDLE
    @Volatile var number: String? = null; private set
    private var pending: Runnable? = null
    var screen: WeakReference<CallScreenActivity>? = null

    fun onState(ctx: Context, state: String?, num: String?, res: BroadcastReceiver.PendingResult?) {
        try {
            when (state) {
                TelephonyManager.EXTRA_STATE_RINGING -> {
                    if (last == TelephonyManager.EXTRA_STATE_OFFHOOK) return
                    // LIFE.OS is the phone app: its own call screen already shows the call (phone/InCallActivity).
                    if (me.khanamir.lifeos.phone.PhoneRole.isDefault(ctx)) { last = state; return }   // a second call while you're talking: leave it to the phone app
                    if (!num.isNullOrBlank()) { number = num; screen?.get()?.setNumber(num) }
                    if (last != TelephonyManager.EXTRA_STATE_RINGING) number = num
                    last = state
                    if (!CallLooks.ready(ctx) || pending != null || screen?.get() != null) return
                    // Wait a moment: Android sends the number in a second message, and its own call screen opens first.
                    val r = Runnable {
                        pending = null
                        if (last != TelephonyManager.EXTRA_STATE_RINGING) return@Runnable
                        withMarker(ctx) {
                            try {
                                ctx.startActivity(Intent(ctx, CallScreenActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
                            } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("callscreen", e) }
                        }
                    }
                    pending = r; main.postDelayed(r, 450)
                }
                else -> {
                    last = state
                    pending?.let { main.removeCallbacks(it) }; pending = null
                    screen?.get()?.callOver()
                    if (state == TelephonyManager.EXTRA_STATE_IDLE) number = null
                }
            }
        } finally { main.postDelayed({ try { res?.finish() } catch (e: Exception) {} }, 600) }
    }
    val ringing get() = last == TelephonyManager.EXTRA_STATE_RINGING

    /**
     * Android 15+ lets an app with "Display over other apps" open a screen from the background only while it
     * has a window showing. A 1-pixel, invisible, untouchable marker is shown for a moment around the launch.
     */
    private fun withMarker(ctx: Context, go: () -> Unit) {
        val wm = ctx.getSystemService(WindowManager::class.java)
        val v = View(ctx).apply { setBackgroundColor(0x01000000) }
        val lp = WindowManager.LayoutParams(1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START }
        val added = try { wm?.addView(v, lp); wm != null } catch (e: Exception) { false }
        main.postDelayed({
            go()
            if (added) main.postDelayed({ try { wm?.removeView(v) } catch (e: Exception) {} }, 1500)
        }, if (added) 80 else 0)
    }
}

/** Pen that draws on an Android canvas. Paths and paints are reused every frame. */
class AndroidPen : Pen {
    lateinit var c: Canvas
    private val path = Path(); private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun prep(f: Fill) {
        when (f.kind) {
            0 -> { p.shader = null; p.color = f.c0 }
            1 -> { p.shader = f.cols?.let { LinearGradient(f.x0, f.y0, f.x1, f.y1, it, f.pos, Shader.TileMode.CLAMP) } ?: LinearGradient(f.x0, f.y0, f.x1, f.y1, f.c0, f.c1, Shader.TileMode.CLAMP); p.color = Color.WHITE }
            else -> { p.shader = f.cols?.let { RadialGradient(f.x0, f.y0, max(f.r, 0.5f), it, f.pos, Shader.TileMode.CLAMP) } ?: RadialGradient(f.x0, f.y0, max(f.r, 0.5f), f.c0, f.c1, Shader.TileMode.CLAMP); p.color = Color.WHITE }
        }
        p.blendMode = if (f.add) BlendMode.PLUS else null
    }
    override fun poly(x: FloatArray, y: FloatArray, n: Int, f: Fill) {
        if (n < 3) return
        path.rewind(); path.moveTo(x[0], y[0]); for (i in 1 until n) path.lineTo(x[i], y[i]); path.close()
        prep(f); c.drawPath(path, p)
    }
    /** A radial fill on an oval is stretched to the oval's shape (so glows never show a hard edge). */
    override fun oval(cx: Float, cy: Float, rx: Float, ry: Float, f: Fill) {
        if (rx <= 0f || ry <= 0f) return
        prep(f)
        if (f.kind == 2 && rx != ry) { c.save(); c.scale(1f, ry / rx, cx, cy); c.drawOval(cx - rx, cy - rx, cx + rx, cy + rx, p); c.restore() }
        else c.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, p)
    }
    override fun rect(l: Float, t: Float, r: Float, b: Float, f: Fill) { prep(f); c.drawRect(l, t, r, b, p) }
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    override fun text(s: String, x: Float, y: Float, size: Float, font: Int, align: Int, f: Fill) {
        prep(f); tp.shader = p.shader; tp.color = p.color; tp.blendMode = p.blendMode
        tp.textSize = size; tp.isFakeBoldText = false
        tp.typeface = when (font) { 0 -> me.khanamir.lifeos.theme.Type.display; 1 -> me.khanamir.lifeos.theme.Type.medium; else -> me.khanamir.lifeos.theme.Type.semibold }
        tp.textAlign = when (align) { -1 -> Paint.Align.LEFT; 1 -> Paint.Align.RIGHT; else -> Paint.Align.CENTER }
        tp.fontFeatureSettings = "tnum"
        c.drawText(s, x, y, tp)
    }
}

/** The dancing stage. Each dancer is recorded once per frame, then drawn as reflection, two rim lights and itself. */
class DanceView(ctx: Context, kind: Int, seed: Long) : View(ctx) {
    val show = Show(kind, seed)
    private val pen = AndroidPen(); private val rec = AndroidPen()
    private val pics = show.dancers.map { Picture() }
    private val start = SystemClock.uptimeMillis()
    private val b = FloatArray(4)
    private val fade = Paint(); private val layer = Paint()
    private val rimA = Paint(); private val rimB = Paint(); private var ka = 0; private var kb = 0
    var running = true

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        show.layout(w.toFloat(), h.toFloat())
        val fy = show.floorY
        fade.shader = LinearGradient(0f, fy, 0f, fy + h * 0.22f, 0x22040408, 0xFF030305.toInt(), Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        if (width == 0) return
        val t = (SystemClock.uptimeMillis() - start) / 1000f
        show.frame(t)
        val key = show.key(); val rim = show.rim()
        if (key != ka) { ka = key; rimA.colorFilter = PorterDuffColorFilter(Col.alpha(key, 0.92f), PorterDuff.Mode.SRC_IN) }
        if (rim != kb) { kb = rim; rimB.colorFilter = PorterDuffColorFilter(Col.alpha(rim, 0.92f), PorterDuff.Mode.SRC_IN) }
        pen.c = c
        show.drawBack(pen)
        // Record each dancer once.
        show.dancers.forEachIndexed { i, d -> rec.c = pics[i].beginRecording(width, height); d.draw(rec, key, rim); pics[i].endRecording() }
        // Reflections in the glossy floor.
        show.dancers.forEachIndexed { i, d ->
            d.bounds(b); c.save(); c.scale(1f, -1f, 0f, d.floor)
            layer.alpha = (0.2f * 255).toInt(); c.saveLayer(b[0], b[1], b[2], b[3], layer); c.drawPicture(pics[i]); c.restore(); c.restore()
        }
        c.drawRect(0f, show.floorY, width.toFloat(), height.toFloat(), fade)
        show.drawShadows(pen)
        // Rim lights from both sides, then the dancer.
        show.dancers.forEachIndexed { i, d ->
            d.bounds(b); val o = d.size * 0.006f
            c.saveLayer(b[0] - o, b[1] - o, b[2] + o, b[3], rimA); c.translate(-o, -o * 0.6f); c.drawPicture(pics[i]); c.restore()
            c.saveLayer(b[0] - o, b[1] - o, b[2] + o, b[3], rimB); c.translate(o, -o * 0.6f); c.drawPicture(pics[i]); c.restore()
            c.drawPicture(pics[i])
        }
        show.drawFront(pen)
        if (running) postInvalidateOnAnimation()
    }
}

/**
 * A video, muted, filling the screen (cropped, never stretched) and looping without a jump: just before the
 * end a second copy starts from the beginning and fades in over half a second, so any clip you add loops
 * smoothly without being re-encoded.
 */
class LoopVideo(ctx: Context, private val uri: Uri, private val failed: () -> Unit) : FrameLayout(ctx) {
    private inner class Layer : TextureView(context), TextureView.SurfaceTextureListener {
        var mp: MediaPlayer? = null; var ready = false; private var vw = 0; private var vh = 0
        init { surfaceTextureListener = this }
        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
            try {
                mp = MediaPlayer().apply {
                    setDataSource(context, uri); setSurface(Surface(st)); setVolume(0f, 0f)
                    setOnVideoSizeChangedListener { _, a, b -> vw = a; vh = b; crop() }
                    setOnPreparedListener { ready = true; prepared(this@Layer) }
                    setOnErrorListener { _, _, _ -> post { failed() }; true }
                    prepareAsync()
                }
            } catch (e: Exception) { post { failed() } }
        }
        fun crop() {
            if (vw == 0 || vh == 0 || width == 0) return
            val s = max(width / vw.toFloat(), height / vh.toFloat())
            setTransform(Matrix().apply { setScale(vw * s / width, vh * s / height, width / 2f, height / 2f) })
        }
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); crop() }
        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = crop()
        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { release(); return true }
        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        fun release() { ready = false; try { mp?.release() } catch (e: Exception) {}; mp = null }
    }

    private val fade = 550L
    private val a = Layer(); private val b = Layer()
    private var front = a; private var fading = false; private var started = false; private var gone = false
    private val tick = object : Runnable { override fun run() { if (!gone) { step(); postDelayed(this, 40) } } }

    init { addView(a, LayoutParams(-1, -1)); addView(b, LayoutParams(-1, -1)); b.alpha = 0f }

    private fun prepared(l: Layer) {
        if (l === a && !started) {
            started = true
            val d = a.mp?.duration ?: 0
            if (d in 1..2000) { a.mp?.isLooping = true; a.mp?.start(); return }   // too short to blend: plain loop
            a.mp?.start(); post(tick)
        }
    }

    private fun step() {
        val cur = front; val nxt = if (front === a) b else a
        val mp = cur.mp ?: return; if (!cur.ready || !nxt.ready || fading) return
        val d = mp.duration; if (d <= 2000) return
        val pos = try { mp.currentPosition } catch (e: Exception) { return }
        if (pos < d - fade - 80) return
        fading = true
        val n = nxt.mp ?: return
        try { n.seekTo(0); n.start() } catch (e: Exception) { fading = false; return }
        nxt.alpha = 0f; nxt.bringToFront()
        nxt.animate().alpha(1f).setDuration(fade).withEndAction {
            try { mp.pause(); mp.seekTo(0) } catch (e: Exception) {}
            cur.alpha = 0f; front = nxt; fading = false
        }.start()
    }

    fun release() { gone = true; removeCallbacks(tick); a.release(); b.release() }
}

/** Round answer / decline button with a handset. Answer is a swipe up, so it can't happen in a pocket. */
class CallButton(ctx: Context, private val answer: Boolean, private val act: () -> Unit) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path()
    private var dy = 0f; private var downY = 0f; private var drag = false
    private val start = SystemClock.uptimeMillis()
    var hint: (() -> Unit)? = null
    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val r = min(width, height) / 2f * 0.62f
        val cy = height - r * 1.25f + dy
        if (answer) {   // a gentle "lift me" bob and halo
            val t = (SystemClock.uptimeMillis() - start) / 1000f
            val pulse = (t * 1.1f) % 1f
            p.style = Paint.Style.FILL; p.color = Col.alpha(0xFF2BD46B.toInt(), 0.35f * (1 - pulse)); c.drawCircle(cx, cy, r * (1 + pulse * 0.6f), p)
            if (!drag) { dy = -abs(kotlin.math.sin(t * 3.2f)) * r * 0.12f }
            postInvalidateOnAnimation()
        }
        p.color = if (answer) 0xFF22C55E.toInt() else 0xFFEF3B3B.toInt(); c.drawCircle(cx, cy, r, p)
        // Handset.
        c.save(); c.translate(cx, cy); if (!answer) c.rotate(135f); c.scale(r / 30f, r / 30f)
        path.rewind()
        path.moveTo(-12f, -14f); path.cubicTo(-16f, -12f, -16f, -4f, -10f, 4f); path.cubicTo(-4f, 12f, 6f, 17f, 12f, 14f)
        path.lineTo(15f, 10f); path.lineTo(8f, 4f); path.lineTo(4f, 7f); path.cubicTo(0f, 6f, -5f, 1f, -6f, -4f)
        path.lineTo(-3f, -8f); path.lineTo(-9f, -15f); path.close()
        p.color = Color.WHITE; c.drawPath(path, p); c.restore()
        if (answer && drag) { p.color = Col.alpha(0xFFFFFFFF.toInt(), 0.5f); p.textAlign = Paint.Align.CENTER; p.textSize = Theme.dp(12) }
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val r = min(width, height) / 2f * 0.62f
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downY = e.y; drag = true; parent?.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> if (answer) { dy = (e.y - downY).coerceIn(-height + r * 2.6f, 0f); invalidate() }
            MotionEvent.ACTION_UP -> {
                drag = false
                if (!answer) { performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM); act() }
                else if (downY - e.y > Theme.dp(80)) { performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM); act() }
                else { hint?.invoke(); dy = 0f }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { drag = false; dy = 0f }
        }
        return true
    }
}

class CallScreenActivity : Activity() {
    private var stage: View? = null
    private var video: LoopVideo? = null
    private lateinit var nameV: TextView; private lateinit var subV: TextView; private lateinit var root: FrameLayout
    private var number: String? = null
    private val h = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null; private var torchId: String? = null; private var torchOn = false
    private var preview = false
    private lateinit var photo: CallerPhotoView
    private var over = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { build() } catch (e: Throwable) {
            // Never crash out of a ringing call: log it, and show what went wrong so it can be fixed.
            me.khanamir.lifeos.data.Diag.caught("caller screen", e)
            setContentView(TextView(this).apply {
                setBackgroundColor(Color.BLACK); setTextColor(Color.WHITE); textSize = 14f; setPadding(48, 160, 48, 48)
                text = "Caller screen couldn't open.\n\n${e.javaClass.simpleName}: ${e.message}\n\n${e.stackTrace.take(6).joinToString("\n")}\n\nIt's saved in Settings → About → Error log. Tap to close."
                setOnClickListener { finish() }
            })
        }
    }

    private fun build() {
        Theme.init(this)
        preview = intent.getBooleanExtra("preview", false)
        if (!preview && !CallFlow.ringing) { finish(); return }
        setShowWhenLocked(true); setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = 0; window.navigationBarColor = 0
        CallFlow.screen = WeakReference(this)
        number = if (preview) null else CallFlow.number
        root = object : FrameLayout(this) {
            // A drawing problem in any part of the screen is logged, not allowed to close the screen.
            override fun dispatchDraw(c: Canvas) { try { super.dispatchDraw(c) } catch (e: Throwable) { me.khanamir.lifeos.data.Diag.caught("caller screen draw", e) } }
        }.apply { setBackgroundColor(Color.BLACK) }
        val style = intent.getStringExtra("style") ?: CallLooks.pick(this, number)
        setStage(style)
        // Caller's photo over the clip (the clip stays at index 0, even when it swaps to a fallback).
        photo = CallerPhotoView(this)
        root.addView(photo, 1, FrameLayout.LayoutParams(-1, -1))
        // Scrims keep the text readable over any stage or video.
        root.addView(View(this).apply { background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xCC000000.toInt(), 0x00000000)) }, FrameLayout.LayoutParams(-1, Theme.dpi(260), Gravity.TOP))
        root.addView(View(this).apply { background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xDD000000.toInt(), 0x00000000)) }, FrameLayout.LayoutParams(-1, Theme.dpi(300), Gravity.BOTTOM))
        // Caller.
        val top = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        top.addView(TextView(this).apply { Theme.style(this, 0xCCFFFFFF.toInt(), 14f, Type.medium); text = if (preview) "Preview" else "Incoming call"; letterSpacing = 0.02f })
        nameV = TextView(this).apply { Theme.style(this, Color.WHITE, 34f, Type.semibold); gravity = Gravity.CENTER; setShadowLayer(Theme.dp(8), 0f, 0f, 0x99000000.toInt()); maxLines = 2 }
        subV = TextView(this).apply { Theme.style(this, 0xCCFFFFFF.toInt(), 15f); gravity = Gravity.CENTER; setShadowLayer(Theme.dp(6), 0f, 0f, 0x99000000.toInt()) }
        top.addView(nameV, LinearLayout.LayoutParams(-2, -2).apply { topMargin = Theme.dpi(6) }); top.addView(subV)
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = Theme.dpi(72); leftMargin = Theme.dpi(24); rightMargin = Theme.dpi(24) })
        // Close (shows the phone app's own screen).
        root.addView(TextView(this).apply { Theme.style(this, 0xBBFFFFFF.toInt(), 13f, Type.medium); text = "Phone screen"; setPadding(Theme.dpi(14), Theme.dpi(8), Theme.dpi(14), Theme.dpi(8))
            background = me.khanamir.lifeos.ui.roundBg(0x33FFFFFF, 20f); setOnClickListener { finish() } }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = Theme.dpi(30); rightMargin = Theme.dpi(16) })
        // Buttons.
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        val hintV = TextView(this).apply { Theme.style(this, 0xDDFFFFFF.toInt(), 13f, Type.medium); text = "Swipe up to answer"; gravity = Gravity.CENTER; alpha = 0.8f }
        val decline = CallButton(this, false) { decline() }
        val msg = TextView(this).apply { Theme.style(this, Color.WHITE, 14f, Type.medium); text = "Message"; gravity = Gravity.CENTER; setPadding(Theme.dpi(16), Theme.dpi(10), Theme.dpi(16), Theme.dpi(10))
            background = me.khanamir.lifeos.ui.roundBg(0x33FFFFFF, 22f); setOnClickListener { replies() } }
        val answer = CallButton(this, true) { answer() }.apply { hint = { hintV.animate().alpha(1f).scaleX(1.08f).scaleY(1.08f).setDuration(140).withEndAction { hintV.animate().scaleX(1f).scaleY(1f).alpha(0.8f).setDuration(200).start() }.start() } }
        bar.addView(decline, LinearLayout.LayoutParams(0, Theme.dpi(230), 1f))
        bar.addView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM; addView(msg); setPadding(0, 0, 0, Theme.dpi(34)) }, LinearLayout.LayoutParams(0, Theme.dpi(230), 1f))
        bar.addView(answer, LinearLayout.LayoutParams(0, Theme.dpi(230), 1f))
        root.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = Theme.dpi(40) })
        root.addView(hintV, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = Theme.dpi(18) })
        setContentView(root)
        // Only after the content is set: before that, some phones (vivo) have no window decor yet and crash.
        if (Build.VERSION.SDK_INT >= 30) try {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { it.hide(android.view.WindowInsets.Type.navigationBars()); it.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("caller screen bars", e) }
        showCaller()
        extras()
    }

    private fun setStage(style: String) {
        stage?.let { root.removeView(it) }; video?.release(); video = null
        val v: View = if (style.startsWith("v:")) LoopVideo(this, CallLooks.uriOf(this, style.substring(2))) {
            // A video that can't play (deleted, or its permission was taken back) falls back to a built-in clip.
            setStage(if (style.startsWith("v:res:")) CallLooks.NAMES.keys.first() else "v:" + CallLooks.BUILTIN.random().uri) }.also { video = it }
        else DanceView(this, style.toIntOrNull()?.coerceIn(0, 3) ?: 0, System.currentTimeMillis())
        stage = v; root.addView(v, 0, FrameLayout.LayoutParams(-1, -1))
    }

    fun setNumber(n: String) { if (number.isNullOrBlank()) { number = n; showCaller() } }

    private fun showCaller() {
        if (preview) {
            nameV.text = intent.getStringExtra("name") ?: "Ayesha"; subV.text = intent.getStringExtra("number") ?: "Mobile"
            photo.bind(intent.getStringExtra("number"), intent.getIntExtra("look", -1).takeIf { it >= 0 }); return
        }
        photo.bind(number)
        val n = number
        var name: String? = null; var type: String? = null
        if (!n.isNullOrBlank() && CallLooks.contactsOk(this)) try {
            contentResolver.query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(n)),
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME, ContactsContract.PhoneLookup.TYPE, ContactsContract.PhoneLookup.LABEL), null, null, null)?.use { c ->
                if (c.moveToFirst()) { name = c.getString(0); type = ContactsContract.CommonDataKinds.Phone.getTypeLabel(resources, c.getInt(1), c.getString(2)).toString() }
            }
        } catch (e: Exception) {}
        if (name == null) name = CallLooks.forNumber(this, n)?.name?.takeIf { it.isNotBlank() }
        nameV.text = name ?: n?.takeIf { it.isNotBlank() } ?: "Unknown caller"
        subV.text = if (name != null) listOfNotNull(type, n).joinToString(" · ") else if (n.isNullOrBlank()) "Private number" else ""
    }

    @Suppress("DEPRECATION", "MissingPermission")
    private fun answer() {
        if (preview) { finish(); return }
        try { getSystemService(TelecomManager::class.java)?.acceptRingingCall() } catch (e: Exception) { me.khanamir.lifeos.data.Diag.caught("answer", e) }
        finish()
    }

    @Suppress("DEPRECATION", "MissingPermission")
    private fun decline(): Boolean {
        if (preview) { finish(); return true }
        val ok = try { getSystemService(TelecomManager::class.java)?.endCall() == true } catch (e: Exception) { false }
        finish(); return ok
    }

    /** Decline with a quick text: opens your messages app with the reply typed in, so you just press send. */
    private fun replies() {
        val s = me.khanamir.lifeos.ui.Sheet(root).title("Reply with a message", "Declines the call and opens your messages app")
        listOf("Can't talk right now. I'll call you back.", "In a meeting, will call later.", "Driving, call you soon.", "What's up? Text me.").forEach { r ->
            s.item(r) {
                val n = number; decline()
                if (!n.isNullOrBlank()) try { startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(n))).putExtra("sms_body", r).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
            }
        }
        s.show()
    }

    /** Optional: blink the torch with the beat, and say the caller's name. */
    private fun extras() {
        val prefs = Prefs.get(this)
        if (prefs.callTorch && !preview) try {
            val cm = getSystemService(CameraManager::class.java)
            torchId = cm?.cameraIdList?.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            if (torchId != null) h.post(object : Runnable { override fun run() {
                if (over) return
                torchOn = !torchOn; try { cm?.setTorchMode(torchId!!, torchOn) } catch (e: Exception) {}
                h.postDelayed(this, if (torchOn) 90 else 460)
            } })
        } catch (e: Exception) {}
        if (prefs.callSpeak && !preview) {
            tts = TextToSpeech(this) { st ->
                if (st != TextToSpeech.SUCCESS) return@TextToSpeech
                h.postDelayed(object : Runnable { override fun run() {
                    if (over) return
                    tts?.speak("Call from " + nameV.text, TextToSpeech.QUEUE_FLUSH, null, "call")
                    h.postDelayed(this, 7000)
                } }, 1200)
            }
        }
    }

    /** The call was picked up (here or in the phone app), declined or ended. */
    fun callOver() { if (!isFinishing) finish() }

    override fun onDestroy() {
        over = true; h.removeCallbacksAndMessages(null)
        (stage as? DanceView)?.running = false; video?.release()
        if (torchOn) try { getSystemService(CameraManager::class.java)?.setTorchMode(torchId!!, false) } catch (e: Exception) {}
        try { tts?.stop(); tts?.shutdown() } catch (e: Exception) {}
        if (CallFlow.screen?.get() === this) CallFlow.screen = null
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (!me.khanamir.lifeos.ui.Sheet.back(root)) finish() }
}

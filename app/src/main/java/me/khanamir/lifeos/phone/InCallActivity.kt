package me.khanamir.lifeos.phone

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.TelecomManager
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import me.khanamir.lifeos.call.CallButton
import me.khanamir.lifeos.call.CallLooks
import me.khanamir.lifeos.call.DanceView
import me.khanamir.lifeos.call.LoopVideo
import me.khanamir.lifeos.data.Diag
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.roundBg

/**
 * The call screen of LIFE.OS Phone: your caller clip full screen behind the caller, then mute, keypad, speaker or
 * Bluetooth, hold, add call, merge and swap while you talk, and a short "Call ended" card after.
 */
class InCallActivity : Activity() {
    companion object {
        const val ACT_ANSWER = "me.khanamir.lifeos.phone.ANSWER"
        @Volatile var showing = false
        fun open(ctx: Context, dialpad: Boolean = false) {
            try { ctx.startActivity(Intent(ctx, InCallActivity::class.java).putExtra("dialpad", dialpad).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)) }
            catch (e: Exception) { Diag.caught("open call screen", e) }
        }
    }

    private val h = Handler(Looper.getMainLooper())
    private val p get() = Theme.p
    private lateinit var root: FrameLayout
    private lateinit var photo: me.khanamir.lifeos.call.CallerPhotoView
    private var stage: View? = null; private var video: LoopVideo? = null; private var stageFor: String? = null
    private lateinit var statusV: TextView; private lateinit var nameV: TextView; private lateinit var subV: TextView; private lateinit var avatar: Avatar
    private lateinit var chips: LinearLayout
    private lateinit var incoming: FrameLayout; private lateinit var active: LinearLayout; private lateinit var keypadPane: LinearLayout; private lateinit var ended: LinearLayout
    private lateinit var heldBar: LinearLayout; private lateinit var heldText: TextView
    private lateinit var waiting: LinearLayout; private lateinit var waitingName: TextView
    private lateinit var dtmfV: TextView
    private lateinit var kMute: CtlButton; private lateinit var kAudio: CtlButton
    private var toneAt = 0L
    private var shownTc: String? = null
    private lateinit var bMute: CtlButton; private lateinit var bKeys: CtlButton; private lateinit var bAudio: CtlButton; private lateinit var bHold: CtlButton
    private lateinit var bAdd: CtlButton; private lateinit var bMerge: CtlButton; private lateinit var bSwap: CtlButton; private lateinit var bNote: CtlButton
    private lateinit var bContact: CtlButton; private lateinit var bMsg: CtlButton; private lateinit var bHome: CtlButton
    /** Keys typed before the call connects; sent, in order, once it does. */
    private val pendingDtmf = StringBuilder()
    private lateinit var dtmfHint: TextView
    private var keypadOpen = false
    private var shownNumber: String? = null; private var shownKey: Any? = null
    private var endedShown = false; private var touchedEnded = false
    private var prox: PowerManager.WakeLock? = null
    private var tts: TextToSpeech? = null; private var torchId: String? = null; private var torchOn = false; private var ringFx = false
    private val tick = object : Runnable { override fun run() { updateStatus(); h.postDelayed(this, 1000) } }
    private val listener: () -> Unit = { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Theme.init(this)
        setShowWhenLocked(true); setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = 0; window.navigationBarColor = 0
        try { build() } catch (e: Throwable) {
            // The call itself carries on in Android's phone service; this keeps at least an End button on screen.
            Diag.caught("call screen", e)
            setContentView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(Color.BLACK)
                addView(TextView(context).apply { setTextColor(Color.WHITE); textSize = 18f; text = "Call in progress"; gravity = Gravity.CENTER })
                addView(TextView(context).apply { setTextColor(Color.WHITE); textSize = 16f; text = "End call"; gravity = Gravity.CENTER; setPadding(60, 40, 60, 40); setBackgroundColor(0xFFEF3B3B.toInt()); setOnClickListener { CallCenter.hangup(CallCenter.foreground() ?: CallCenter.ringing()); finish() } },
                    LinearLayout.LayoutParams(-2, -2).apply { topMargin = 60 })
            })
            return
        }
        CallCenter.listen(listener)
        handle(intent)
        refresh()
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handle(intent); refresh() }
    private fun handle(i: Intent?) {
        if (i?.action == ACT_ANSWER) CallCenter.answer(CallCenter.ringing())
        if (i?.getBooleanExtra("dialpad", false) == true && ::keypadPane.isInitialized) showKeypad(true)
    }
    override fun onResume() { super.onResume(); showing = true; if (::root.isInitialized) { refresh(); h.removeCallbacks(tick); h.post(tick) } }
    override fun onPause() { super.onPause(); showing = false; h.removeCallbacks(tick); proximity(false) }
    override fun onDestroy() {
        CallCenter.unlisten(listener); h.removeCallbacksAndMessages(null)
        stopRingFx(); proximity(false)
        (stage as? DanceView)?.running = false; video?.release()
        super.onDestroy()
    }

    // Layout --------------------------------------------------------------------------------------------
    private fun build() {
        root = object : FrameLayout(this) {
            override fun dispatchDraw(c: Canvas) { try { super.dispatchDraw(c) } catch (e: Throwable) { Diag.caught("call screen draw", e) } }
            override fun dispatchTouchEvent(e: MotionEvent): Boolean { if (endedShown) touchedEnded = true; return super.dispatchTouchEvent(e) }
        }.apply { setBackgroundColor(0xFF0B0C10.toInt()) }
        // Caller's photo, between the clip (added under it at index 0) and the scrims and text.
        photo = me.khanamir.lifeos.call.CallerPhotoView(this).apply { onShown = { big -> if (::avatar.isInitialized) avatar.visibility = if (big) View.GONE else View.VISIBLE } }
        root.addView(photo, FrameLayout.LayoutParams(-1, -1))
        // Scrims keep text readable over any clip.
        root.addView(View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xCC000000.toInt(), 0x00000000)) }, FrameLayout.LayoutParams(-1, Theme.dpi(320), Gravity.TOP))
        root.addView(View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xEE000000.toInt(), 0x00000000)) }, FrameLayout.LayoutParams(-1, Theme.dpi(460), Gravity.BOTTOM))

        // Caller.
        val top = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        statusV = tv(0xCCFFFFFF.toInt(), 14f, Type.medium).apply { letterSpacing = 0.02f; fontFeatureSettings = "tnum" }
        avatar = Avatar(this).apply { ring = 0x55FFFFFF }
        nameV = tv(Color.WHITE, 32f, Type.semibold).apply { maxLines = 2; setShadowLayer(Theme.dp(8), 0f, 0f, 0x99000000.toInt()) }
        subV = tv(0xCCFFFFFF.toInt(), 15f).apply { setShadowLayer(Theme.dp(6), 0f, 0f, 0x99000000.toInt()) }
        chips = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        top.addView(statusV)
        top.addView(avatar, LinearLayout.LayoutParams(Theme.dpi(76), Theme.dpi(76)).apply { topMargin = Theme.dpi(16) })
        top.addView(nameV, LinearLayout.LayoutParams(-2, -2).apply { topMargin = Theme.dpi(12) }); top.addView(subV)
        top.addView(chips, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(12) })
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = Theme.dpi(64); leftMargin = Theme.dpi(24); rightMargin = Theme.dpi(24) })

        // The other call, on hold.
        heldBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = roundBg(0x44000000, 20f, 0x33FFFFFF); setPadding(Theme.dpi(16), Theme.dpi(8), Theme.dpi(8), Theme.dpi(8)); visibility = View.GONE }
        heldText = tv(Color.WHITE, 14f).apply { gravity = Gravity.START }
        heldBar.addView(heldText, LinearLayout.LayoutParams(0, -2, 1f))
        heldBar.addView(pill("Switch") { CallCenter.swap() })
        root.addView(heldBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = Theme.dpi(30); leftMargin = Theme.dpi(16); rightMargin = Theme.dpi(16) })

        // A second call while you talk.
        waiting = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = roundBg(0xF01A1C22.toInt(), 24f, 0x33FFFFFF); setPadding(Theme.dpi(20), Theme.dpi(16), Theme.dpi(20), Theme.dpi(16)); visibility = View.GONE; elevation = Theme.dp(8) }
        waitingName = tv(Color.WHITE, 17f, Type.medium).apply { gravity = Gravity.START }
        waiting.addView(waitingName)
        waiting.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(pill("Decline", 0xFFEF3B3B.toInt()) { CallCenter.reject(CallCenter.ringing()) }, LinearLayout.LayoutParams(0, Theme.dpi(40), 1f))
            addView(pill("Hold & answer", 0xFF22C55E.toInt()) { CallCenter.answer(CallCenter.ringing()) }, LinearLayout.LayoutParams(0, Theme.dpi(40), 1.3f).apply { leftMargin = Theme.dpi(8) })
            addView(pill("End & answer") { val r = CallCenter.ringing(); CallCenter.hangup(CallCenter.foreground()); h.postDelayed({ CallCenter.answer(r) }, 400) }, LinearLayout.LayoutParams(0, Theme.dpi(40), 1.3f).apply { leftMargin = Theme.dpi(8) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(12) })
        root.addView(waiting, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { topMargin = Theme.dpi(40); leftMargin = Theme.dpi(12); rightMargin = Theme.dpi(12) })

        // Ringing: decline, message / remind, swipe up to answer.
        incoming = FrameLayout(this)
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        val hintV = tv(0xDDFFFFFF.toInt(), 13f, Type.medium).apply { text = "Swipe up to answer"; alpha = 0.8f }
        val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM; setPadding(0, 0, 0, Theme.dpi(30)) }
        mid.addView(pill("Message") { replies() })
        mid.addView(pill("Remind me") { remind() }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = Theme.dpi(10) })
        bar.addView(CallButton(this, false) { CallCenter.reject(CallCenter.ringing()) }, LinearLayout.LayoutParams(0, Theme.dpi(230), 1f))
        bar.addView(mid, LinearLayout.LayoutParams(0, Theme.dpi(230), 1f))
        bar.addView(CallButton(this, true) { CallCenter.answer(CallCenter.ringing()) }.apply { hint = { hintV.animate().alpha(1f).scaleX(1.08f).scaleY(1.08f).setDuration(140).withEndAction { hintV.animate().scaleX(1f).scaleY(1f).alpha(0.8f).setDuration(200).start() }.start() } },
            LinearLayout.LayoutParams(0, Theme.dpi(230), 1f))
        incoming.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = Theme.dpi(40) })
        incoming.addView(hintV, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = Theme.dpi(18) })
        root.addView(incoming, FrameLayout.LayoutParams(-1, -1))

        // Talking: two rows of controls and the end button.
        active = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        bMute = CtlButton(this, PhoneGlyphs.MIC_OFF, "Mute") { CallCenter.mute(!CallCenter.muted) }
        bKeys = CtlButton(this, PhoneGlyphs.KEYPAD, "Keypad") { showKeypad(true) }
        bAudio = CtlButton(this, PhoneGlyphs.SPEAKER, "Speaker") { audio() }
        bHold = CtlButton(this, PhoneGlyphs.HOLD, "Hold") { CallCenter.hold(CallCenter.foreground()) }
        bAdd = CtlButton(this, PhoneGlyphs.ADD, "Add call") { addCall() }
        bMerge = CtlButton(this, PhoneGlyphs.MERGE, "Merge") { CallCenter.merge() }
        bSwap = CtlButton(this, PhoneGlyphs.SWAP, "Switch") { CallCenter.swap() }
        bNote = CtlButton(this, PhoneGlyphs.NOTE, "Note") { note() }
        bContact = CtlButton(this, PhoneGlyphs.PERSON, "Contact") { contact() }
        bMsg = CtlButton(this, PhoneGlyphs.MSG, "Message") { shownNumber?.let { Dial.sms(this, it) } }
        bHome = CtlButton(this, PhoneGlyphs.HOME, "Home") { goHome() }
        active.addView(row(bMute, bKeys, bAudio))
        active.addView(row(bHold, bAdd, bNote, bMerge, bSwap), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(10) })
        active.addView(row(bContact, bMsg, bHome), LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(10) })
        active.addView(endButton(), LinearLayout.LayoutParams(Theme.dpi(76), Theme.dpi(76)).apply { topMargin = Theme.dpi(36) })
        root.addView(active, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = Theme.dpi(48); leftMargin = Theme.dpi(24); rightMargin = Theme.dpi(24) })

        // Keypad while talking (tones go to the call: menus, extensions, OTPs).
        keypadPane = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; visibility = View.GONE }
        dtmfV = tv(Color.WHITE, 30f).apply { setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.START; fontFeatureSettings = "tnum"; letterSpacing = 0.04f }
        keypadPane.addView(dtmfV, LinearLayout.LayoutParams(-1, Theme.dpi(48)))
        dtmfHint = tv(0xAAFFFFFF.toInt(), 13f).apply { text = "Keys will be sent when they answer"; visibility = View.GONE }
        keypadPane.addView(dtmfHint, LinearLayout.LayoutParams(-1, -2))
        keypadPane.addView(KeypadView(this, onDark = true, onKey = { k -> key(k) }, onRelease = { keyUp() }), LinearLayout.LayoutParams(-1, Theme.dpi(300)).apply { topMargin = Theme.dpi(8) })
        // Mute and speaker stay at hand while the keypad is open (menus often need both).
        kMute = CtlButton(this, PhoneGlyphs.MIC_OFF, "Mute") { CallCenter.mute(!CallCenter.muted) }
        kAudio = CtlButton(this, PhoneGlyphs.SPEAKER, "Speaker") { audio() }
        keypadPane.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(kMute, LinearLayout.LayoutParams(0, Theme.dpi(76), 1f))
            addView(kAudio, LinearLayout.LayoutParams(0, Theme.dpi(76), 1f))
            addView(endButton(), LinearLayout.LayoutParams(Theme.dpi(72), Theme.dpi(72)))
            addView(tv(0xDDFFFFFF.toInt(), 15f, Type.medium).apply { text = "Hide"; setPadding(0, Theme.dpi(16), 0, Theme.dpi(16)); setOnClickListener { showKeypad(false) } }, LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(16) })
        root.addView(keypadPane, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = Theme.dpi(40); leftMargin = Theme.dpi(32); rightMargin = Theme.dpi(32) })

        // After the call.
        ended = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; visibility = View.GONE }
        root.addView(ended, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = Theme.dpi(72); leftMargin = Theme.dpi(16); rightMargin = Theme.dpi(16) })

        setContentView(root)
        if (Build.VERSION.SDK_INT >= 30) try {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { it.hide(android.view.WindowInsets.Type.navigationBars()); it.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        } catch (e: Exception) {}
    }

    private fun tv(c: Int, size: Float, face: android.graphics.Typeface = Type.regular) = TextView(this).apply { Theme.style(this, c, size, face); gravity = Gravity.CENTER }
    private fun pill(label: String, color: Int = 0x33FFFFFF, act: () -> Unit) = tv(Color.WHITE, 14f, Type.medium).apply {
        text = label; setPadding(Theme.dpi(16), Theme.dpi(10), Theme.dpi(16), Theme.dpi(10)); background = roundBg(color, 22f); isClickable = true
        setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK); act() }
    }
    private fun row(vararg b: CtlButton) = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; b.forEach { addView(it, LinearLayout.LayoutParams(0, Theme.dpi(90), 1f)) } }
    private fun endButton() = object : View(this) {
        private val pt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEF3B3B.toInt() }
        init { isClickable = true; contentDescription = "End call"; setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM); CallCenter.hangup(CallCenter.foreground() ?: CallCenter.ringing()) } }
        override fun onDraw(c: Canvas) { val r = minOf(width, height) / 2f; pt.alpha = if (isPressed) 200 else 255; c.drawCircle(width / 2f, height / 2f, r, pt); PhoneGlyphs.draw(c, PhoneGlyphs.END, width / 2f, height / 2f, r * 1.0f, Color.WHITE) }
        override fun setPressed(pr: Boolean) { super.setPressed(pr); invalidate() }
    }

    // State ---------------------------------------------------------------------------------------------
    private fun refresh() {
        if (!::root.isInitialized || isFinishing) return
        val ring = CallCenter.ringing(); val fg = CallCenter.foreground()
        if (ring == null && fg == null) { showEnded(); return }
        if (endedShown) { setStage(null); shownKey = null; stage?.alpha = 1f }   // a new call right after the last one
        endedShown = false; ended.visibility = View.GONE; noting = false; extended = false; h.removeCallbacks(closer)
        endFx?.let { root.removeView(it) }; endFx = null; statusV.setTextColor(0xCCFFFFFF.toInt())
        val main = fg ?: ring!!
        showCaller(main); updateStage(main)
        val ringingOnly = fg == null
        incoming.visibility = if (ringingOnly) View.VISIBLE else View.GONE
        active.visibility = if (!ringingOnly && !keypadOpen) View.VISIBLE else View.GONE
        keypadPane.visibility = if (!ringingOnly && keypadOpen) View.VISIBLE else View.GONE
        if (ringingOnly) { if (keypadOpen) keypadOpen = false; startRingFx() } else stopRingFx()
        // Second call.
        if (ring != null && fg != null) {
            waiting.visibility = View.VISIBLE
            val n = CallCenter.number(ring); waitingName.text = (PhoneBook.lookup(this, n)?.name ?: n?.takeIf { it.isNotBlank() } ?: "Private number") + " is calling"
        } else waiting.visibility = View.GONE
        val held = CallCenter.held()
        if (held != null && ring == null) { heldBar.visibility = View.VISIBLE; val n = CallCenter.number(held); heldText.text = "On hold · " + (PhoneBook.lookup(this, n)?.name ?: n ?: "Call") } else heldBar.visibility = View.GONE
        // Controls.
        val st = CallCenter.stateOf(main)
        if (st == Call.STATE_SELECT_PHONE_ACCOUNT) chooseSim(main)
        val live = st == Call.STATE_ACTIVE || st == Call.STATE_HOLDING
        bMute.checked = CallCenter.muted
        val routes = CallCenter.routes; val route = CallCenter.route
        val extra = routes and (CallAudioState.ROUTE_BLUETOOTH or CallAudioState.ROUTE_WIRED_HEADSET) != 0
        bAudio.checked = route == CallAudioState.ROUTE_SPEAKER || (extra && route != CallAudioState.ROUTE_EARPIECE)
        if (extra) { bAudio.label = when (route) { CallAudioState.ROUTE_BLUETOOTH -> "Bluetooth"; CallAudioState.ROUTE_WIRED_HEADSET -> "Headset"; CallAudioState.ROUTE_SPEAKER -> "Speaker"; else -> "Phone" }
            bAudio.glyph = when (route) { CallAudioState.ROUTE_BLUETOOTH -> PhoneGlyphs.BT; CallAudioState.ROUTE_WIRED_HEADSET -> PhoneGlyphs.HEADSET; CallAudioState.ROUTE_SPEAKER -> PhoneGlyphs.SPEAKER; else -> PhoneGlyphs.EARPIECE } }
        else { bAudio.label = "Speaker"; bAudio.glyph = PhoneGlyphs.SPEAKER }
        if (::kMute.isInitialized) { kMute.checked = CallCenter.muted; kAudio.checked = route == CallAudioState.ROUTE_SPEAKER; kMute.invalidate(); kAudio.invalidate() }
        bHold.checked = st == Call.STATE_HOLDING; bHold.isEnabled = live && CallCenter.canHold(main)
        bAdd.isEnabled = st == Call.STATE_ACTIVE && held == null
        // The keypad works from the moment you dial: keys typed before they answer are sent once the call connects.
        bKeys.isEnabled = live || st == Call.STATE_DIALING || st == Call.STATE_CONNECTING || st == Call.STATE_NEW
        dtmfHint.visibility = if (!live && pendingDtmf.isNotEmpty()) View.VISIBLE else View.GONE
        if (st == Call.STATE_ACTIVE && pendingDtmf.isNotEmpty()) flushDtmf(main)
        val who = PhoneBook.lookup(this, shownNumber)
        bContact.label = if (who != null) "Contact" else "Save"
        bContact.isEnabled = !shownNumber.isNullOrBlank(); bMsg.isEnabled = !shownNumber.isNullOrBlank()
        val canMerge = CallCenter.canMerge(); val canSwap = held != null
        bMerge.visibility = if (canMerge) View.VISIBLE else View.GONE
        bSwap.visibility = if (canSwap && !canMerge) View.VISIBLE else View.GONE
        bNote.visibility = if (canMerge || canSwap) View.GONE else View.VISIBLE
        listOf(bMute, bKeys, bAudio, bHold, bAdd, bMerge, bSwap, bNote, bContact, bMsg, bHome).forEach { it.invalidate() }
        updateStatus()
        proximity(!ringingOnly && !keypadOpen && (route == CallAudioState.ROUTE_EARPIECE || route == CallAudioState.ROUTE_WIRED_HEADSET) && st != Call.STATE_HOLDING)
        stage?.alpha = if (ringingOnly) 1f else 0.6f
        photo.ringing = ringingOnly; photo.compact = !ringingOnly; photo.alpha = if (keypadOpen) 0.15f else 1f
    }

    private fun updateStatus() {
        if (!::statusV.isInitialized || endedShown) return
        val ring = CallCenter.ringing(); val fg = CallCenter.foreground()
        val c = fg ?: ring ?: return
        val sim = CallCenter.simLabel(this, c)?.let { " · " + it.substringBefore(" ·") } ?: ""
        val kids = c.children.size
        statusV.text = when (CallCenter.stateOf(c)) {
            Call.STATE_RINGING -> "Incoming call$sim"
            Call.STATE_DIALING -> "Calling…$sim"
            Call.STATE_CONNECTING, Call.STATE_SELECT_PHONE_ACCOUNT -> "Connecting…"
            Call.STATE_HOLDING -> "On hold"
            Call.STATE_ACTIVE -> (if (kids > 0) "Conference · $kids people · " else "") + When.clock(((System.currentTimeMillis() - c.details.connectTimeMillis) / 1000).coerceAtLeast(0)) + sim
            Call.STATE_DISCONNECTING -> "Ending…"
            else -> ""
        }
    }

    private fun showCaller(c: Call) {
        val n = CallCenter.number(c)
        val tc = CallerNames.of(this, n)
        if (c === shownKey && n == shownNumber && tc?.name == shownTc) return
        shownKey = c; shownNumber = n; shownTc = tc?.name
        val conf = c.children.isNotEmpty() || c.details.hasProperty(Call.Details.PROPERTY_CONFERENCE)
        val who = PhoneBook.lookup(this, n)
        val own = CallLooks.forNumber(this, n)?.name?.takeIf { it.isNotBlank() }
        // Your contact first, then your own name for it, then what your caller ID app (Truecaller…) called it.
        val idName = if (who == null && own == null) tc?.name else null
        val name = if (conf) "Conference call" else who?.name ?: own ?: idName ?: c.details.callerDisplayName?.takeIf { it.isNotBlank() } ?: n?.takeIf { it.isNotBlank() } ?: "Private number"
        nameV.text = name
        subV.text = if (conf) "" else listOfNotNull(who?.label, if (who != null || own != null || idName != null) n else null).joinToString(" · ").ifEmpty { if (n.isNullOrBlank()) "Number hidden" else "" }
        avatar.set(if (who != null || own != null) name else null, who?.photo)
        photo.bind(if (conf) null else n)
        chips.removeAllViews()
        Notes.get(this, n)?.let { chips.addView(chip("Note: $it")) }
        val spam = if (conf) null else Spam.check(this, n, c.details.handlePresentation)
        if (idName != null && tc != null) chips.addView(chip((if (tc.spam) "Spam · " else "") + "via ${tc.app}").apply { if (tc.spam) background = roundBg(0x66B3261E, 14f, 0x55FF8A80) })
        if (spam != null) chips.addView(chip("Likely spam · " + spam.cat.name).apply { background = roundBg(0x66B3261E, 14f, 0x55FF8A80) })
        else if (Rules.isPromo(n)) chips.addView(chip("140 series · promotional call"))
        if (who == null && !n.isNullOrBlank()) PhoneBook.log.firstOrNull { it.key == CallLooks.key(n) }?.let { chips.addView(chip("Called before · " + When.short(it.date))) }
    }

    /** Their clip (or a random pick), chosen once per call: on every call, or only while it rings. */
    private fun updateStage(c: Call) {
        val mode = Prefs.get(this).phoneVideo
        val ringing = CallCenter.stateOf(c) == Call.STATE_RINGING
        val want = when { mode == 2 || (mode == 1 && ringing) -> stageFor ?: CallLooks.pick(this, CallCenter.number(c)); else -> null }
        if (want != stageFor) setStage(want)
    }

    private fun chip(t: String) = tv(Color.WHITE, 13f).apply {
        text = t; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(Theme.dpi(12), Theme.dpi(6), Theme.dpi(12), Theme.dpi(6)); background = roundBg(0x40000000, 14f, 0x33FFFFFF)
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { topMargin = Theme.dpi(6) }
    }

    private fun setStage(style: String?) {
        stage?.let { root.removeView(it) }; (stage as? DanceView)?.running = false; video?.release(); video = null; stage = null
        stageFor = style
        if (style == null) return
        val v: View = if (style.startsWith("v:")) LoopVideo(this, CallLooks.uriOf(this, style.substring(2))) {
            // A clip that can't play (deleted, or its permission was taken back) falls back to a built-in one.
            setStage(if (style.startsWith("v:res:")) null else "v:" + CallLooks.BUILTIN.random().uri) }.also { video = it }
        else DanceView(this, style.toIntOrNull()?.coerceIn(0, 3) ?: 0, System.currentTimeMillis())
        stage = v; root.addView(v, 0, FrameLayout.LayoutParams(-1, -1))
    }

    private fun showKeypad(on: Boolean) {
        keypadOpen = on && CallCenter.foreground() != null
        if (on) dtmfV.text = ""
        refresh()
    }

    private var endFx: EndFx? = null
    private fun showEnded() {
        if (endedShown) return
        endedShown = true; touchedEnded = false; pendingDtmf.clear()
        stopRingFx(); proximity(false); Sheet.back(root)
        incoming.visibility = View.GONE; active.visibility = View.GONE; keypadPane.visibility = View.GONE; waiting.visibility = View.GONE; heldBar.visibility = View.GONE
        // The call look stops at once: a dancing character or moving clip behind "Call ended" made it look like the
        // call was still going. In its place, a short hang-up animation over a dark screen.
        setStage(null)
        if (Build.VERSION.SDK_INT >= 30) root.performHapticFeedback(android.view.HapticFeedbackConstants.REJECT)
        val fx = EndFx(this, CLOSE_MS); endFx = fx
        root.addView(fx, root.indexOfChild(statusV.parent as View).coerceAtLeast(0), FrameLayout.LayoutParams(-1, -1))
        val e = CallCenter.lastEnded
        statusV.text = if (e?.incomingMissed == true) "Call not answered" else "Call ended" + (e?.seconds?.takeIf { it > 0 }?.let { " · " + When.clock(it) } ?: "")
        statusV.setTextColor(0xFFFF6B6B.toInt())
        ended.removeAllViews()
        val n = e?.number
        if (!n.isNullOrBlank()) {
            ended.addView(CtlButton(this, PhoneGlyphs.CALL, "Call again") { Dial.call(this, root, n, e.name); finish() }, LinearLayout.LayoutParams(0, Theme.dpi(96), 1f))
            ended.addView(CtlButton(this, PhoneGlyphs.MSG, "Message") { Dial.sms(this, n); finish() }, LinearLayout.LayoutParams(0, Theme.dpi(96), 1f))
            ended.addView(CtlButton(this, PhoneGlyphs.NOTE, "Note") { noting = true; fx.hold(); Notes.edit(root, n, e.name ?: n) { finish() } }, LinearLayout.LayoutParams(0, Theme.dpi(96), 1f))
            if (e.name == null) ended.addView(CtlButton(this, PhoneGlyphs.PERSON, "Save") { Dial.addContact(this, n); finish() }, LinearLayout.LayoutParams(0, Theme.dpi(96), 1f))
        }
        ended.alpha = 0f; ended.visibility = View.VISIBLE; ended.animate().alpha(1f).setStartDelay(350).setDuration(250).start()
        closeAt = System.currentTimeMillis() + CLOSE_MS
        h.removeCallbacks(closer); h.postDelayed(closer, 200)
    }
    private var noting = false; private var closeAt = 0L
    /** Closes the ended screen quickly. A touch on it gives you one short extra moment (not endless); writing a
     *  note keeps it open until you finish. A call that's ringing or live cancels the close; a dropped call Android
     *  hasn't cleared yet does not. */
    private val closer = object : Runnable { override fun run() {
        if (isFinishing || !endedShown) return
        if (CallCenter.ringing() != null || CallCenter.foreground() != null) return
        if (touchedEnded) { touchedEnded = false; if (!extended) { extended = true; closeAt = System.currentTimeMillis() + 2500; endFx?.restart(2500) } }
        // Note sheet closed without saving: carry on closing, with a moment to spare.
        if (noting && Sheet.open.none { it.host === Sheet.top(root) }) { noting = false; closeAt = maxOf(closeAt, System.currentTimeMillis() + 1500) }
        if (!noting && System.currentTimeMillis() >= closeAt) { finish(); overridePendingTransition(0, android.R.anim.fade_out); return }
        h.postDelayed(this, 150)
    } }
    private var extended = false

    // Actions -------------------------------------------------------------------------------------------
    private fun audio() {
        val routes = CallCenter.routes
        val extra = routes and (CallAudioState.ROUTE_BLUETOOTH or CallAudioState.ROUTE_WIRED_HEADSET) != 0
        if (!extra) { CallCenter.setRoute(if (CallCenter.route == CallAudioState.ROUTE_SPEAKER) CallAudioState.ROUTE_EARPIECE else CallAudioState.ROUTE_SPEAKER); return }
        val s = Sheet(root).title("Play call audio on")
        val cur = CallCenter.route
        if (routes and CallAudioState.ROUTE_EARPIECE != 0) s.item("Phone", "Earpiece", checked = cur == CallAudioState.ROUTE_EARPIECE) { CallCenter.setRoute(CallAudioState.ROUTE_EARPIECE) }
        if (routes and CallAudioState.ROUTE_WIRED_HEADSET != 0) s.item("Wired headset", null, checked = cur == CallAudioState.ROUTE_WIRED_HEADSET) { CallCenter.setRoute(CallAudioState.ROUTE_WIRED_HEADSET) }
        s.item("Speaker", null, checked = cur == CallAudioState.ROUTE_SPEAKER) { CallCenter.setRoute(CallAudioState.ROUTE_SPEAKER) }
        if (routes and CallAudioState.ROUTE_BLUETOOTH != 0) {
            val a = CallCenter.audio
            val devs = try { a?.supportedBluetoothDevices?.toList() ?: emptyList() } catch (e: Exception) { emptyList() }
            if (devs.isEmpty()) s.item("Bluetooth", null, checked = cur == CallAudioState.ROUTE_BLUETOOTH) { CallCenter.setRoute(CallAudioState.ROUTE_BLUETOOTH) }
            devs.forEach { d ->
                @Suppress("MissingPermission") val nm = try { d.name } catch (e: SecurityException) { null } ?: "Bluetooth device"
                s.item(nm, "Bluetooth", checked = cur == CallAudioState.ROUTE_BLUETOOTH && a?.activeBluetoothDevice == d) { CallCenter.bluetooth(d) }
            }
        }
        s.show()
    }

    /**
     * A call started from another app with no default SIM: Android waits for the phone app to ask which SIM.
     * Asked once per call; closing the question cancels the call so it never hangs.
     */
    private var simAskedFor: Call? = null
    private fun chooseSim(c: Call) {
        if (simAskedFor === c) return
        simAskedFor = c
        val n = CallCenter.number(c) ?: ""
        val sims = Sims.list(this)
        @Suppress("DEPRECATION") val offered = try { c.details.intentExtras?.getParcelableArrayList<android.telecom.PhoneAccountHandle>(Call.AVAILABLE_PHONE_ACCOUNTS) } catch (e: Exception) { null }
        val list = sims.filter { offered == null || offered.contains(it.handle) }.ifEmpty { sims }
        if (list.isEmpty()) { CallCenter.hangup(c); return }
        val remembered = SimMemory.get(this, n)?.let { id -> list.firstOrNull { it.handle.id == id } }
        if (remembered != null) { try { c.phoneAccountSelected(remembered.handle, false) } catch (e: Exception) {}; return }
        var picked = false
        val s = Sheet(root).title("Call with which SIM?", PhoneBook.lookup(this, n)?.name ?: n)
        // keepOpen: a sheet runs its close handler before the tap's action, so the choice is recorded first, then it closes.
        list.forEach { sim -> s.item(sim.label, keepOpen = true) { picked = true; try { c.phoneAccountSelected(sim.handle, false) } catch (e: Exception) {}; s.dismiss() } }
        list.forEach { sim -> s.item("${sim.label.substringBefore(" ·")}, always for this number", glyph = me.khanamir.lifeos.theme.Glyphs.CHECK, keepOpen = true) { picked = true; SimMemory.set(this, n, sim.handle.id); try { c.phoneAccountSelected(sim.handle, false) } catch (e: Exception) {}; s.dismiss() } }
        s.onDismiss { if (!picked) CallCenter.hangup(c) }
        s.show()
    }

    private fun addCall() {
        try { startActivity(Intent(this, DialerActivity::class.java).putExtra(DialerActivity.EXTRA_TAB, DialerActivity.TAB_KEYPAD).putExtra(DialerActivity.EXTRA_ADD, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
    }

    /** A keypad key: straight to the call once it's connected, queued until then. */
    private fun key(k: Char) {
        dtmfV.append(k.toString())
        val c = CallCenter.foreground() ?: run { dtmfHint.text = "No call to send keys to"; dtmfHint.visibility = View.VISIBLE; return }
        // Connected: the tone plays for as long as the key is held (at least 150 ms). Otherwise it waits.
        if (CallCenter.stateOf(c) == Call.STATE_ACTIVE && pendingDtmf.isEmpty()) { CallCenter.dtmfStart(c, k); toneAt = android.os.SystemClock.uptimeMillis() }
        else { pendingDtmf.append(k); dtmfHint.text = "Keys will be sent when they answer"; dtmfHint.visibility = View.VISIBLE }
    }
    private fun keyUp() {
        if (toneAt == 0L) return
        val c = CallCenter.foreground(); val held = android.os.SystemClock.uptimeMillis() - toneAt; toneAt = 0L
        if (held >= 150) CallCenter.dtmfStop(c) else h.postDelayed({ CallCenter.dtmfStop(c) }, 150 - held)
    }
    /** Sends the queued keys one by one, spaced so the other end hears each tone. */
    private fun flushDtmf(c: Call) {
        val keys = pendingDtmf.toString(); pendingDtmf.clear(); dtmfHint.visibility = View.GONE
        keys.forEachIndexed { i, k -> h.postDelayed({ if (CallCenter.stateOf(c) == Call.STATE_ACTIVE) CallCenter.dtmf(c, k) }, 600L + i * 260L) }
    }

    /** Saved number: opens the contact. Unknown number: saves it (the call keeps going). */
    private fun contact() {
        val n = shownNumber ?: return
        val who = PhoneBook.lookup(this, n)
        if (who != null) Dial.openContact(this, who.id, who.lookup) else Dial.addContact(this, n)
    }

    /** Back to the home screen; the call carries on and its notification brings you back. */
    private fun goHome() {
        try { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { moveTaskToBack(true) }
    }

    private fun note() {
        val n = shownNumber ?: return
        Notes.edit(root, n, nameV.text.toString()) { shownKey = null; refresh() }
    }

    /** Decline with a text: Android sends it for you, no messaging app needed. */
    private fun replies() {
        val s = Sheet(root).title("Decline with a message", "Sent as a text to the caller")
        Replies.list(this).forEach { r -> s.item(r) { CallCenter.reject(CallCenter.ringing(), r) } }
        s.item("Write your own", glyph = me.khanamir.lifeos.theme.Glyphs.EDIT) {
            Sheet(root).title("Your message").input("Message") { t -> if (t.isNotBlank()) CallCenter.reject(CallCenter.ringing(), t.trim()) }.show()
        }
        s.show()
    }

    private fun remind() {
        val c = CallCenter.ringing() ?: return
        val n = CallCenter.number(c)
        if (n.isNullOrBlank()) { me.khanamir.lifeos.ui.Snack.show(root, "No number to call back"); return }
        val name = nameV.text.toString()
        val s = Sheet(root).title("Remind me to call back", "Declines now; a notification reminds you")
        listOf(10 to "In 10 minutes", 30 to "In 30 minutes", 60 to "In 1 hour", 180 to "In 3 hours").forEach { (m, l) ->
            s.item(l) { CallNotify.remindLater(this, n, name, m); CallCenter.reject(c) }
        }
        s.show()
    }

    // Ringing extras: torch blinks, the caller's name spoken (both optional, from the caller-screen settings).
    private fun startRingFx() {
        if (ringFx || CallCenter.silenced) return
        ringFx = true
        val prefs = Prefs.get(this)
        if (prefs.callTorch) try {
            val cm = getSystemService(CameraManager::class.java)
            torchId = cm?.cameraIdList?.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            if (torchId != null) h.post(object : Runnable { override fun run() {
                if (!ringFx || CallCenter.silenced) { if (torchOn) try { cm?.setTorchMode(torchId!!, false); torchOn = false } catch (e: Exception) {}; return }
                torchOn = !torchOn; try { cm?.setTorchMode(torchId!!, torchOn) } catch (e: Exception) {}
                h.postDelayed(this, if (torchOn) 90 else 460)
            } })
        } catch (e: Exception) {}
        if (prefs.callSpeak) tts = TextToSpeech(this) { st ->
            if (st != TextToSpeech.SUCCESS) return@TextToSpeech
            h.postDelayed(object : Runnable { override fun run() {
                if (!ringFx || CallCenter.silenced) return
                tts?.speak("Call from " + nameV.text, TextToSpeech.QUEUE_FLUSH, null, "call")
                h.postDelayed(this, 7000)
            } }, 1200)
        }
    }
    private fun stopRingFx() {
        if (!ringFx) return
        ringFx = false
        if (torchOn) try { getSystemService(CameraManager::class.java)?.setTorchMode(torchId!!, false); torchOn = false } catch (e: Exception) {}
        try { tts?.stop(); tts?.shutdown() } catch (e: Exception) {}; tts = null
    }

    /** Screen off when the phone is at your ear. */
    private fun proximity(on: Boolean) {
        try {
            if (on) {
                if (prox == null) {
                    val pm = getSystemService(PowerManager::class.java)!!
                    if (pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) prox = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "lifeos:call")
                }
                prox?.let { if (!it.isHeld) it.acquire(3 * 60 * 60 * 1000L) }
            } else prox?.let { if (it.isHeld) it.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY) }
        } catch (e: Exception) {}
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // Volume keys silence the ringtone, as on any phone.
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) && CallCenter.ringing() != null && CallCenter.foreground() == null && !CallCenter.silenced) {
            @Suppress("MissingPermission") try { getSystemService(TelecomManager::class.java)?.silenceRinger() } catch (e: Exception) {}
            CallCenter.silenced = true; stopRingFx(); return true
        }
        return super.onKeyDown(keyCode, event)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (Sheet.back(root)) return
        if (keypadOpen) { showKeypad(false); return }
        if (!CallCenter.any) { finish(); return }
        moveTaskToBack(true)   // the call carries on; the notification brings you back
    }
}

private const val CLOSE_MS = 2200L

/**
 * Hang-up animation for the ended screen: the picture behind goes dark, a red end-call badge drops in with the
 * handset tipping down, a ring spreads out from it, the signal line goes flat, and a thin bar along the bottom
 * shows the screen closing by itself.
 */
class EndFx(ctx: Context, private var life: Long) : View(ctx) {
    private var t0 = android.os.SystemClock.uptimeMillis(); private var barT0 = t0; private var held = false
    private val dim = Paint(); private val red = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val lineP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG); private val path = android.graphics.Path()
    init { isClickable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    fun hold() { held = true; invalidate() }
    fun restart(ms: Long) { life = ms; barT0 = android.os.SystemClock.uptimeMillis(); invalidate() }
    private fun ease(x: Float) = 1f - (1f - x.coerceIn(0f, 1f)).let { it * it * it }
    override fun onDraw(c: Canvas) {
        val now = android.os.SystemClock.uptimeMillis(); val t = (now - t0) / 1000f
        val w = width.toFloat(); val h = height.toFloat(); val land = w > h; val cx = if (land) w * 0.82f else w / 2; val cy = h * (if (land) 0.42f else 0.47f); val u = minOf(w, h)   // landscape: off to the side, clear of the name and buttons
        // Screen goes dark (no wallpaper or character showing through), with a faint red glow in the middle.
        dim.shader = null; dim.color = Color.argb((ease(t / 0.35f) * 235).toInt(), 6, 6, 9); c.drawRect(0f, 0f, w, h, dim)
        dim.shader = android.graphics.RadialGradient(cx, cy, u * 0.7f, Color.argb((ease(t / 0.5f) * 70).toInt(), 200, 30, 40), 0, android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, dim)
        // Spreading ring.
        val rp = ((t - 0.15f) / 0.9f)
        if (rp in 0f..1f) { ring.strokeWidth = u * 0.012f * (1f - rp); ring.color = Color.argb(((1f - rp) * 200).toInt(), 255, 80, 80); c.drawCircle(cx, cy, u * (0.13f + 0.32f * ease(rp)), ring) }
        // Flat signal line: a few last wiggles that die down to a flat line on each side of the badge.
        val lp = ease((t - 0.2f) / 0.6f)
        if (lp > 0f) {
            lineP.strokeWidth = u * 0.006f; lineP.color = Color.argb((180 * (1f - ease((t - 1.4f) / 0.6f))).toInt(), 255, 90, 90)
            for (side in listOf(-1f, 1f)) {
                path.reset(); val start = cx + side * u * 0.16f; val len = ((if (land) w * 0.16f else w / 2) - u * 0.2f).coerceAtLeast(u * 0.05f) * lp
                path.moveTo(start, cy)
                val n = 40
                for (i in 1..n) { val f = i / n.toFloat(); val amp = u * 0.05f * (1f - f) * (1f - ease(t / 1.1f)); path.lineTo(start + side * len * f, cy + kotlin.math.sin(f * 30f + t * 20f) * amp) }
                c.drawPath(path, lineP)
            }
        }
        // Red end-call badge drops in with a small bounce; the handset tips down into the hung-up pose.
        val bp = (t / 0.45f).coerceIn(0f, 1f)
        val sc = 0.6f + 0.4f * ease(bp) + 0.15f * kotlin.math.sin(bp * Math.PI.toFloat())   // small overshoot, lands at 1
        val r = u * 0.12f * sc
        red.color = 0xFFE5484D.toInt(); c.drawCircle(cx, cy - u * 0.03f * (1f - ease(bp)), r, red)
        c.save(); c.rotate(-40f * (1f - ease(bp)), cx, cy)
        PhoneGlyphs.draw(c, PhoneGlyphs.END, cx, cy - u * 0.03f * (1f - ease(bp)), r * 0.9f, Color.WHITE); c.restore()
        // Closing bar.
        if (!held) {
            val f = (1f - (now - barT0) / life.toFloat()).coerceIn(0f, 1f)
            bar.color = 0x55FFFFFF; c.drawRect(0f, h - Theme.dp(3), w * f, h, bar)
        }
        if (t < 2.2f || !held) postInvalidateOnAnimation()
    }
}

/** Round call control: icon in a circle, label under it. Checked = filled white. */
class CtlButton(ctx: Context, var glyph: String, var label: String, private val act: () -> Unit) : View(ctx) {
    var checked = false
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG); private val tp = Theme.text(0xDDFFFFFF.toInt(), 12f, Type.medium).apply { textAlign = Paint.Align.CENTER }
    init { isClickable = true; setOnClickListener { if (isEnabled) { performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK); act() } } }
    override fun setEnabled(enabled: Boolean) { super.setEnabled(enabled); alpha = if (enabled) 1f else 0.35f }
    override fun onDraw(c: Canvas) {
        val r = Theme.dp(30); val cx = width / 2f; val cy = r + Theme.dp(4)
        bg.color = if (checked) Color.WHITE else if (isPressed) 0x55FFFFFF else 0x2EFFFFFF
        c.drawCircle(cx, cy, r, bg)
        PhoneGlyphs.draw(c, glyph, cx, cy, Theme.dp(26), if (checked) 0xFF111214.toInt() else Color.WHITE)
        contentDescription = label
        c.drawText(label, cx, cy + r + Theme.dp(20), tp)
    }
    override fun setPressed(pressed: Boolean) { super.setPressed(pressed); invalidate() }
}

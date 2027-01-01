package me.khanamir.lifeos.media

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import me.khanamir.lifeos.data.Diag
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A sound setting: ten bands (dB, at [EqMath.FREQS]), preamp, bass boost, surround, loudness and reverb.
 * Built-in presets can't be changed; your own can, as many as you like.
 */
class EqPreset(
    val name: String,
    val gains: FloatArray,
    val preamp: Float = 0f,
    val bass: Int = 0,        // 0..100
    val surround: Int = 0,    // 0..100
    val loudness: Int = 0,    // 0..100
    val reverb: Int = 0,      // index into EqMath.REVERBS
    val builtIn: Boolean = false
) {
    fun copy(name: String = this.name, gains: FloatArray = this.gains.copyOf(), preamp: Float = this.preamp, bass: Int = this.bass, surround: Int = this.surround,
             loudness: Int = this.loudness, reverb: Int = this.reverb) = EqPreset(name, gains, preamp, bass, surround, loudness, reverb, false)

    fun json(): JSONObject = JSONObject().put("n", name).put("g", JSONArray().apply { gains.forEach { put(it.toDouble()) } })
        .put("p", preamp.toDouble()).put("b", bass).put("s", surround).put("l", loudness).put("r", reverb)

    fun same(o: EqPreset) = gains.indices.all { kotlin.math.abs(gains[it] - o.gains[it]) < 0.05f } && kotlin.math.abs(preamp - o.preamp) < 0.05f &&
        bass == o.bass && surround == o.surround && loudness == o.loudness && reverb == o.reverb

    companion object {
        fun from(o: JSONObject): EqPreset {
            val a = o.optJSONArray("g")
            val g = FloatArray(EqMath.FREQS.size) { i -> (a?.optDouble(i, 0.0) ?: 0.0).toFloat().coerceIn(-EqMath.RANGE, EqMath.RANGE) }
            return EqPreset(o.optString("n", "Custom"), g, o.optDouble("p", 0.0).toFloat().coerceIn(-12f, 6f), o.optInt("b").coerceIn(0, 100),
                o.optInt("s").coerceIn(0, 100), o.optInt("l").coerceIn(0, 100), o.optInt("r").coerceIn(0, EqMath.REVERBS.size - 1))
        }
    }
}

/** Pure maths and tables (unit-tested). */
object EqMath {
    /** ISO ten-band centres, Hz. */
    val FREQS = intArrayOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
    const val RANGE = 12f
    val REVERBS = listOf("Off", "Small room", "Medium room", "Large room", "Medium hall", "Large hall", "Plate")

    fun label(f: Int) = if (f >= 1000) "${f / 1000}k" else "$f"

    /** Gain at any frequency: straight lines between bands on a log-frequency scale, flat beyond the ends. */
    fun gainAt(gains: FloatArray, hz: Float): Float {
        if (hz <= FREQS.first()) return gains.first()
        if (hz >= FREQS.last()) return gains.last()
        val i = FREQS.indexOfLast { it <= hz }
        val a = ln(FREQS[i].toFloat()); val b = ln(FREQS[i + 1].toFloat())
        val t = (ln(hz) - a) / (b - a)
        return gains[i] + (gains[i + 1] - gains[i]) * t
    }

    /** Upper edge of each band for DynamicsProcessing: halfway (geometrically) to the next centre; the last reaches 20 kHz. */
    fun cutoffs(): FloatArray = FloatArray(FREQS.size) { i -> if (i == FREQS.size - 1) 20000f else sqrt(FREQS[i].toFloat() * FREQS[i + 1]) }

    /**
     * With boosts, the loudest band can clip. Headroom = how far to lower the signal first: the highest boost from bands
     * and bass boost, minus the preamp you set. Never positive.
     */
    fun headroom(p: EqPreset): Float {
        val peak = (p.gains.maxOrNull() ?: 0f).coerceAtLeast(0f) + p.bass * 0.06f
        return -(peak * 0.5f).coerceAtMost(6f)
    }

    /** Volume percent to gain: 100 % = 0 dB, 200 % = +6 dB (twice the amplitude), 50 % = −6 dB, 0 = silent. */
    fun volumeDb(pct: Float): Float = if (pct <= 0.01f) -80f else (20 * kotlin.math.log10(pct / 100f))

    /** -100 (left) .. 100 (right) to per-channel gain in dB: the other side is turned down, never up. */
    fun balanceDb(balance: Int): Pair<Float, Float> {
        val b = balance.coerceIn(-100, 100) / 100f
        fun db(x: Float) = if (x >= 0.999f) 0f else if (x <= 0.001f) -60f else (20 * kotlin.math.log10(x))
        return db(if (b > 0) 1 - b else 1f) to db(if (b < 0) 1 + b else 1f)
    }

    val BUILT_IN = listOf(
        EqPreset("Flat", floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f), builtIn = true),
        EqPreset("Bass boost", floatArrayOf(6f, 5f, 4f, 2f, 0.5f, 0f, 0f, 0f, 0f, 0f), bass = 30, builtIn = true),
        EqPreset("Deep bass", floatArrayOf(8f, 7f, 5f, 2f, 0f, -1f, 0f, 0f, 0f, 0f), bass = 55, builtIn = true),
        EqPreset("Less bass", floatArrayOf(-6f, -5f, -4f, -2f, 0f, 0f, 0f, 0f, 0f, 0f), builtIn = true),
        EqPreset("Treble boost", floatArrayOf(0f, 0f, 0f, 0f, 0f, 1f, 2f, 4f, 5f, 6f), builtIn = true),
        EqPreset("Vocal", floatArrayOf(-2f, -2f, -1f, 0f, 2f, 4f, 4f, 3f, 1f, 0f), builtIn = true),
        EqPreset("Podcast and speech", floatArrayOf(-5f, -4f, -2f, 0f, 2f, 4f, 4f, 3f, 1f, -1f), loudness = 30, builtIn = true),
        EqPreset("Pop", floatArrayOf(-1f, 0f, 2f, 3f, 4f, 3f, 1f, 0f, -1f, -1f), builtIn = true),
        EqPreset("Rock", floatArrayOf(5f, 4f, 3f, 1f, -1f, -1f, 1f, 3f, 4f, 5f), builtIn = true),
        EqPreset("Hip-hop", floatArrayOf(5f, 4f, 1f, 3f, -1f, -1f, 1f, 0f, 2f, 3f), bass = 25, builtIn = true),
        EqPreset("Electronic", floatArrayOf(5f, 4f, 1f, 0f, -2f, 2f, 1f, 1f, 4f, 5f), bass = 20, builtIn = true),
        EqPreset("Bollywood", floatArrayOf(4f, 3f, 2f, 0f, -1f, 1f, 3f, 3f, 2f, 1f), builtIn = true),
        EqPreset("Jazz", floatArrayOf(3f, 2f, 1f, 2f, -1f, -1f, 0f, 1f, 2f, 3f), builtIn = true),
        EqPreset("Classical", floatArrayOf(4f, 3f, 2f, 1f, -1f, -1f, 0f, 2f, 3f, 4f), builtIn = true),
        EqPreset("Acoustic", floatArrayOf(4f, 3f, 2f, 1f, 1f, 1f, 2f, 3f, 3f, 2f), builtIn = true),
        EqPreset("Late night", floatArrayOf(2f, 2f, 1f, 0f, -1f, 0f, 1f, 2f, 1f, 0f), loudness = 45, builtIn = true),
        EqPreset("Small speaker", floatArrayOf(-4f, -2f, 1f, 3f, 2f, 1f, 2f, 3f, 2f, 0f), loudness = 35, builtIn = true),
        EqPreset("Surround", floatArrayOf(2f, 1f, 0f, 0f, 0f, 0f, 1f, 2f, 2f, 2f), surround = 70, reverb = 4, builtIn = true),
    )
}

/** What you chose: on or off, the preset and its edits, your presets, balance, where it applies, presets per output. */
object EqStore {
    private const val KEY = "eqState"
    var on = false; private set
    var current: EqPreset = EqMath.BUILT_IN[0]; private set
    var custom: MutableList<EqPreset> = ArrayList(); private set
    var balance = 0; private set
    var everywhere = false; private set
    /** Volume 0..200 %, in half steps. 100 = the phone's own level; above boosts (with the limiter catching peaks). */
    var volume = 100f; private set
    /** VocalSplit.OFF / VOCALS / MUSIC, for LIFE.OS's own music. */
    var vocal = 0; private set
    /** Which equalizer look (EqLooks index). */
    var look = 0; private set
    /** Output ("speaker", "wired", "bt:<name>") -> preset name. */
    val byOutput = LinkedHashMap<String, String>()
    private var loaded = false

    fun load(ctx: Context) {
        if (loaded) return; loaded = true
        try {
            val s = me.khanamir.lifeos.data.Prefs.get(ctx).sp.getString(KEY, null) ?: return
            val o = JSONObject(s)
            on = o.optBoolean("on"); balance = o.optInt("bal").coerceIn(-100, 100); everywhere = o.optBoolean("all")
            volume = o.optDouble("vol", 100.0).toFloat().coerceIn(0f, 200f); vocal = o.optInt("voc").coerceIn(0, 2); look = o.optInt("look").coerceAtLeast(0)
            custom = ArrayList<EqPreset>().apply { o.optJSONArray("custom")?.let { a -> for (i in 0 until a.length()) add(EqPreset.from(a.getJSONObject(i))) } }
            current = o.optJSONObject("cur")?.let { c -> val p = EqPreset.from(c); all().firstOrNull { it.name == p.name && it.same(p) } ?: p } ?: EqMath.BUILT_IN[0]
            o.optJSONObject("out")?.let { m -> m.keys().forEach { k -> byOutput[k] = m.getString(k) } }
        } catch (e: Exception) { Diag.caught("eq load", e) }
    }

    private fun save(ctx: Context) {
        val o = JSONObject().put("on", on).put("bal", balance).put("all", everywhere).put("cur", current.json())
            .put("vol", volume.toDouble()).put("voc", vocal).put("look", look)
            .put("custom", JSONArray().apply { custom.forEach { put(it.json()) } })
            .put("out", JSONObject().apply { byOutput.forEach { (k, v) -> put(k, v) } })
        me.khanamir.lifeos.data.Prefs.get(ctx).sp.edit().putString(KEY, o.toString()).apply()
    }

    fun all(): List<EqPreset> = EqMath.BUILT_IN + custom
    fun find(name: String) = all().firstOrNull { it.name == name }

    /** The saved preset the current sound matches, or null when edited. */
    fun matching(): EqPreset? = all().firstOrNull { it.name == current.name && it.same(current) }

    fun setOn(ctx: Context, v: Boolean) { on = v; save(ctx); EqEngine.applyAll(ctx) }
    fun use(ctx: Context, p: EqPreset) { current = p; save(ctx); EqEngine.applyAll(ctx) }
    /** While dragging: applies at once, saved with [commit]. */
    fun edit(ctx: Context, p: EqPreset, commit: Boolean) { current = p; if (commit) save(ctx); EqEngine.applyAll(ctx) }
    fun setBalance(ctx: Context, b: Int, commit: Boolean) { balance = b; if (commit) save(ctx); EqEngine.applyAll(ctx) }
    fun setVolume(ctx: Context, v: Float, commit: Boolean) { volume = (Math.round(v * 2) / 2f).coerceIn(0f, 200f); if (commit) save(ctx); EqEngine.applyAll(ctx) }
    fun setVocal(ctx: Context, v: Int) { vocal = v.coerceIn(0, 2); save(ctx); MusicService.instance?.vocalChanged() }
    fun setLook(ctx: Context, v: Int) { look = v; save(ctx) }
    fun setEverywhere(ctx: Context, v: Boolean) { everywhere = v; save(ctx); EqEngine.everywhere(ctx, v) }

    fun saveAs(ctx: Context, name: String): EqPreset {
        val n = uniqueName(name.trim().ifEmpty { "My sound" }, null)
        val p = current.copy(name = n); custom.add(p); current = p; save(ctx); return p
    }
    fun overwrite(ctx: Context, target: EqPreset) {
        val i = custom.indexOfFirst { it.name == target.name }; if (i < 0) return
        val p = current.copy(name = target.name); custom[i] = p; current = p; save(ctx)
    }
    fun rename(ctx: Context, p: EqPreset, to: String) {
        val i = custom.indexOfFirst { it.name == p.name }; if (i < 0) return
        val n = uniqueName(to.trim().ifEmpty { p.name }, p.name)
        custom[i] = custom[i].copy(name = n)
        if (current.name == p.name) current = current.copy(name = n)
        byOutput.entries.forEach { if (it.value == p.name) it.setValue(n) }
        save(ctx)
    }
    fun delete(ctx: Context, p: EqPreset) {
        custom.removeAll { it.name == p.name }
        byOutput.entries.removeAll { it.value == p.name }
        if (current.name == p.name) current = current.copy(name = "Custom")
        save(ctx)
    }
    private fun uniqueName(n: String, except: String?): String {
        if (all().none { it.name.equals(n, true) && it.name != except }) return n
        var k = 2; while (all().any { it.name.equals("$n $k", true) && it.name != except }) k++
        return "$n $k"
    }

    fun setForOutput(ctx: Context, output: String, preset: String?) { if (preset == null) byOutput.remove(output) else byOutput[output] = preset; save(ctx) }
}

/**
 * Applies the sound to audio sessions: LIFE.OS's own player, any music app that hands LIFE.OS its session (through
 * "Equalizer" in its settings, or Android's open-session broadcast), and, if you allow it, all music (session 0, which
 * not every phone honours). Uses DynamicsProcessing for a true ten-band equaliser with preamp and a limiter; older or
 * unusual audio stacks fall back to Android's basic Equalizer.
 */
object EqEngine {
    private class Fx(val session: Int, val pkg: String?) {
        var dp: DynamicsProcessing? = null; var eq: Equalizer? = null
        var bass: BassBoost? = null; var virt: Virtualizer? = null; var loud: LoudnessEnhancer? = null; var rev: PresetReverb? = null
        fun release() { listOf(dp, eq, bass, virt, loud, rev).forEach { try { it?.release() } catch (_: Exception) {} } }
    }
    private val sessions = LinkedHashMap<Int, Fx>()
    /** Session LIFE.OS's own player uses, kept for the app's life so effects stay attached. */
    var ownSession = 0; private set
    var lastError: String? = null; private set
    var bandsInUse = 10; private set

    fun own(ctx: Context): Int {
        if (ownSession == 0) ownSession = try { ctx.getSystemService(AudioManager::class.java)?.generateAudioSessionId() ?: 0 } catch (_: Exception) { 0 }.coerceAtLeast(0)
        if (ownSession > 0) attach(ctx, ownSession, ctx.packageName)
        return ownSession
    }

    /** Apps attached now (package names), for the "Working with" line. */
    fun attachedApps(): List<String> = sessions.values.mapNotNull { it.pkg }.distinct()

    fun attach(ctx: Context, session: Int, pkg: String?) {
        EqStore.load(ctx)
        if (session < 0 || sessions.containsKey(session)) { applyAll(ctx); return }
        sessions[session] = Fx(session, pkg)
        apply(ctx, sessions[session]!!)
    }

    fun detach(session: Int) { if (session == ownSession) return; sessions.remove(session)?.release() }

    fun everywhere(ctx: Context, on: Boolean) { if (on) attach(ctx, 0, null) else detach(0) }

    fun applyAll(ctx: Context) { EqStore.load(ctx); if (EqStore.everywhere && !sessions.containsKey(0)) sessions[0] = Fx(0, null); sessions.values.toList().forEach { apply(ctx, it) } }

    private fun apply(ctx: Context, f: Fx) {
        val p = EqStore.current; val on = EqStore.on
        // Bands, preamp, balance, limiter
        try {
            if (f.dp == null && f.eq == null) {
                try {
                    val cfg = DynamicsProcessing.Config.Builder(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, true, EqMath.FREQS.size, false, 0, false, 0, true)
                        .setPreferredFrameDuration(10f).build()
                    f.dp = DynamicsProcessing(0, f.session, cfg)
                } catch (e: Throwable) { f.eq = try { Equalizer(0, f.session) } catch (_: Throwable) { null }; lastError = if (f.eq == null) e.message else null }
            }
            val dp = f.dp
            if (dp != null) {
                val cut = EqMath.cutoffs()
                for (i in EqMath.FREQS.indices) dp.setPreEqBandAllChannelsTo(i, DynamicsProcessing.EqBand(true, cut[i], if (on) p.gains[i] else 0f))
                val (l, r) = EqMath.balanceDb(EqStore.balance)
                val vol = EqMath.volumeDb(EqStore.volume)
                val base = (if (on) p.preamp + EqMath.headroom(p) else 0f) + vol
                dp.setInputGainbyChannel(0, base + l); dp.setInputGainbyChannel(1, base + r)
                // The limiter holds peaks just under full scale, so a boost above 100% gets louder without crackling.
                dp.setLimiterAllChannelsTo(DynamicsProcessing.Limiter(true, on || vol > 0f, 0, 1f, 60f, 10f, -1f, 0f))
                dp.enabled = on || EqStore.balance != 0 || EqStore.volume != 100f
                bandsInUse = EqMath.FREQS.size
            } else f.eq?.let { eq ->
                val n = eq.numberOfBands.toInt(); val range = eq.bandLevelRange
                for (b in 0 until n) {
                    val hz = eq.getCenterFreq(b.toShort()) / 1000f
                    val mb = (EqMath.gainAt(p.gains, hz) * 100).roundToInt().coerceIn(range[0].toInt(), range[1].toInt())
                    eq.setBandLevel(b.toShort(), mb.toShort())
                }
                eq.enabled = on; bandsInUse = n
            }
        } catch (e: Throwable) { lastError = e.message; Diag.caught("eq bands", e) }
        // Bass boost, surround, loudness, reverb: each only while used, so nothing extra runs at zero.
        try {
            if (on && p.bass > 0) { if (f.bass == null) f.bass = BassBoost(0, f.session); f.bass?.let { if (it.strengthSupported) it.setStrength((p.bass * 10).toShort()); it.enabled = true } }
            else f.bass?.enabled = false
        } catch (e: Throwable) { f.bass = null }
        try {
            if (on && p.surround > 0) { if (f.virt == null) f.virt = Virtualizer(0, f.session); f.virt?.let { if (it.strengthSupported) it.setStrength((p.surround * 10).toShort()); it.enabled = true } }
            else f.virt?.enabled = false
        } catch (e: Throwable) { f.virt = null }
        try {
            if (on && p.loudness > 0) { if (f.loud == null) f.loud = LoudnessEnhancer(f.session); f.loud?.let { it.setTargetGain(p.loudness * 12); it.enabled = true } }
            else f.loud?.enabled = false
        } catch (e: Throwable) { f.loud = null }
        try {
            if (on && p.reverb > 0) { if (f.rev == null) f.rev = PresetReverb(0, f.session); f.rev?.let { it.preset = p.reverb.toShort(); it.enabled = true } }
            else f.rev?.enabled = false
        } catch (e: Throwable) { f.rev = null }
    }

    /** Whether this phone can run the ten-band engine at all. */
    fun supported(): Boolean = try {
        AudioEffect.queryEffects().any { it.type == AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING || it.type == AudioEffect.EFFECT_TYPE_EQUALIZER }
    } catch (_: Throwable) { true }

    // Presets per output ------------------------------------------------------------------------------------

    /** The output playing now: a Bluetooth device by name, wired or USB headphones, or the phone speaker. */
    fun output(ctx: Context): Pair<String, String> {
        val am = ctx.getSystemService(AudioManager::class.java) ?: return "speaker" to "Phone speaker"
        val outs = try { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList() } catch (_: Exception) { emptyList() }
        val bt = outs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER }
        if (bt != null) { val n = bt.productName?.toString()?.trim().orEmpty().ifEmpty { "Bluetooth" }; return "bt:$n" to n }
        val wired = outs.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_DEVICE }
        if (wired != null) return "wired" to "Wired or USB headphones"
        return "speaker" to "Phone speaker"
    }

    private var watching = false
    /** Switches to the preset you chose for an output when it connects or disconnects. */
    fun watchOutputs(ctx: Context) {
        if (watching) return; watching = true
        val app = ctx.applicationContext
        try {
            app.getSystemService(AudioManager::class.java)?.registerAudioDeviceCallback(object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(d: Array<out AudioDeviceInfo>?) = switch(app)
                override fun onAudioDevicesRemoved(d: Array<out AudioDeviceInfo>?) = switch(app)
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        } catch (e: Exception) { Diag.caught("eq outputs", e) }
    }

    private fun switch(ctx: Context) {
        EqStore.load(ctx)
        val name = EqStore.byOutput[output(ctx).first] ?: return
        val p = EqStore.find(name) ?: return
        if (EqStore.current.name != p.name || !EqStore.current.same(p)) EqStore.use(ctx, p)
    }
}

/** Music apps announce their audio session so an equaliser can attach (Spotify, YouTube Music and others). */
class EqSessionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val s = i.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, -1); if (s <= 0) return
        val pkg = i.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
        when (i.action) {
            AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> EqEngine.attach(c.applicationContext, s, pkg)
            AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> EqEngine.detach(s)
        }
    }
}

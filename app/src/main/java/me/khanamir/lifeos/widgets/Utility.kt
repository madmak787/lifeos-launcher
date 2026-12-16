package me.khanamir.lifeos.widgets

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import me.khanamir.lifeos.data.Diag
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.feed.Net
import me.khanamir.lifeos.feed.News
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Data behind the small utility widgets.
 *  - Weather, air quality and sunrise come from Open-Meteo (free, no key, CC BY 4.0), one call an hour, for a
 *    city you type in. No location permission.
 *  - Internet speed is measured against Cloudflare's public speed-test servers (speed.cloudflare.com), every
 *    2 hours by default, on Wi-Fi only unless you allow mobile data.
 * Both run as Android background jobs with a network condition, so nothing wakes the phone without a network.
 * Everything is cached in the app's own preferences; nothing leaves the phone except these requests.
 */
object Utility {
    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<() -> Unit>()
    fun listen(l: () -> Unit) { listeners.add(l) }
    fun unlisten(l: () -> Unit) { listeners.remove(l) }
    private fun changed() = main.post { listeners.toList().forEach { try { it() } catch (e: Exception) { Diag.caught("utility listener", e) } } }

    fun online(ctx: Context) = News.available(ctx)

    // ---- Network kind -------------------------------------------------------------------------------
    enum class NetKind(val label: String) { WIFI("Wi-Fi"), MOBILE("Mobile data"), ETHERNET("Ethernet"), OTHER("Online"), NONE("Offline") }
    fun netKind(ctx: Context): NetKind {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return NetKind.NONE
        val nc = cm.getNetworkCapabilities(cm.activeNetwork) ?: return NetKind.NONE
        return when {
            nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetKind.WIFI
            nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetKind.MOBILE
            nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetKind.ETHERNET
            else -> NetKind.OTHER
        }
    }
    fun metered(ctx: Context) = ctx.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: true

    // ---- City ---------------------------------------------------------------------------------------
    class City(val name: String, val lat: Double, val lon: Double, val region: String) {
        fun json(): JSONObject = JSONObject().put("name", name).put("lat", lat).put("lon", lon).put("region", region)
        companion object { fun from(o: JSONObject?) = o?.takeIf { it.has("lat") }?.let { City(it.optString("name"), it.optDouble("lat"), it.optDouble("lon"), it.optString("region")) } }
    }
    fun city(ctx: Context): City? = City.from(Prefs.get(ctx).json("wx").optJSONObject("city"))
    fun setCity(ctx: Context, c: City) {
        val p = Prefs.get(ctx); val o = JSONObject().put("city", c.json())   // new city: drop the old forecast
        p.setJson("wx", o); changed(); refreshWeather(ctx, force = true)
    }

    /**
     * One-time "where am I" for the weather: the phone's last or current coarse location, named with Android's
     * geocoder when it can. Asked only when you tap "Use my location"; nothing is tracked afterwards.
     */
    @android.annotation.SuppressLint("MissingPermission")
    fun locate(ctx: Context, done: (City?, String?) -> Unit) {
        val app = ctx.applicationContext
        if (app.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) { done(null, "Location not allowed"); return }
        val lm = app.getSystemService(android.location.LocationManager::class.java) ?: run { done(null, "No location on this phone"); return }
        if (!lm.isLocationEnabled) { done(null, "Turn on Location in quick settings, then try again"); return }
        val providers = buildList { add(android.location.LocationManager.NETWORK_PROVIDER); if (android.os.Build.VERSION.SDK_INT >= 31) add(android.location.LocationManager.FUSED_PROVIDER); add(android.location.LocationManager.GPS_PROVIDER); add(android.location.LocationManager.PASSIVE_PROVIDER) }
        val last = providers.mapNotNull { try { lm.getLastKnownLocation(it) } catch (e: Exception) { null } }.maxByOrNull { it.time }
        var finished = false
        fun name(loc: android.location.Location?) {
            if (finished) return; finished = true
            if (loc == null) { done(null, "Couldn't find your location. Try again outdoors, or type your city"); return }
            Net.async({
                val a = try { if (android.location.Geocoder.isPresent()) @Suppress("DEPRECATION") android.location.Geocoder(app, java.util.Locale.ENGLISH).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull() else null } catch (e: Exception) { null }
                City(a?.locality ?: a?.subAdminArea ?: a?.adminArea ?: "My location", loc.latitude, loc.longitude, listOfNotNull(a?.adminArea?.takeIf { it != a.locality }, a?.countryName).joinToString(", "))
            }) { c -> done(c, if (c == null) "Couldn't name the place" else null) }
        }
        if (last != null && System.currentTimeMillis() - last.time < 3 * 3_600_000L) { name(last); return }
        val provider = providers.firstOrNull { try { lm.isProviderEnabled(it) && it != android.location.LocationManager.PASSIVE_PROVIDER } catch (e: Exception) { false } }
        if (provider == null || android.os.Build.VERSION.SDK_INT < 30) { name(last); return }
        try { lm.getCurrentLocation(provider, null, app.mainExecutor) { loc -> name(loc ?: last) } } catch (e: Exception) { name(last) }
        main.postDelayed({ name(last) }, 15_000)   // don't wait forever indoors
    }

    /**
     * Pick your city: type it (any language works, e.g. "Lucknow"), or use your location once.
     * Shared by the Weather, Air and Sun widgets and Settings.
     */
    fun pickCity(host: android.view.ViewGroup, act: android.app.Activity?, after: () -> Unit = {}) {
        val ctx = host.context
        if (!online(ctx)) { me.khanamir.lifeos.ui.Snack.show(host, "Weather needs the standard build (internet)"); return }
        val cur = city(ctx)
        val s = me.khanamir.lifeos.ui.Sheet(host).title("Your city", (cur?.let { "Now: ${it.name}${if (it.region.isNotBlank()) ", ${it.region}" else ""}. " } ?: "") + "Type it and press Save, or use your location once.")
        s.item("Use my location", "Asks once; not tracked", glyph = me.khanamir.lifeos.theme.Glyphs.GLOBE) {
            val ok = ctx.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!ok) {
                if (act != null) { pendingLocate = { pickByLocation(host, after) }; @Suppress("DEPRECATION") act.requestPermissions(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION) }
                else me.khanamir.lifeos.ui.Snack.show(host, "Allow location for LIFE.OS in Android settings")
            } else pickByLocation(host, after)
        }
        s.input("City name, for example Lucknow", cur?.name ?: "") { q ->
            if (q.isBlank()) { me.khanamir.lifeos.ui.Snack.show(host, "Type a city name first"); host.post { pickCity(host, act, after) }; return@input }
            me.khanamir.lifeos.ui.Snack.show(host, "Looking up “${q.trim()}”…")
            Net.async({ searchCities(q) }) { list ->
                when {
                    list == null -> me.khanamir.lifeos.ui.Snack.show(host, "Couldn't reach the city search. Check your connection and try again")
                    list.isEmpty() -> me.khanamir.lifeos.ui.Snack.show(host, "No place called “${q.trim()}” found. Check the spelling")
                    list.size == 1 -> { setCity(ctx, list[0]); me.khanamir.lifeos.ui.Snack.show(host, "Weather for ${list[0].name}"); after() }
                    else -> {
                        val pick = me.khanamir.lifeos.ui.Sheet(host).title("Which ${q.trim()}?")
                        list.forEach { c -> pick.item(c.name, c.region.ifBlank { null }) { setCity(ctx, c); me.khanamir.lifeos.ui.Snack.show(host, "Weather for ${c.name}"); after() } }
                        pick.show()
                    }
                }
            }
        }
        s.show()
    }
    private fun pickByLocation(host: android.view.ViewGroup, after: () -> Unit) {
        me.khanamir.lifeos.ui.Snack.show(host, "Finding your location…")
        locate(host.context) { c, err ->
            if (c == null) { me.khanamir.lifeos.ui.Snack.show(host, err ?: "Couldn't find your location"); return@locate }
            setCity(host.context, c); me.khanamir.lifeos.ui.Snack.show(host, "Weather for ${c.name}"); after()
        }
    }
    const val REQ_LOCATION = 71
    /** Runs after Android's location prompt is answered (the activity forwards the result). */
    var pendingLocate: (() -> Unit)? = null
    fun onPermissionResult(ctx: Context, req: Int) {
        if (req != REQ_LOCATION) return
        val run = pendingLocate; pendingLocate = null
        if (ctx.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED) run?.invoke()
    }

    /** Places matching a name, from Open-Meteo's geocoder. Runs on a background thread. */
    fun searchCities(q: String): List<City> {
        val raw = String(Net.get("https://geocoding-api.open-meteo.com/v1/search?name=${URLEncoder.encode(q.trim(), "UTF-8")}&count=8&language=en&format=json"))
        val a = JSONObject(raw).optJSONArray("results") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            City(o.optString("name"), o.optDouble("latitude"), o.optDouble("longitude"), listOf(o.optString("admin1"), o.optString("country")).filter { it.isNotBlank() }.joinToString(", "))
        }
    }

    // ---- Weather + air quality ----------------------------------------------------------------------
    class Hour(val time: LocalDateTime, val temp: Double, val rain: Int, val code: Int)
    class Weather(
        val temp: Double, val feels: Double, val humidity: Int, val code: Int, val isDay: Boolean, val wind: Double, val precip: Double,
        val hi: Double, val lo: Double, val rainMax: Int, val uv: Double,
        val sunrise: LocalDateTime?, val sunset: LocalDateTime?, val tomorrowSunrise: LocalDateTime?, val daylightSec: Double,
        val hours: List<Hour>, val offsetSec: Int, val fetched: Long,
        val aqi: Int?, val pm25: Double?, val pm10: Double?,
    ) {
        /** Time now at the weather's location. */
        fun localNow(): LocalDateTime = LocalDateTime.now(ZoneOffset.ofTotalSeconds(offsetSec))
        val ageMin get() = (System.currentTimeMillis() - fetched) / 60000
    }

    @Volatile private var wxBusy = false
    @Volatile var wxError: String? = null; private set

    fun weather(ctx: Context): Weather? {
        val o = Prefs.get(ctx).json("wx")
        val raw = o.optString("data").ifBlank { return null }
        return try { parseWeather(JSONObject(raw), o.optString("aq").takeIf { it.isNotBlank() }?.let { JSONObject(it) }, o.optLong("fetched")) } catch (e: Exception) { Diag.caught("weather parse", e); null }
    }

    internal fun parseWeather(f: JSONObject, aq: JSONObject?, fetched: Long): Weather {
        val cur = f.getJSONObject("current"); val d = f.getJSONObject("daily"); val h = f.getJSONObject("hourly")
        val off = f.optInt("utc_offset_seconds")
        fun dt(s: String?) = s?.takeIf { it.isNotBlank() && it != "null" }?.let { try { LocalDateTime.parse(it) } catch (e: Exception) { null } }
        val ht = h.getJSONArray("time"); val htemp = h.getJSONArray("temperature_2m"); val hrain = h.getJSONArray("precipitation_probability"); val hcode = h.getJSONArray("weather_code")
        val now = LocalDateTime.now(ZoneOffset.ofTotalSeconds(off)).withMinute(0).withSecond(0).withNano(0)
        val hours = (0 until ht.length()).mapNotNull { i -> dt(ht.optString(i))?.let { Hour(it, htemp.optDouble(i), hrain.optInt(i, 0), hcode.optInt(i, 0)) } }.filter { !it.time.isBefore(now) }.take(24)
        val sr = d.optJSONArray("sunrise"); val ss = d.optJSONArray("sunset")
        val acur = aq?.optJSONObject("current")
        return Weather(
            temp = cur.optDouble("temperature_2m"), feels = cur.optDouble("apparent_temperature"), humidity = cur.optInt("relative_humidity_2m"),
            code = cur.optInt("weather_code"), isDay = cur.optInt("is_day", 1) == 1, wind = cur.optDouble("wind_speed_10m"), precip = cur.optDouble("precipitation", 0.0),
            hi = d.getJSONArray("temperature_2m_max").optDouble(0), lo = d.getJSONArray("temperature_2m_min").optDouble(0),
            rainMax = d.optJSONArray("precipitation_probability_max")?.optInt(0, 0) ?: 0, uv = d.optJSONArray("uv_index_max")?.optDouble(0, 0.0) ?: 0.0,
            sunrise = dt(sr?.optString(0)), sunset = dt(ss?.optString(0)), tomorrowSunrise = dt(sr?.optString(1)),
            daylightSec = d.optJSONArray("daylight_duration")?.optDouble(0, 0.0) ?: 0.0,
            hours = hours, offsetSec = off, fetched = fetched,
            aqi = acur?.takeIf { it.has("us_aqi") && !it.isNull("us_aqi") }?.optInt("us_aqi"),
            pm25 = acur?.takeIf { it.has("pm2_5") && !it.isNull("pm2_5") }?.optDouble("pm2_5"),
            pm10 = acur?.takeIf { it.has("pm10") && !it.isNull("pm10") }?.optDouble("pm10"),
        )
    }

    /** Fetch forecast and air quality, at most once every 55 minutes unless [force]. Returns at once; listeners hear the result. */
    fun refreshWeather(ctx: Context, force: Boolean = false) {
        val app = ctx.applicationContext
        if (!online(app) || wxBusy) return
        val c = city(app) ?: return
        val o = Prefs.get(app).json("wx")
        if (!force && System.currentTimeMillis() - o.optLong("fetched") < 55 * 60_000L) return
        wxBusy = true
        Net.io.execute { try { fetchWeatherNow(app, c) } finally { wxBusy = false; changed() } }
    }

    /** Blocking fetch, for the background job. */
    internal fun fetchWeatherNow(ctx: Context, c: City): Boolean = try {
        val ll = "latitude=${c.lat}&longitude=${c.lon}"
        val f = String(Net.get("https://api.open-meteo.com/v1/forecast?$ll" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,is_day,wind_speed_10m,precipitation" +
            "&hourly=temperature_2m,precipitation_probability,weather_code" +
            "&daily=temperature_2m_max,temperature_2m_min,sunrise,sunset,uv_index_max,daylight_duration,precipitation_probability_max" +
            "&timezone=auto&forecast_days=2"))
        JSONObject(f).getJSONObject("current")   // fail early on an error body
        val aq = try { String(Net.get("https://air-quality-api.open-meteo.com/v1/air-quality?$ll&current=us_aqi,pm2_5,pm10&timezone=auto")) } catch (e: Exception) { "" }
        val p = Prefs.get(ctx); val o = p.json("wx")
        if (City.from(o.optJSONObject("city"))?.let { it.lat == c.lat && it.lon == c.lon } == true) {
            o.put("data", f).put("fetched", System.currentTimeMillis()); if (aq.isNotBlank()) o.put("aq", aq)
            p.setJson("wx", o)
        }
        wxError = null; true
    } catch (e: Exception) {
        me.khanamir.lifeos.data.Diag.caught("weather", e)
        wxError = when (e) { is java.net.UnknownHostException -> "No connection"; is java.net.SocketTimeoutException -> "Weather service slow; retrying"; else -> "Couldn't update" + (e.message?.takeIf { it.startsWith("HTTP") }?.let { " ($it)" } ?: "") }
        false
    }

    /** WMO weather code in plain words (Open-Meteo's table). */
    fun describe(code: Int): String = when (code) {
        0 -> "Clear"; 1 -> "Mainly clear"; 2 -> "Partly cloudy"; 3 -> "Overcast"
        45, 48 -> "Fog"; 51, 53, 55 -> "Drizzle"; 56, 57 -> "Freezing drizzle"
        61 -> "Light rain"; 63 -> "Rain"; 65 -> "Heavy rain"; 66, 67 -> "Freezing rain"
        71 -> "Light snow"; 73 -> "Snow"; 75 -> "Heavy snow"; 77 -> "Snow grains"
        80 -> "Light showers"; 81 -> "Showers"; 82 -> "Violent showers"; 85, 86 -> "Snow showers"
        95 -> "Thunderstorm"; 96, 99 -> "Storm with hail"; 97 -> "Heavy thunderstorm"
        else -> "—"
    }

    /** US AQI band: name and colour. */
    fun aqiBand(v: Int): Pair<String, Int> = when {
        v <= 50 -> "Good" to 0xFF3FB950.toInt()
        v <= 100 -> "Moderate" to 0xFFE3B341.toInt()
        v <= 150 -> "Unhealthy for sensitive groups" to 0xFFF0883E.toInt()
        v <= 200 -> "Unhealthy" to 0xFFE5534B.toInt()
        v <= 300 -> "Very unhealthy" to 0xFFA371F7.toInt()
        else -> "Hazardous" to 0xFF8E1537.toInt()
    }
    fun aqiShort(v: Int) = when { v <= 50 -> "Good"; v <= 100 -> "Moderate"; v <= 150 -> "Sensitive"; v <= 200 -> "Unhealthy"; v <= 300 -> "Very unhealthy"; else -> "Hazardous" }

    // ---- Internet speed -----------------------------------------------------------------------------
    class Speed(val t: Long, val down: Double, val up: Double, val ping: Int, val net: String, val mb: Double) {
        fun json(): JSONObject = JSONObject().put("t", t).put("d", down).put("u", up).put("p", ping).put("n", net).put("mb", mb)
        companion object { fun from(o: JSONObject) = Speed(o.optLong("t"), o.optDouble("d"), o.optDouble("u"), o.optInt("p"), o.optString("n"), o.optDouble("mb")) }
    }
    fun speeds(ctx: Context): List<Speed> { val a = Prefs.get(ctx).json("speed").optJSONArray("h") ?: JSONArray(); return (0 until a.length()).map { Speed.from(a.getJSONObject(it)) } }
    fun lastSpeed(ctx: Context) = speeds(ctx).lastOrNull()

    /** Live state of a running test, for the widget. */
    @Volatile var speedPhase: String? = null; private set
    @Volatile var speedLive = 0.0; private set
    @Volatile var speedError: String? = null; private set

    private const val CF = "https://speed.cloudflare.com"

    fun runSpeed(ctx: Context, manual: Boolean) {
        val app = ctx.applicationContext
        if (speedPhase != null || !online(app)) return
        speedPhase = "Starting"; speedError = null; changed()
        Thread({ measure(app, manual) }, "lifeos-speed").apply { isDaemon = true; start() }
    }

    /** Blocking test. Returns false when skipped or failed. */
    internal fun measure(ctx: Context, manual: Boolean): Boolean {
        val p = Prefs.get(ctx)
        val kind = netKind(ctx)
        if (kind == NetKind.NONE) { speedError = "Offline"; speedPhase = null; changed(); return false }
        if (!manual && p.speedWifiOnly && metered(ctx)) { speedPhase = null; changed(); return false }
        speedPhase = "Ping"; changed()
        return try {
            // Latency: five empty requests on a warm connection; the best one is the round trip.
            val pings = (0 until 5).map { val t0 = SystemClock.elapsedRealtimeNanos(); fetch("$CF/__down?bytes=0", null); (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000 }
            val ping = pings.drop(1).minOrNull()?.toInt() ?: pings.min().toInt()
            // Download: a 1 MB warm-up sizes the real test so slow links don't burn data and fast ones get a fair sample.
            speedPhase = "Download"; changed()
            val warm = fetch("$CF/__down?bytes=1000000", null)
            val dBytes = when { warm > 60 -> 25_000_000; warm > 15 -> 10_000_000; warm > 3 -> 4_000_000; else -> 1_500_000 }
            val down = fetch("$CF/__down?bytes=$dBytes", null)
            // Upload, sized the same way.
            speedPhase = "Upload"; speedLive = 0.0; changed()
            val wu = fetch("$CF/__up", 500_000)
            val uBytes = when { wu > 40 -> 15_000_000; wu > 10 -> 6_000_000; wu > 2 -> 2_000_000; else -> 800_000 }
            val up = fetch("$CF/__up", uBytes)
            val used = (1_000_000 + dBytes + 500_000 + uBytes) / 1e6
            val s = Speed(System.currentTimeMillis(), down, up, ping, kind.label, used)
            val o = p.json("speed"); val a = o.optJSONArray("h") ?: JSONArray()
            a.put(s.json())
            val keep = JSONArray(); for (i in maxOf(0, a.length() - 48) until a.length()) keep.put(a.get(i))
            o.put("h", keep); p.setJson("speed", o)
            true
        } catch (e: Exception) {
            speedError = if (e is java.net.UnknownHostException || e is java.net.SocketTimeoutException) "No connection" else "Test failed"
            Diag.caught("speed test", e); false
        } finally { speedPhase = null; speedLive = 0.0; changed() }
    }

    /**
     * One request. For a download ([upload] null) returns Mbps over the body transfer, timed from the first
     * byte. For an upload returns Mbps over sending [upload] bytes until the server's reply.
     */
    private fun fetch(url: String, upload: Int?): Double {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 20000
        c.setRequestProperty("User-Agent", "LIFE.OS-Launcher")
        try {
            if (upload == null) {
                val ins = c.inputStream
                val buf = ByteArray(65536)
                var total = 0L; var start = 0L; var lastLive = 0L
                while (true) {
                    val n = ins.read(buf); if (n < 0) break
                    val now = SystemClock.elapsedRealtimeNanos()
                    if (start == 0L) start = now
                    total += n
                    if (now - lastLive > 250_000_000L && now > start) { speedLive = total * 8.0 / ((now - start) / 1e9) / 1e6; lastLive = now; changed() }
                }
                ins.close()
                val sec = (SystemClock.elapsedRealtimeNanos() - start) / 1e9
                return if (total < 1000 || sec <= 0) 0.0 else total * 8.0 / sec / 1e6
            } else {
                c.doOutput = true; c.requestMethod = "POST"; c.setFixedLengthStreamingMode(upload)
                c.setRequestProperty("Content-Type", "application/octet-stream")
                val chunk = ByteArray(65536)
                val t0 = SystemClock.elapsedRealtimeNanos(); var sent = 0; var lastLive = 0L
                c.outputStream.use { os ->
                    while (sent < upload) {
                        val n = minOf(chunk.size, upload - sent); os.write(chunk, 0, n); sent += n
                        val now = SystemClock.elapsedRealtimeNanos()
                        if (now - lastLive > 250_000_000L) { speedLive = sent * 8.0 / ((now - t0) / 1e9) / 1e6; lastLive = now; changed() }
                    }
                }
                c.responseCode   // waits until the server has the whole body
                val sec = (SystemClock.elapsedRealtimeNanos() - t0) / 1e9
                try { c.inputStream.close() } catch (_: Exception) {}
                return upload * 8.0 / sec / 1e6
            }
        } catch (e: Exception) { c.disconnect(); throw e }
        // No disconnect on success: the connection goes back to the pool, so the next ping doesn't pay for a new TLS handshake.
    }

    // ---- Background schedule --------------------------------------------------------------------------
    const val JOB_WEATHER = 7101
    const val JOB_SPEED = 7102
    const val JOB_ALERTS = 7103

    /** Daily job alerts: a check every 3 hours (the alert itself fires at most once a day). */
    fun scheduleAlerts(ctx: Context) {
        val js = ctx.getSystemService(JobScheduler::class.java) ?: return
        try {
            if (Prefs.get(ctx).jobAlerts && online(ctx)) {
                if (js.getPendingJob(JOB_ALERTS) == null)
                    js.schedule(JobInfo.Builder(JOB_ALERTS, ComponentName(ctx, UtilityJob::class.java)).setPeriodic(3 * 3_600_000L, 30 * 60_000L)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setRequiresBatteryNotLow(true).build())
            } else js.cancel(JOB_ALERTS)
        } catch (e: Exception) { Diag.caught("alerts schedule", e) }
    }

    /** A utility widget is on screen: note it, and make sure the background jobs match the settings. */
    fun seen(ctx: Context, weather: Boolean, speed: Boolean) {
        val p = Prefs.get(ctx); val o = p.json("util")
        if (weather) o.put("wxSeen", System.currentTimeMillis()); if (speed) o.put("spSeen", System.currentTimeMillis())
        p.setJson("util", o)
        schedule(ctx)
    }

    fun schedule(ctx: Context) {
        val js = ctx.getSystemService(JobScheduler::class.java) ?: return
        val p = Prefs.get(ctx); val o = p.json("util")
        val cn = ComponentName(ctx, UtilityJob::class.java)
        val recent = 3 * 86_400_000L; val now = System.currentTimeMillis()
        try {
            val wantWx = online(ctx) && city(ctx) != null && now - o.optLong("wxSeen") < recent
            if (wantWx) { if (js.getPendingJob(JOB_WEATHER) == null) js.schedule(JobInfo.Builder(JOB_WEATHER, cn).setPeriodic(60 * 60_000L, 15 * 60_000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build()) }
            else js.cancel(JOB_WEATHER)
            val every = p.speedEveryHours
            val wantSp = online(ctx) && every > 0 && now - o.optLong("spSeen") < recent
            val net = if (p.speedWifiOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY
            val cur = js.getPendingJob(JOB_SPEED)
            if (wantSp) {
                if (cur == null || cur.intervalMillis != every * 3_600_000L || cur.networkType != net)
                    js.schedule(JobInfo.Builder(JOB_SPEED, cn).setPeriodic(every * 3_600_000L, 20 * 60_000L).setRequiredNetworkType(net).setRequiresBatteryNotLow(true).build())
            } else js.cancel(JOB_SPEED)
        } catch (e: Exception) { Diag.caught("utility schedule", e) }
    }
}

/** Runs the hourly weather update and the periodic speed test in the background. */
class UtilityJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread({
            try {
                when (params.jobId) {
                    Utility.JOB_WEATHER -> { Utility.city(this)?.let { Utility.fetchWeatherNow(this, it) }; SystemWidgets.refresh(this) }
                    Utility.JOB_SPEED -> Utility.measure(this, manual = false)
                    Utility.JOB_ALERTS -> me.khanamir.lifeos.feed.JobAlerts.run(this)
                    me.khanamir.lifeos.data.Backup.JOB_BACKUP -> me.khanamir.lifeos.data.Backup.runAuto(this)
                }
            } catch (e: Exception) { Diag.caught("utility job", e) }
            jobFinished(params, false)
        }, "lifeos-job").start()
        return true
    }
    override fun onStopJob(params: JobParameters) = false
}

package mod.ptouch.esp32

import android.app.Application
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mod.ptouch.esp32.net.Api
import mod.ptouch.esp32.net.Esp
import mod.ptouch.esp32.net.WifiLink
import mod.ptouch.esp32.render.FontSet
import mod.ptouch.esp32.render.ImageRender
import mod.ptouch.esp32.render.Label
import mod.ptouch.esp32.render.Labels
import mod.ptouch.esp32.render.Opts
import mod.ptouch.esp32.render.TextRender
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * App state and everything that talks to the label maker.
 * Like the web UI, this app is one "session": changes apply to the ESP32's RAM only,
 * until "Save as my defaults" stores them on the label maker.
 */
class Ctl(app: Application) : AndroidViewModel(app), Opts {

    enum class Phase { SPLASH, CONNECTING, READY }

    companion object {
        val DEV_KEYS = listOf("burn", "period", "lead", "tail", "hist", "pre", "preus", "brake", "flip", "inv")
        val TEXT_KEYS = setOf("txt", "brk", "dfmt", "tfmt", "tfont", "bfont", "talign", "trot", "cable", "imode", "irot", "dtpos")
        val UIDEF: Map<String, String> = linkedMapOf(
            "txt" to "HELLO", "tfont" to "helsinki", "tsize" to "56", "talign" to "center", "trot" to "0", "tsep" to "1",
            "bfont" to "helsinki", "cable" to "3x1.5", "ccirc" to "26.7", "lead0" to "150", "tail0" to "1000",
            "tdate" to "0", "ttime" to "0", "dfmt" to "DD/MM/YYYY", "tfmt" to "HH:MM:SS", "dtpos" to "line",
            "imode" to "fs", "irot" to "0", "ih" to "64", "ithr" to "128", "ibr" to "0", "icon" to "100", "iinv" to "0",
            "isep" to "1", "izoom" to "100", "ipx" to "50", "ipy" to "50", "igam" to "1.3", "isharp" to "60", "iauto" to "1",
            "brk" to "MAIN*2\nLights\nKitchen|Outlets\nOven*3\nSPARE", "bmod" to "17.9", "bfs" to "30", "bsep" to "1",
            "mpre" to "20", "mpost" to "20", "mir" to "0", "ptop" to "0", "pbot" to "63", "pboti" to "59",
            "calD" to "30", "motms" to "1000",
        )
        /** typical outer diameters in mm - measure yours and use Custom if needed */
        val CABLES = listOf(
            Triple("utp5", "UTP Cat5e", 5.2f), Triple("utp6", "UTP Cat6", 6.2f),
            Triple("2x0.5", "2x0.5 mm²", 5.0f), Triple("2x0.75", "2x0.75 mm²", 6.0f), Triple("3x0.75", "3x0.75 mm²", 6.4f),
            Triple("2x1", "2x1 mm²", 6.4f), Triple("3x1", "3x1 mm²", 6.8f),
            Triple("2x1.5", "2x1.5 mm²", 8.0f), Triple("3x1.5", "3x1.5 mm²", 8.5f), Triple("4x1.5", "4x1.5 mm²", 9.2f),
            Triple("5x1.5", "5x1.5 mm²", 10.0f), Triple("2x2.5", "2x2.5 mm²", 9.0f), Triple("3x2.5", "3x2.5 mm²", 10.0f),
            Triple("4x2.5", "4x2.5 mm²", 11.0f), Triple("5x2.5", "5x2.5 mm²", 11.5f),
            Triple("3x4", "3x4 mm²", 11.5f), Triple("3x6", "3x6 mm²", 12.5f),
        )
        fun circOf(d: Float) = (Math.PI * d * 10).roundToInt() / 10f
    }

    val prefs = AppPrefs(app)
    val link = WifiLink(app)
    val api = Api { link.network }
    val fonts = FontSet(runCatching { ResourcesCompat.getFont(app, R.font.helsinki) }.getOrNull())
    val textRender = TextRender(fonts)
    val labels = Labels(textRender)

    var phase by mutableStateOf(Phase.SPLASH)
    var connMsg by mutableStateOf("")
    var connFailed by mutableStateOf(false)
    var online by mutableStateOf(false)
    var busy by mutableStateOf<String?>(null)
    var status by mutableStateOf<JSONObject?>(null)
    var info by mutableStateOf<JSONObject?>(null)
    var image by mutableStateOf<Bitmap?>(null)
    var rotated: Bitmap? = null
    private var rotKey = ""

    val u = mutableStateMapOf<String, String>().apply { putAll(UIDEF) }
    val dev = mutableStateMapOf<String, Int>()
    private var defs: Pair<Map<String, Int>, Map<String, String>>? = null

    val msgs = MutableSharedFlow<Pair<String, Boolean>>(extraBufferCapacity = 8)
    private fun say(m: String, err: Boolean = false) { msgs.tryEmit(m to err) }

    private var pollJob: Job? = null
    private var pushJob: Job? = null
    private var reconnecting = false

    init {
        viewModelScope.launch {
            delay(1400)
            phase = Phase.CONNECTING
            connect()
        }
        viewModelScope.launch {
            link.state.collect { s ->
                if (s is WifiLink.State.Failed && phase == Phase.READY) {
                    online = false
                    if (prefs.autoReconnect) reconnect()
                }
            }
        }
    }

    /* ---------------- Opts for the renderers ---------------- */
    override fun num(k: String): Float = u[k]?.toFloatOrNull() ?: UIDEF[k]?.toFloatOrNull() ?: 0f
    override fun str(k: String): String = u[k] ?: UIDEF[k] ?: ""

    fun set(k: String, v: String) {
        u[k] = v
        if (k == "cable" && v != "custom") CABLES.find { it.first == v }?.let { u["ccirc"] = circOf(it.third).toString() }
        if (k == "ccirc") {
            val c = CABLES.find { it.first == u["cable"] }
            if (c == null || circOf(c.third) != v.toFloatOrNull()) u["cable"] = "custom"
        }
    }

    fun setDev(k: String, v: Int) {
        dev[k] = v
        pushJob?.cancel()
        pushJob = viewModelScope.launch { delay(500); pushDev() }
    }

    val dirty: Boolean
        get() {
            val d = defs ?: return false
            return d.first.any { (k, v) -> dev[k] != v } ||
                u.any { (k, v) -> (d.second[k] ?: UIDEF[k]) != v }
        }

    /* ---------------- connection ---------------- */
    fun connect() {
        viewModelScope.launch {
            connFailed = false
            connMsg = "Searching for ${Esp.SSID}"
            link.searching()
            for (n in listOf(null) + link.wifiNetworks()) {
                if (api.probe(n)) {
                    if (n != null) link.adopt(n)
                    onConnected(); return@launch
                }
            }
            connMsg = "Tap \"Connect\" when Android asks"
            link.request()
            val s = link.state.first { it is WifiLink.State.Connected || it is WifiLink.State.Failed }
            if (s is WifiLink.State.Connected) {
                connMsg = "Connected, loading"
                repeat(6) {
                    if (api.probe(s.network)) { onConnected(); return@launch }
                    delay(700)
                }
                fail("Connected to ${Esp.SSID}, but the label maker does not answer")
            } else fail((s as WifiLink.State.Failed).reason)
        }
    }

    private fun fail(why: String) {
        connMsg = why
        connFailed = true
    }

    private suspend fun onConnected() {
        try {
            val j = api.get("/api/settings", retries = 2).json()
            startFrom(j)
            pushDev()
            online = true
            phase = Phase.READY
            startPolling()
            loadInfo()
        } catch (e: Exception) {
            fail("Could not read the settings: ${e.message}")
        }
    }

    private fun startFrom(j: JSONObject) {
        val d = HashMap<String, Int>()
        DEV_KEYS.forEach { k -> if (j.has(k)) d[k] = j.optInt(k) }
        val ui = HashMap<String, String>()
        j.optJSONObject("ui")?.let { o -> o.keys().forEach { k -> ui[k] = o.opt(k)?.toString() ?: "" } }
        defs = d to ui
        dev.clear(); dev.putAll(d)
        u.clear(); u.putAll(UIDEF); u.putAll(ui)
    }

    fun reconnect() {
        if (reconnecting) return
        reconnecting = true
        viewModelScope.launch {
            try {
                while (isActive && !online) {
                    for (n in listOf(link.network) + link.wifiNetworks()) {
                        if (api.probe(n)) {
                            if (n != null) link.adopt(n)
                            online = true
                            pushDev()
                            break
                        }
                    }
                    if (online) break
                    link.request()
                    val s = link.state.first { it is WifiLink.State.Connected || it is WifiLink.State.Failed }
                    if (s is WifiLink.State.Connected && api.probe(s.network)) { online = true; pushDev(); break }
                    delay(4000)
                }
            } finally { reconnecting = false }
        }
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            var fails = 0
            while (isActive) {
                try {
                    val r = api.call("GET", "/api/status", timeoutMs = 2500)
                    if (r.ok) { status = r.json(); online = true; fails = 0 }
                } catch (_: Exception) {
                    if (++fails >= 3 && online) { online = false; if (prefs.autoReconnect) reconnect() }
                }
                delay(if (online) 1500 else 3000)
            }
        }
    }

    fun loadInfo() {
        viewModelScope.launch {
            info = try { api.get("/api/info").let { if (it.ok) it.json() else null } } catch (_: Exception) { null }
        }
    }

    /* ---------------- settings ---------------- */
    private fun devQuery() = DEV_KEYS.filter { dev[it] != null }.joinToString("&") { "$it=${dev[it]}" }

    suspend fun pushDev(): Boolean = try {
        val r = api.post("/api/settings?" + devQuery())
        if (r.ok) { val j = r.json(); DEV_KEYS.forEach { k -> if (j.has(k)) dev[k] = j.optInt(k) } }
        r.ok
    } catch (_: Exception) { false }

    private fun uiJson(): ByteArray {
        val o = JSONObject()
        u.forEach { (k, v) ->
            val n = v.toDoubleOrNull()
            if (k in TEXT_KEYS || n == null) o.put(k, v)
            else if (n == Math.floor(n) && !v.contains('.')) o.put(k, n.toLong()) else o.put(k, n)
        }
        return o.toString().toByteArray()
    }

    fun saveDefaults() = viewModelScope.launch {
        try {
            val r = api.post("/api/settings?save=1&" + devQuery(), uiJson())
            if (r.ok) { defs = dev.toMap() to u.toMap(); say("Saved as your defaults") }
            else say("Not saved: ${r.body}", true)
        } catch (_: Exception) { say("Could not reach the label maker", true) }
    }

    fun discardSession() = viewModelScope.launch {
        try { startFrom(api.get("/api/settings").json()); pushDev(); say("Back to your saved defaults") }
        catch (_: Exception) { say("Could not reach the label maker", true) }
    }

    fun factoryReset() = viewModelScope.launch {
        try {
            val j = api.post("/api/settings?reset=1").json()
            startFrom(j)
            say("Factory defaults restored")
        } catch (_: Exception) { say("Reset failed", true) }
    }

    val saveTape: Boolean get() = dev["lead"] == 0 && dev["tail"] == 0

    fun setSaveTape(on: Boolean) {
        if (on) {
            if ((dev["lead"] ?: 0) != 0 || (dev["tail"] ?: 0) != 0) {
                u["lead0"] = (dev["lead"] ?: 150).toString(); u["tail0"] = (dev["tail"] ?: 1000).toString()
            }
            dev["lead"] = 0; dev["tail"] = 0
        } else {
            val l = num("lead0").roundToInt(); val t = num("tail0").roundToInt()
            dev["lead"] = if (l != 0 || t != 0) l else 150
            dev["tail"] = if (l != 0 || t != 0) t else 1000
        }
        viewModelScope.launch { pushDev() }
    }

    /* ---------------- printing: upload to the ESP32 first, then print ---------------- */
    fun print(bmp: Bitmap?, what: String) {
        if (bmp == null) { say("Nothing to print", true); return }
        if (busy != null) return
        viewModelScope.launch {
            busy = "Preparing"
            try {
                val pre = num("mpre").roundToInt(); val post = num("mpost").roundToInt()
                if (bmp.width + pre + post > Label.MAXC) { say("$what is too long (max ${Label.MAXC} columns)", true); return@launch }
                pushDev()
                val bytes = withContext(Dispatchers.Default) { Label.pack(bmp, pre, post, flag("mir")) }
                val h = Label.fnv(bytes)
                var r = api.post("/api/print?hash=$h")
                if (r.code == 409 && r.body.trim() == "not stored") {
                    busy = "Sending ${bytes.size / 8} columns"
                    val up = api.call("POST", "/api/upload?hash=$h", bytes, timeoutMs = 20000) { done, total ->
                        busy = "Sending ${done * 100 / max(1, total)} %"
                    }
                    if (!up.ok) { say("Upload failed: ${up.body}", true); return@launch }
                    r = api.post("/api/print?hash=$h")
                }
                if (r.ok) say("Printing $what") else say("Not printed: ${r.body}", true)
            } catch (_: Exception) {
                say("Connection error", true)
            } finally { busy = null }
        }
    }

    fun simple(path: String, done: String) = viewModelScope.launch {
        try {
            pushDev()
            val r = api.post(path)
            if (r.ok) say(done) else say(r.body.ifEmpty { "Failed" }, true)
        } catch (_: Exception) { say("Connection error", true) }
    }

    fun feed() = simple("/api/feed", "Feeding to the blade")
    fun motor() = simple("/api/motor?ms=${num("motms").roundToInt()}", "Motor running")
    fun stop() = simple("/api/stop", "Stopped")
    fun release() = simple("/api/mode?m=orig", "Back to label maker mode")

    fun applyCalibration(measured: Float): String {
        val (_, cols) = Label.calibration(num("calD"))
        val nominal = cols / Label.PXMM
        if (measured <= 0f) return "Enter the measured distance"
        val old = dev["period"] ?: return "No settings loaded"
        val np = (old * nominal / measured).roundToInt()
        if (np !in 3000..20000) return "Result $np µs is out of range - check the measurement"
        setDev("period", np)
        return "Line period $old → $np µs (${String.format("%.2f", (measured / nominal - 1) * 100)} %). " +
            "Print again to check, then save as your defaults."
    }

    fun ota(uri: Uri) {
        if (busy != null) return
        viewModelScope.launch {
            busy = "Reading file"
            try {
                val bytes = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                }
                val r = api.call("POST", "/api/ota", bytes, timeoutMs = 60000) { d, t -> busy = "Updating ${d * 100 / max(1, t)} %" }
                if (r.ok) say("Update OK - the label maker restarts") else say("Update failed: ${r.body}", true)
            } catch (e: Exception) { say("Update failed: ${e.message}", true) }
            finally { busy = null }
        }
    }

    /* ---------------- images ---------------- */
    fun loadImage(uri: Uri) {
        viewModelScope.launch {
            try {
                image = withContext(Dispatchers.IO) {
                    val src = ImageDecoder.createSource(getApplication<Application>().contentResolver, uri)
                    ImageDecoder.decodeBitmap(src) { d, inf, _ ->
                        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        val long = max(inf.size.width, inf.size.height)
                        if (long > 2400) d.setTargetSampleSize(long / 1600)
                    }
                }
                rotKey = ""
            } catch (e: Exception) { say("Could not open the image", true) }
        }
    }

    fun imageLabel(): Bitmap? {
        val img = image ?: return null
        val key = "${str("irot")}:${System.identityHashCode(img)}"
        if (rotKey != key || rotated == null) { rotated = ImageRender.rotated(img, num("irot").roundToInt()); rotKey = key }
        val o = ImageRender.Opts(
            rot = num("irot").roundToInt(), height = num("ih").roundToInt(), zoom = num("izoom") / 100f,
            panX = num("ipx") / 100f, panY = num("ipy") / 100f, auto = flag("iauto"),
            contrast = num("icon") / 100f, brightness = num("ibr"), gamma = num("igam"),
            sharpen = num("isharp") / 100f, invert = flag("iinv"), mode = str("imode"), threshold = num("ithr").roundToInt(),
        )
        val c = ImageRender.render(rotated!!, o, labels.bandImage(this))
        return if (flag("isep")) Label.withSep(c) else c
    }

    override fun onCleared() {
        link.release()
        super.onCleared()
    }
}

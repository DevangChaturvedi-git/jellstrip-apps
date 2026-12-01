package adi.yt

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** what one device is playing right now */
data class RState(val kind: String, val id: String, val title: String, val author: String, val img: String, val t: Long, val dur: Long, val playing: Boolean, val rx: Long) {
    /** where it is now, counting on from the moment we heard about it */
    fun pos(): Long = if (playing) (t * 1000 + (System.currentTimeMillis() - rx)).coerceAtMost(if (dur > 0) dur * 1000 else Long.MAX_VALUE) else t * 1000
}
data class Dev(val id: String, val name: String, val kind: String, val online: Boolean, val me: Boolean, val st: RState?, val bat: Int?, val charging: Boolean, val caps: List<String>) {
    val canPlay get() = (online || kind == "tv") && (kind == "tv" || kind == "web" || caps.contains("play") || me)
}

/** devices without duplicates: one MacBook, no stale copies of an online device */
fun visibleDevices(l: List<Dev>): List<Dev> {
    val live = l.filter { it.online || it.kind == "tv" || (it.st != null && it.st.title.isNotEmpty()) }
    val macs = live.filter { it.kind == "mac" || (it.kind == "web" && it.name.startsWith("MacBook")) }
    val keep = macs.firstOrNull { it.kind == "web" && it.online } ?: macs.firstOrNull()
    return live.filter { it !in macs || it == keep }
}

/** JellsTrip Connect, the phone's side: sees every device and what it plays, sends things to them, takes things from them */
object Connect {
    private lateinit var app: Context
    private val scope = CoroutineScope(Dispatchers.IO)
    var devices by mutableStateOf<List<Dev>>(emptyList())
    /** one common queue: the queue stays on this phone and the other device plays from it (vs. controlling it on its own) */
    var shared by mutableStateOf(false)
    var target by mutableStateOf<String?>(null)       // the device this phone is steering, null = this phone plays
    var online by mutableStateOf(true)
    var clock by androidx.compose.runtime.mutableLongStateOf(0L)   // ticks while another device is steered, so its progress bar moves
    private var ver = -1L
    /** what we just told another device to do, shown at once so the banner never lags behind the tap */
    private val ovr = HashMap<String, Pair<Boolean, Long>>()
    private fun withOverride(l: List<Dev>): List<Dev> { val now = System.currentTimeMillis(); return l.map { d -> val o = ovr[d.id]; if (o != null && now < o.second && d.st != null) d.copy(st = d.st.copy(playing = o.first)) else d } }
    private var watchJob: Job? = null
    private var reportJob: Job? = null
    private var lastKey = ""
    private var lastAt = 0L

    val myId: String get() {
        val p = app.getSharedPreferences("jellstrip", Context.MODE_PRIVATE)
        var id = p.getString("id", null)
        if (id == null) { id = "phone-" + java.lang.Long.toString(Math.abs(java.security.SecureRandom().nextLong()), 36).take(10); p.edit().putString("id", id).apply() }
        return id
    }
    private val myName: String get() = Settings.Global.getString(app.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotEmpty() } ?: (Build.MANUFACTURER + " " + Build.MODEL)

    fun init(c: Context) {
        app = c.applicationContext
        if (!Api.HUB) return
        if (reportJob == null) reportJob = scope.launch {
            while (isActive) { try { report(false) } catch (_: Exception) {}; delay(3000) }
        }
    }

    // ---------- the list of devices ----------
    fun watch(on: Boolean) {
        if (!Api.HUB) return
        if (!on) { watchJob?.cancel(); watchJob = null; return }
        if (watchJob?.isActive == true) return
        watchJob = scope.launch {
            val long = Api.http.newBuilder().readTimeout(35, TimeUnit.SECONDS).build()
            while (isActive) {
                try {
                    val t0 = System.currentTimeMillis()
                    val r = long.newCall(Request.Builder().url("${Api.base}/hub/devices?ver=$ver&wait=25").build()).execute()
                    val body = r.use { if (it.code == 200) it.body?.string() else null }
                    if (body == null) { online = false; delay(3000); Api.probe(); continue }
                    online = true
                    val j = JSONObject(body); ver = j.optLong("ver", ver)
                    val now = System.currentTimeMillis()
                    val list = j.arr("devices").map { d ->
                        val s = d.optJSONObject("state")
                        Dev(d.str("id"), d.str("name"), d.str("kind"), d.optBoolean("online"), d.str("id") == myId,
                            s?.let { RState(it.str("kind"), it.str("id"), it.str("title"), it.str("author", it.str("artist")), it.str("img", it.str("art")), it.optDouble("t", 0.0).toLong(), it.optDouble("dur", 0.0).toLong(), it.optBoolean("playing"), now) },
                            d.optJSONObject("bat")?.optInt("l", -1)?.takeIf { it >= 0 }, d.optJSONObject("bat")?.optBoolean("c") ?: false,
                            d.optJSONArray("caps")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList())
                    }
                    Playback.main.post { devices = withOverride(list) }
                    if (System.currentTimeMillis() - t0 < 700) delay(1500)
                } catch (_: Exception) { online = false; delay(3000); Api.probe() }
            }
        }
    }

    fun dev(id: String?): Dev? = if (id == null) null else devices.firstOrNull { it.id == id }
    /** the device we are steering, when it is still there */
    val remote: Dev? get() = dev(target)?.takeIf { (it.online || it.kind == "tv") && !it.me }
    val others: List<Dev> get() = devices.filter { !it.me }
    val playing: List<Dev> get() = devices.filter { it.online && it.st != null && (it.st.playing || System.currentTimeMillis() - it.st.rx < 600_000) && it.st.title.isNotEmpty() }

    // ---------- telling the hub what this phone plays ----------
    fun changed() { lastAt = 0; scope.launch { try { report(true) } catch (_: Exception) {} } }
    private fun nowState(): JSONObject? {
        val it = Playback.current ?: return null
        return JSONObject().put("kind", if (it.kind == K.SONG) "song" else "video").put("id", it.id).put("title", it.title).put("author", it.sub).put("img", Api.art(it.img, 300).removePrefix(Api.base))
            .put("t", Playback.posMs / 1000).put("dur", Playback.durMs / 1000).put("playing", Playback.playing)
    }
    private fun report(force: Boolean) {
        val st = nowState()
        val key = st?.let { "${it.optString("id")}|${it.optBoolean("playing")}" } ?: "none"
        val now = System.currentTimeMillis()
        if (!force && key == lastKey && !(st?.optBoolean("playing") == true && now - lastAt > 8000)) return
        if (lastKey == "none" && key == "none") return
        lastKey = key; lastAt = now
        val body = JSONObject().put("id", myId).put("state", st ?: JSONObject.NULL)
        var code = hub("/state", body)
        if (code == 404) { hello(); code = hub("/state", body) }
    }
    fun hello() {
        val caps = org.json.JSONArray().put("share").put("clip").put("notify").put("control").put("calls").put("ring").put("play").put("audio").put("video")
        hub("/hello", JSONObject().put("id", myId).put("name", myName).put("kind", "phone").put("caps", caps))
    }
    private fun hub(path: String, j: JSONObject): Int = if (!Api.HUB) 0 else try {
        Api.http.newCall(Request.Builder().url(Api.base + "/hub" + path).post(j.toString().toRequestBody("application/json".toMediaType())).build()).execute().use { it.code }
    } catch (_: Exception) { 0 }

    // ---------- sending to other devices ----------
    fun send(to: String, m: JSONObject) { scope.launch { m.put("from", myId).put("to", to); hub("/send", m) } }
    fun ctl(d: Dev, cmd: String, t: Long? = null, v: Double? = null) {
        val m = JSONObject().put("type", "ctl").put("cmd", cmd); if (t != null) m.put("t", t); if (v != null) m.put("v", v); send(d.id, m)
        val np = when (cmd) { "toggle" -> d.st?.let { !it.playing }; "play" -> true; "pause" -> false; "next", "prev" -> true; else -> null }
        if (np != null) { ovr[d.id] = np to System.currentTimeMillis() + 4000; Playback.main.post { devices = withOverride(devices) } }
    }
    fun playOn(d: Dev, it: Item, atMs: Long = 0) {
        send(d.id, JSONObject().put("type", "play").put("kind", if (it.kind == K.SONG) "song" else "video").put("id", it.id).put("t", atMs / 1000).put("title", it.title))
    }
    /** send what plays here to another device and carry on from the same second */
    fun handOff(d: Dev) {
        val it = Playback.current ?: return
        playOn(d, it, Playback.posMs); Playback.pause(); target = d.id; shared = true
    }
    /** bring what another device plays over to this phone */
    fun pull(d: Dev) {
        val s = d.st ?: return
        ctl(d, "pause")
        val qi = Playback.queue.indexOfFirst { it.id == s.id }
        if (shared && qi >= 0) { target = null; shared = false; Playback.setIndexQuiet(qi); Playback.seek(s.pos()); Playback.resume(); return }
        target = null; shared = false
        loadAndPlay(s.kind, s.id, s.pos())
    }
    fun leaveRemote() { target = null; shared = false }
    private var advancedFor = ""
    /** shared queue: follow what the other device plays, and feed it the next song when one ends */
    fun syncShared() {
        val r = remote ?: return; if (!shared) return; val s = r.st ?: return
        val qi = Playback.queue.indexOfFirst { it.id == s.id }
        if (qi >= 0 && qi != Playback.index) Playback.setIndexQuiet(qi)
        if (!s.playing && s.dur > 0 && s.t >= s.dur - 3 && s.id != advancedFor && qi >= 0) { advancedFor = s.id; next() }
    }
    fun goTo(i: Int) {
        val r = remote ?: return; val it = Playback.queue.getOrNull(i) ?: return
        val pd = playable(r) ?: return
        Playback.setIndexQuiet(i); playOn(pd, it, 0)
    }
    /** who can actually take a play message for this steered device (the native Mac app can't, its browser can) */
    fun playable(d: Dev): Dev? = if (d.canPlay) d else if (d.kind == "mac") devices.firstOrNull { it.online && it.kind == "web" && !it.me && it.name.startsWith("MacBook") } else null

    // ---------- steering the other device, or this one ----------
    fun toggle() { val r = remote; if (r != null) ctl(r, "toggle") else Playback.toggle() }
    fun next() { val r = remote; if (r != null) { if (shared && Playback.index + 1 < Playback.queue.size) goTo(Playback.index + 1) else ctl(r, "next") } else Playback.next() }
    fun prev() { val r = remote; if (r != null) { if (shared && Playback.index > 0) goTo(Playback.index - 1) else ctl(r, "prev") } else Playback.prev() }
    fun seek(ms: Long) { val r = remote; if (r != null) ctl(r, "seek", t = ms / 1000) else Playback.seek(ms) }

    // ---------- from the hub, through JellsTrip's service ----------
    @JvmStatic fun onPlay(c: Context, m: JSONObject) {
        Playback.ensure(c); init(c)
        loadAndPlay(m.optString("kind", "video"), m.optString("id"), (m.optDouble("t", 0.0) * 1000).toLong())
    }
    /** true when the player of this app took the command */
    @JvmStatic fun onCtl(c: Context, m: JSONObject): Boolean {
        Playback.ensure(c)
        if (Playback.queue.isEmpty()) return false
        val cmd = m.optString("cmd")
        Playback.main.post {
            when (cmd) {
                "toggle" -> Playback.toggle(); "play" -> Playback.resume(); "pause" -> Playback.pause()
                "next" -> Playback.next(); "prev" -> Playback.prev()
                "seek" -> Playback.seek((m.optDouble("t", 0.0) * 1000).toLong())
                "volset" -> try { Playback.player.volume = m.optDouble("v", 1.0).toFloat().coerceIn(0f, 1f) } catch (_: Exception) {}
            }
        }
        return cmd in setOf("toggle", "play", "pause", "next", "prev", "seek", "volset")
    }
    fun loadAndPlay(kind: String, id: String, atMs: Long) {
        scope.launch {
            try {
                val it = if (kind == "song" || id.startsWith("nd:")) Api.song(Api.nd("getSong", "id" to id.removePrefix("nd:")).getJSONObject("song"))
                else Api.video(Api.videoInfo(id)) ?: return@launch
                Playback.main.post { Connect.leaveRemote(); Playback.play(listOf(it), 0, atMs) }
            } catch (_: Exception) { Playback.main.post { Playback.note = "Couldn't open that" } }
        }
    }
}

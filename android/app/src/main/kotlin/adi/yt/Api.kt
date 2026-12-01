package adi.yt

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

enum class K { SONG, VIDEO, ALBUM, ARTIST, PLAYLIST, CHANNEL }

/** one thing you can show in a row or a card: a song, video, album, artist, playlist or channel */
data class Item(
    val id: String, val kind: K, val title: String, val sub: String = "", val img: String = "", val dur: Int = 0,
    val extra: String = "", val albumId: String = "", val album: String = "", val artistId: String = "", val year: Int = 0,
    val live: Boolean = false, val short: Boolean = false, val count: Int = 0
) {
    val isNd get() = id.startsWith("nd:")
    val isShortish get() = kind == K.VIDEO && (short || id in Api.shortIds || Regex("(?i)#shorts?\\b").containsMatchIn(title))
    val ndId get() = id.removePrefix("nd:")
}

fun JSONObject.str(k: String, d: String = ""): String = if (has(k) && !isNull(k)) optString(k, d) else d
fun JSONArray.objs(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
fun JSONObject.arr(k: String): List<JSONObject> = optJSONArray(k)?.objs() ?: emptyList()
fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

object Api {
    val BASES = listOf("https://yt.adi.arpa", "http://192.168.1.90", "http://100.90.206.118")
    @Volatile var base = BASES[0]
    /** false in the shareable adi@yt app: no JellsTrip hub, no devices, no TV control */
    val HUB = `in`.adi.jellstrip.BuildConfig.HUB
    @Volatile var recNonce = 0L; @Volatile var vNonce = 0L
    @Volatile var token = ""
    @Volatile var user = ""
    /** an approved guest's own music login (empty for the owner, whose login the server adds) */
    @Volatile var ndU = ""; @Volatile var ndT = ""; @Volatile var ndS = ""
    fun ndq() = if (ndU.isEmpty()) "" else "&u=${enc(ndU)}&t=$ndT&s=$ndS&v=1.16.1&c=adiyt"
    val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS).retryOnConnectionFailure(true).build()
    private val JSON = "application/json".toMediaType()
    private val cache = object : LinkedHashMap<String, Pair<Long, String>>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Pair<Long, String>>?) = size > 160
    }

    fun url(p: String) = if (p.startsWith("http") || p.startsWith("file:")) p else if (p.isEmpty()) "" else base + p
    /** cover art / thumbnail at a sensible size */
    fun art(p: String, size: Int = 300): String {
        if (p.isEmpty()) return ""
        if (p.contains("getCoverArt")) return url("$p&size=$size")
        if (p.startsWith("/vi/") && size > 700) return url(p.replace("mqdefault", "maxresdefault").replace("hqdefault", "maxresdefault"))
        return url(p)
    }

    fun load(c: Context) {
        val p = c.getSharedPreferences("adiyt", Context.MODE_PRIVATE)
        token = p.getString("token", "") ?: ""; user = p.getString("user", "") ?: ""
        ndU = p.getString("ndu", "") ?: ""; ndT = p.getString("ndt", "") ?: ""; ndS = p.getString("nds", "") ?: ""
        p.getString("base", null)?.takeIf { it in BASES }?.let { base = it }
    }
    fun save(c: Context) = c.getSharedPreferences("adiyt", Context.MODE_PRIVATE).edit().putString("token", token).putString("user", user)
        .putString("ndu", ndU).putString("ndt", ndT).putString("nds", ndS).apply()
    /** first music calls wait (briefly) for the music login to be fetched, so nothing loads as the guest by mistake */
    @Volatile var ndReady: kotlinx.coroutines.Deferred<Unit> = kotlinx.coroutines.CompletableDeferred(Unit)
    suspend fun syncNd(c: Context) = withContext(Dispatchers.IO) {
        if (token.isEmpty()) return@withContext
        for (attempt in 0..1) try {
            http.newCall(req("/store/ndme", "GET", null, true)).execute().use { r ->
                if (r.code == 200) {
                    val n = JSONObject(r.body?.string() ?: "")
                    if (n.str("u") != ndU || n.str("t") != ndT) { ndU = n.str("u"); ndT = n.str("t"); ndS = n.str("s"); save(c); forget() }
                } else if (r.code == 404 && ndU.isNotEmpty()) { ndU = ""; ndT = ""; ndS = ""; save(c); forget() }
            }
            try { call("/store/kv/appprefs", auth = true) } catch (e: Exception) { if (e.message?.startsWith("404") == true) pushPrefs() }
            return@withContext
        } catch (_: Exception) { if (attempt == 0) probe() }
    }
    /** signing out leaves nothing of that person on the phone; signing back in brings it all back from the server */
    fun signOut(c: Context) {
        try { Stats.reset() } catch (_: Exception) {}
        try { Offline.clear() } catch (_: Exception) {}
        try { Playback.stop() } catch (_: Exception) {}
        token = ""; user = ""; ndU = ""; ndT = ""; ndS = ""
        val b = base
        for (n in listOf("adiyt", "adiyt-cache", "adiyt-rel", "adiyt-stats", "adiyt-prefs")) c.getSharedPreferences(n, Context.MODE_PRIVATE).edit().clear().commit()
        c.getSharedPreferences("adiyt", Context.MODE_PRIVATE).edit().putString("base", b).putInt("covers_v", 2).commit()
        Prefs.reset(c)
        Hist.list = emptyList(); Hist.queries = emptyList(); Block.ids = emptySet(); Block.chans = emptySet()
        Taste.skipIds = emptyMap(); Taste.skipArtists = emptyMap(); Saves.list = emptyList(); Smart.list = emptyList(); Likes.ids = emptySet()
        because = null; newChannels = emptyList(); recAt = 0; albumsFor = emptyList(); coldStart = false
        Nav.clearCache(); forget()
        try { coil.Coil.imageLoader(c).let { l -> l.memoryCache?.clear(); l.diskCache?.clear() } } catch (_: Exception) {}
    }
    /** your look, home layout and search history follow your account */
    suspend fun pullPrefs() { try { Prefs.fromJson(JSONObject(call("/store/kv/appprefs", auth = true))) } catch (e: Exception) { if (e.message?.startsWith("404") == true) pushPrefs() } }
    suspend fun pushPrefs() { if (token.isEmpty()) return; try { call("/store/kv/appprefs", "PUT", Prefs.toJson().toString(), auth = true) } catch (_: Exception) {} }
    /** the shareable app updates itself from the server (JellsTrip gets its updates through the hub) */
    suspend fun checkUpdate() {
        if (HUB) return
        try { val j = obj(if (`in`.adi.jellstrip.BuildConfig.HUB) "/adi/jellstrip.json" else "/adi/adi-yt.json"); if (j.optInt("code") > `in`.adi.jellstrip.BuildConfig.VERSION_CODE) Nav.update = j.str("name").ifEmpty { "new version" } } catch (_: Exception) {}
    }

    /** finds the server: the named address first, then home Wi-Fi and Tailscale side by side, whichever answers */
    fun probe(): Boolean {
        val c = http.newBuilder().callTimeout(3500, TimeUnit.MILLISECONDS).build()
        fun ok(b: String) = try { c.newCall(Request.Builder().url("$b/store/health").build()).execute().use { it.code == 200 } } catch (_: Exception) { false }
        val found = if (ok(BASES[0])) BASES[0] else {
            val win = java.util.concurrent.atomic.AtomicReference<String?>(null); val left = java.util.concurrent.CountDownLatch(BASES.size - 1)
            for (b in BASES.drop(1)) Thread { if (ok(b)) win.compareAndSet(null, b); left.countDown(); if (win.get() != null) while (left.count > 0) left.countDown() }.start()
            left.await(4, TimeUnit.SECONDS); win.get()
        } ?: return false
        base = found
        try { Playback.app.getSharedPreferences("adiyt", Context.MODE_PRIVATE).edit().putString("base", found).apply() } catch (_: Exception) {}
        return true
    }

    private fun req(path: String, method: String, body: String?, auth: Boolean, ctype: String? = null): Request {
        val b = Request.Builder().url(url(path)).header("User-Agent", "adiyt-android")
        if (auth && token.isNotEmpty()) { b.header("Authorization", "Bearer $token"); b.header("X-User", user) }
        when (method) {
            "GET" -> b.get()
            "DELETE" -> b.delete(body?.toRequestBody(JSON))
            else -> b.method(method, (body ?: "").toRequestBody((ctype ?: "application/json").toMediaType()))
        }
        return b.build()
    }

    /** one request, with a switch to another address when the first one cannot be reached */
    suspend fun call(path: String, method: String = "GET", body: String? = null, auth: Boolean = false, ttl: Long = 0): String = withContext(Dispatchers.IO) {
        val key = if (method == "GET" && ttl > 0) (if (auth) "a:" else "p:") + path else null
        if (key != null) synchronized(cache) { cache[key] }?.let { if (it.first > System.currentTimeMillis()) return@withContext it.second }
        var last: Exception? = null
        for (attempt in 0..1) {
            try {
                http.newCall(req(path, method, body, auth)).execute().use { r ->
                    val s = r.body?.string() ?: ""
                    if (r.code >= 400) throw java.io.IOException("${r.code} $path")
                    if (key != null) synchronized(cache) { cache[key] = System.currentTimeMillis() + ttl to s }
                    return@withContext s
                }
            } catch (e: java.net.ConnectException) { last = e; if (attempt == 0) probe() }
            catch (e: java.net.SocketTimeoutException) { last = e; if (attempt == 0) probe() }
            catch (e: java.net.UnknownHostException) { last = e; if (attempt == 0) probe() }
            catch (e: javax.net.ssl.SSLException) { last = e; if (attempt == 0) probe() }
            catch (e: Exception) { throw e }
        }
        throw last ?: java.io.IOException(path)
    }
    suspend fun obj(path: String, auth: Boolean = false, ttl: Long = 0) = JSONObject(call(path, auth = auth, ttl = ttl))
    suspend fun list(path: String, auth: Boolean = false, ttl: Long = 0) = JSONArray(call(path, auth = auth, ttl = ttl))
    fun forget() = synchronized(cache) { cache.clear() }

    // ---------- profile ----------
    /** POST that keeps the server's error message (call() throws it away) */
    suspend fun post(path: String, body: JSONObject, auth: Boolean = false): Pair<Int, JSONObject> = withContext(Dispatchers.IO) {
        fun once() = http.newCall(req(path, "POST", body.toString(), auth)).execute().use { r ->
            r.code to (try { JSONObject(r.body?.string() ?: "") } catch (_: Exception) { JSONObject() })
        }
        try { once() } catch (_: Exception) { if (probe()) try { once() } catch (_: Exception) { 0 to JSONObject() } else 0 to JSONObject() }
    }
    const val PENDING = "pending"
    /** null = signed in; PENDING = waiting for the owner; anything else is the message to show */
    suspend fun signIn(name: String, password: String): String? {
        val body = if (password.isEmpty()) JSONObject().put("name", name) else JSONObject().put("user", name).put("password", password)
        val (code, j) = post(if (password.isEmpty()) "/store/account" else "/store/login", body)
        if (code == 0) return "Can't reach the server. Are you on the home Wi-Fi or Tailscale?"
        if (code == 403 && j.optString("status") == "pending") return PENDING
        if (code == 403 && j.optBoolean("register")) return "No profile with that name. Add a password, or request access below."
        if (code >= 400) return j.optString("error").ifEmpty { "That name or password did not work" }.replaceFirstChar { it.uppercase() }
        token = j.str("token"); user = j.str("user")
        val n = j.optJSONObject("nd")
        if (n != null) { ndU = n.str("u"); ndT = n.str("t"); ndS = n.str("s") } else { ndU = ""; ndT = ""; ndS = "" }
        forget(); pullPrefs(); return null
    }
    suspend fun register(user: String, password: String, name: String, note: String): String? {
        val (code, j) = post("/store/register", JSONObject().put("user", user).put("password", password).put("name", name).put("note", note))
        if (code == 0) return "Can't reach the server. Are you on the home Wi-Fi or Tailscale?"
        return if (code in 200..299) null else j.optString("error").ifEmpty { "Something went wrong" }.replaceFirstChar { it.uppercase() }
    }
    suspend fun regStatus(user: String): String = try { obj("/store/regstatus?user=${enc(user)}").str("status") } catch (_: Exception) { "" }
    /** owner only: everyone who asked for access, waiting ones first */
    suspend fun requests(): JSONArray? = try { list("/store/requests", auth = true) } catch (_: Exception) { null }
    suspend fun decide(user: String, action: String): String? {
        val (code, j) = post("/store/requests/${enc(user)}", JSONObject().put("action", action), auth = true)
        return if (code in 200..299) null else j.optString("error").ifEmpty { "Could not reach the server" }
    }

    // ---------- Navidrome (music) ----------
    suspend fun nd(method: String, vararg p: Pair<String, Any>, ttl: Long = 0): JSONObject {
        try { kotlinx.coroutines.withTimeout(4000) { ndReady.await() } } catch (_: Exception) {}
        val qs = StringBuilder("f=json"); for ((k, v) in p) qs.append('&').append(k).append('=').append(enc(v.toString()))
        val j = JSONObject(call("/nd/rest/$method?$qs${ndq()}", ttl = ttl)).getJSONObject("subsonic-response")
        if (j.str("status") != "ok") throw java.io.IOException(j.optJSONObject("error")?.str("message") ?: method)
        return j
    }
    fun cover(id: String) = "/nd/rest/getCoverArt?id=${enc(id)}${ndq()}"
    fun streamUrl(ndId: String) = url("/nd/rest/stream?id=${enc(ndId)}&" + (if (Prefs.rawAudio) "format=raw" else "format=mp3&maxBitRate=320") + ndq())
    fun song(s: JSONObject) = Item("nd:" + s.str("id"), K.SONG, s.str("title"), s.str("displayArtist", s.str("artist")), cover(s.str("coverArt", s.str("id"))),
        s.optInt("duration"), album = s.str("album"), albumId = s.str("albumId"), artistId = s.str("artistId"), year = s.optInt("year"))
    fun album(a: JSONObject) = Item(a.str("id"), K.ALBUM, a.str("name", a.str("title")), a.str("artist"), cover(a.str("coverArt", a.str("id"))), count = a.optInt("songCount"),
        year = a.optInt("year"), artistId = a.str("artistId"), extra = a.str("genre"))
    fun artist(a: JSONObject) = Item(a.str("id"), K.ARTIST, a.str("name"), if (a.optInt("albumCount") > 0) "${a.optInt("albumCount")} albums" else "", cover(a.str("coverArt", "ar-" + a.str("id"))))
    fun ndPlaylist(p: JSONObject) = Item(p.str("id"), K.PLAYLIST, p.str("name"), "${p.optInt("songCount")} songs", cover(p.str("coverArt", "pl-" + p.str("id"))), count = p.optInt("songCount"))

    suspend fun albums(type: String, size: Int = 20, extra: Array<Pair<String, Any>> = emptyArray()): List<Item> =
        nd("getAlbumList2", "type" to type, "size" to size, *extra, ttl = 60_000).optJSONObject("albumList2")?.arr("album")?.map(::album) ?: emptyList()
    suspend fun playlists(): List<Item> = nd("getPlaylists", ttl = 30_000).optJSONObject("playlists")?.arr("playlist")?.map(::ndPlaylist) ?: emptyList()
    suspend fun randomSongs(n: Int, genre: String? = null): List<Item> {
        val p = ArrayList<Pair<String, Any>>(); p.add("size" to n); if (genre != null) p.add("genre" to genre)
        return nd("getRandomSongs", *p.toTypedArray()).optJSONObject("randomSongs")?.arr("song")?.map(::song) ?: emptyList()
    }
    /** search that forgives spelling: when the exact words find little, each longer word is searched on its own too, and the ranker matches by sound */
    suspend fun searchLoose(q: String): Triple<List<Item>, List<Item>, List<Item>> = coroutineScope {
        val first = search3(q)
        val strong = first.first.count { sounds(it.title, q) }
        if (strong >= 4) return@coroutineScope first
        val words = q.lowercase().split(Regex("\\s+")).filter { it.length >= 3 }.sortedByDescending { it.length }.take(2)
        val more = words.map { w -> async { try { search3(w, 40, 6, 4) } catch (_: Exception) { Triple(emptyList<Item>(), emptyList<Item>(), emptyList<Item>()) } } }.map { it.await() }
        Triple((first.first + more.flatMap { it.first }).distinctBy { it.id }, (first.second + more.flatMap { it.second }).distinctBy { it.id }, (first.third + more.flatMap { it.third }).distinctBy { it.id })
    }
    suspend fun search3(q: String, songs: Int = 30, albums: Int = 12, artists: Int = 8): Triple<List<Item>, List<Item>, List<Item>> {
        val r = nd("search3", "query" to q, "songCount" to songs, "albumCount" to albums, "artistCount" to artists, ttl = 120_000).optJSONObject("searchResult3") ?: JSONObject()
        return Triple(r.arr("song").map(::song), r.arr("album").map(::album), r.arr("artist").map(::artist))
    }
    suspend fun allSongs(offset: Int = 0, n: Int = 500): List<Item> =
        nd("search3", "query" to "", "songCount" to n, "songOffset" to offset, "albumCount" to 0, "artistCount" to 0, ttl = 120_000).optJSONObject("searchResult3")?.arr("song")?.map(::song) ?: emptyList()
    suspend fun albumSongs(id: String): Pair<Item, List<Item>> {
        var a = nd("getAlbum", "id" to id, ttl = 300_000).getJSONObject("album"); var t = 0
        // streamable (Octo) albums fill in on the first ask: ask again briefly instead of showing an empty album
        while (a.arr("song").isEmpty() && t < 4) { kotlinx.coroutines.delay(600L + t * 500L); a = nd("getAlbum", "id" to id).getJSONObject("album"); t++ }
        return album(a) to a.arr("song").map(::song)
    }
    suspend fun artistPage(id: String): Triple<Item, List<Item>, List<Item>> = coroutineScope {
        val a = async { nd("getArtist", "id" to id, ttl = 300_000).getJSONObject("artist") }
        val top = async { try { nd("getTopSongs", "artist" to (a.await().str("name")), "count" to 12, ttl = 600_000).optJSONObject("topSongs")?.arr("song")?.map(::song) ?: emptyList() } catch (_: Exception) { emptyList() } }
        val ar = a.await(); Triple(artist(ar), ar.arr("album").map(::album), top.await())
    }
    class ArtistInfo(val bio: String, val similar: List<Item>)
    suspend fun artistInfo(id: String): ArtistInfo = try {
        val j = nd("getArtistInfo2", "id" to id, "count" to 12, ttl = 600_000).optJSONObject("artistInfo2") ?: JSONObject()
        ArtistInfo(j.str("biography").replace(Regex("<[^>]+>"), "").replace(Regex("\\s*Read more on Last\\.fm\\.?"), "").trim(), j.arr("similarArtist").map(::artist))
    } catch (_: Exception) { ArtistInfo("", emptyList()) }
    /** songs you played most recently (from both the app and the web: both scrobble to the same server) */
    suspend fun listenAgain(): List<Item> = coroutineScope {
        val albums = albums("recent", 10)
        val rows = albums.map { al -> async { try { nd("getAlbum", "id" to al.id, ttl = 120_000).optJSONObject("album")?.arr("song")?.filter { it.str("played").isNotEmpty() } ?: emptyList() } catch (_: Exception) { emptyList<JSONObject>() } } }.flatMap { it.await() }
        rows.sortedByDescending { it.str("played") }.take(24).map(::song)
    }
    // ---------- taste, from the plays log the web UI, the TV and this phone all write to ----------
    suspend fun playsLog(): List<JSONObject> = try { JSONArray(call("/store/kv/plays", auth = true, ttl = 60_000)).objs() } catch (_: Exception) { emptyList() }
    private fun logItem(o: JSONObject) = Item(o.str("id"), K.SONG, o.str("t"), o.str("a"), cover(o.str("id").removePrefix("nd:")), dur = o.optInt("d"))
    /** every play, newest first, with when */
    suspend fun songHistory(n: Int = 400): List<Pair<Item, Long>> = run { val seen = HashSet<String>(); playsLog().filter { it.optInt("v") == 0 }.sortedByDescending { it.optLong("at") }.filter { seen.add(it.str("id")) }.take(n).map { logItem(it) to it.optLong("at") } }
    /** songs you played lately anywhere (library and Octo), newest first, no repeats */
    suspend fun jumpBack(): List<Item> {
        val seen = HashSet<String>()
        return playsLog().filter { it.optInt("v") == 0 && it.str("id").startsWith("nd:") }.sortedByDescending { it.optLong("at") }.filter { seen.add(it.str("id")) }.take(24).map(::logItem)
    }
    /** rows of songs you have not played much but should like, from what you do play */
    /** a few honest lines about your listening, from the shared plays log */
    suspend fun heroInsight(): List<String> {
        val log = playsLog().filter { it.optInt("v") == 0 }
        if (log.isEmpty()) return emptyList()
        val now = System.currentTimeMillis(); val day = 86_400_000L
        val cal = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0) }
        val today = log.count { it.optLong("at") >= cal.timeInMillis }
        val wk = log.filter { it.optLong("at") >= now - 7 * day }
        val topA = wk.map { it.str("a").substringBefore(",").trim() }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount().maxByOrNull { it.value }
        val topS = wk.groupingBy { it.str("t") }.eachCount().maxByOrNull { it.value }
        val out = ArrayList<String>()
        out.add("$today ${if (today == 1) "song" else "songs"} today · ${wk.size} this week")
        if (topA != null && topA.value >= 2) out.add("You've been on ${topA.key} lately — ${topA.value} plays this week")
        if (topS != null && topS.value >= 3) out.add("“${topS.key}” on repeat: ${topS.value}×")
        val hrs = wk.map { java.util.Calendar.getInstance().apply { timeInMillis = it.optLong("at") }.get(java.util.Calendar.HOUR_OF_DAY) }.groupingBy { it / 6 }.eachCount().maxByOrNull { it.value }?.key
        if (hrs != null && wk.size >= 8) out.add("You listen most in the " + listOf("small hours", "morning", "afternoon", "evening")[hrs])
        return out
    }
    suspend fun allSongsRaw(): List<JSONObject> = coroutineScope {
        (0 until 8).map { pg -> async { try { nd("search3", "query" to "", "songCount" to 500, "songOffset" to pg * 500, "albumCount" to 0, "artistCount" to 0, ttl = 300_000).optJSONObject("searchResult3")?.arr("song") ?: emptyList() } catch (_: Exception) { emptyList<JSONObject>() } } }.flatMap { it.await() }.distinctBy { it.str("id") }
    }
    /** what was recommended lately (id -> when), kept on the server so the web, TV and phone keep giving fresh picks instead of the same ones */
    private suspend fun recShown(): MutableMap<String, Long> = try { val o = JSONObject(call("/store/kv/recshown", auth = true)); val m = HashMap<String, Long>(); for (k in o.keys()) m[k] = o.optLong(k); m } catch (_: Exception) { HashMap() }
    private suspend fun recMark(shown: MutableMap<String, Long>, ids: List<String>) {
        val now = System.currentTimeMillis(); ids.forEach { shown[it] = now }
        val o = JSONObject(); shown.entries.filter { now - it.value < 14L * 86400_000 }.sortedByDescending { it.value }.take(800).forEach { o.put(it.key, it.value) }
        try { call("/store/kv/recshown", "PUT", o.toString(), auth = true) } catch (_: Exception) {}
    }
    suspend fun recRows(): List<Pair<String, List<Item>>> = coroutineScope {
        val log = playsLog().filter { it.optInt("v") == 0 && it.str("id").startsWith("nd:") }
        if (log.isEmpty()) return@coroutineScope coldRows()
        val now = System.currentTimeMillis(); val rnd = java.util.Random(now / (4 * 3600_000L) + recNonce * 7919)   // a new roll every few hours, or when you ask
        val played = log.map { it.str("id") }.toHashSet(); val shown = recShown()
        fun art(o: JSONObject) = o.str("a").substringBefore(",").trim().lowercase()
        // taste fades: a play counts half as much every 8 days, so what you listen to now leads, not what you played for a month
        val w = HashMap<String, Double>(); val rep = HashMap<String, JSONObject>()
        for (o in log) { val age = (now - o.optLong("at")) / 86_400_000.0; val id = o.str("id"); w[id] = (w[id] ?: 0.0) + Math.pow(0.5, age / 8.0); rep[id] = o }
        val top = w.entries.sortedByDescending { it.value * (0.7 + 0.6 * rnd.nextDouble()) }.mapNotNull { rep[it.key] }.distinctBy { art(it) }
        val recent = log.sortedByDescending { it.optLong("at") }.distinctBy { it.str("id") }.distinctBy { art(it) }.take(9).shuffled(rnd)
        val t0 = top.firstOrNull(); val t2 = top.drop(2).firstOrNull()
        val liked = Likes.ids.shuffled(rnd).take(2).map { id -> JSONObject().put("id", "nd:$id").put("t", "").put("a", "") }
        val playedArtists = log.map { art(it) }.toHashSet()
        val seeds = listOf(Triple("Picked for you", recent.take(3) + liked.take(1), 14), Triple("Because you keep playing ${t0?.str("t") ?: "these"}", top.take(2), 20), Triple("More like ${t2?.str("a")?.substringBefore(",") ?: "your recent plays"}", top.drop(2).take(3), 16), Triple("Discover something new", (top.take(4) + liked).shuffled(rnd).take(4), 24))
        val rows = seeds.map { (title, ss, n) -> async {
            val l0 = ss.map { o -> async { similar(o.str("id").removePrefix("nd:"), n + 10) } }.flatMap { it.await() }.filter { it.id !in played }.distinctBy { it.id }
            // not what was suggested in the last days, unless that leaves too little
            val fresh = l0.filter { now - (shown[it.id] ?: 0L) > 3L * 86400_000 }; val l = if (fresh.size >= 8) fresh else l0
            val out = ArrayList<Item>(); val groups = ss.indices.map { i -> l.filterIndexed { j, _ -> j % ss.size == i }.shuffled(rnd) }; var k = 0
            while (groups.any { k < it.size }) { for (g in groups) if (k < g.size) out.add(g[k]); k++ }
            // a little of everything: two songs per artist at most, nothing you keep skipping
            val first = { x: Item -> x.sub.split(",", "&").first().trim().lowercase() }
            val per = HashMap<String, Int>(); val capped = out.filter { x -> Taste.penalty(x) < 0.6 }.filter { x -> val k = first(x); val n = per[k] ?: 0; per[k] = n + 1; n < 2 }
            title to (if (title == "Discover something new") capped.filter { x -> first(x) !in playedArtists } else capped).take(24)
        } }.map { it.await() }.let { rs -> val seen = HashSet<String>(); rs.map { (t, l) -> t to l.filter { seen.add(it.id) } } }.filter { it.second.size >= 4 }
        recMark(shown, rows.flatMap { it.second.take(12) }.map { it.id })
        rows.also { recSave(it) }
    }
    @Volatile var albumsFor: List<Item> = emptyList()
    /** a new account's first music picks: the artists from their YouTube Music history (after an import) */
    private suspend fun coldRows(): List<Pair<String, List<Item>>> = coroutineScope {
        val names = try { JSONArray(call("/store/kv/ytmartists", auth = true)).let { a -> (0 until a.length()).map { a.getString(it) } } } catch (_: Exception) { emptyList() }
        if (names.isEmpty()) return@coroutineScope emptyList()
        val rnd = java.util.Random(System.currentTimeMillis() / (4 * 3600_000L) + recNonce * 7919)
        val start = names.take(10).map { n -> async { try { search3(n, 8, 0, 0).first.filter { it.sub.contains(n, true) }.take(3) } catch (_: Exception) { emptyList() } } }.flatMap { it.await() }.distinctBy { it.id }
        if (start.isEmpty()) return@coroutineScope emptyList()
        val more = start.shuffled(rnd).take(5).map { s -> async { similar(s.ndId, 14) } }.flatMap { it.await() }.filter { m -> start.none { it.id == m.id } }.distinctBy { it.id }
        listOf("Picked for you" to start.shuffled(rnd).take(20), "More like what you play" to more.shuffled(rnd).take(24)).filter { it.second.size >= 4 }
    }
    /** real albums (not singles) by artists you like and artists you were just shown, none you already play, none behind "Picked for you" */
    suspend fun recAlbums(rows: List<Pair<String, List<Item>>>): List<Item> = coroutineScope {
        val log = playsLog().filter { it.optInt("v") == 0 }; val now = System.currentTimeMillis(); val rnd = java.util.Random(now / (4 * 3600_000L) + recNonce * 31)
        fun key(s: String) = s.split(",", "&").first().trim().lowercase()
        val aw = HashMap<String, Double>(); for (o in log) { val k = key(o.str("a")); if (k.isNotEmpty()) aw[k] = (aw[k] ?: 0.0) + Math.pow(0.5, (now - o.optLong("at")) / 86_400_000.0 / 14.0) }
        val pickedAlbums = rows.firstOrNull()?.second?.map { it.albumId }?.toHashSet() ?: hashSetOf()
        val playedAlbums = log.mapNotNull { o -> o.optString("al").takeIf { it.isNotEmpty() }?.lowercase() }.toHashSet()
        val cands = rows.flatMap { it.second }.filter { it.artistId.isNotEmpty() }.distinctBy { it.artistId }
        val liked = cands.sortedByDescending { (aw[key(it.sub)] ?: 0.0) * (0.75 + 0.5 * rnd.nextDouble()) }.take(6)
        val fresh = cands.filter { key(it.sub) !in aw }.shuffled(rnd).take(4)
        val pages = (liked + fresh).distinctBy { it.artistId }.map { s -> async { try { s to artistPage(s.artistId).second } catch (_: Exception) { s to emptyList<Item>() } } }.map { it.await() }
        val per = HashMap<String, Int>()
        pages.flatMap { (s, al) -> al.filter { it.count >= 7 && it.id !in pickedAlbums && it.title.lowercase() !in playedAlbums && Taste.penalty(s) < 0.6 }.shuffled(rnd).take(2) }
            .filter { a -> val k = key(a.sub); val n = per[k] ?: 0; per[k] = n + 1; n < 2 }.distinctBy { it.id }.shuffled(rnd).take(14).also { albumsFor = it }
    }
    private fun recSave(rows: List<Pair<String, List<Item>>>) {
        try {
            val j = JSONArray(); rows.forEach { (t, l) -> j.put(JSONObject().put("t", t).put("l", JSONArray().also { arr -> l.forEach { i -> arr.put(JSONObject().put("id", i.id).put("ti", i.title).put("s", i.sub).put("im", i.img).put("d", i.dur).put("al", i.album).put("ai", i.albumId).put("ar", i.artistId)) } })) }
            Playback.app.getSharedPreferences("adiyt-cache", android.content.Context.MODE_PRIVATE).edit().putString("recs", j.toString()).apply()
        } catch (_: Exception) {}
    }
    /** last computed rows, shown instantly while fresh ones load */
    fun recCached(): List<Pair<String, List<Item>>> = try {
        val j = JSONArray(Playback.app.getSharedPreferences("adiyt-cache", android.content.Context.MODE_PRIVATE).getString("recs", "[]"))
        (0 until j.length()).map { j.getJSONObject(it) }.map { o -> val l = o.getJSONArray("l"); o.getString("t") to (0 until l.length()).map { l.getJSONObject(it) }.map { x -> Item(x.str("id"), K.SONG, x.str("ti"), x.str("s"), x.str("im"), dur = x.optInt("d"), album = x.str("al"), albumId = x.str("ai"), artistId = x.str("ar")) } }
    } catch (_: Exception) { emptyList() }
    /** what plays after a song ends: songs like it, mixed with songs like your recent plays, none you just heard */
    suspend fun radioBatch(seed: Item, exclude: Set<String>): List<Item> = coroutineScope {
        val a = async { similar(seed.ndId, 40) }
        val recent = playsLog().filter { it.optInt("v") == 0 && it.str("id").startsWith("nd:") }.sortedByDescending { it.optLong("at") }.distinctBy { it.str("id") }.take(3)
        val b = recent.filter { it.str("id") != seed.id }.map { o -> async { similar(o.str("id").removePrefix("nd:"), 12) } }
        val sa = a.await(); val sb = b.flatMap { it.await() }
        val heard = exclude + playsLog().sortedByDescending { it.optLong("at") }.take(60).map { it.str("id") }
        val out = ArrayList<Item>(); var i = 0; var j = 0
        while (i < sa.size || j < sb.size) { repeat(2) { if (i < sa.size) out.add(sa[i++]) }; if (j < sb.size) out.add(sb[j++]) }
        out.filter { it.id !in heard }.distinctBy { it.id }.ifEmpty { randomSongs(25).filter { it.id !in exclude } }
    }
    suspend fun songInfo(id: String): org.json.JSONObject? = try { nd("getSong", "id" to id, ttl = 300_000).optJSONObject("song") } catch (_: Exception) { null }
    suspend fun albumNotes(id: String): String = try { nd("getAlbumInfo2", "id" to id, ttl = 600_000).optJSONObject("albumInfo")?.str("notes")?.replace(Regex("<[^>]+>"), "")?.replace(Regex("\\s*Read more on Last\\.fm\\.?"), "")?.trim() ?: "" } catch (_: Exception) { "" }
    suspend fun artistBio(id: String): String = try { nd("getArtistInfo2", "id" to id, ttl = 600_000).optJSONObject("artistInfo2")?.str("biography")?.replace(Regex("<[^>]+>"), "")?.trim() ?: "" } catch (_: Exception) { "" }
    suspend fun playlistSongs(id: String): Pair<Item, List<Item>> {
        val p = nd("getPlaylist", "id" to id).getJSONObject("playlist"); Covers.comments[id] = p.str("comment"); return ndPlaylist(p) to p.arr("entry").map(::song)
    }
    suspend fun genres(): List<Pair<String, Int>> = nd("getGenres", ttl = 300_000).optJSONObject("genres")?.arr("genre")?.map { it.str("value") to it.optInt("songCount") }?.sortedByDescending { it.second } ?: emptyList()
    suspend fun songsByGenre(g: String, n: Int = 100): List<Item> = nd("getSongsByGenre", "genre" to g, "count" to n, ttl = 120_000).optJSONObject("songsByGenre")?.arr("song")?.map(::song) ?: emptyList()
    /** songs that fit a playlist (or, when it's empty, what you've been playing lately), without the ones already in it */
    suspend fun addSuggestions(have: List<Item>): List<Item> = coroutineScope {
        val seeds = (if (have.isNotEmpty()) have.shuffled().take(4) else jumpBack().take(4))
        val have2 = have.map { it.id }.toHashSet()
        val l = seeds.map { s -> async { similar(s.ndId, 15) } }.flatMap { it.await() }.filter { it.id !in have2 }.distinctBy { it.id }.shuffled()
        l.ifEmpty { randomSongs(20).filter { it.id !in have2 } }.take(40)
    }
    fun isRadio(i: Item) = Regex("(?i)\\bradio\\b").containsMatchIn(i.title)
    suspend fun artists(): List<Item> = nd("getArtists", ttl = 300_000).optJSONObject("artists")?.arr("index")?.flatMap { it.arr("artist") }?.map(::artist) ?: emptyList()
    suspend fun similar(id: String, n: Int = 25): List<Item> = try { nd("getSimilarSongs2", "id" to id, "count" to n, ttl = 300_000).optJSONObject("similarSongs2")?.arr("song")?.map(::song) ?: emptyList() } catch (_: Exception) { emptyList() }
    suspend fun starred(): List<Item> = nd("getStarred2", ttl = 20_000).optJSONObject("starred2")?.arr("song")?.map(::song) ?: emptyList()
    suspend fun star(id: String, on: Boolean) { nd(if (on) "star" else "unstar", "id" to id) }
    suspend fun scrobble(id: String) { try { nd("scrobble", "id" to id, "submission" to "true") } catch (_: Exception) {} }
    suspend fun createPlaylist(name: String, songs: List<String> = emptyList()): String? = try {
        val ps = ArrayList<Pair<String, Any>>(); ps.add("name" to name); songs.forEach { ps.add("songId" to it) }
        nd("createPlaylist", *ps.toTypedArray()).optJSONObject("playlist")?.str("id")
    } catch (_: Exception) { null }
    suspend fun createYtPlaylist(title: String, vid: String? = null): String? = try {
        val id = JSONObject(call("/api/v1/auth/playlists", "POST", JSONObject().put("title", title).put("privacy", "private").toString(), auth = true)).str("playlistId"); forget()
        if (vid != null && id.isNotEmpty()) addToYtPlaylist(id, vid); id
    } catch (_: Exception) { null }
    suspend fun addToPlaylist(pl: String, song: String) { nd("updatePlaylist", "playlistId" to pl, "songIdToAdd" to song) }
    suspend fun deletePlaylist(pl: String) { nd("deletePlaylist", "id" to pl) }
    suspend fun lyrics(it: Item): List<Pair<Long, String>>? {
        // timed lyrics from the music server first, then LRCLIB
        try {
            val j = nd("getLyricsBySongId", "id" to it.ndId).optJSONObject("lyricsList")?.arr("structuredLyrics") ?: emptyList()
            val s = j.firstOrNull { x -> x.optBoolean("synced") } ?: j.firstOrNull()
            if (s != null) {
                val lines = s.arr("line").map { l -> (if (s.optBoolean("synced")) l.optLong("start") else -1L) to l.str("value") }
                if (lines.size > 3) return lines
            }
        } catch (_: Exception) {}
        return try {
            val x = JSONObject(call("/lrclib/api/get?track_name=${enc(it.title)}&artist_name=${enc(it.sub)}&duration=${it.dur}", ttl = 600_000))
            val lrc = x.str("syncedLyrics")
            if (lrc.isNotEmpty()) parseLrc(lrc) else x.str("plainLyrics").takeIf { p -> p.isNotEmpty() }?.lines()?.map { l -> -1L to l }
        } catch (_: Exception) { null }
    }
    private fun parseLrc(s: String): List<Pair<Long, String>> {
        val out = ArrayList<Pair<Long, String>>(); val rx = Regex("""\[(\d+):(\d+(?:\.\d+)?)]""")
        for (line in s.lines()) {
            val ms = rx.findAll(line).toList(); if (ms.isEmpty()) continue
            val text = line.replace(rx, "").trim()
            for (m in ms) out.add(((m.groupValues[1].toLong() * 60 + (m.groupValues[2].toDouble())) * 1000).toLong() to text)
        }
        return out.sortedBy { it.first }
    }

    // ---------- Invidious (video) ----------
    fun thumb(id: String) = "/vi/$id/mqdefault.jpg"
    fun video(v: JSONObject): Item? {
        val id = v.str("videoId"); if (id.isEmpty()) return null
        val views = if (v.has("viewCount")) compact(v.optLong("viewCount")) + " views" else ""
        val when_ = v.str("publishedText")
        val dur = v.optInt("lengthSeconds")
        return Item(id, K.VIDEO, v.str("title"), v.str("author"), thumb(id), dur, extra = listOf(views, when_).filter { it.isNotEmpty() }.joinToString(" · "),
            artistId = v.str("authorId"), live = v.optBoolean("liveNow"), short = dur in 1..75)
    }
    fun playlistItem(p: JSONObject) = Item(p.str("playlistId"), K.PLAYLIST, p.str("title"), p.str("author"), (p.arr("videos").firstOrNull()?.str("videoId")?.let { thumb(it) } ?: p.str("playlistThumbnail")), extra = "yt", count = p.optInt("videoCount"))
    fun channelItem(c: JSONObject): Item {
        var th = c.arr("authorThumbnails").lastOrNull()?.str("url") ?: ""
        if (th.startsWith("//")) th = "https:$th"
        return Item(c.str("authorId"), K.CHANNEL, c.str("author"), (c.optString("subCount").toLongOrNull()?.takeIf { it > 0 }?.let { compact(it) + " subscribers" } ?: c.str("subCountText")), th)
    }
    fun compact(n: Long): String = when { n >= 1_000_000_000 -> "%.1fB".format(n / 1e9); n >= 1_000_000 -> "%.1fM".format(n / 1e6); n >= 10_000 -> "${n / 1000}K"; n >= 1000 -> "%.1fK".format(n / 1e3); else -> n.toString() }.replace(".0", "")

    private fun vids(a: JSONArray) = a.objs().mapNotNull { if (it.str("type", "video") == "video") video(it) else null }
    suspend fun popular(): List<Item> = vids(list("/api/v1/popular", ttl = 300_000))
    suspend fun trending(type: String = ""): List<Item> = vids(list("/api/v1/trending?region=IN" + if (type.isNotEmpty()) "&type=$type" else "", ttl = 300_000))
    suspend fun searchV(q: String, extra: String = ""): List<Item> = try { vids(list("/api/v1/search?q=${enc(q)}&type=video&region=IN$extra", ttl = 300_000)) } catch (_: Exception) { emptyList() }
    suspend fun trendingMusic(): List<Item> = coroutineScope {
        val a = async { searchV("new songs this week", "&date=week&sort_by=view_count") }; val b = async { searchV("latest hindi song", "&date=week&sort_by=view_count") }; val c = async { searchV("latest punjabi song", "&date=week&sort_by=view_count") }
        val l = listOf(a.await(), b.await(), c.await()); val out = ArrayList<Item>(); var i = 0
        while (out.size < 60 && l.any { i < it.size }) { for (x in l) if (i < x.size) out.add(x[i]); i++ }
        out.filter { !it.live && (it.dur == 0 || it.dur in 90..720) }.distinctBy { it.id }
    }
    suspend fun feed(): List<Item> = obj("/api/v1/auth/feed?max_results=150", auth = true, ttl = 60_000).let { j -> ((j.optJSONArray("notifications") ?: JSONArray()).objs() + (j.optJSONArray("videos") ?: JSONArray()).objs()).mapNotNull(::video).distinctBy { it.id } }
    suspend fun channelAvatar(id: String): String = try { val a = channel(id).optJSONArray("authorThumbnails"); if (a == null || a.length() == 0) "" else a.getJSONObject(minOf(2, a.length() - 1)).str("url").let { if (it.startsWith("//")) "https:$it" else if (it.startsWith("/")) url(it) else it } } catch (_: Exception) { "" }
    suspend fun subs(): List<Item> = list("/api/v1/auth/subscriptions", auth = true, ttl = 120_000).objs().map { Item(it.str("authorId"), K.CHANNEL, it.str("author")) }
    suspend fun subscribe(id: String, on: Boolean) { call("/api/v1/auth/subscriptions/$id", if (on) "POST" else "DELETE", "", auth = true); forget() }
    @Volatile var watchedIds: Set<String> = emptySet()
    suspend fun history(): List<String> = list("/api/v1/auth/history", auth = true, ttl = 30_000).let { a -> (0 until a.length()).map { a.getString(it) } }.also { watchedIds = it.toHashSet() }
    class Brain(val forYou: List<Item>, val byGenre: Map<String, List<Item>>, val authors: List<Pair<String, String>>, val genres: List<String>, val seen: Set<String>)
    private var brainAt = 0L; private var brainV: Brain? = null
    /** the web "brain": related videos of what you watched lately, ranked by recurrence; music is left to the music side */
    suspend fun brain(): Brain = coroutineScope {
        brainV?.let { if (System.currentTimeMillis() - brainAt < 600_000) return@coroutineScope it }
        val hist = try { history().take(24) } catch (_: Exception) { emptyList() }
        val seeds = hist.map { id -> async { try { videoInfo(id) } catch (_: Exception) { null } } }.mapNotNull { it.await() }.filter { it.str("genre") != "Music" }
        val seen = hist.toSet(); val score = HashMap<String, Pair<Item, Double>>(); val authors = LinkedHashMap<String, Pair<String, Int>>()
        seeds.forEach { s -> val a = s.str("authorId"); authors[a] = s.str("author") to ((authors[a]?.second ?: 0) + 1) }
        val byG = HashMap<String, MutableList<Item>>(); val gcount = HashMap<String, Int>()
        seeds.forEachIndexed { rank, s -> val g = s.str("genre").ifEmpty { "Other" }; gcount[g] = (gcount[g] ?: 0) + 1
            s.arr("recommendedVideos").forEachIndexed { i, r ->
                val v = video(r) ?: return@forEachIndexed
                if (v.id in seen || v.short || r.optInt("lengthSeconds") in 1..60) return@forEachIndexed
                val sc = 1.0 / (1 + i * 0.15) * (1.0 / (1 + rank * 0.08)) + (if (r.str("authorId") in authors) 0.3 else 0.0)
                score[v.id] = v to ((score[v.id]?.second ?: 0.0) + sc); byG.getOrPut(g) { ArrayList() }.add(v) } }
        val b = Brain(score.values.sortedByDescending { it.second }.map { it.first }, byG.mapValues { e -> e.value.distinctBy { it.id } },
            authors.entries.sortedByDescending { it.value.second }.take(8).map { it.key to it.value.first }, gcount.entries.filter { it.key != "Other" }.sortedByDescending { it.value }.map { it.key }, seen)
        brainV = b; brainAt = System.currentTimeMillis(); b
    }
    @Volatile var coldStart = false
    /** a brand-new account has nothing to go on yet: what's trending in India across a few kinds of video, no live streams or Shorts */
    suspend fun starter(): List<Item> = coroutineScope {
        val parts = listOf("", "music", "gaming", "movies").map { t -> async { try { trending(t) } catch (_: Exception) { emptyList() } } }.map { it.await().shuffled(java.util.Random(vNonce)) }
        val out = ArrayList<Item>(); var i = 0
        while (out.size < 80 && parts.any { i < it.size }) { for (p in parts) if (i < p.size) out.add(p[i]); i++ }
        out.filter { it.dur in 61..(70 * 60) && !it.short && Block.ok(it) }.distinctBy { it.id }.also { coldStart = it.isNotEmpty() }
    }
    suspend fun forYou(): List<Item> = coroutineScope {
        val b = brain()
        val fresh = try { feed().filter { it.id !in b.seen && !it.short }.take(12) } catch (_: Exception) { emptyList() }
        val own = b.forYou
        val wl = try { videoRecs(b.seen) } catch (_: Exception) { emptyList() }
        if (wl.isNotEmpty()) { val out = ArrayList<Item>(); var i = 0; var o = 0; var f = 0
            while (out.size < 100 && (i < wl.size || o < own.size)) { repeat(3) { if (i < wl.size) out.add(wl[i++]) }; if (o < own.size) out.add(own[o++]); if (f < fresh.size && out.size % 9 == 4) out.add(fresh[f++]) }
            if (Prefs.hideShorts) loadShortIds()
            return@coroutineScope out.filter { (it.id !in b.seen || it in fresh) && it.dur <= 70 * 60 && Block.ok(it) && !(Prefs.hideShorts && it.isShortish) }.distinctBy { it.id } }
        (own.take(48).chunked(4).flatMapIndexed { i, c -> c + fresh.drop(i).take(1) } + own.drop(48)).filter { it.dur <= 70 * 60 && Block.ok(it) }.distinctBy { it.id }
    }
    /** what to watch next: related videos of what you watched lately, scored by how many of your recent watches point at them,
     *  how much you like that channel and how fresh they are; at most two per channel near the top; never the same few twice */
    suspend fun videoRecs(seen: Set<String>): List<Item> = coroutineScope {
        val now = System.currentTimeMillis(); val rnd = java.util.Random(now / 14_400_000L + vNonce * 7919)
        val ws = HashMap<String, Double>(); val watched = HashSet<String>(); val chW = HashMap<String, Double>()
        val log0 = playsLog().filter { it.optInt("v") == 1 }.sortedByDescending { it.optLong("at") }.take(150); log0.forEach { o ->
            val id = o.str("id"); if (id.isEmpty()) return@forEach; val w = Math.pow(0.5, (now - o.optLong("at")) / 86_400_000.0 / 5.0)
            ws[id] = (ws[id] ?: 0.0) + w; watched.add(id); val a = o.str("a").lowercase(); if (a.isNotEmpty()) chW[a] = (chW[a] ?: 0.0) + w }
        try { history().take(25).forEachIndexed { i, id -> watched.add(id); ws[id] = (ws[id] ?: 0.0) + 0.6 / (1 + i * 0.25) } } catch (_: Exception) {}
        val seeds = ws.entries.sortedByDescending { it.value * (0.8 + 0.4 * rnd.nextDouble()) }.take(9)
        if (seeds.isEmpty()) return@coroutineScope emptyList<Item>()
        val shown = try { JSONObject(call("/store/kv/vrecshown", auth = true)) } catch (_: Exception) { JSONObject() }
        val lists = seeds.map { (id, w) -> async { w to try { obj("/api/v1/videos/$id", ttl = 600_000).arr("recommendedVideos").mapNotNull(::video).filter { !it.isShortish } } catch (_: Exception) { emptyList<Item>() } } }.map { it.await() }
        val score = HashMap<String, Double>(); val byId = LinkedHashMap<String, Item>()
        for ((w, l) in lists) l.forEachIndexed { i, x -> byId.putIfAbsent(x.id, x); score[x.id] = (score[x.id] ?: 0.0) + w / (1 + i * 0.12) }
        val top = (score.values.maxOrNull() ?: 1.0).coerceAtLeast(0.0001); val chTop = (chW.values.maxOrNull() ?: 1.0).coerceAtLeast(0.0001)
        fun fresh(x: Item): Double { val e = x.extra.lowercase(); return when { "minute" in e || "hour" in e -> 0.5; "day" in e -> 0.4; "week" in e -> 0.22; "month" in e -> 0.05; "year" in e -> -0.2; else -> 0.0 } }
        val ranked = byId.values.filter { it.id !in seen && it.id !in watched }.map { x ->
            x to (score[x.id]!! / top + 0.45 * ((chW[x.sub.lowercase()] ?: 0.0) / chTop) + fresh(x) - (if (now - shown.optLong(x.id, 0) < 3 * 86_400_000L) 0.55 else 0.0) + 0.12 * rnd.nextDouble()) }
            .sortedByDescending { it.second }.map { it.first }
        val perCh = HashMap<String, Int>(); val head = ArrayList<Item>(); val tail = ArrayList<Item>()
        for (x in ranked) { val k = x.artistId.ifEmpty { x.sub }; val n = perCh[k] ?: 0; if (head.size < 40 && n < 2) { head.add(x); perCh[k] = n + 1 } else tail.add(x) }
        val res = (head + tail).take(70)
        // shelves for the For you page: one "because you watched", and channels new to you
        val titled = log0.associate { o -> o.str("id") to o.str("t") }
        because = seeds.zip(lists).firstOrNull { (sd, l) -> titled[sd.key].orEmpty().isNotEmpty() && l.second.size >= 4 }?.let { (sd, l) -> titled[sd.key]!!.take(48) to l.second.filter { x -> x.id !in watched && x.id !in seen }.take(14) }
        val known = chW.keys; val subIds = try { subs().map { it.id }.toHashSet() } catch (_: Exception) { hashSetOf() }
        // with their pictures (each channel's avatar, cached for a day)
        newChannels = ranked.filter { x -> x.artistId.isNotEmpty() && x.artistId !in subIds && x.sub.lowercase() !in known }.distinctBy { it.artistId }.take(12).map { x -> async {
            val img = try { var t = obj("/api/v1/channels/${x.artistId}?fields=authorThumbnails", ttl = 86_400_000).arr("authorThumbnails").lastOrNull()?.str("url") ?: ""; if (t.startsWith("//")) t = "https:$t"; t } catch (_: Exception) { "" }
            Item(x.artistId, K.CHANNEL, x.sub, "for you", img) } }.map { it.await() }
        try { res.take(16).forEach { shown.put(it.id, now) }; val keys = shown.keys().asSequence().toList(); if (keys.size > 500) keys.sortedBy { shown.optLong(it) }.take(keys.size - 500).forEach { shown.remove(it) }; call("/store/kv/vrecshown", "PUT", shown.toString(), auth = true) } catch (_: Exception) {}
        res
    }
    /** artists for radio, from what you actually played lately (decayed by a week, re-rolled every 4 hours) */
    suspend fun radioArtists(n: Int = 12): List<Item> = coroutineScope {
        val now = System.currentTimeMillis(); val rnd = java.util.Random(now / 14_400_000L); val w = HashMap<String, Double>()
        playsLog().filter { it.optInt("v") == 0 }.forEach { o -> val a = o.str("a").split(",").first().trim(); if (a.isNotEmpty()) w[a] = (w[a] ?: 0.0) + Math.pow(0.5, (now - o.optLong("at")) / 86_400_000.0 / 7.0) }
        val names = w.entries.sortedByDescending { it.value * (0.75 + 0.5 * rnd.nextDouble()) }.take(n).map { it.key }
        names.map { nm -> async { try { nd("search3", "query" to nm, "artistCount" to 3, "songCount" to 0, "albumCount" to 0, ttl = 3_600_000).optJSONObject("searchResult3")?.arr("artist")?.firstOrNull { it.str("name").equals(nm, true) }?.let { j -> artist(j).copy(sub = j.str("name"), artistId = j.str("id")) } } catch (_: Exception) { null } } }.mapNotNull { it.await() }
    }
    /** genres you played lately, for genre radio */
    suspend fun radioGenres(n: Int = 6): List<String> {
        val now = System.currentTimeMillis(); val rnd = java.util.Random(now / 14_400_000L + 7); val w = HashMap<String, Double>()
        playsLog().filter { it.optInt("v") == 0 }.forEach { o -> val g = o.str("g").split(",", ";", "/").first().trim(); if (g.isNotEmpty()) w[g] = (w[g] ?: 0.0) + Math.pow(0.5, (now - o.optLong("at")) / 86_400_000.0 / 10.0) }
        return w.entries.sortedByDescending { it.value * (0.75 + 0.5 * rnd.nextDouble()) }.take(n).map { it.key }
    }
    var recAt = 0L
    /** ask the server to fetch streamed songs ahead (2 at a time, each once per session), so they start at once when played */
    private val warmed = java.util.Collections.synchronizedSet(HashSet<String>()); private val warmGate = kotlinx.coroutines.sync.Semaphore(2)
    fun warm(items: List<Item>) { for (n in items) if (n.kind == K.SONG && n.isNd && warmed.add(n.id)) Playback.scope.launch(Dispatchers.IO) { warmGate.acquire(); try {
        http.newBuilder().callTimeout(90, TimeUnit.SECONDS).build().newCall(okhttp3.Request.Builder().url(streamUrl(n.ndId)).header("Range", "bytes=0-1").build()).execute().close() } catch (_: Exception) {} finally { warmGate.release() } } }
    @Volatile var because: Pair<String, List<Item>>? = null; @Volatile var newChannels: List<Item> = emptyList()
    /** ids of Shorts your subscriptions posted: the feed can't tell a Short from a video by itself */
    @Volatile var shortIds: Set<String> = emptySet(); private var shortAt = 0L
    suspend fun loadShortIds(): Set<String> = coroutineScope {
        if (shortIds.isNotEmpty() && System.currentTimeMillis() - shortAt < 6 * 3_600_000L) return@coroutineScope shortIds
        val chans = try { subs().take(45) } catch (_: Exception) { emptyList() }
        val s = chans.map { c -> async { try { channelTab(c.id, "shorts").first.map { it.id } } catch (_: Exception) { emptyList<String>() } } }.flatMap { it.await() }.toHashSet()
        if (s.isNotEmpty()) { shortIds = s; shortAt = System.currentTimeMillis() }
        shortIds
    }
    private val phCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    fun placeholderKnown(u: String): Boolean? = phCache[u]
    /** true when an artist picture is really Octo's stand-in (the octopus) or missing */
    suspend fun isPlaceholder(u: String): Boolean { if (u.isEmpty()) return true; phCache[u]?.let { return it }
        val r = withContext(Dispatchers.IO) { try { http.newCall(okhttp3.Request.Builder().url(url(u)).build()).execute().use { rs -> val b = rs.body?.bytes() ?: ByteArray(0); val ct = rs.header("Content-Type") ?: ""
            !rs.isSuccessful || !ct.startsWith("image") || b.size < 600 || b.size == 11824 || java.security.MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }.startsWith("fb309757") } } catch (_: Exception) { false } }
        phCache[u] = r; return r }
    fun brainSeen(): Set<String> = brainV?.seen ?: emptySet()
    suspend fun newFromChannels(): List<Item> = coroutineScope {
        val b = brain()
        val l = b.authors.take(8).map { (id, _) -> async { try { channelTab(id, "videos").first.take(5).filter { it.id !in b.seen && !it.short } } catch (_: Exception) { emptyList<Item>() } } }.map { it.await() }
        val out = ArrayList<Item>(); var i = 0; while (l.any { i < it.size }) { for (x in l) if (i < x.size) out.add(x[i]); i++ }
        out.distinctBy { it.id }
    }
    suspend fun markWatched(id: String) { try { call("/api/v1/auth/history/$id", "POST", "", auth = true) } catch (_: Exception) {} }
    suspend fun myPlaylists(): List<Item> = list("/api/v1/auth/playlists", auth = true, ttl = 60_000).objs().map(::playlistItem)
    suspend fun ytPlaylist(id: String): Pair<Item, List<Item>> {
        val j = obj("/api/v1/playlists/$id", auth = true, ttl = 60_000); return playlistItem(j) to j.arr("videos").mapNotNull(::video)
    }
    suspend fun addToYtPlaylist(pl: String, vid: String) { call("/api/v1/auth/playlists/$pl/videos", "POST", JSONObject().put("videoId", vid).toString(), auth = true); forget() }
    suspend fun searchVideos(q: String, page: Int = 1): List<Item> = vids(list("/api/v1/search?q=${enc(q)}&type=video&page=$page", ttl = 120_000))
    suspend fun searchChannels(q: String): List<Item> = list("/api/v1/search?q=${enc(q)}&type=channel", ttl = 120_000).objs().filter { it.str("type") == "channel" }.map(::channelItem)
    suspend fun searchPlaylists(q: String): List<Item> = list("/api/v1/search?q=${enc(q)}&type=playlist", ttl = 120_000).objs().filter { it.str("type") == "playlist" }.map(::playlistItem)
    suspend fun suggestions(q: String): List<String> = try { obj("/api/v1/search/suggestions?q=${enc(q)}", ttl = 60_000).optJSONArray("suggestions")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList() } catch (_: Exception) { emptyList() }
    suspend fun channel(id: String): JSONObject = obj("/api/v1/channels/$id", ttl = 300_000)
    suspend fun channelTab(id: String, tab: String, cont: String? = null, sort: String = ""): Pair<List<Item>, String?> {
        val qs = listOfNotNull(cont?.let { "continuation=${enc(it)}" }, sort.takeIf { it.isNotEmpty() }?.let { "sort_by=$it" }).joinToString("&")
        val j = obj("/api/v1/channels/$id/$tab" + if (qs.isNotEmpty()) "?$qs" else "", ttl = 300_000)
        val items = when (tab) { "playlists" -> j.arr("playlists").map(::playlistItem); else -> j.arr("videos").mapNotNull(::video) }
        return items to j.str("continuation").takeIf { it.isNotEmpty() }
    }
    suspend fun channelSearch(id: String, q: String): List<Item> = list("/api/v1/channels/$id/search?q=${enc(q)}", ttl = 120_000).objs().filter { it.str("type") == "video" }.mapNotNull(::video)
    suspend fun similarChannels(id: String): List<Item> = coroutineScope {
        val latest = (obj("/api/v1/channels/$id", ttl = 300_000).arr("latestVideos")).take(4)
        val infos = latest.map { async { try { videoInfo(it.str("videoId")) } catch (_: Exception) { null } } }.mapNotNull { it.await() }
        val cnt = LinkedHashMap<String, Pair<String, Int>>()
        for (v in infos) for (r in v.arr("recommendedVideos")) { val a = r.str("authorId"); if (a.isNotEmpty() && a != id) cnt[a] = r.str("author") to ((cnt[a]?.second ?: 0) + 1) }
        cnt.entries.sortedByDescending { it.value.second }.take(18).map { Item(it.key, K.CHANNEL, it.value.first) }
    }
    suspend fun shorts(): List<Item> = coroutineScope {
        val chans = try { subs().take(14) } catch (_: Exception) { emptyList() }
        chans.map { c -> async { try { channelTab(c.id, "shorts").first.take(6) } catch (_: Exception) { emptyList<Item>() } } }.flatMap { it.await() }.shuffled()
    }
    suspend fun comments(id: String, cont: String? = null): Triple<List<JSONObject>, String?, Int> {
        val j = obj("/api/v1/comments/$id" + if (cont != null) "?continuation=${enc(cont)}" else "", ttl = 120_000)
        return Triple(j.arr("comments"), j.str("continuation").takeIf { it.isNotEmpty() }, j.optInt("commentCount"))
    }
    suspend fun videoInfo(id: String): JSONObject = obj("/api/v1/videos/$id?local=true", ttl = 600_000)
    suspend fun mix(id: String): List<Item> = try { obj("/api/v1/mixes/RD$id", ttl = 300_000).arr("videos").mapNotNull(::video) } catch (_: Exception) { emptyList() }
}

/** one key per real song, so the same track from several sources shows once */
fun songKey(it: Item): String = it.title.lowercase().replace(Regex("\\(.*?\\)|\\[.*?\\]|\\s(feat|ft)\\.?\\s.*"), "").replace(Regex("[^\\p{L}\\p{N}]"), "") + "|" + (it.dur + 2) / 5

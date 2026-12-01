package adi.yt

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject

/** "Saved for later": the same list the web app keeps (/store/kv/saves), so both show the same songs */
object Saves {
    var list by mutableStateOf<List<Item>>(emptyList())
    private var raw = JSONArray()
    suspend fun refresh() {
        try {
            raw = JSONArray(Api.call("/store/kv/saves", auth = true))
            list = (0 until raw.length()).mapNotNull { raw.optJSONObject(it) }.filter { it.optBoolean("nd") || it.str("videoId").startsWith("nd:") }.map {
                val id = it.str("ndId").ifEmpty { it.str("videoId").removePrefix("nd:") }
                Item("nd:$id", K.SONG, it.str("title"), it.str("author"), Api.cover(it.str("coverArt", id)), dur = it.optInt("lengthSeconds"), albumId = it.str("albumId"), album = it.str("album"), artistId = it.str("artistId"))
            }
        } catch (_: Exception) {}
    }
    fun has(it: Item) = list.any { s -> s.id == it.id }
    suspend fun toggle(it: Item): Boolean {
        refresh()
        val on = !has(it)
        val out = JSONArray()
        if (on) out.put(JSONObject().put("videoId", it.id).put("title", it.title).put("author", it.sub).put("lengthSeconds", it.dur).put("nd", true).put("ndId", it.ndId).put("album", it.album).put("albumId", it.albumId).put("artistId", it.artistId).put("coverArt", it.ndId).put("savedAt", System.currentTimeMillis()))
        for (i in 0 until raw.length()) { val o = raw.optJSONObject(i) ?: continue; val id = o.str("ndId").ifEmpty { o.str("videoId").removePrefix("nd:") }; if (id != it.ndId) out.put(o) }
        try { Api.call("/store/kv/saves", "PUT", out.toString(), auth = true); raw = out; refresh() } catch (_: Exception) { Nav.say("Couldn't save that") }
        return on
    }
}

object Export {
    fun asText(songs: List<Item>) = songs.joinToString("\n") { "${it.title} – ${it.sub}" }
    fun asCsv(songs: List<Item>): String {
        fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        return "Track Name,Artist Name,Album,Duration (s)\n" + songs.joinToString("\n") { listOf(it.title, it.sub, it.album, it.dur.toString()).joinToString(",") { x -> q(x) } }
    }
    fun share(text: String, subject: String) {
        val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text).putExtra(android.content.Intent.EXTRA_SUBJECT, subject)
        Playback.app.startActivity(android.content.Intent.createChooser(i, "Share").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    fun copy(text: String) { (Playback.app.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("playlist", text)) }
}

data class Track(val title: String, val artist: String, val len: Int)

/** reads a Spotify / Apple Music / YouTube (Music) playlist or album link the same way the web app does */
object Importer {
    private fun deep(o: Any?, f: (JSONObject) -> Boolean, acc: MutableList<JSONObject> = ArrayList()): MutableList<JSONObject> {
        when (o) { is JSONArray -> for (i in 0 until o.length()) deep(o.opt(i), f, acc); is JSONObject -> { if (f(o)) acc.add(o); for (k in o.keys()) deep(o.opt(k), f, acc) } }
        return acc
    }
    private fun between(html: String, open: String): String? {
        val a = html.indexOf(open).takeIf { it >= 0 } ?: return null
        val s = html.indexOf('>', a) + 1; val e = html.indexOf("</script>", s)
        return if (e > s) html.substring(s, e) else null
    }
    suspend fun lookup(u: String): Pair<String, List<Track>> {
        if (u.contains("spotify.com")) {
            val m = Regex("(playlist|album)/([A-Za-z0-9]+)").find(u) ?: throw Exception("not a Spotify playlist or album link")
            val html = Api.call("/spembed/embed/${m.groupValues[1]}/${m.groupValues[2]}")
            val data = JSONObject(between(html, "id=\"__NEXT_DATA__\"") ?: throw Exception("Spotify didn't answer"))
            val ent = deep(data, { it.optJSONArray("trackList") != null && it.has("name") }).firstOrNull() ?: throw Exception("couldn't read that playlist")
            val tl = ent.getJSONArray("trackList")
            return ent.str("name", "Imported") to (0 until tl.length()).map { tl.getJSONObject(it) }.map { Track(it.str("title"), it.str("subtitle").split(Regex(",\\s*")).first(), it.optInt("duration") / 1000) }
        }
        if (u.contains("music.apple.com")) {
            val path = java.net.URI(u).path
            val html = Api.call("/applemusic$path")
            val data = JSONObject(between(html, "id=\"serialized-server-data\"") ?: throw Exception("Apple Music didn't answer"))
            val name = Regex("property=\"og:title\" content=\"([^\"]+)\"").find(html)?.groupValues?.get(1)?.replace(Regex(" (by|on) Apple Music.*$"), "")?.replace("&amp;", "&") ?: "Imported"
            val tr = deep(data, { it.opt("title") is String && it.opt("artistName") is String && (it.has("duration") || it.has("contentDescriptor")) })
                .map { Track(it.str("title"), it.str("artistName").split(Regex(",\\s*|\\s&\\s")).first(), it.optInt("duration") / 1000) }.distinctBy { (it.title + it.artist).lowercase() }
            return name to tr
        }
        if (u.contains("youtube.com") || u.contains("youtu.be")) {
            val list = Regex("[?&]list=([A-Za-z0-9_-]+)").find(u)?.groupValues?.get(1) ?: throw Exception("that YouTube link has no playlist (list=…) in it")
            val pl = Api.obj("/api/v1/playlists/$list")
            val vs = pl.optJSONArray("videos") ?: JSONArray()
            return pl.str("title", "Imported") to (0 until vs.length()).map { vs.getJSONObject(it) }.filter { !it.str("title").startsWith("[") }
                .map { Track(it.str("title").substringAfter(" - ", it.str("title")), it.str("author").removeSuffix(" - Topic").split(Regex(",\\s*|\\s&\\s")).first(), it.optInt("lengthSeconds")) }
        }
        throw Exception("paste a Spotify, Apple Music, YouTube or YouTube Music playlist link")
    }
    private fun norm(s: String) = s.lowercase().replace(Regex("\\(.*?\\)|\\[.*?]"), "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    suspend fun resolve(t: Track): Item? {
        val songs = try { Api.search3(t.title + " " + t.artist, 12, 0, 0).first } catch (_: Exception) { return null }
        val nt = norm(t.title); val na = norm(t.artist)
        var m = songs.filter { norm(it.title) == nt && (norm(it.sub).contains(na) || na.contains(norm(it.sub.substringBefore(",")))) }
        if (m.isEmpty()) m = songs.filter { norm(it.title).startsWith(nt.take(14)) && norm(it.sub).contains(na.take(8)) }
        return m.minByOrNull { if (t.len > 0) Math.abs(it.dur - t.len) else 0 }
    }
    suspend fun resolveAll(ts: List<Track>, progress: (Int, Item?, Int) -> Unit): List<Item?> = coroutineScope {
        val sem = Semaphore(3); var done = 0
        ts.mapIndexed { i, t -> async { sem.withPermit { val r = try { resolve(t) } catch (_: Exception) { null }; done++; progress(i, r, done); r } } }.map { it.await() }
    }
}

@Composable
fun ImportScreen() {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var found by remember { mutableStateOf<List<Item?>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxSize()) {
        BackBar("import")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
            item { Header("Import a playlist", "from spotify · apple music · youtube") }
            item {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Txt("Paste a Spotify, Apple Music, YouTube or YouTube Music playlist or album link. Songs you own are matched to your library, the rest play through Octo.", 13.sp, C.sub, lineHeight = 18.sp)
                    Spacer(Modifier.height(10.dp))
                    Field(url, { url = it }, "https://open.spotify.com/playlist/…")
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(if (busy) "Reading…" else "Look up", true, "search") {
                            if (busy || url.isBlank()) return@Pill
                            busy = true; saved = false; tracks = emptyList(); found = emptyList(); status = "reading the playlist…"
                            scope.launch {
                                try {
                                    val (n, t) = Importer.lookup(url.trim()); name = n; tracks = t
                                    if (t.isEmpty()) { status = "That playlist looks empty, or is private." }
                                    else {
                                        val res = arrayOfNulls<Item>(t.size); found = res.toList()
                                        status = "matching 0 / ${t.size}…"
                                        val all = Importer.resolveAll(t) { i, r, d -> res[i] = r; found = res.toList(); status = "matching $d / ${t.size}…" }
                                        found = all; val own = all.filterNotNull()
                                        status = "${own.size} found · ${t.size - own.size} not found"
                                    }
                                } catch (e: Exception) { status = "Could not read that playlist: ${e.message}" }
                                busy = false
                            }
                        }
                        Pill("Paste link", false, "list") { val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager; cm.primaryClip?.getItemAt(0)?.text?.let { url = it.toString() } }
                    }
                    if (status.isNotEmpty()) { Spacer(Modifier.height(10.dp)); Mono(status.uppercase(), C.sub) }
                }
            }
            val ok = found.filterNotNull()
            if (tracks.isNotEmpty() && !busy && ok.isNotEmpty()) item {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill(if (saved) "Saved ✓" else "Save as “$name”", true, "plus") { if (!saved) { saved = true; scope.launch { val id = Api.createPlaylist(name, ok.map { it.ndId }); Api.forget(); Nav.say(if (id != null) "Saved “$name” · ${ok.size} songs" else "Couldn't save"); if (id == null) saved = false } } }
                    Pill("Play now", false, "play") { Playback.play(ok) }
                }
            }
            items(tracks.size) { i ->
                val f = found.getOrNull(i)
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(28.dp)) { Mono("%02d".format(i + 1), C.dim) }
                    Column(Modifier.weight(1f)) { Txt(tracks[i].title, 14.sp, C.text, FontWeight.Medium, maxLines = 1); Txt(tracks[i].artist, 12.sp, C.sub, maxLines = 1) }
                    Mono(if (f != null) (if (f.id.startsWith("nd:")) "FOUND" else "OCTO") else if (busy) "···" else "NOT FOUND", if (f != null) C.sub else C.dim)
                }
            }
        }
    }
}

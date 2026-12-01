package adi.yt

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** a playlist that fills itself from rules: what it holds follows your library and your listening */
data class SmartPl(val id: String, val name: String, val source: String = "all", val genre: String = "", val artist: String = "", val from: Int = 0, val to: Int = 0, val limit: Int = 50)

object Smart {
    var list by mutableStateOf(listOf<SmartPl>())
    private const val PATH = "/store/kv/smartpl"
    private fun enc(p: SmartPl) = JSONObject().put("id", p.id).put("name", p.name).put("source", p.source).put("genre", p.genre).put("artist", p.artist).put("from", p.from).put("to", p.to).put("limit", p.limit)
    private fun dec(o: JSONObject) = SmartPl(o.optString("id"), o.optString("name"), o.optString("source", "all"), o.optString("genre"), o.optString("artist"), o.optInt("from"), o.optInt("to"), o.optInt("limit", 50))
    fun refresh() { Playback.scope.launch { try { val a = JSONArray(Api.call(PATH, auth = true)); list = (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::dec) } } catch (_: Exception) {} } }
    private fun push() { val j = JSONArray(); list.forEach { j.put(enc(it)) }; Playback.scope.launch { try { Api.call(PATH, "PUT", j.toString(), auth = true) } catch (_: Exception) {} } }
    fun save(p: SmartPl) { list = list.filter { it.id != p.id } + p; push() }
    fun delete(id: String) { list = list.filter { it.id != id }; push() }
    fun describe(p: SmartPl): String = listOf(when (p.source) { "liked" -> "liked"; "most" -> "most played"; "new" -> "newest"; "unplayed" -> "not played yet"; else -> "everything" }, p.genre, p.artist,
        if (p.from > 0 || p.to > 0) "${if (p.from > 0) p.from else ""}–${if (p.to > 0) p.to else ""}" else "").filter { it.isNotEmpty() }.joinToString(" · ")
    suspend fun eval(p: SmartPl): List<Item> {
        var l = Api.allSongsRaw().filter { o ->
            (p.genre.isEmpty() || o.optString("genre").contains(p.genre, true)) &&
            (p.artist.isEmpty() || o.optString("artist").contains(p.artist, true) || o.optString("displayArtist").contains(p.artist, true)) &&
            (p.from == 0 || o.optInt("year") >= p.from) && (p.to == 0 || o.optInt("year") in 1..p.to)
        }
        l = when (p.source) {
            "liked" -> l.filter { it.has("starred") }
            "most" -> l.filter { it.optInt("playCount") > 0 }.sortedByDescending { it.optInt("playCount") }
            "new" -> l.sortedByDescending { it.optString("created") }
            "unplayed" -> l.filter { it.optInt("playCount") == 0 }.shuffled()
            else -> l.shuffled()
        }
        return l.take(p.limit).map { Api.song(it) }
    }
}

@Composable
fun SmartScreen(id: String) {
    val p = Smart.list.firstOrNull { it.id == id }
    Column(Modifier.fillMaxSize()) {
        BackBar("smart playlist")
        if (p == null) { Empty("This playlist is gone."); return@Column }
        val res = load(p) { Smart.eval(p) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
            item { Header(p.name, Smart.describe(p)) }
            val l = res.v
            item { Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!l.isNullOrEmpty()) { Pill("Play", true, "play") { Playback.play(l, 0) }; Pill("Shuffle", false, "shuffle") { Playback.play(l.shuffled(), 0) } }
                Pill("Edit", false, "edit") { Nav.push(RSmartEdit(p.id)) }
                Pill("Delete", false, "trash") { Smart.delete(p.id); Nav.pop() }
            } }
            if (l == null) item { if (res.failed) Empty("Couldn't load") else Spinner() }
            else if (l.isEmpty()) item { Empty("Nothing matches these rules yet.") }
            else songRows(l) { Playback.play(l, it) }
        }
    }
}

@Composable
fun SmartEditScreen(id: String) {
    val old = Smart.list.firstOrNull { it.id == id }
    var name by remember { mutableStateOf(old?.name ?: "") }; var source by remember { mutableStateOf(old?.source ?: "most") }
    var genre by remember { mutableStateOf(old?.genre ?: "") }; var artist by remember { mutableStateOf(old?.artist ?: "") }
    var from by remember { mutableStateOf(old?.from?.takeIf { it > 0 }?.toString() ?: "") }; var to by remember { mutableStateOf(old?.to?.takeIf { it > 0 }?.toString() ?: "") }
    var limit by remember { mutableStateOf(old?.limit ?: 50) }
    Column(Modifier.fillMaxSize()) {
        BackBar(if (old == null) "new smart playlist" else "edit smart playlist")
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
            item { Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Mono("NAME"); Field(name, { name = it }, "e.g. Night drive")
                Mono("FILLS WITH")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { val o = listOf("most" to "Most played", "liked" to "Liked", "new" to "Newest", "unplayed" to "Not played yet", "all" to "Anything"); items(o.size) { Pill(o[it].second, source == o[it].first) { source = o[it].first } } }
                Mono("GENRE (OPTIONAL)"); Field(genre, { genre = it }, "any genre")
                Mono("ARTIST (OPTIONAL)"); Field(artist, { artist = it }, "any artist")
                Mono("YEARS (OPTIONAL)")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Column(Modifier.weight(1f)) { Field(from, { from = it.filter { c -> c.isDigit() }.take(4) }, "from") }; Column(Modifier.weight(1f)) { Field(to, { to = it.filter { c -> c.isDigit() }.take(4) }, "to") } }
                Mono("SIZE")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (n in listOf(25, 50, 100, 200)) Pill("$n songs", limit == n) { limit = n } }
                Spacer(Modifier.height(8.dp))
                Pill("Save", name.isNotBlank(), "check") {
                    if (name.isNotBlank()) { val pid = old?.id ?: ("sp" + java.lang.Long.toString(System.currentTimeMillis(), 36)); Smart.save(SmartPl(pid, name.trim(), source, genre.trim(), artist.trim(), from.toIntOrNull() ?: 0, to.toIntOrNull() ?: 0, limit)); Nav.pop(); if (old == null) Nav.push(RSmart(pid)) }
                }
            } }
        }
    }
}

/** every song you played, newest first, shared with the web (the same plays log) */
@Composable
fun HistoryScreen() {
    val res = load("hist") { Api.songHistory() }
    Column(Modifier.fillMaxSize()) {
        BackBar("history")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
            item { Header("History", res.v?.let { "${it.size} songs" }, subColor = C.red) }
            val l = res.v
            if (l == null) item { if (res.failed) Empty("Couldn't load") else Spinner() }
            else if (l.isEmpty()) item { Empty("Songs you play show up here.") }
            else {
                val fmtD = java.text.SimpleDateFormat("EEE d MMM · HH:mm", java.util.Locale.getDefault())
                items(l.size, key = { "h" + it + l[it].second }) { i -> val (s, at) = l[i]
                    SongRow(s.copy(album = fmtD.format(java.util.Date(at))), { if (s.isNd) Playback.playOne(s) }, if (s.isNd) ({ Nav.menu = s }) else null)
                }
            }
        }
    }
}

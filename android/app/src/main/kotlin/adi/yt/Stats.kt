package adi.yt

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject

/**
 * Listening statistics shared with the web UI: the same server-side "listen" (seconds per day) and "plays" (log) the
 * browsers keep. This phone adds its own plays under its own keys so nothing is lost when the browsers merge.
 */
object Stats {
    private var sp: android.content.SharedPreferences? = null
    private val local = HashMap<String, Double>()        // "date|field" -> seconds this phone has listened that day
    private val logQ = ArrayList<JSONObject>()
    private var dirty = false
    private var lastFlush = 0L
    private var busy = false

    private fun day() = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date())

    fun init(c: Context) { sp = c.getSharedPreferences("adiyt-stats", Context.MODE_PRIVATE) }
    /** signing out: nothing of the last person's listening is sent under the next one's name */
    fun reset() { synchronized(logQ) { logQ.clear() }; local.clear(); dirty = false }

    /** called from the player's tick while something plays */
    fun add(video: Boolean, sec: Double) {
        val k = day() + "|" + (if (video) "appv" else "app")
        local[k] = (local[k] ?: sp?.getFloat(k, 0f)?.toDouble() ?: 0.0) + sec; dirty = true
        if (System.currentTimeMillis() - lastFlush > 60_000) flush()
    }

    fun logPlay(it: Item) {
        logQ.add(JSONObject().put("v", if (it.kind == K.VIDEO) 1 else 0).put("id", it.id).put("t", it.title).put("a", it.sub).put("g", "").put("d", it.dur).put("al", it.album).put("at", System.currentTimeMillis()))
    }

    fun flush() {
        if (busy || Api.token.isEmpty()) return
        lastFlush = System.currentTimeMillis()
        if (!dirty && logQ.isEmpty()) return
        busy = true
        Playback.scope.launch {
            try {
                if (dirty) {
                    val snap = HashMap(local); dirty = false
                    val l = try { JSONObject(Api.call("/store/kv/listen", auth = true)) } catch (_: Exception) { JSONObject() }
                    for ((k, v) in snap) {
                        val (d, f) = k.split("|"); val row = l.optJSONObject(d) ?: JSONObject().also { l.put(d, it) }
                        row.put(f, maxOf(row.optDouble(f, 0.0), v).toLong())
                        sp?.edit()?.putFloat(k, v.toFloat())?.apply()
                    }
                    Api.call("/store/kv/listen", "PUT", l.toString(), auth = true)
                }
                if (logQ.isNotEmpty()) {
                    val mine = ArrayList(logQ); logQ.clear()
                    val remote = try { JSONArray(Api.call("/store/kv/plays", auth = true)) } catch (_: Exception) { JSONArray() }
                    val m = LinkedHashMap<String, JSONObject>()
                    for (i in 0 until remote.length()) remote.optJSONObject(i)?.let { m[it.optLong("at").toString() + "|" + it.optString("id", it.optString("t"))] = it }
                    for (x in mine) m[x.optLong("at").toString() + "|" + x.optString("id")] = x
                    val out = JSONArray(); m.values.sortedBy { it.optLong("at") }.takeLast(6000).forEach { out.put(it) }
                    Api.call("/store/kv/plays", "PUT", out.toString(), auth = true)
                }
            } catch (_: Exception) {} finally { busy = false }
        }
    }
}

private fun fmtH(s: Double) = if (s >= 3600) "%.1f h".format(s / 3600) else "${(s / 60).toInt()} min"

private class LibStats(val songs: Int, val plays: Int, val hours: Double, val lossless: Int, val topSongs: List<Pair<Item, Int>>, val topArtists: List<Pair<String, Int>>, val topGenres: List<Pair<String, Int>>)

private suspend fun libStats(): LibStats = coroutineScope {
    val pages = (0 until 8).map { p -> async { try { Api.nd("search3", "query" to "", "songCount" to 500, "songOffset" to p * 500, "albumCount" to 0, "artistCount" to 0, ttl = 300_000).optJSONObject("searchResult3")?.arr("song") ?: emptyList() } catch (_: Exception) { emptyList<JSONObject>() } } }
    val all = pages.flatMap { it.await() }.distinctBy { it.str("id") }
    val played = all.filter { it.optInt("playCount") > 0 }
    val art = HashMap<String, Int>(); val gen = HashMap<String, Int>()
    played.forEach { s -> val n = s.optInt("playCount"); s.str("displayArtist", s.str("artist")).takeIf { it.isNotEmpty() }?.let { art[it] = (art[it] ?: 0) + n }; s.str("genre").takeIf { it.isNotEmpty() }?.let { gen[it] = (gen[it] ?: 0) + n } }
    LibStats(all.size, played.sumOf { it.optInt("playCount") }, played.sumOf { it.optInt("playCount") * it.optDouble("duration", 0.0) } / 3600.0,
        all.count { Regex("flac|alac|wav", RegexOption.IGNORE_CASE).containsMatchIn(it.str("suffix")) },
        played.sortedByDescending { it.optInt("playCount") }.take(10).map { Api.song(it) to it.optInt("playCount") },
        art.entries.sortedByDescending { it.value }.take(8).map { it.key to it.value }, gen.entries.sortedByDescending { it.value }.take(8).map { it.key to it.value })
}

@Composable
private fun StatTile(v: String, l: String, m: Modifier) {
    Column(m.clip(RoundedCornerShape(20.dp)).background(C.card).padding(14.dp)) { Dot(v, 24.sp, maxLines = 1); Mono(l.uppercase(), C.sub) }
}

@Composable
private fun Bar(label: String, frac: Float, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(label, 13.sp, C.text, maxLines = 1, modifier = Modifier.width(120.dp))
        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x22FFFFFF))) { Box(Modifier.fillMaxWidth(frac.coerceIn(0.02f, 1f)).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(C.red)) }
        Spacer(Modifier.width(10.dp)); Mono(value, C.sub)
    }
}

@Composable
fun StatsScreen() {
    GlowFor("")
    val data = load("stats") {
        Stats.flush()
        val l = try { JSONObject(Api.call("/store/kv/listen", auth = true)) } catch (_: Exception) { JSONObject() }
        val p = try { JSONArray(Api.call("/store/kv/plays", auth = true)) } catch (_: Exception) { JSONArray() }
        Triple(l, p, libStats())
    }
    Column(Modifier.fillMaxSize()) {
        BackBar("stats")
        val d = data.v
        if (d == null) { if (data.failed) Empty("Couldn't load your stats.\n${data.err}") else Spinner(Modifier.padding(40.dp)); return@Column }
        val (listen, plays, lib) = d
        val utc = { c: java.util.Calendar -> java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(c.time) }
        val now = java.util.Calendar.getInstance(); val today = utc(now)
        val wk = (now.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, -6) }.let(utc)
        val mo = today.take(8) + "01"; val yr = today.take(4) + "-01-01"
        val music = listOf("library", "octo", "ytmusic", "app"); val vid = listOf("video", "appv")
        fun sum(from: String, keys: List<String>): Double { var t = 0.0; for (k in listen.keys()) if (k >= from) listen.optJSONObject(k)?.let { r -> keys.forEach { t += r.optDouble(it, 0.0) } }; return t }
        val split = listOf("Your library" to listOf("library"), "Octo streams" to listOf("octo"), "YouTube music" to listOf("ytmusic"), "This phone" to listOf("app"), "Videos" to vid).map { it.first to sum("0000", it.second) }
        val smax = (split.maxOfOrNull { it.second } ?: 1.0).coerceAtLeast(1.0)
        // plays log: all devices together
        val log = (0 until plays.length()).mapNotNull { plays.optJSONObject(it) }.filter { it.optInt("v") == 0 }
        val year = log.filter { java.util.Calendar.getInstance().apply { timeInMillis = it.optLong("at") }.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR) }
        val topSongs = year.groupBy { it.optString("t").lowercase() + "|" + it.optString("a").lowercase() }.values.sortedByDescending { it.size }.take(10).map { it.last() to it.size }
        val topArtists = year.groupBy { it.optString("a").split(Regex(",|&| x |feat", RegexOption.IGNORE_CASE))[0].trim() }.filterKeys { it.isNotEmpty() }.entries.sortedByDescending { it.value.size }.take(8)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
            item { Column(Modifier.padding(20.dp).rise(0, 18f)) { Mono("adi@yt:~$ du -h ~/listening", C.red); Spacer(Modifier.height(8.dp)); Dot("Your listening", 30.sp); Spacer(Modifier.height(4.dp)); Txt("Web, TV, this phone, your library and Octo — together.", 13.sp, C.sub) } }
            item {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(fmtH(sum(today, music)), "today", Modifier.weight(1f)); StatTile(fmtH(sum(wk, music)), "7 days", Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(fmtH(sum(mo, music)), "this month", Modifier.weight(1f)); StatTile(fmtH(sum(yr, music)), "this year", Modifier.weight(1f))
                }
            }
            item { Section("Where you listen") { Column { for ((n, s) in split) Bar(n, (s / smax).toFloat(), fmtH(s)) } } }
            if (year.isNotEmpty()) item { Section("Your ${today.take(4)} so far") { Column(Modifier.padding(horizontal = 20.dp)) {
                Txt("${year.size} songs · ${fmtH(year.sumOf { it.optDouble("d", 0.0) })} played", 14.sp, C.sub)
            } } }
            if (topSongs.isNotEmpty()) item { Section("Top songs this year") { Column { topSongs.forEachIndexed { i, (p, n) ->
                val id = p.optString("id"); val it = if (id.startsWith("nd:")) Item(id, K.SONG, p.optString("t"), p.optString("a"), Api.cover(id.removePrefix("nd:")), dur = p.optInt("d")) else null
                Row(Modifier.fillMaxWidth().let { m -> if (it != null) m.press({ Playback.playOne(it) }, null, 0.985f) else m }.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Mono("${i + 1}", C.dim, modifier = Modifier.width(24.dp))
                    Column(Modifier.weight(1f)) { Txt(p.optString("t"), 14.sp, C.text, FontWeight.Medium, maxLines = 1); Txt(p.optString("a") + if (it == null) " · Octo / YouTube" else "", 12.sp, C.sub, maxLines = 1) }
                    Mono("$n×", C.sub)
                } } } } }
            if (topArtists.isNotEmpty()) item { Section("Top artists this year") { Column { val mx = topArtists[0].value.size.toFloat(); for ((a, l) in topArtists) Bar(a, l.size / mx, "${l.size}") } } }
            item { Section("Your library, all time") { Column {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { StatTile("${lib.hours.toInt()}", "hours played", Modifier.weight(1f)); StatTile("${lib.plays}", "plays", Modifier.weight(1f)) }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { StatTile("${lib.songs}", "songs", Modifier.weight(1f)); StatTile(if (lib.songs > 0) "${lib.lossless * 100 / lib.songs}%" else "—", "lossless", Modifier.weight(1f)) }
            } } }
            if (lib.topSongs.isNotEmpty()) item { Section("Most played in the library") { Column { lib.topSongs.forEachIndexed { i, (s, n) ->
                Row(Modifier.fillMaxWidth().press({ Playback.playOne(s) }, null, 0.985f).padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Mono("${i + 1}", C.dim, modifier = Modifier.width(24.dp)); Art(s.img, Modifier.size(40.dp), RoundedCornerShape(8.dp), 100); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) { Txt(s.title, 14.sp, C.text, FontWeight.Medium, maxLines = 1); Txt(s.sub, 12.sp, C.sub, maxLines = 1) }
                    Mono("$n×", C.sub)
                } } } } }
            if (lib.topArtists.isNotEmpty()) item { Section("Library · top artists") { Column { val mx = lib.topArtists[0].second.toFloat(); for ((a, n) in lib.topArtists) Bar(a, n / mx, "$n") } } }
            if (lib.topGenres.isNotEmpty()) item { Section("Library · top genres") { Column { val mx = lib.topGenres[0].second.toFloat(); for ((g, n) in lib.topGenres) Bar(g, n / mx, "$n") } } }
        }
    }
}

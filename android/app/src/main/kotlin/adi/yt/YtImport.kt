package adi.yt

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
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
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray

/** Bring a YouTube account over from a Google Takeout file: subscriptions, playlists, watch history,
 *  and the artists from YouTube Music history (they seed music picks). Read on the phone, sent only to your own server. */
object YtImport {
    class Data(val subs: List<Pair<String, String>>, val playlists: List<Pair<String, List<String>>>, val history: List<String>, val artists: List<String>)
    var data by mutableStateOf<Data?>(null)
    var stage by mutableStateOf("")      // "", "reading", "ready", "importing", "done", "error"
    var note by mutableStateOf("")
    var done by mutableStateOf(0); var total by mutableStateOf(0)

    private val VID = Regex("^[A-Za-z0-9_-]{11}$"); private val UC = Regex("^UC[A-Za-z0-9_-]{22}$")
    private val WATCH = Regex("watch\\?v=([A-Za-z0-9_-]{11})")

    private fun csv(line: String): List<String> {
        val out = ArrayList<String>(); val b = StringBuilder(); var q = false
        for (ch in line) { when { ch == '"' -> q = !q; ch == ',' && !q -> { out.add(b.toString().trim()); b.clear() }; else -> b.append(ch) } }
        out.add(b.toString().trim()); return out
    }

    fun read(uri: Uri) {
        stage = "reading"; note = ""; data = null
        Playback.scope.launch {
            try {
                val subs = LinkedHashMap<String, String>(); val pls = ArrayList<Pair<String, List<String>>>(); val hist = ArrayList<String>(); val artists = LinkedHashMap<String, Int>()
                Playback.app.contentResolver.openInputStream(uri)!!.use { raw ->
                    java.util.zip.ZipInputStream(java.io.BufferedInputStream(raw, 1 shl 16)).use { z ->
                        var e = z.nextEntry
                        while (e != null) {
                            val name = e.name; val low = name.lowercase(); val file = name.substringAfterLast('/')
                            val wanted = !e.isDirectory && (low.endsWith(".csv") || low.endsWith(".json") || low.endsWith(".html"))
                            if (wanted) {
                                val bytes = z.readBytes(); if (bytes.size > 60_000_000) { e = z.nextEntry; continue }
                                val text = String(bytes, Charsets.UTF_8)
                                when {
                                    low.endsWith(".csv") -> {
                                        val rows = text.lineSequence().filter { it.isNotBlank() }.map(::csv).toList()
                                        val subRows = rows.filter { it.isNotEmpty() && UC.matches(it[0]) }
                                        val vidRows = rows.filter { it.isNotEmpty() && VID.matches(it[0]) }
                                        if (subRows.size >= rows.size / 2 && subRows.isNotEmpty()) subRows.forEach { subs[it[0]] = it.getOrElse(2) { "" } }
                                        else if (vidRows.isNotEmpty() && rows.firstOrNull()?.size ?: 0 >= 4 && rows.first().any { it.contains("artist", true) || it.contains("album", true) })
                                            vidRows.forEach { r -> r.getOrNull(3)?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.forEach { a -> artists[a] = (artists[a] ?: 0) + 1 } }
                                        else if (vidRows.isNotEmpty()) pls.add(file.removeSuffix(".csv").removeSuffix("-videos").removeSuffix(" videos").trim() to vidRows.map { it[0] }.distinct())
                                    }
                                    low.endsWith(".json") && text.trimStart().startsWith("[") -> try {
                                        val a = JSONArray(text)
                                        for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue
                                            val id = WATCH.find(o.optString("titleUrl"))?.groupValues?.get(1) ?: continue
                                            if (o.optString("header").contains("Music", true)) o.optJSONArray("subtitles")?.optJSONObject(0)?.optString("name")?.removeSuffix(" - Topic")?.takeIf { it.isNotEmpty() }?.let { n -> artists[n] = (artists[n] ?: 0) + 1 }
                                            else hist.add(id) }
                                    } catch (_: Exception) {}
                                    low.endsWith(".html") && text.contains("watch?v=") -> {
                                        // the default history format: one block per watch, newest first
                                        text.split("outer-cell").forEach { cell ->
                                            val id = WATCH.find(cell)?.groupValues?.get(1) ?: return@forEach
                                            if (cell.contains(">YouTube Music<")) Regex("channel/[A-Za-z0-9_-]+\">([^<]+)</a>").find(cell)?.groupValues?.get(1)?.removeSuffix(" - Topic")?.let { n -> artists[n] = (artists[n] ?: 0) + 1 }
                                            else hist.add(id)
                                        }
                                    }
                                }
                            }
                            e = z.nextEntry
                        }
                    }
                }
                val d = Data(subs.entries.map { it.key to it.value }, pls.filter { it.second.isNotEmpty() }, hist.distinct(), artists.entries.sortedByDescending { it.value }.map { it.key })
                if (d.subs.isEmpty() && d.playlists.isEmpty() && d.history.isEmpty() && d.artists.isEmpty()) { stage = "error"; note = "That file has no YouTube data in it. Pick the .zip Google sent you." }
                else { data = d; stage = "ready" }
            } catch (e: Exception) { stage = "error"; note = "Couldn't read that file. Pick the .zip Google sent you." }
        }
    }

    fun run() {
        val d = data ?: return
        stage = "importing"; done = 0
        Playback.scope.launch {
            val gate = Semaphore(4)
            val have = try { Api.subs().map { it.id }.toHashSet() } catch (_: Exception) { hashSetOf() }
            val subs = d.subs.filter { it.first !in have }
            val existing = try { Api.myPlaylists().map { it.title.lowercase() }.toHashSet() } catch (_: Exception) { hashSetOf() }
            val pls = d.playlists.filter { it.first.lowercase() !in existing }.map { it.first to it.second.take(500) }
            val hist = d.history.take(400).reversed()     // oldest first, so the newest ends up on top
            total = subs.size + pls.sumOf { it.second.size + 1 } + hist.size + 1
            kotlinx.coroutines.coroutineScope {
                subs.map { (id, _) -> async { gate.withPermit { try { Api.subscribe(id, true) } catch (_: Exception) {}; done++ } } }.awaitAll()
                for ((name, ids) in pls) {
                    val pid = try { Api.createYtPlaylist(name) } catch (_: Exception) { null }; done++
                    if (pid.isNullOrEmpty()) { done += ids.size; continue }
                    for (v in ids) { try { Api.addToYtPlaylist(pid, v) } catch (_: Exception) {}; done++ }
                }
                for (v in hist) { Api.markWatched(v); done++ }
            }
            if (d.artists.isNotEmpty()) try { Api.call("/store/kv/ytmartists", "PUT", JSONArray(d.artists.take(60)).toString(), auth = true) } catch (_: Exception) {}
            done = total; Api.forget(); Nav.clearCache(); Api.recAt = 0; Api.vNonce++; Nav.fresh++
            note = "${subs.size} channels, ${pls.size} playlists and ${hist.size} watched videos are in your account" + if (d.artists.isNotEmpty()) ". Music picks now start from ${d.artists.size} artists you play on YouTube Music." else "."
            stage = "done"
        }
    }
}

@Composable
fun YtImportScreen() {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) YtImport.read(uri) }
    val st = YtImport.stage
    Column(Modifier.fillMaxSize()) {
        BackBar("import")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
            item {
                Column(Modifier.padding(20.dp).rise(0, 18f)) {
                    Mono("adi@yt:~$ import youtube", C.red); Spacer(Modifier.height(10.dp))
                    Dot("Bring your YouTube", 32.sp); Spacer(Modifier.height(8.dp))
                    Txt("YouTube doesn't let other apps read your account, so this uses Google Takeout: Google packs your subscriptions, playlists and history into one file. adi@yt reads it on this phone and adds it to your account here. Nothing goes anywhere else.", 14.sp, C.sub, lineHeight = 20.sp)
                }
            }
            item { Step(1, "Ask Google for your file", "Takeout opens with only YouTube picked. Choose “Export once” and .zip. The file usually arrives by email in a few minutes.", "Open Google Takeout") { Nav.openUrl("https://takeout.google.com/takeout/custom/youtube") } }
            item { Step(2, "Choose the file", "Open the email from Google, download the .zip, then pick it here.", if (st == "reading") "Reading…" else "Choose .zip") { if (st != "reading" && st != "importing") pick.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) } }
            val d = YtImport.data
            if (st == "error") item { Txt(YtImport.note, 14.sp, C.red, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp)) }
            if (d != null && (st == "ready" || st == "importing" || st == "done")) item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(C.card).padding(20.dp)) {
                    Mono("IN YOUR FILE", C.sub); Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for ((n, l) in listOf(d.subs.size to "CHANNELS", d.playlists.size to "PLAYLISTS", d.history.size to "WATCHED", d.artists.size to "ARTISTS"))
                            Column(Modifier.weight(1f)) { Dot("$n", 24.sp); Mono(l, C.sub, 9.sp) }
                    }
                    Spacer(Modifier.height(18.dp))
                    when (st) {
                        "ready" -> Box(Modifier.fillMaxWidth().clip(CircleShape).background(C.white).press({ YtImport.run() }).padding(vertical = 15.dp), contentAlignment = Alignment.Center) { Txt("Import into my account", 15.sp, Color.Black, FontWeight.SemiBold) }
                        "importing" -> {
                            val f = if (YtImport.total == 0) 0f else YtImport.done.toFloat() / YtImport.total
                            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(C.card2)) { Box(Modifier.fillMaxWidth(f.coerceIn(0f, 1f)).fillMaxHeight().background(C.red)) }
                            Spacer(Modifier.height(8.dp)); Mono("IMPORTING · ${YtImport.done} / ${YtImport.total}  ·  YOU CAN LEAVE THIS SCREEN", C.sub, 10.sp)
                        }
                        "done" -> Txt(YtImport.note, 14.sp, C.text, lineHeight = 20.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Step(n: Int, title: String, body: String, action: String, onClick: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(C.card).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp).clip(CircleShape).background(C.card2), contentAlignment = Alignment.Center) { Mono("$n", C.text) }
            Spacer(Modifier.width(12.dp)); Txt(title, 16.sp, C.text, FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp)); Txt(body, 13.sp, C.sub, lineHeight = 18.sp)
        Spacer(Modifier.height(14.dp))
        Box(Modifier.clip(CircleShape).background(C.card2).press(onClick).padding(horizontal = 18.dp, vertical = 11.dp)) { Txt(action, 14.sp, C.text, FontWeight.Medium) }
    }
}

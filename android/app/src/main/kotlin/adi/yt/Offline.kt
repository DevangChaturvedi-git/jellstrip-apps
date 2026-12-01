package adi.yt

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Songs kept on the phone for listening without a connection. Each song's audio and cover live in the app's own storage
 *  (nothing else can read them); signing out removes them. Downloads use the same quality as streaming (original or 320 kbps). */
object Offline {
    private var dir: File? = null
    /** downloaded songs, newest first; the item's img points at the local cover */
    val songs = mutableStateMapOf<String, Item>()
    private val files = HashMap<String, String>()
    private val order = ArrayList<String>()
    /** songs downloading right now: 0..1 */
    val progress = mutableStateMapOf<String, Float>()
    private val gate = Semaphore(2)

    fun init(c: Context) {
        val d = File(c.filesDir, "offline").apply { mkdirs() }; dir = d
        try {
            val a = JSONArray(File(d, "index.json").readText())
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); val it = fromJson(o); val f = o.optString("file")
                if (File(d, f).exists()) { songs[it.id] = it; files[it.id] = f; order.add(it.id) } }
        } catch (_: Exception) {}
    }
    private fun save() {
        val d = dir ?: return; val a = JSONArray()
        for (id in order) { val it = songs[id] ?: continue; a.put(toJson(it).put("file", files[id])) }
        try { val t = File(d, "index.tmp"); t.writeText(a.toString()); t.renameTo(File(d, "index.json")) } catch (_: Exception) {}
    }
    fun has(it: Item) = songs.containsKey(it.id)
    fun file(it: Item): File? { val d = dir ?: return null; val f = files[it.id] ?: return null; return File(d, f).takeIf { x -> x.exists() } }
    fun list(): List<Item> = order.mapNotNull { songs[it] }
    fun bytes(): Long = dir?.listFiles()?.sumOf { it.length() } ?: 0L

    /** download every song in the list that isn't on the phone yet */
    fun download(list: List<Item>) {
        val todo = list.filter { it.kind == K.SONG && !has(it) && it.id !in progress }
        if (todo.isEmpty()) return
        todo.forEach { progress[it.id] = 0f }
        for (s in todo) Playback.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            gate.withPermit {
                val d = dir ?: return@withPermit
                try {
                    val ext = if (Prefs.rawAudio) "audio" else "mp3"
                    val name = s.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
                    val tmp = File(d, "$name.part")
                    Api.http.newCall(Request.Builder().url(Api.streamUrl(s.ndId)).build()).execute().use { r ->
                        if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                        val body = r.body ?: throw java.io.IOException("empty"); val total = body.contentLength()
                        body.byteStream().use { inp -> tmp.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024); var got = 0L; var n: Int
                            while (inp.read(buf).also { n = it } > 0) { out.write(buf, 0, n); got += n; if (total > 0) progress[s.id] = (got.toFloat() / total).coerceIn(0f, 0.99f) }
                        } }
                    }
                    if (tmp.length() < 50_000) throw java.io.IOException("too small")
                    val audio = File(d, "$name.$ext"); tmp.renameTo(audio)
                    var img = s.img
                    if (s.img.isNotEmpty()) try {
                        val cov = File(d, "$name.jpg")
                        Api.http.newCall(Request.Builder().url(Api.art(s.img, 600)).build()).execute().use { r -> if (r.isSuccessful) r.body?.byteStream()?.use { i -> cov.outputStream().use { o -> i.copyTo(o) } } }
                        if (cov.length() > 1000) img = "file://" + cov.absolutePath
                    } catch (_: Exception) {}
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        songs[s.id] = s.copy(img = img); files[s.id] = audio.name; order.remove(s.id); order.add(0, s.id); save()
                    }
                } catch (e: Exception) {
                    if (progress.size <= 1) Nav.say("Couldn't download ${s.title}")
                } finally { progress.remove(s.id) }
            }
        }
        Nav.say(if (todo.size == 1) "Downloading ${todo[0].title}" else "Downloading ${todo.size} songs")
    }
    fun remove(list: List<Item>) {
        val d = dir ?: return
        for (s in list) { files.remove(s.id)?.let { File(d, it).delete() }; File(d, s.id.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".jpg").delete(); songs.remove(s.id); order.remove(s.id) }
        save()
    }
    fun clear() { dir?.listFiles()?.forEach { it.delete() }; songs.clear(); files.clear(); order.clear(); progress.clear() }

    private fun toJson(it: Item) = JSONObject().put("id", it.id).put("t", it.title).put("s", it.sub).put("i", it.img).put("d", it.dur)
        .put("ai", it.albumId).put("al", it.album).put("ar", it.artistId).put("y", it.year)
    private fun fromJson(o: JSONObject) = Item(o.optString("id"), K.SONG, o.optString("t"), o.optString("s"), o.optString("i"), o.optInt("d"),
        albumId = o.optString("ai"), album = o.optString("al"), artistId = o.optString("ar"), year = o.optInt("y"))
}

@androidx.compose.runtime.Composable
fun DownloadsTab(q: String) {
    val all = Offline.list().filter { q.isEmpty() || it.title.contains(q, true) || it.sub.contains(q, true) }
    val busy = Offline.progress.size
    androidx.compose.foundation.lazy.LazyColumn(contentPadding = BOTTOM) {
        item {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 14.dp)) {
                Mono("${Offline.songs.size} SONGS · ${"%.1f".format(Offline.bytes() / 1_048_576.0 / 1024.0)} GB ON THIS PHONE" + if (busy > 0) " · $busy DOWNLOADING" else "", C.sub)
                Spacer(Modifier.height(12.dp))
                if (all.isNotEmpty()) PlayShuffle(all)
            }
        }
        if (all.isEmpty()) item { Empty("Nothing downloaded yet.\nTap the download button on an album or playlist, or Download in a song's menu. Downloads play without any connection.") }
        items(all.size) { i -> val it = all[i]; SongRow(it, { Playback.play(all, i) }, { Nav.menu = it }) }
    }
}

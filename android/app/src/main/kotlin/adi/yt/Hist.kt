package adi.yt

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** What you opened or played from search, newest first, kept on the server so the web, the TV and this phone share one history */
object Hist {
    var list by mutableStateOf(listOf<Item>())
    private const val PATH = "/store/kv/shist"
    private fun parse(o: JSONObject): Item? = try { Item(o.optString("id"), K.valueOf(o.optString("k").uppercase()), o.optString("t"), o.optString("a"), o.optString("i"), albumId = o.optString("al"), artistId = o.optString("ar")) } catch (_: Exception) { null }
    private fun enc(it: Item) = JSONObject().put("k", it.kind.name.lowercase()).put("id", it.id).put("t", it.title).put("a", it.sub).put("i", it.img).put("al", it.albumId).put("ar", it.artistId).put("at", System.currentTimeMillis())
    private suspend fun fetch(): List<JSONObject> = try { val a = JSONArray(Api.call(PATH, auth = true)); (0 until a.length()).mapNotNull { a.optJSONObject(it) } } catch (_: Exception) { emptyList() }
    private suspend fun save(l: List<JSONObject>) { try { Api.call(PATH, "PUT", JSONArray(l).toString(), auth = true) } catch (_: Exception) {} }
    fun refresh() { Playback.scope.launch { val l = fetch().mapNotNull(::parse); list = l } }
    fun add(it: Item) {
        list = (listOf(it) + list.filter { x -> x.id != it.id }).take(40)
        Playback.scope.launch { save((listOf(enc(it)) + fetch().filter { o -> o.optString("id") != it.id }).take(40)) }
    }
    fun remove(it: Item) {
        list = list.filter { x -> x.id != it.id }
        Playback.scope.launch { save(fetch().filter { o -> o.optString("id") != it.id }) }
    }
    /** typed searches, shared with the web UI (server key "squeries"): text + whether it was a video search */
    var queries by mutableStateOf(listOf<Pair<String, Boolean>>())
    private const val QP = "/store/kv/squeries"
    private suspend fun fetchQ(): List<Pair<String, Boolean>> = try { val a = JSONArray(Api.call(QP, auth = true)); (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { it.optString("q") to (it.optInt("v") == 1) }.filter { it.first.isNotBlank() } } catch (_: Exception) { emptyList() }
    private suspend fun saveQ(l: List<Pair<String, Boolean>>) { try { Api.call(QP, "PUT", JSONArray(l.map { JSONObject().put("q", it.first).put("v", if (it.second) 1 else 0) }).toString(), auth = true) } catch (_: Exception) {} }
    fun refreshQ() { Playback.scope.launch { queries = fetchQ() } }
    fun addQ(q: String, video: Boolean) {
        val s = q.trim(); if (s.length < 2) return
        Playback.scope.launch { val l = (listOf(s to video) + fetchQ().filter { !(it.first.equals(s, true) && it.second == video) }).take(40); queries = l; saveQ(l) }
    }
    fun removeQ(s: String, video: Boolean) { queries = queries.filter { !(it.first == s && it.second == video) }; Playback.scope.launch { saveQ(fetchQ().filter { !(it.first == s && it.second == video) }) } }
    fun clear(video: Boolean) {
        queries = queries.filter { it.second != video }; Playback.scope.launch { saveQ(fetchQ().filter { it.second != video }) }
        val keep = { k: K -> (k == K.VIDEO || k == K.CHANNEL) != video }
        list = list.filter { keep(it.kind) }
        Playback.scope.launch { save(fetch().filter { o -> try { keep(K.valueOf(o.optString("k").uppercase())) } catch (_: Exception) { true } }) }
    }
}

/** "Not interested" and "Don't recommend this channel", kept on the server so every device respects them */
object Block {
    var ids by mutableStateOf(setOf<String>()); var chans by mutableStateOf(setOf<String>())
    private const val P = "/store/kv/vblock"
    private fun arr(j: JSONObject, k: String) = j.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet()
    fun refresh() { Playback.scope.launch { try { val j = JSONObject(Api.call(P, auth = true)); ids = arr(j, "ids"); chans = arr(j, "chans") } catch (_: Exception) {} } }
    private fun save() { val i = ids.toList().takeLast(1500); val c = chans.toList(); Playback.scope.launch { try { Api.call(P, "PUT", JSONObject().put("ids", JSONArray(i)).put("chans", JSONArray(c)).toString(), auth = true) } catch (_: Exception) {} } }
    fun hideVideo(id: String) { ids = ids + id; save() }
    fun hideChannel(id: String) { if (id.isNotEmpty()) { chans = chans + id; save() } }
    fun ok(it: Item) = it.id !in ids && (it.artistId.isEmpty() || it.artistId !in chans)
}

/** what you skip (a song left within 30 s): one skip means little, repeats slowly push it down; shared across devices */
object Taste {
    var skipIds by mutableStateOf(mapOf<String, Int>()); var skipArtists by mutableStateOf(mapOf<String, Int>())
    private const val P = "/store/kv/skips"
    private fun map(o: JSONObject?): Map<String, Int> = o?.keys()?.asSequence()?.associateWith { o.optInt(it) } ?: emptyMap()
    fun refresh() { Playback.scope.launch { try { val j = JSONObject(Api.call(P, auth = true)); skipIds = map(j.optJSONObject("ids")); skipArtists = map(j.optJSONObject("artists")) } catch (_: Exception) {} } }
    private fun key(it: Item) = it.sub.split(",", "&").first().trim().lowercase()
    fun skip(it: Item) {
        skipIds = (skipIds + (it.id to (skipIds[it.id] ?: 0) + 1)).entries.sortedByDescending { e -> e.value }.take(1500).associate { e -> e.key to e.value }
        val a = key(it); if (a.isNotEmpty()) skipArtists = skipArtists + (a to (skipArtists[a] ?: 0) + 1)
        val i = skipIds; val ar = skipArtists
        Playback.scope.launch { try { Api.call(P, "PUT", JSONObject().put("ids", JSONObject(i)).put("artists", JSONObject(ar)).toString(), auth = true) } catch (_: Exception) {} }
    }
    /** 0 = no sign of dislike, up to 1 = clearly skipped a lot */
    fun penalty(it: Item): Double = minOf(1.0, (skipIds[it.id] ?: 0) * 0.35 + maxOf(0, (skipArtists[key(it)] ?: 0) - 2) * 0.06)
}

package adi.yt

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue

enum class Mode { Music, Video }

sealed interface Route
data class RAlbum(val id: String) : Route
data class RArtist(val id: String) : Route
data class RPlaylist(val id: String, val yt: Boolean = false, val name: String = "") : Route
data class RGenre(val name: String) : Route
data class RChannel(val id: String) : Route
data class RWatch(val item: Item) : Route
data class RShort(val list: List<Item>, val start: Int) : Route
data class RMix(val name: String, val genre: String) : Route
object RQueue : Route
object RHistory : Route
data class RSmart(val id: String) : Route
data class RSmartEdit(val id: String) : Route
object RImport : Route
data class RRemote(val ip: String, val name: String) : Route
object RSongs : Route
object RStats : Route
object RProfile : Route
object RSettings : Route
object RRequests : Route
object RYtImport : Route
data class RCatalog(val kind: String, val title: String) : Route

object Nav {
    var mode by mutableStateOf(Mode.Music)
    var tab by mutableStateOf("home")
    var signedIn by mutableStateOf(false)
    /** the shareable app: a newer version waits on the server */
    var update by mutableStateOf<String?>(null)
    /** bumps when you ask the home screen for fresh picks */
    var fresh by mutableStateOf(0)
    fun clearCache() = synchronized(LOADC) { LOADC.clear() }
    var glowUrl by mutableStateOf("")
    var liveGlow by mutableStateOf<androidx.compose.ui.graphics.Color?>(null)   // colour of the video frame being watched
    val stack = mutableStateListOf<Route>()
    var np by mutableStateOf(false)
    var pip by mutableStateOf(false)
    var devices by mutableStateOf(false)
    var info by mutableStateOf<Item?>(null)
    var menu by mutableStateOf<Item?>(null)
    var coverFor by mutableStateOf<Item?>(null)
    var newPl by mutableStateOf<Int?>(null)         // 0 = new music playlist, 1 = new video playlist
    var picker by mutableStateOf<Item?>(null)       // choose a playlist for this item
    var toast by mutableStateOf("")
    var fullscreen by mutableStateOf(false)
    var query by mutableStateOf("")
    private val lists = HashMap<String, LazyListState>()
    fun list(key: String): LazyListState = lists.getOrPut(key) { LazyListState() }
    var topTick by mutableStateOf(0)
    fun allLists(): List<LazyListState> = lists.values.toList()

    fun push(r: Route) { stack.add(r) }
    fun pop(): Boolean { if (stack.isNotEmpty()) { stack.removeAt(stack.size - 1); return true }; return false }
    fun say(s: String) { toast = s }
    fun openUrl(u: String) { val c = Playback.app; c.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
    fun switch(m: Mode) { if (mode != m) { mode = m; tab = "home"; stack.clear(); glowUrl = "" } }

    fun open(it: Item) {
        when (it.kind) {
            K.ALBUM -> push(RAlbum(it.id))
            K.ARTIST -> push(RArtist(it.id))
            K.PLAYLIST -> if (it.id.startsWith("mix:")) push(RMix(it.title, it.id.removePrefix("mix:"))) else push(RPlaylist(it.id, yt = it.extra == "yt", name = it.title))
            K.CHANNEL -> push(RChannel(it.id))
            K.VIDEO -> { Playback.playOne(it); push(RWatch(it)) }
            K.SONG -> Playback.playOne(it)
        }
    }
}

class Load<T>(val v: T?, val failed: Boolean, val err: String = "")

/** results kept in memory by call site + key, so going back to a screen (or switching modes) shows it instantly */
private val LOADC = object : java.util.LinkedHashMap<String, Any?>(64, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Any?>?) = size > 200 }
/** run a request when the screen opens (or the key changes); shows the last result at once while it refreshes */
@Composable
fun <T> load(key: Any?, f: suspend () -> T): Load<T> {
    val ck = f.javaClass.name + "#" + key
    @Suppress("UNCHECKED_CAST") val cached = LOADC[ck] as T?
    val s = produceState(Load<T>(cached, false), key) {
        if (cached != null) value = Load(cached, false)
        value = try { val r = f(); LOADC[ck] = r; Load(r, false) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { android.util.Log.e("adiyt", "load failed: $key", e); if (cached != null) Load(cached, false) else Load(null, true, (e.message ?: e.javaClass.simpleName)) }
    }
    return s.value
}

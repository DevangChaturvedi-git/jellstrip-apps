package adi.yt

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import coil.imageLoader
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.withContext

val MUSIC_SECTIONS = listOf("listen" to "Listen again", "mix" to "Made for you", "recent" to "Jump back in", "liked" to "Liked songs", "repeat" to "On repeat", "new" to "Recently added", "pls" to "Your playlists")
val SWATCHES = listOf(0xFFFFD60A, 0xFFD71921, 0xFFFF7A00, 0xFF30D158, 0xFF0A84FF, 0xFFBF5AF2, 0xFFFF2D87, 0xFFF5F5F7)
val EMOJIS = listOf("🧑‍💻", "🦊", "🐼", "🚀", "⚡", "🎧", "🛠️", "🏎️", "🌙", "👾", "🐉", "🍜")
val SB_ALL = listOf("sponsor" to "Sponsors", "selfpromo" to "Self-promotion", "interaction" to "Like / subscribe reminders", "intro" to "Intros", "outro" to "Outros", "preview" to "Previews", "music_offtopic" to "Non-music parts", "filler" to "Filler")

object Prefs {
    private var sp: SharedPreferences? = null
    var musicColor by mutableIntStateOf(0xFFFFD60A.toInt())
    var videoColor by mutableIntStateOf(0xFFD71921.toInt())
    var glow by mutableFloatStateOf(0.55f)
    var rawAudio by mutableStateOf(true)
    var vq by mutableStateOf(0)
    var autoplay by mutableStateOf(true)
    var emoji by mutableStateOf(EMOJIS[0])
    var dispName by mutableStateOf("")
    var homeOrder by mutableStateOf(MUSIC_SECTIONS.map { it.first })
    var homeHidden by mutableStateOf(setOf<String>())
    var hiddenTabs by mutableStateOf(setOf<String>())
    var searchesM by mutableStateOf(listOf<String>()); var searchesV by mutableStateOf(listOf<String>())
    /** each side keeps its own history */
    var searches: List<String> get() = if (Nav.mode == Mode.Music) searchesM else searchesV; set(v) { if (Nav.mode == Mode.Music) searchesM = v else searchesV = v }
    var automix by mutableStateOf(false)
    var hideShorts by mutableStateOf(false)
    var sbCats by mutableStateOf(setOf("sponsor", "selfpromo", "interaction", "intro", "outro"))

    fun init(c: Context) {
        if (sp != null) return
        val p = c.getSharedPreferences("adiyt-prefs", Context.MODE_PRIVATE); sp = p
        musicColor = p.getInt("mc", musicColor); videoColor = p.getInt("vc", videoColor); glow = p.getFloat("glow", glow)
        rawAudio = p.getBoolean("raw", true); vq = p.getInt("vq", 0); autoplay = p.getBoolean("auto", true); emoji = p.getString("emoji", emoji) ?: emoji; dispName = p.getString("dn", "") ?: ""
        p.getString("order", null)?.split(",")?.filter { o -> MUSIC_SECTIONS.any { it.first == o } }?.let { l -> homeOrder = l + MUSIC_SECTIONS.map { it.first }.filter { it !in l } }
        homeHidden = p.getStringSet("hidden", emptySet()) ?: emptySet(); hiddenTabs = p.getStringSet("htabs", emptySet()) ?: emptySet()
        sbCats = p.getStringSet("sb", sbCats) ?: sbCats; automix = p.getBoolean("automix", false); hideShorts = p.getBoolean("hs", false) || "shorts" in hiddenTabs
        searchesM = (p.getString("sq", "") ?: "").split("\n").filter { it.isNotBlank() }; searchesV = (p.getString("sqv", "") ?: "").split("\n").filter { it.isNotBlank() }
    }
    fun reset(c: Context) {
        sp = null; musicColor = 0xFFFFD60A.toInt(); videoColor = 0xFFD71921.toInt(); glow = 0.55f; rawAudio = true; vq = 0; autoplay = true; emoji = EMOJIS[0]; dispName = ""
        homeOrder = MUSIC_SECTIONS.map { it.first }; homeHidden = emptySet(); hiddenTabs = emptySet(); searchesM = emptyList(); searchesV = emptyList(); automix = false; hideShorts = false
        sbCats = setOf("sponsor", "selfpromo", "interaction", "intro", "outro"); init(c)
    }
    fun toJson(): org.json.JSONObject = org.json.JSONObject().put("mc", musicColor).put("vc", videoColor).put("glow", glow.toDouble()).put("raw", rawAudio).put("vq", vq).put("auto", autoplay)
        .put("emoji", emoji).put("dn", dispName).put("order", homeOrder.joinToString(",")).put("hidden", org.json.JSONArray(homeHidden.toList())).put("htabs", org.json.JSONArray(hiddenTabs.toList()))
        .put("sb", org.json.JSONArray(sbCats.toList())).put("automix", automix).put("hs", hideShorts).put("sq", org.json.JSONArray(searchesM)).put("sqv", org.json.JSONArray(searchesV))
    fun fromJson(o: org.json.JSONObject) {
        fun set(k: String): Set<String>? = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
        fun lst(k: String): List<String>? = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } }
        if (o.has("mc")) musicColor = o.optInt("mc"); if (o.has("vc")) videoColor = o.optInt("vc"); if (o.has("glow")) glow = o.optDouble("glow").toFloat()
        rawAudio = o.optBoolean("raw", rawAudio); vq = o.optInt("vq", vq); autoplay = o.optBoolean("auto", autoplay); emoji = o.optString("emoji", emoji); dispName = o.optString("dn", dispName)
        o.optString("order").split(",").filter { x -> MUSIC_SECTIONS.any { it.first == x } }.takeIf { it.isNotEmpty() }?.let { l -> homeOrder = l + MUSIC_SECTIONS.map { it.first }.filter { it !in l } }
        set("hidden")?.let { homeHidden = it }; set("htabs")?.let { hiddenTabs = it }; set("sb")?.let { sbCats = it }; automix = o.optBoolean("automix", automix); hideShorts = o.optBoolean("hs", hideShorts)
        lst("sq")?.let { searchesM = it }; lst("sqv")?.let { searchesV = it }
        save(push = false)
    }
    private var pushJob: kotlinx.coroutines.Job? = null
    fun addSearch(q: String) { val s = q.trim(); if (s.length < 2) return; searches = (listOf(s) + searches.filter { !it.equals(s, true) }).take(15); save() }
    fun save(push: Boolean = true) {
        if (push && Api.token.isNotEmpty()) { pushJob?.cancel(); pushJob = Playback.scope.launch { kotlinx.coroutines.delay(1500); Api.pushPrefs() } }
        sp?.edit()?.putBoolean("hs", hideShorts)?.putBoolean("automix", automix)?.putInt("mc", musicColor)?.putInt("vc", videoColor)?.putFloat("glow", glow)?.putBoolean("raw", rawAudio)?.putInt("vq", vq)?.putBoolean("auto", autoplay)?.putString("emoji", emoji)?.putString("dn", dispName)
            ?.putString("order", homeOrder.joinToString(","))?.putStringSet("hidden", homeHidden)?.putStringSet("htabs", hiddenTabs)?.putStringSet("sb", sbCats)?.putString("sq", searchesM.joinToString("\n"))?.putString("sqv", searchesV.joinToString("\n"))?.apply()
    }
}

// ---------- playlist covers: the one you picked on the web, else a collage of the songs ----------
object Covers {
    var meta by mutableStateOf<Map<String, JSONObject>>(emptyMap())
    private val collage = HashMap<String, List<String>>()
    suspend fun loadMeta() {
        try {
            val j = JSONObject(Api.call("/store/kv/plmeta", auth = true)); val m = HashMap<String, JSONObject>()
            for (k in j.keys()) j.optJSONObject(k)?.let { m[k] = it }
            meta = m
        } catch (_: Exception) {}
    }
    /** pick a picture, square it, store it on the server and point the playlist at it (the web and TV read the same entry) */
    suspend fun setCover(ctx: android.content.Context, pl: Item, uri: android.net.Uri?) = withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            val key = "nd:" + pl.id
            var url = ""
            if (uri != null) {
                val src = ctx.contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it) } ?: throw java.io.IOException("image")
                val s = minOf(src.width, src.height)
                val sq = android.graphics.Bitmap.createScaledBitmap(android.graphics.Bitmap.createBitmap(src, (src.width - s) / 2, (src.height - s) / 2, s, s), 640, 640, true)
                val bos = java.io.ByteArrayOutputStream(); sq.compress(android.graphics.Bitmap.CompressFormat.JPEG, 86, bos)
                val rq = okhttp3.Request.Builder().url(Api.url("/store/img/pl-nd-" + pl.id.replace(Regex("[^A-Za-z0-9_.-]"), "_"))).put(bos.toByteArray().toRequestBody("image/jpeg".toMediaType()))
                    .header("Authorization", "Bearer " + Api.token).header("X-User", Api.user).build()
                url = Api.http.newCall(rq).execute().use { r -> if (!r.isSuccessful) throw java.io.IOException("upload"); JSONObject(r.body?.string() ?: "{}").str("url") }
            }
            val j = try { JSONObject(Api.call("/store/kv/plmeta", auth = true)) } catch (_: Exception) { JSONObject() }
            val e = j.optJSONObject(key) ?: JSONObject()
            e.put("cover", url).put("at", System.currentTimeMillis()); j.put(key, e)
            Api.call("/store/kv/plmeta", "PUT", j.toString(), auth = true)
            loadMeta(); Nav.say(if (uri != null) "Cover updated everywhere" else "Cover reset")
        } catch (_: Exception) { Nav.say("Couldn't change the cover") }
    }
    fun coverOf(id: String): String = meta["nd:$id"]?.str("cover") ?: ""
    val comments = HashMap<String, String>()
    fun descOf(id: String): String = (meta["nd:$id"]?.str("desc") ?: "").ifEmpty { comments[id] ?: "" }
    suspend fun collageOf(id: String): List<String> {
        collage[id]?.let { return it }
        val songs = Api.playlistSongs(id).second; val seen = HashSet<String>(); val out = ArrayList<String>()
        for (s in songs) { val k = s.albumId.ifEmpty { s.img }; if (seen.add(k)) out.add(s.img); if (out.size == 4) break }
        collage[id] = out; return out
    }
}

@Composable
fun PlaylistArt(id: String, fallback: String, modifier: Modifier, shape: Shape, size: Int) {
    val own = Covers.coverOf(id)
    val col by produceState<List<String>?>(null, id, own) { value = if (own.isEmpty()) try { Covers.collageOf(id) } catch (_: Exception) { emptyList() } else emptyList() }
    if (own.isNotEmpty()) { Art(own, modifier, shape, size); return }
    val l = col
    if (l == null || l.isEmpty()) { Art(fallback, modifier, shape, size); return }
    if (l.size < 4) { Art(l[0], modifier, shape, size); return }
    Column(modifier.clip(shape)) {
        for (r in 0..1) Row(Modifier.weight(1f).fillMaxWidth()) { for (c in 0..1) Art(l[r * 2 + c], Modifier.weight(1f).fillMaxSize(), RoundedCornerShape(0.dp), 200) }
    }
}

@Composable
fun ItemArt(it: Item, modifier: Modifier, shape: Shape, size: Int) {
    if (it.kind == K.PLAYLIST && it.extra != "yt" && !it.id.startsWith("mix:")) PlaylistArt(it.id, it.img, modifier, shape, size) else Art(it.img, modifier, shape, size)
}

// ---------- the colour glow behind pages, from what is open (never behind Now Playing) ----------
@Composable
fun GlowFor(url: String) { DisposableEffect(url) { Nav.glowUrl = url; onDispose { if (Nav.glowUrl == url) Nav.glowUrl = "" } } }

@Composable
fun Ambient() {
    if (Nav.np) return
    val video = Nav.mode == Mode.Video
    val playingUrl = Playback.current?.takeIf { (it.kind == K.VIDEO) == video }?.img ?: ""
    val url = if (video) Nav.glowUrl.ifEmpty { playingUrl } else playingUrl.ifEmpty { Nav.glowUrl }
    val pic = artColor(url)
    val base by animateColorAsState(if (url.isEmpty()) Color.Transparent else pic, tween(700), label = "ambb")
    val live = if (video) Nav.liveGlow else null
    val col by animateColorAsState(live ?: base, tween(650), label = "amb")
    val col2 by animateColorAsState(if (video) (live?.let { androidx.compose.ui.graphics.lerp(it, C.video, 0.55f) } ?: C.video) else col, tween(600), label = "amb2")
    val k = Prefs.glow * (if (video) 1.8f else 1f)
    if (k <= 0.01f) return
    Box(Modifier.fillMaxSize().drawBehind {
        drawRect(Brush.radialGradient(listOf(col.copy(alpha = (0.62f * k).coerceAtMost(0.95f)), Color.Transparent), Offset(size.width * 0.85f, -size.height * 0.02f), size.width * (if (video) 1.5f else 1.25f)))
        drawRect(Brush.radialGradient(listOf(col2.copy(alpha = (0.34f * k).coerceAtMost(0.8f)), Color.Transparent), Offset(0f, size.height * 1.02f), size.width * 1.15f))
    })
}

// ---------- small controls ----------
@Composable
fun Switch(on: Boolean, onChange: (Boolean) -> Unit) {
    val x by animateDpAsState(if (on) 22.dp else 2.dp, label = "sw")
    Box(Modifier.width(48.dp).height(28.dp).clip(CircleShape).background(if (on) C.red else C.card2).press({ onChange(!on) }, null, 0.94f)) {
        Box(Modifier.padding(start = x, top = 2.dp).size(24.dp).clip(CircleShape).background(if (on) Color.Black else C.sub))
    }
}

@Composable
fun SettingRow(title: String, sub: String = "", onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().let { m -> if (onClick != null) m.press(onClick, null, 0.985f) else m }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Txt(title, 15.sp, C.text, FontWeight.Medium); if (sub.isNotEmpty()) Txt(sub, 12.sp, C.sub, lineHeight = 16.sp) }
        trailing()
    }
}

@Composable
fun Swatches(cur: Int, onPick: (Int) -> Unit) {
    Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (s in SWATCHES) {
            val c = s.toInt(); val on = cur == c
            Box(Modifier.size(34.dp).clip(CircleShape).background(Color(c)).border(if (on) 3.dp else 0.dp, Color.White, CircleShape).press({ onPick(c) }, null, 0.85f))
        }
    }
}

// =================== profile ===================
@Composable
fun ProfileScreen() {
    val scope = rememberCoroutineScope()
    val stats = load("pstats") { val pls = try { Api.playlists().size } catch (_: Exception) { 0 }; val subs = try { Api.subs().size } catch (_: Exception) { 0 }; Triple(Likes.ids.size, pls, subs) }
    GlowFor("")
    Column(Modifier.fillMaxSize()) {
        BackBar("profile")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
            item {
                Column(Modifier.fillMaxWidth().padding(20.dp).rise(0, 18f), horizontalAlignment = Alignment.Start) {
                    Mono("adi@yt:~$ profile", C.red)
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(92.dp).clip(CircleShape).background(C.card2).border(2.dp, C.red, CircleShape), contentAlignment = Alignment.Center) { Txt(Prefs.emoji, 44.sp) }
                        Spacer(Modifier.width(18.dp))
                        Column(Modifier.weight(1f)) {
                            Dot(Prefs.dispName.ifEmpty { Api.user }, 28.sp, maxLines = 2)
                            Spacer(Modifier.height(4.dp)); Mono("yt.adi.arpa · on adi@yt", C.sub)
                        }
                    }
                }
            }
            item {
                val s = stats.v
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for ((n, l) in listOf((s?.first ?: 0) to "LIKED", (s?.second ?: 0) to "PLAYLISTS", (s?.third ?: 0) to "SUBSCRIBED"))
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(C.card).padding(14.dp)) { Dot("$n", 26.sp); Mono(l, C.sub) }
                }
            }
            item { Group("Display name") { Box(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) { Field(Prefs.dispName, { Prefs.dispName = it; Prefs.save() }, "what should we call you?") } } }
            item {
                Group("Your emoji") {
                    LazyVerticalGrid(GridCells.Fixed(6), Modifier.padding(horizontal = 14.dp, vertical = 10.dp).height(((EMOJIS.size + 5) / 6 * 58 + 8).dp), userScrollEnabled = false, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(EMOJIS.size) { i -> Box(Modifier.aspectRatio(1f).clip(CircleShape).background(if (Prefs.emoji == EMOJIS[i]) C.red.copy(alpha = 0.3f) else C.card2).press({ Prefs.emoji = EMOJIS[i]; Prefs.save() }, null, 0.88f), contentAlignment = Alignment.Center) { Txt(EMOJIS[i], 22.sp) } }
                    }
                }
            }
            item {
                Group("Account") {
                    SettingRow("Listening stats", "web + TV + phone, library + Octo", { Nav.push(RStats) }) { Ic("right", 18.dp, C.sub) }
                    SettingRow("Settings", "colours, glow, home, playback", { Nav.push(RSettings) }) { Ic("right", 18.dp, C.sub) }
                    SettingRow("Import from YouTube", "subscriptions, playlists and history", { Nav.push(RYtImport) }) { Ic("right", 18.dp, C.sub) }
                    val reqs = load("reqcount") { Api.requests() }
                    reqs.v?.let { a ->
                        val n = (0 until a.length()).count { a.getJSONObject(it).optString("status") == "pending" }
                        SettingRow("Access requests", if (n > 0) "$n waiting for you" else "who can use your server", { Nav.push(RRequests) }) {
                            if (n > 0) Box(Modifier.clip(CircleShape).background(C.red).padding(horizontal = 9.dp, vertical = 3.dp)) { Mono("$n", Color.White) }
                            Spacer(Modifier.width(6.dp)); Ic("right", 18.dp, C.sub)
                        }
                    }
                    SettingRow("Server", Api.base.removePrefix("https://").removePrefix("http://"), { scope.launch { Api.probe(); Nav.say("Using " + Api.base.removePrefix("https://").removePrefix("http://")) } }) { Mono("RE-CHECK", C.sub) }
                    SettingRow("Sign out", "Clears this phone; signing back in restores everything", {
                        Api.signOut(Playback.app); Playback.stop(); Nav.stack.clear(); Nav.signedIn = false
                    }) { Ic("close", 18.dp, C.red) }
                }
            }
        }
    }
}

// =================== access requests (owner) ===================
@Composable
fun RequestsScreen() {
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<org.json.JSONObject>?>(null) }
    var busy by remember { mutableStateOf("") }
    suspend fun refresh() { val a = Api.requests(); rows = if (a == null) emptyList() else (0 until a.length()).map { a.getJSONObject(it) } }
    LaunchedEffect(Unit) { refresh() }
    GlowFor("")
    fun act(u: String, a: String, said: String) {
        if (busy.isNotEmpty()) return
        busy = u
        scope.launch { val e = Api.decide(u, a); busy = ""; Nav.say(e ?: said); refresh() }
    }
    Column(Modifier.fillMaxSize()) {
        BackBar("access")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
            item {
                Column(Modifier.padding(20.dp).rise(0, 18f)) {
                    Mono("adi@yt:~$ access", C.red); Spacer(Modifier.height(10.dp))
                    Dot("Access requests", 30.sp); Spacer(Modifier.height(6.dp))
                    Txt("People who asked to use your server. Each approved person gets their own music and video account, so your likes and playlists stay yours.", 13.sp, C.sub, lineHeight = 18.sp)
                }
            }
            val r = rows
            if (r == null) item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { Spinner(Modifier.size(20.dp)) } }
            else {
                val wait = r.filter { it.optString("status") == "pending" }
                val ok = r.filter { it.optString("status") == "approved" }
                val no = r.filter { it.optString("status") == "declined" }
                if (r.isEmpty()) item { Txt("No requests yet. Share the app and people can ask from the sign-in screen.", 14.sp, C.sub, modifier = Modifier.padding(horizontal = 20.dp)) }
                if (wait.isNotEmpty()) item {
                    Group("Waiting") {
                        for (x in wait) {
                            val u = x.optString("user")
                            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) { Txt(x.optString("name").ifEmpty { u }, 16.sp, C.text, FontWeight.SemiBold); Mono("@$u · " + ago(x.optLong("at")), C.sub) }
                                }
                                val note = x.optString("note")
                                if (note.isNotEmpty() && note != "null") { Spacer(Modifier.height(8.dp)); Txt(note, 13.sp, C.sub, lineHeight = 18.sp) }
                                Spacer(Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Box(Modifier.weight(1f).clip(CircleShape).background(C.white).press({ act(u, "approve", "Approved $u") }).padding(vertical = 12.dp), contentAlignment = Alignment.Center) { Txt(if (busy == u) "Setting up…" else "Approve", 14.sp, Color.Black, FontWeight.SemiBold) }
                                    Box(Modifier.weight(1f).clip(CircleShape).background(C.card2).press({ act(u, "decline", "Declined $u") }).padding(vertical = 12.dp), contentAlignment = Alignment.Center) { Txt("Decline", 14.sp, C.text, FontWeight.Medium) }
                                }
                            }
                        }
                    }
                }
                if (ok.isNotEmpty()) item {
                    Group("Have access") {
                        for (x in ok) { val u = x.optString("user"); SettingRow(x.optString("name").ifEmpty { u }, "@$u", null) { Box(Modifier.clip(CircleShape).background(C.card2).press({ act(u, "revoke", "Removed $u") }).padding(horizontal = 14.dp, vertical = 8.dp)) { Txt("Remove", 13.sp, C.red, FontWeight.Medium) } } }
                    }
                }
                if (no.isNotEmpty()) item {
                    Group("Declined") {
                        for (x in no) { val u = x.optString("user"); SettingRow(x.optString("name").ifEmpty { u }, "@$u", null) { Box(Modifier.clip(CircleShape).background(C.card2).press({ act(u, "approve", "Approved $u") }).padding(horizontal = 14.dp, vertical = 8.dp)) { Txt("Approve", 13.sp, C.text, FontWeight.Medium) } } }
                    }
                }
            }
        }
    }
}
fun ago(at: Long): String {
    val s = System.currentTimeMillis() / 1000 - at
    return when { at <= 0 -> ""; s < 90 -> "just now"; s < 3600 -> "${s / 60} min ago"; s < 86400 -> "${s / 3600} h ago"; else -> "${s / 86400} d ago" }
}

// =================== settings ===================
@Composable
fun Group(title: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 22.dp).rise(0, 14f)) {
        Mono(title.uppercase(), C.sub, modifier = Modifier.padding(start = 6.dp, bottom = 8.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(C.card).padding(vertical = 6.dp)) { content() }
    }
}

@Composable
fun SettingsScreen() {
    GlowFor("")
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxSize()) {
        BackBar("settings")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
            item { Header("Settings", "adi@yt") }
            item { Group("Colours") {
                Txt("Music accent", 14.sp, C.text, FontWeight.Medium, modifier = Modifier.padding(start = 20.dp, top = 10.dp)); Swatches(Prefs.musicColor) { Prefs.musicColor = it; Prefs.save() }
                Txt("Video accent", 14.sp, C.text, FontWeight.Medium, modifier = Modifier.padding(start = 20.dp, top = 8.dp)); Swatches(Prefs.videoColor) { Prefs.videoColor = it; Prefs.save() }
                Txt("Glow strength", 14.sp, C.text, FontWeight.Medium, modifier = Modifier.padding(start = 20.dp, top = 8.dp))
                Box(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) { Seek((Prefs.glow * 1000).toLong(), 1000, { Prefs.glow = (it / 1000f).coerceIn(0f, 1f); Prefs.save() }) }
            } }
            item { Group("Video feed") {
                SettingRow("Hide Shorts", "No Shorts anywhere: no tab, nothing in For you, Subscriptions, Up next or search") { Switch(Prefs.hideShorts) { Prefs.hideShorts = it; Prefs.save(); if (it && Nav.tab == "shorts") Nav.tab = "home" } }
            } }
            item { Group("Notifications") {
                var na by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(ReleaseWatch.artistsOn(ctx)) }
                var nc by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(ReleaseWatch.channelsOn(ctx)) }
                SettingRow("New music from your artists", "Albums added by artists you play") { Switch(na) { na = it; ReleaseWatch.set(ctx, artists = it) } }
                SettingRow("New videos from channels", "From your subscriptions") { Switch(nc) { nc = it; ReleaseWatch.set(ctx, channels = it) } }
            } }
            item { Group("Home sections") {
                for ((i, id) in Prefs.homeOrder.withIndex()) {
                    val name = MUSIC_SECTIONS.first { it.first == id }.second
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconBtn("up", { if (i > 0) { val l = Prefs.homeOrder.toMutableList(); l.add(i - 1, l.removeAt(i)); Prefs.homeOrder = l; Prefs.save() } }, 17.dp, if (i > 0) C.text else C.dim, 38.dp)
                        IconBtn("down", { if (i < Prefs.homeOrder.size - 1) { val l = Prefs.homeOrder.toMutableList(); l.add(i + 1, l.removeAt(i)); Prefs.homeOrder = l; Prefs.save() } }, 17.dp, if (i < Prefs.homeOrder.size - 1) C.text else C.dim, 38.dp)
                        Txt(name, 15.sp, C.text, modifier = Modifier.weight(1f).padding(start = 6.dp))
                        Switch(id !in Prefs.homeHidden) { on -> Prefs.homeHidden = if (on) Prefs.homeHidden - id else Prefs.homeHidden + id; Prefs.save() }
                        Spacer(Modifier.width(12.dp))
                    }
                }
            } }
            item { Group("Bottom bar") {
                SettingRow("Explore", "Genres and radio (music)") { Switch("explore" !in Prefs.hiddenTabs) { on -> Prefs.hiddenTabs = if (on) Prefs.hiddenTabs - "explore" else Prefs.hiddenTabs + "explore"; Prefs.save() } }
            } }
            item { Group("Playback") {
                SettingRow("Original quality audio", "Off sends 320 kbps MP3 and uses less data") { Switch(Prefs.rawAudio) { Prefs.rawAudio = it; Prefs.save() } }
                SettingRow("Default video quality", "Tap to change · the player can still override per video", { val o = listOf(0, 360, 480, 720, 1080, 1440, 2160); Prefs.vq = o[(o.indexOf(Prefs.vq) + 1) % o.size]; Prefs.save() }) { Mono(if (Prefs.vq == 0) "AUTO" else "${Prefs.vq}P", C.red, 12.sp) }
                SettingRow("Autoplay next video", "Carries on with what the video suggests") { Switch(Prefs.autoplay) { Prefs.autoplay = it; Prefs.save() } }
            } }
            item { Group("SponsorBlock") {
                for ((k, n) in SB_ALL) SettingRow(n) { Switch(k in Prefs.sbCats) { on -> Prefs.sbCats = if (on) Prefs.sbCats + k else Prefs.sbCats - k; Prefs.save() } }
            } }
            item { Group("About") {
                SettingRow("Server", Api.base.removePrefix("https://").removePrefix("http://")) {}
                SettingRow("Clear image cache", "Frees space, covers load again", { try { ctx.imageLoader.memoryCache?.clear(); ctx.imageLoader.diskCache?.clear() } catch (_: Exception) {}; Nav.say("Cache cleared") }) { Ic("trash", 18.dp, C.sub) }
                SettingRow("Version", "adi@yt 0.40") {}
            } }
        }
    }
}

// =================== "see all" for a home row ===================
@Composable
fun CatalogScreen(r: RCatalog) {
    GlowFor("")
    val d = load(r.kind) {
        when (r.kind) {
            "recent" -> Api.albums("recent", 120); "repeat" -> Api.albums("frequent", 120); "new" -> Api.albums("newest", 120)
            "pls" -> Api.playlists().filter { it.title != "Liked songs" && !Api.isRadio(it) }
            "mix" -> { val g = Api.genres().take(12); val all = Api.albums("frequent", 60) + Api.albums("newest", 60); g.map { (n, _) -> Item("mix:$n", K.PLAYLIST, "$n Mix", "Made for you", all.firstOrNull { a -> a.extra == n }?.img ?: all.randomOrNull()?.img ?: "") } }
            else -> emptyList()
        }
    }
    Column(Modifier.fillMaxSize()) {
        BackBar()
        Header(r.title, "all")
        val list = d.v
        if (list == null) { if (d.failed) Empty("Couldn't load this list\n${d.err}") else Spinner(); return@Column }
        LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 200.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            items(list.size, key = { "cat" + list[it].id }) { i ->
                val it = list[i]
                Column(Modifier.press({ Nav.open(it) }, { Nav.menu = it })) {
                    ItemArt(it, Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(18.dp), 400); Spacer(Modifier.height(8.dp))
                    Txt(it.title, 14.sp, C.text, FontWeight.Medium, maxLines = 1); Txt(it.sub, 12.sp, C.sub, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun Hero(path: String, title: String, stat: String, lines: List<String> = emptyList()) {
    val acc = C.red
    val cur = Playback.current
    val base = artColor(cur?.img ?: "")
    val tint = if (cur != null) base else Color(0xFF0C0C0F)
    val blink by androidx.compose.animation.core.rememberInfiniteTransition(label = "cur").animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(700), androidx.compose.animation.core.RepeatMode.Reverse), label = "cura")
    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp).rise(0, 22f).clip(RoundedCornerShape(28.dp))
        .background(Brush.linearGradient(listOf(tint.copy(alpha = 0.55f), tint.copy(alpha = 0.16f), Color(0xFF0C0C0F))))
        .background(Brush.radialGradient(listOf(acc.copy(alpha = 0.16f), Color.Transparent), center = androidx.compose.ui.geometry.Offset(0f, 0f), radius = 520f))
        .border(1.dp, acc.copy(alpha = 0.22f), RoundedCornerShape(28.dp)).padding(22.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) { Mono(path, Color(0xCCFFFFFF)); Spacer(Modifier.width(4.dp)); Box(Modifier.size(width = 7.dp, height = 12.dp).background(Color.White.copy(alpha = blink))) }
            Spacer(Modifier.height(12.dp)); Dot(title, 30.sp, maxLines = 2)
            Spacer(Modifier.height(8.dp)); Mono(stat.uppercase(), Color(0xAAFFFFFF))
            if (lines.isNotEmpty()) { Spacer(Modifier.height(10.dp)); for (l in lines.take(3)) Txt(l, 13.sp, Color(0xDDFFFFFF), maxLines = 2, modifier = Modifier.padding(top = 2.dp).press({ Nav.push(RStats) }, null, 0.98f)) }
        }
    }
}

/** the same greeting the web home banner uses */
fun heroGreet(): String {
    val hr = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    val day = java.text.SimpleDateFormat("EEEE", java.util.Locale.ENGLISH).format(java.util.Date())
    val name = Prefs.dispName.ifEmpty { Api.user }
    return if (hr < 4) "Still up, $name?" else if (hr < 12) "Morning, $name." else if (hr < 17) "Afternoon, $name." else if (hr < 21) "Evening, $name." else "Late $day night, $name."
}

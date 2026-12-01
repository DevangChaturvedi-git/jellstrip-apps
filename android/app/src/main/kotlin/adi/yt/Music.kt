package adi.yt

import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.blur

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

val BOTTOM = PaddingValues(bottom = 200.dp)

fun greeting(): String { val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY); return if (h < 5) "Late night" else if (h < 12) "Good morning" else if (h < 17) "Good afternoon" else "Good evening" }

/** songs of a list, as rows; a tap plays the list from that song */
fun LazyListScope.songRows(list: List<Item>, numbered: Boolean = false, play: (Int) -> Unit = { Playback.play(list, it) }) {
    items(list.size, key = { "s" + it + list[it].id }) { i ->
        val s = list[i]
        SongRow(s, { play(i) }, { Nav.menu = s }, if (numbered) i else null, Playback.current?.id == s.id)
    }
}

@Composable
fun BigHeader(img: String, title: String, sub: String, meta: String, round: Boolean = false, onSub: (() -> Unit)? = null, custom: (@Composable () -> Unit)? = null, actions: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(8.dp))
        Box(Modifier.rise(0, 20f)) { if (custom != null) custom() else Art(img, Modifier.size(250.dp), if (round) CircleShape else RoundedCornerShape(26.dp), 700) }
        Spacer(Modifier.height(20.dp))
        Dot(title, 28.sp, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(6.dp))
        if (sub.isNotEmpty()) Box(Modifier.fillMaxWidth().let { m -> if (onSub != null) m.press(onSub) else m }) { Txt(sub, 15.sp, C.red, FontWeight.Medium, maxLines = 1) }
        if (meta.isNotEmpty()) { Spacer(Modifier.height(2.dp)); Box(Modifier.fillMaxWidth()) { Mono(meta.uppercase(), C.sub) } }
        Spacer(Modifier.height(18.dp))
        actions()
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
fun PlayShuffle(list: List<Item>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.weight(1f).clip(CircleShape).background(C.white).press({ Playback.play(list) }).padding(vertical = 14.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Ic("play", 18.dp, Color.Black); Spacer(Modifier.width(8.dp)); Txt("Play", 15.sp, Color.Black, FontWeight.SemiBold)
        }
        Row(Modifier.weight(1f).clip(CircleShape).background(C.card2).press({ Playback.play(list.shuffled(), shuffled = false) }).padding(vertical = 14.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Ic("shuffle", 18.dp, C.text); Spacer(Modifier.width(8.dp)); Txt("Shuffle", 15.sp, C.text, FontWeight.SemiBold)
        }
        // download: keep the whole album or playlist on the phone (tap again when it's all there to remove it)
        val songs = list.filter { it.kind == K.SONG }
        if (songs.isNotEmpty()) {
            val have = songs.count { Offline.has(it) }; val busy = songs.count { it.id in Offline.progress }
            val all = have == songs.size
            Box(Modifier.size(50.dp).clip(CircleShape).background(if (all) C.white else C.card2).press({ if (all) { Offline.remove(songs); Nav.say("Removed from this phone") } else Offline.download(songs) }), contentAlignment = Alignment.Center) {
                when {
                    busy > 0 -> Mono("${(100 * (have + songs.filter { it.id in Offline.progress }.sumOf { (Offline.progress[it.id] ?: 0f).toDouble() }) / songs.size).toInt()}%", C.text, 10.sp)
                    all -> Ic("check", 20.dp, Color.Black)
                    else -> Ic("down", 20.dp, C.text)
                }
            }
        }
    }
}

// =================== home ===================
class MHome(val again: List<Item>, val recent: List<Item>, val frequent: List<Item>, val newest: List<Item>, val loved: List<Item>, val playlists: List<Item>, val mixes: List<Item>, val jump: List<Item> = emptyList())

@Composable
fun MusicHome() {
    val scope = rememberCoroutineScope()
    val d = load("mh" + Nav.fresh) {
        coroutineScope {
            val again = async { try { Api.listenAgain() } catch (_: Exception) { emptyList() } }
            val jb = async { try { Api.jumpBack() } catch (_: Exception) { emptyList() } }
            val recent = async { Api.albums("recent", 12) }; val freq = async { Api.albums("frequent", 12) }; val newest = async { Api.albums("newest", 12) }
            val loved = async { try { val p = Api.playlists().firstOrNull { it.title == "Liked songs" }; if (p != null) Api.playlistSongs(p.id).second.reversed() else Api.starred() } catch (_: Exception) { emptyList() } }
            val pls = async { try { Api.playlists().filter { it.title != "Liked songs" && !Api.isRadio(it) } } catch (_: Exception) { emptyList() } }
            val gen = async { try { Api.genres().take(6) } catch (_: Exception) { emptyList() } }
            val all = recent.await() + freq.await() + newest.await()
            val mixes = gen.await().map { (g, _) -> Item("mix:$g", K.PLAYLIST, "$g Mix", "Made for you", all.firstOrNull { a -> a.extra == g }?.img ?: all.randomOrNull()?.img ?: "") }
            MHome(again.await(), recent.await(), freq.await(), newest.await(), loved.await(), pls.await(), mixes, jb.await())
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { Likes.refresh(); Covers.loadMeta(); Taste.refresh() }
    var recRows by remember { mutableStateOf(Api.recCached()) }
    var albumsFor by remember { mutableStateOf(Api.albumsFor) }
    androidx.compose.runtime.LaunchedEffect(Nav.fresh) {
        if (recRows.isEmpty() || Nav.fresh > 0 || System.currentTimeMillis() - Api.recAt > 30 * 60_000L) try { recRows = Api.recRows(); Api.recAt = System.currentTimeMillis() } catch (_: Exception) {}
        Api.warm(recRows.flatMap { it.second.take(3) })
        if (albumsFor.isEmpty() || Nav.fresh > 0) try { albumsFor = Api.recAlbums(recRows) } catch (_: Exception) {}
    }
    val ins = load("hins") { Api.heroInsight() }
    LazyColumn(Modifier.fillMaxSize(), Nav.list("mhome"), contentPadding = BOTTOM) {
        item { TopBar("Music", "adi@yt") }
        val h = d.v
        item { Hero("adi@yt:~/music$", heroGreet(), if (h == null) "Fresh week. Let’s find something good." else "${h.loved.size} songs liked · ${h.playlists.size} playlists · ${h.recent.size + h.newest.size} albums to pick up", ins.v ?: emptyList()) }
        item {
            Row(Modifier.padding(start = 20.dp, top = 6.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(end = 20.dp)) {
                    item { Pill("Shuffle library", true, "shuffle") { scope.launch { try { Playback.play(Api.randomSongs(80)) } catch (_: Exception) { Nav.say("Couldn't reach your library") } } } }
                    item { Pill("Liked songs", false, "heart") { Nav.push(RPlaylist("", false, "Liked songs")) } }
                    item { Pill("Queue", false, "queue") { Nav.push(RQueue) } }
                    item { Pill("Refresh", false, "refresh") { Api.recNonce++; Nav.fresh++; Nav.say("Fresh picks") } }
                }
            }
        }
        recRows.forEachIndexed { i, (title, l) -> item(key = "rec$i") { Section(title) { Rail(l, { s -> Playback.play(l, l.indexOfFirst { it.id == s.id }.coerceAtLeast(0)) }, { Nav.menu = it }) } } }
        val recAlbums = albumsFor
        if (recAlbums.size >= 3) item(key = "recal") { Section("Albums for you") { Rail(recAlbums, { Nav.open(it) }, { Nav.menu = it }) } }
        if (h == null) { item { if (d.failed) Empty("Can't reach your music server.\nCheck that you're on your network or Tailscale.\n${d.err}") else Spinner() }; return@LazyColumn }
        for (id in Prefs.homeOrder) {
            if (id in Prefs.homeHidden) continue
            when (id) {
                "listen" -> if (h.again.isNotEmpty()) item(key = "hs$id") { Section("Listen again") { Rail(h.again, { s -> Playback.play(h.again, h.again.indexOfFirst { it.id == s.id }.coerceAtLeast(0)) }, { Nav.menu = it }) } }
                "mix" -> if (h.mixes.isNotEmpty()) item(key = "hs$id") { Section("Made for you", onAction = { Nav.push(RCatalog("mix", "Made for you")) }) { Rail(h.mixes, { Nav.open(it) }) } }
                "recent" -> if (h.jump.isNotEmpty()) item(key = "hs$id") { Section("Jump back in") { Rail(h.jump, { s -> Playback.play(h.jump, h.jump.indexOfFirst { it.id == s.id }.coerceAtLeast(0)) }, { Nav.menu = it }) } }
                    else if (h.recent.isNotEmpty()) item(key = "hs$id") { Section("Jump back in", onAction = { Nav.push(RCatalog("recent", "Jump back in")) }) { Rail(h.recent, { Nav.open(it) }, { Nav.menu = it }) } }
                "liked" -> if (h.loved.isNotEmpty()) {
                    item(key = "hs$id") { Section("Liked songs", onAction = { Nav.push(RPlaylist("", false, "Liked songs")) }) {} }
                    songRows(h.loved.take(5)) { Playback.play(h.loved, it) }
                }
                "repeat" -> if (h.frequent.isNotEmpty()) item(key = "hs$id") { Section("On repeat", onAction = { Nav.push(RCatalog("repeat", "On repeat")) }) { Rail(h.frequent, { Nav.open(it) }, { Nav.menu = it }) } }
                "new" -> if (h.newest.isNotEmpty()) item(key = "hs$id") { Section("Recently added", onAction = { Nav.push(RCatalog("new", "Recently added")) }) { Rail(h.newest, { Nav.open(it) }, { Nav.menu = it }) } }
                "pls" -> if (h.playlists.isNotEmpty()) item(key = "hs$id") { Section("Your playlists", onAction = { Nav.push(RCatalog("pls", "Your playlists")) }) { Rail(h.playlists, { Nav.open(it) }) } }
            }
        }
    }
}

// =================== explore ===================
private val TINTS = listOf(0xFF3A1D5C, 0xFF123B4A, 0xFF4A1F2B, 0xFF1D4A2B, 0xFF4A3A12, 0xFF1F2A5C, 0xFF4A1D3F, 0xFF2B4A4A)

@Composable
fun MusicExplore() {
    val scope = rememberCoroutineScope()
    val g = load(Unit) { Api.genres() }
    val slot = System.currentTimeMillis() / 14_400_000L
    val ar = load("radar$slot") { Api.radioArtists().ifEmpty { Api.albums("frequent", 30).filter { it.artistId.isNotEmpty() }.distinctBy { it.artistId }.take(12) } }
    val gr = load("ragr$slot") { Api.radioGenres() }
    LazyColumn(Modifier.fillMaxSize(), Nav.list("mexp"), contentPadding = BOTTOM) {
        item { TopBar("Explore", "genres · radio") }
        item { Section("Radio") {
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Station("Library shuffle", "everything you own", "") { scope.launch { try { Playback.play(Api.randomSongs(100)) } catch (_: Exception) {} } } }
                item { Station("Liked radio", "your hearts, and more like them", "") { scope.launch { try { val p = Api.playlists().firstOrNull { it.title == "Liked songs" }; if (p != null) Playback.play(Api.playlistSongs(p.id).second.shuffled()) } catch (_: Exception) {} } } }
                ar.v?.let { l -> items(l.size) { i -> val a = l[i]; Station(a.sub, "artist radio", a.img) { scope.launch { try {
                    val top = Api.artistPage(a.artistId).third.ifEmpty { Api.albumSongs(a.id).second }; val sim = if (top.isNotEmpty()) Api.similar(top[0].ndId, 40) else emptyList()
                    Playback.play((top.take(3) + sim).distinctBy { s -> s.id }) } catch (_: Exception) { Nav.say("Couldn't start that radio") } } } } }
                gr.v?.let { l -> items(l.size) { i -> Station(l[i], "genre radio", "") { scope.launch { try { Playback.play(Api.songsByGenre(l[i], 80).shuffled()) } catch (_: Exception) { Nav.say("Couldn't start that radio") } } } } }
            } } }
        item { Section("Genres") {} }
        val genres = g.v
        if (genres == null) item { if (g.failed) Empty("Can't reach your music server") else Spinner() }
        else items((genres.size + 1) / 2, key = { "g$it" }) { r ->
            Row(Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (c in 0..1) { val i = r * 2 + c
                    if (i < genres.size) Box(Modifier.weight(1f).aspectRatio(1.7f).clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(Color(TINTS[i % TINTS.size]), Color(0xFF0C0C0F)))).press({ Nav.push(RGenre(genres[i].first)) }).padding(16.dp)) {
                        Dot(genres[i].first, 18.sp, modifier = Modifier.align(Alignment.TopStart), maxLines = 2)
                        Mono("${genres[i].second} songs".uppercase(), Color(0x99FFFFFF), modifier = Modifier.align(Alignment.BottomStart))
                    } else Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun Station(title: String, sub: String, img: String, onClick: () -> Unit) {
    Column(Modifier.width(132.dp).press(onClick)) {
        Box(Modifier.size(132.dp)) {
            Box(Modifier.fillMaxSize().clip(CircleShape).background(C.card2), contentAlignment = Alignment.Center) { if (img.isNotEmpty()) Art(img, Modifier.fillMaxSize(), CircleShape, 300) else Ic("radio", 40.dp, C.red) }
            Box(Modifier.align(Alignment.BottomEnd).size(36.dp).clip(CircleShape).background(C.white), contentAlignment = Alignment.Center) { Ic("play", 14.dp, Color.Black) }
        }
        Spacer(Modifier.height(8.dp)); Txt(title, 13.sp, C.text, FontWeight.Medium, maxLines = 1, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Txt(sub, 11.sp, C.sub, maxLines = 1, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

// =================== library ===================
@Composable
fun MusicLibrary() {
    var tab by remember { mutableStateOf(0) }
    var q by remember { mutableStateOf("") }
    val tabs = listOf("Playlists", "Albums", "Artists", "Songs", "Liked", "Saved", "Radio", "Downloads")
    Column(Modifier.fillMaxSize()) {
        TopBar("Library", "your music")
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(tabs.size) { Pill(tabs[it], tab == it) { tab = it; q = "" } }; item { Pill("History", false, "clock") { Nav.push(RHistory) } } }
        Spacer(Modifier.height(10.dp))
        Field(q, { q = it }, "filter", modifier = Modifier.padding(horizontal = 20.dp))
        Spacer(Modifier.height(8.dp))
        when (tab) {
            0 -> { Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp)) { Pill("New playlist", true, "list") { Nav.newPl = 0 }; Spacer(Modifier.width(8.dp)); Pill("Import", false, "down") { Nav.push(RImport) }; Spacer(Modifier.width(8.dp)); Pill("Smart", false, "bolt") { Nav.push(RSmartEdit("")) } }
                    LaunchedEffect(Unit) { Smart.refresh() }
                    if (Smart.list.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) { items(Smart.list.size) { i -> Pill(Smart.list[i].name, false, "bolt") { Nav.push(RSmart(Smart.list[i].id)) } } }
                    GridTab("lpl", q) { Api.playlists().filter { !Api.isRadio(it) } } }
            1 -> GridTab("lal", q) { Api.albums("alphabeticalByName", 200) }
            2 -> GridTab("lar", q) { Api.artists() }
            3 -> SongsTab("lso", q) { Api.allSongs().sortedBy { it.title.lowercase() } }
            5 -> { androidx.compose.runtime.LaunchedEffect(Unit) { Saves.refresh() }; if (Saves.list.isEmpty()) Empty("Nothing saved yet.\nOpen a song’s menu and tap “Save for later” — it shows up here, and on the web too.") else SavedList(q) }
            6 -> GridTab("lrd", q) { Api.playlists().filter { Api.isRadio(it) } }
            7 -> DownloadsTab(q)
            else -> SongsTab("llk", q) { val p = Api.playlists().firstOrNull { it.title == "Liked songs" }; if (p != null) Api.playlistSongs(p.id).second.reversed() else Api.starred() }
        }
    }
}

@Composable
fun GridTab(key: String, q: String, f: suspend () -> List<Item>) {
    val d = load(key) { f() }
    val list = d.v?.filter { q.isEmpty() || it.title.contains(q, true) || it.sub.contains(q, true) }
    if (list == null) { if (d.failed) Empty("Can't reach your music server") else Spinner(); return }
    if (list.isEmpty()) { Empty("Nothing here yet"); return }
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 200.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        items(list.size, key = { "$key${list[it].id}" }) { i ->
            val it = list[i]
            Column(Modifier.press({ Nav.open(it) }, { Nav.menu = it })) {
                val round = it.kind == K.ARTIST
                ItemArt(it, Modifier.fillMaxWidth().aspectRatio(1f), if (round) CircleShape else RoundedCornerShape(18.dp), 400)
                Spacer(Modifier.height(8.dp))
                Txt(it.title, 14.sp, C.text, FontWeight.Medium, maxLines = 1, align = if (round) TextAlign.Center else TextAlign.Start, modifier = Modifier.fillMaxWidth())
                Txt(it.sub, 12.sp, C.sub, maxLines = 1, align = if (round) TextAlign.Center else TextAlign.Start, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
fun SongsTab(key: String, q: String, f: suspend () -> List<Item>) {
    val d = load(key) { f() }
    val all = d.v
    if (all == null) { if (d.failed) Empty("Can't reach your music server") else Spinner(); return }
    val list = if (q.isEmpty()) all else all.filter { it.title.contains(q, true) || it.sub.contains(q, true) || it.album.contains(q, true) }
    if (list.isEmpty()) { Empty(if (q.isEmpty()) "Nothing here yet" else "No match"); return }
    LazyColumn(Modifier.fillMaxSize(), Nav.list(key), contentPadding = BOTTOM) {
        item { Box(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) { PlayShuffle(list) } }
        songRows(list)
    }
}

// =================== detail screens ===================
@Composable
fun AlbumScreen(id: String) {
    val d = load(id) { Api.albumSongs(id) }
    val notes = load("an$id") { Api.albumNotes(id) }
    d.v?.first?.img?.let { GlowFor(it) }
    Column(Modifier.fillMaxSize()) {
        BackBar("album")
        val (a, songs) = d.v ?: run { if (d.failed) Empty("Couldn't open this album") else Spinner(); return@Column }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
            item {
                BigHeader(a.img, a.title, a.sub, listOf(if (a.year > 0) a.year.toString() else "", "${songs.size} songs", fmtLong(songs.sumOf { it.dur })).filter { it.isNotEmpty() }.joinToString(" · "), onSub = { if (a.artistId.isNotEmpty()) Nav.push(RArtist(a.artistId)) }) { PlayShuffle(songs) }
            }
            songRows(songs, numbered = true)
            val n = notes.v ?: ""
            if (n.isNotEmpty()) item { Section("About") { Txt(n, 14.sp, Color(0xFFC8C8CE), modifier = Modifier.padding(horizontal = 20.dp), lineHeight = 21.sp, maxLines = 12) } }
            if (a.artistId.isNotEmpty()) item { MoreBy(a) }
        }
    }
}
@Composable
fun MoreBy(a: Item) {
    val m = load("mb" + a.artistId) { Api.artistPage(a.artistId).second.filter { it.id != a.id } }
    val l = m.v ?: return
    if (l.isNotEmpty()) Section("More by ${a.sub}") { Rail(l, { Nav.open(it) }, { Nav.menu = it }) }
}
fun fmtLong(sec: Int): String { val m = sec / 60; return if (m >= 60) "${m / 60} hr ${m % 60} min" else "$m min" }

@Composable
fun ArtistScreen(id: String) {
    val scope = rememberCoroutineScope()
    val d = load(id) { Api.artistPage(id) }
    val info = load("ai$id") { Api.artistInfo(id) }
    var more by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    val (a, albums, top) = d.v ?: run { Column(Modifier.fillMaxSize()) { BackBar("artist"); if (d.failed) Empty("Couldn't open this artist\n${d.err}") else Spinner() }; return }
    GlowFor("")
    fun hit(t: String, s: String = "") = q.isEmpty() || t.contains(q, true) || s.contains(q, true)
    val singles = albums.filter { it.count in 1..6 && hit(it.title) }; val full = albums.filter { (it.count > 6 || it.count == 0) && hit(it.title) }
    val latest = albums.filter { it.year > 0 }.sortedByDescending { it.year }.take(8)
    val topF = top.filter { hit(it.title, it.album) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
            item {
                Box(Modifier.fillMaxWidth().height(380.dp).clipToBounds()) {
                    // no artist photo: a gradient from their own songs' artwork instead of a grey placeholder
                    val cover = albums.firstOrNull()?.img ?: top.firstOrNull()?.img ?: ""
                    val cc = artColor(cover); val ac = artColor(a.img)
                    val ph by androidx.compose.runtime.produceState(Api.placeholderKnown(a.img), a.img) { value = Api.isPlaceholder(a.img) }
                    val noPhoto = a.img.isEmpty() || ph != false || maxOf(ac.red, ac.green, ac.blue) - minOf(ac.red, ac.green, ac.blue) < 0.06f
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(cc, androidx.compose.ui.graphics.lerp(cc, Color.Black, 0.55f), Color.Black), start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset(1000f, 1500f))))
                    if (noPhoto && cover.isNotEmpty()) {
                        Art(cover, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.5f; scaleY = 1.5f }.blur(48.dp), RoundedCornerShape(0.dp), 200)
                        Box(Modifier.align(Alignment.Center).padding(bottom = 70.dp).size(150.dp).graphicsLayer { shadowElevation = 40f; shape = CircleShape; clip = true }) { Art(cover, Modifier.fillMaxSize(), CircleShape, 400) }
                    }
                    if (ph == false && !noPhoto) Art(a.img, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), 900)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x66000000), 0.45f to Color.Transparent, 0.85f to Color(0xF2000000), 1f to Color.Black)))
                    Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp, vertical = 16.dp).rise(80)) {
                        Mono("ARTIST", Color(0xCCFFFFFF))
                        Dot(a.title, 44.sp, modifier = Modifier.fillMaxWidth(), maxLines = 2)
                        Spacer(Modifier.height(4.dp))
                        Mono("${albums.size} ${if (albums.size == 1) "RELEASE" else "RELEASES"} · ${albums.sumOf { it.count }} SONGS IN YOUR LIBRARY", C.red)
                    }
                }
            }
            item {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).rise(140), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clip(CircleShape).background(C.white).press({ if (top.isNotEmpty()) Playback.play(top) }).padding(vertical = 14.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) { Ic("play", 18.dp, Color.Black); Spacer(Modifier.width(8.dp)); Txt("Play", 15.sp, Color.Black, FontWeight.SemiBold) }
                    Row(Modifier.weight(1f).clip(CircleShape).background(C.card2).press({ if (top.isNotEmpty()) Playback.play(top.shuffled()) }).padding(vertical = 14.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) { Ic("shuffle", 18.dp, C.text); Spacer(Modifier.width(8.dp)); Txt("Shuffle", 15.sp, C.text, FontWeight.SemiBold) }
                    val cx = androidx.compose.ui.platform.LocalContext.current; val akey = "a:" + a.title.trim().lowercase(); var bell by remember(a.id) { mutableStateOf(!ReleaseWatch.isMuted(cx, akey)) }
                    Box(Modifier.size(50.dp).clip(CircleShape).background(C.card2).press({ bell = ReleaseWatch.toggle(cx, akey); Nav.say(if (bell) "You'll get notified about new music" else "Notifications off for ${a.title}") }, null, 0.9f), contentAlignment = Alignment.Center) { Ic(if (bell) "bell" else "bellx", 22.dp, if (bell) C.red else C.dim) }
                    Box(Modifier.size(50.dp).clip(CircleShape).background(C.card2).press({ scope.launch { try { val sim = if (top.isNotEmpty()) Api.similar(top[0].ndId, 40) else emptyList(); Playback.play((top.take(3) + sim).distinctBy { s -> s.id }); Nav.say("Artist radio") } catch (_: Exception) { Nav.say("Couldn't start radio") } } }), contentAlignment = Alignment.Center) { Ic("radio", 22.dp, C.red) }
                }
            }
            item { Box(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) { Field(q, { q = it }, "search ${a.title}") } }
            if (q.isEmpty() && latest.isNotEmpty()) item { Section("Latest releases") { Rail(latest, { Nav.open(it) }, { Nav.menu = it }) } }
            if (topF.isNotEmpty()) { item { Section("Popular") {} }; songRows(topF.take(if (q.isEmpty()) 6 else 30), numbered = q.isEmpty()) { Playback.play(topF, it) } }
            if (full.isNotEmpty()) item { Section("Discography") { Rail(full.sortedByDescending { it.year }, { Nav.open(it) }, { Nav.menu = it }) } }
            if (singles.isNotEmpty()) item { Section("Singles & EPs") { Rail(singles.sortedByDescending { it.year }, { Nav.open(it) }, { Nav.menu = it }) } }
            if (q.isNotEmpty() && topF.isEmpty() && full.isEmpty() && singles.isEmpty()) item { Empty("Nothing by ${a.title} matches “$q”") }
            val sim = if (q.isEmpty()) info.v?.similar ?: emptyList() else emptyList()
            if (sim.isNotEmpty()) item { Section("Fans also like") { Rail(sim, { Nav.open(it) }) } }
            val b = info.v?.bio ?: ""
            if (b.isNotEmpty()) item { Section("About") { Column(Modifier.padding(horizontal = 20.dp).clip(RoundedCornerShape(20.dp)).background(C.card).animateContentSize().press({ more = !more }, null, 0.99f).padding(16.dp)) { Txt(b, 14.sp, Color(0xFFC8C8CE), maxLines = if (more) 100 else 6, lineHeight = 21.sp); Spacer(Modifier.height(8.dp)); Mono(if (more) "SHOW LESS" else "READ MORE", C.red) } } }
        }
        Box(Modifier.statusBarsPadding().padding(start = 6.dp, top = 6.dp).size(42.dp).clip(CircleShape).background(Color(0x66000000)), contentAlignment = Alignment.Center) { IconBtn("back", { Nav.pop() }, 22.dp) }
    }
}

@Composable
fun PlaylistScreen(r: RPlaylist) {
    var adding by remember { mutableStateOf(false) }
    val d = load(r.id) { if (r.yt) Api.ytPlaylist(r.id) else if (r.id.isEmpty()) { val p = Api.playlists().firstOrNull { it.title == "Liked songs" } ?: throw java.io.IOException("none"); Api.playlistSongs(p.id) } else Api.playlistSongs(r.id) }
    Column(Modifier.fillMaxSize()) {
        BackBar(if (r.yt) "playlist · youtube" else "playlist")
        val (p, items) = d.v ?: run { if (d.failed) Empty("Couldn't open this playlist\n${d.err}") else Spinner(); return@Column }
        GlowFor(items.firstOrNull()?.img ?: p.img)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
            item { BigHeader(items.firstOrNull()?.img ?: p.img, r.name.ifEmpty { p.title }, playlistDesc(p, items), "${items.size} ${if (r.yt) "videos" else "songs"}", custom = if (r.yt || p.id.isEmpty()) null else ({ PlaylistArt(p.id, items.firstOrNull()?.img ?: p.img, Modifier.size(250.dp), RoundedCornerShape(26.dp), 700) })) { PlayShuffle(items) } }
            if (r.yt) items(items.size, key = { "v" + items[it].id + it }) { i -> VideoRow(items[i], { Playback.play(items, i); Nav.push(RWatch(items[i])) }, { Nav.menu = items[i] }) }
            else {
                if (!r.yt && p.id.isNotEmpty()) item { Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pill("Add songs", true, "plus") { adding = true }; Pill("More", false, "more") { Nav.menu = p } } }
                songRows(items, numbered = true)
                val arts = items.filter { it.artistId.isNotEmpty() }.groupBy { it.artistId }.entries.sortedByDescending { it.value.size }.take(30)
                if (arts.isNotEmpty()) {
                    item { Section("Artists in this playlist") {} }
                    item { LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(arts.size) { i -> val e = arts[i]; Pill(e.value.first().sub.substringBefore(",") + " · " + e.value.size, false, "mic") { Nav.push(RArtist(e.key)) } } } }
                }
            }
        }
        if (adding) AddSongsDialog(p.id, items) { adding = false; Api.forget(); Nav.say("Playlist updated") }
    }
}

@Composable
fun AddSongsDialog(plId: String, existing: List<Item>, done: () -> Unit) {
    var q by remember { mutableStateOf("") }; var res by remember { mutableStateOf<List<Item>>(emptyList()) }; val added = remember { mutableStateListOf<String>() }
    val sc = rememberCoroutineScope()
    androidx.compose.runtime.LaunchedEffect(q) { if (q.trim().length < 2) { res = try { Api.addSuggestions(existing) } catch (_: Exception) { emptyList() }; return@LaunchedEffect }; kotlinx.coroutines.delay(350); res = try { Api.search3(q.trim(), 30, 0, 0).first } catch (_: Exception) { emptyList() } }
    androidx.compose.ui.window.Dialog(onDismissRequest = done, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF08080A)).statusBarsPadding().padding(top = 8.dp)) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Field(q, { q = it }, "search songs to add") }; Spacer(Modifier.width(8.dp)); Pill("Done", true) { done() } }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
                if (q.trim().length < 2 && res.isNotEmpty()) item { Mono(if (existing.isNotEmpty()) "SUGGESTED FOR THIS PLAYLIST" else "BASED ON WHAT YOU PLAY LATELY", C.sub, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
                items(res.size, key = { "as" + res[it].id }) { i -> val s = res[i]; val on = s.id in added
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SongRow(s, { }, null, null, false) }
                        IconBtn(if (on) "check" else "plus", { if (!on) { added.add(s.id); sc.launch { try { Api.addToPlaylist(plId, s.ndId) } catch (_: Exception) { added.remove(s.id); Nav.say("Couldn't add") } } } }, 20.dp, if (on) C.red else C.text)
                    } }
            }
        }
    }
}

@Composable
fun GenreScreen(g: String) {
    val d = load(g) { Api.songsByGenre(g, 200) }
    Column(Modifier.fillMaxSize()) {
        BackBar("genre")
        val songs = d.v ?: run { if (d.failed) Empty("Couldn't open this genre") else Spinner(); return@Column }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
            item { Header(g, "${songs.size} songs"); Box(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { PlayShuffle(songs) } }
            songRows(songs)
        }
    }
}

@Composable
fun MixScreen(r: RMix) {
    val d = load(r.genre) { Api.randomSongs(60, r.genre) }
    Column(Modifier.fillMaxSize()) {
        BackBar("made for you")
        val songs = d.v ?: run { if (d.failed) Empty("Couldn't build this mix") else Spinner(); return@Column }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
            item { BigHeader(songs.firstOrNull()?.img ?: "", r.name, "", "${songs.size} songs · fresh every day") { PlayShuffle(songs) } }
            songRows(songs)
        }
    }
}

@Composable
fun QueueScreen() {
    Column(Modifier.fillMaxSize()) {
        BackBar("queue")
        if (Playback.queue.isEmpty()) { Empty("Nothing queued.\nUse “Play next” or “Add to queue” from any song’s menu."); return@Column }
        val q = Playback.queue.toList()
        var dragIdx by remember { mutableStateOf(-1) }; var dragDy by remember { mutableStateOf(0f) }; var dragH by remember { mutableStateOf(1f) }
        val qs = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (Playback.index + 1).coerceIn(0, q.size + 1))
        // dragging a song to the top or bottom edge keeps the list scrolling, and the song stays under the finger
        LaunchedEffect(Unit) {
            while (true) {
                androidx.compose.runtime.withFrameNanos { }
                if (dragIdx < 0) continue
                val li = qs.layoutInfo; val info = li.visibleItemsInfo.firstOrNull { it.index == dragIdx + 2 } ?: continue
                val top = info.offset + dragDy; val bot = top + info.size; val edge = 150f; val endY = li.viewportEndOffset - li.afterContentPadding + 70f
                val v = if (top < edge) -((edge - top) / edge).coerceIn(0.15f, 1f) * 34f else if (bot > endY - edge) ((bot - (endY - edge)) / edge).coerceIn(0.15f, 1f) * 34f else 0f
                if (v != 0f) { val c = qs.scrollBy(v); dragDy += c }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), qs, contentPadding = BOTTOM) {
            item { Header("Up next", "${q.size} items") }
            item {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Shuffle upcoming", false, "shuffle") {
                        val cur = Playback.index; val rest = q.drop(cur + 1).shuffled()
                        for (k in rest.indices) { val from = Playback.queue.indexOfFirst { it.id == rest[k].id }.takeIf { it >= 0 } ?: continue; Playback.move(from, (cur + 1 + k).coerceAtMost(Playback.queue.size - 1)) }
                        Nav.say("Shuffled what's next")
                    }
                    Pill("Radio", false, "radio") { Playback.startRadio() }
                    Pill("Clear upcoming", false, "trash") { while (Playback.queue.size > Playback.index + 1) Playback.removeAt(Playback.queue.size - 1); Nav.say("Cleared") }
                }
            }
            items(q.size, key = { "q" + it + q[it].id }) { i ->
                val s = q[i]; val now = i == Playback.index
                val drag = dragIdx == i; var h by remember { mutableStateOf(1) }
                val tgt = if (dragIdx >= 0) (dragIdx + Math.round(dragDy / dragH)).coerceIn(0, q.size - 1) else -1
                val shiftTo = if (dragIdx < 0 || drag) 0f else if (dragIdx < tgt && i in (dragIdx + 1)..tgt) -dragH else if (dragIdx > tgt && i in tgt until dragIdx) dragH else 0f
                val shift by androidx.compose.animation.core.animateFloatAsState(shiftTo, androidx.compose.animation.core.spring(0.8f, 600f), label = "qs")
                Row(Modifier.fillMaxWidth().zIndex(if (drag) 1f else 0f).graphicsLayer { translationY = if (drag) dragDy else shift; scaleX = if (drag) 1.02f else 1f; scaleY = if (drag) 1.02f else 1f; shadowElevation = if (drag) 24f else 0f }
                    .background(if (drag) Color(0xFF1C1C1E) else Color.Transparent)
                    .onSizeChanged { h = it.height.coerceAtLeast(1) }
                    .pointerInput(s.id, i) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragIdx = i; dragDy = 0f; dragH = h.toFloat() },
                            onDrag = { c, d -> c.consume(); dragDy += d.y },
                            onDragEnd = { val to = (i + Math.round(dragDy / h)).coerceIn(0, q.size - 1); dragIdx = -1; dragDy = 0f; if (to != i) Playback.move(i, to) },
                            onDragCancel = { dragIdx = -1; dragDy = 0f })
                    }, verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { if (s.kind == K.VIDEO) VideoRow(s, { Playback.jump(i) }, { Nav.menu = s }) else SongRow(s, { Playback.jump(i) }, null, i, now) }
                    Ic("grip", 18.dp, C.dim); Spacer(Modifier.width(6.dp))
                    if (!now) IconBtn("close", { Playback.removeAt(i) }, 16.dp, C.sub, 34.dp)
                }
            }
        }
    }
}

@Composable
fun RouteScreen(r: Route) {
    Box(Modifier.fillMaxSize()) {
        when (r) {
            is RAlbum -> AlbumScreen(r.id)
            is RArtist -> ArtistScreen(r.id)
            is RPlaylist -> PlaylistScreen(r)
            is RGenre -> GenreScreen(r.name)
            is RMix -> MixScreen(r)
            is RChannel -> ChannelScreen(r.id)
            is RWatch -> WatchScreen(r.item)
            is RShort -> ShortsPager(r.list, r.start, true)
            is RCatalog -> CatalogScreen(r)
            RImport -> ImportScreen()
            is RRemote -> TvRemoteScreen(r.ip, r.name)
            RProfile -> ProfileScreen()
            RSettings -> SettingsScreen()
            RRequests -> RequestsScreen()
            RYtImport -> YtImportScreen()
            RQueue -> QueueScreen()
            RHistory -> HistoryScreen()
            is RSmart -> SmartScreen(r.id)
            is RSmartEdit -> SmartEditScreen(r.id)
            RStats -> StatsScreen()
            RSongs -> Empty("Coming soon")
        }
    }
}

@Composable
fun SavedList(q: String) {
    val all = Saves.list; val list = if (q.isEmpty()) all else all.filter { it.title.contains(q, true) || it.sub.contains(q, true) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
        item { Box(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) { PlayShuffle(list) } }
        songRows(list)
    }
}


/** the playlist's own description, or — when it has none — who is in it */
fun playlistDesc(p: Item, items: List<Item>): String {
    val own = Covers.descOf(p.id).ifEmpty { p.sub }
    if (own.isNotBlank() && !Regex("(?i)^\\s*\\d+\\s*(songs?|tracks?|videos?|items?)").containsMatchIn(own)) return own
    val names = items.flatMap { it.sub.split(",").map { n -> n.trim() } }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(3).map { it.key }
    return when (names.size) { 0 -> ""; 1 -> "Featuring ${names[0]}"; 2 -> "Featuring ${names[0]} and ${names[1]}"; else -> "Featuring ${names[0]}, ${names[1]} and more" }
}

package adi.yt

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C as MC
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun VideoRow(it: Item, onClick: () -> Unit, onMore: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().press(onClick, onMore, 0.985f).padding(horizontal = 20.dp, vertical = 7.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.width(132.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(C.card2)) {
            Art(it.img, Modifier.fillMaxSize(), RoundedCornerShape(12.dp), 300)
            if (it.id in Api.watchedIds) Box(Modifier.align(Alignment.TopStart).padding(5.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xCC000000)).padding(horizontal = 5.dp, vertical = 1.dp)) { Mono("✓", C.sub, 9.sp) }
            if (it.dur > 0) Box(Modifier.align(Alignment.BottomEnd).padding(5.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xCC000000)).padding(horizontal = 5.dp, vertical = 1.dp)) { Mono(fmt(it.dur * 1000L), Color.White, 10.sp) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Txt(it.title, 14.sp, C.text, FontWeight.Medium, maxLines = 2, lineHeight = 18.sp)
            Spacer(Modifier.height(3.dp)); Txt(it.sub, 12.sp, C.sub, maxLines = 1); if (it.extra.isNotEmpty()) Txt(it.extra, 12.sp, C.dim, maxLines = 1)
        }
        if (onMore != null) IconBtn("more", onMore, 20.dp, C.sub, 36.dp)
    }
}

// =================== home ===================
@Composable
fun VideoHome() {
    val brain = load("brain") { Api.brain() }
    LaunchedEffect(Unit) { Block.refresh() }
    val chips = listOf("For you") + (brain.v?.genres?.take(4) ?: emptyList()) + listOf("New from channels", "Trending")
    var chip by remember { mutableStateOf("For you") }
    val feed = load(chip + "#" + Nav.fresh) {
        when (chip) {
            "For you" -> { Api.coldStart = false; Api.forYou().ifEmpty { Api.feed().filter { !it.short }.ifEmpty { Api.starter().ifEmpty { throw java.io.IOException("Nothing to show yet. Search for something you like.") } } } }
            "New from channels" -> Api.newFromChannels().ifEmpty { Api.feed().filter { !it.short } }
            "Trending" -> Api.trending()
            else -> (Api.brain().byGenre[chip] ?: emptyList()).ifEmpty { Api.searchV(chip) }
        }
    }
    val ls = Nav.list("vhome")
    val sids = load("sids" + Prefs.hideShorts) { if (Prefs.hideShorts) Api.loadShortIds() else emptySet() }
    val top = (ls.firstVisibleItemIndex - 3).coerceAtLeast(0)
    feed.v?.getOrNull(top)?.img?.let { GlowFor(it) }
    LazyColumn(Modifier.fillMaxSize(), ls, contentPadding = BOTTOM) {
        item { TopBar("Video", "adi@yt") }
        item { LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Pill("Refresh", false, "refresh") { Api.vNonce++; Nav.fresh++; Nav.say("Fresh picks") } }
            items(chips.size) { Pill(chips[it], chip == chips[it]) { chip = chips[it] } } } }
        if (chip == "For you" && Api.coldStart) item {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(C.card).press({ Nav.push(RYtImport) }, null, 0.985f).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Txt("New here? Bring your YouTube over", 16.sp, C.text, FontWeight.SemiBold); Spacer(Modifier.height(4.dp)); Txt("Your subscriptions, playlists and history, in one go. Until then, here's what's trending.", 13.sp, C.sub, lineHeight = 18.sp) }
                Spacer(Modifier.width(12.dp)); Ic("right", 20.dp, C.sub)
            }
        }
        val v = feed.v?.let { l -> if (Prefs.hideShorts) l.filter { x -> !x.isShortish && x.id !in (sids.v ?: emptySet()) } else l }?.filter { Block.ok(it) }
        if (v == null) item { if (feed.failed) Empty("Can't load videos.\n${feed.err.ifEmpty { "Check that you're on your network or Tailscale." }}") else Spinner() }
        else {
            val bw = if (chip == "For you") Api.because?.let { (t, l) -> t to l.filter { x -> Block.ok(x) && !(Prefs.hideShorts && x.isShortish) && v.none { y -> y.id == x.id } } } else null
            val nc = if (chip == "For you") Api.newChannels.filter { c -> c.id !in Block.chans } else emptyList()
            val blocks = ArrayList<Any>(); v.forEachIndexed { i, x -> if (i == 3 && bw != null && bw.second.size >= 3) blocks.add("because"); if (i == 9 && nc.size >= 3) blocks.add("chans"); blocks.add(x) }
            items(blocks.size, key = { k -> when (val o = blocks[k]) { is Item -> "f$chip" + o.id + k; else -> "shelf$o" } }) { k ->
                when (val o = blocks[k]) {
                    is Item -> VideoCard(o, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), { Nav.open(o) }, { Nav.menu = o })
                    "because" -> Section("Because you watched ${bw!!.first}", Modifier.padding(vertical = 8.dp)) { Rail(bw.second.take(12), { Nav.open(it) }, { Nav.menu = it }, wide = true) }
                    "chans" -> Section("Discover new channels", Modifier.padding(vertical = 8.dp)) { Rail(nc, { Nav.open(it) }) }
                }
            }
        }
    }
}

@Composable
fun SubsScreen() {
    val subs = load("subs") { Api.subs() }
    val feed = load("subfeed") { Api.feed() }
    val sls = Nav.list("vsubs")
    val sids = load("sids" + Prefs.hideShorts) { if (Prefs.hideShorts) Api.loadShortIds() else emptySet() }
    feed.v?.getOrNull((sls.firstVisibleItemIndex - 2).coerceAtLeast(0))?.img?.let { GlowFor(it) }
    LazyColumn(Modifier.fillMaxSize(), sls, contentPadding = BOTTOM) {
        item { TopBar("Subscriptions", "adi@yt · video") }
        val sl = subs.v
        if (!sl.isNullOrEmpty()) item {
            LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(sl.size) { i -> Column(Modifier.rise().width(64.dp).press({ Nav.push(RChannel(sl[i].id)) }), horizontalAlignment = Alignment.CenterHorizontally) {
                    ChannelDot(sl[i], 58); Spacer(Modifier.height(5.dp)); Txt(sl[i].title, 11.sp, C.sub, maxLines = 1, align = TextAlign.Center, modifier = Modifier.fillMaxWidth()) } }
            }
        }
        val v = feed.v?.let { l -> if (Prefs.hideShorts) l.filter { x -> !x.isShortish && x.id !in (sids.v ?: emptySet()) } else l }?.filter { Block.ok(it) }
        if (v == null) item { if (feed.failed) Empty("Couldn't load your subscriptions.\n${feed.err}") else Spinner() }
        else if (v.isEmpty()) item { Empty("Nothing new from your channels yet.\nSubscribe to some and they show up here.") }
        else items(v.size, key = { "sf" + v[it].id + it }) { i ->
            VideoCard(v[i], Modifier.padding(horizontal = 20.dp, vertical = 12.dp), { Nav.open(v[i]) }, { Nav.menu = v[i] })
        }
    }
}

@Composable
fun ChannelDot(c: Item, size: Int) {
    val av = if (c.img.isNotEmpty()) c.img else (load("av" + c.id) { Api.channelAvatar(c.id) }.v ?: "")
    Box(Modifier.size(size.dp).clip(CircleShape).background(C.card2), contentAlignment = Alignment.Center) {
        if (av.isNotEmpty()) Art(av, Modifier.fillMaxSize(), CircleShape, 150) else Dot(c.title.take(1).uppercase(), (size / 2).sp)
    }
}

// =================== library ===================
@Composable
fun VideoLibrary() {
    var tab by remember { mutableStateOf(0) }
    val tabs = listOf("History", "Playlists", "Subscriptions")
    Column(Modifier.fillMaxSize()) {
        TopBar("Library", "your video")
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(tabs.size) { Pill(tabs[it], tab == it) { tab = it } } }
        Spacer(Modifier.height(10.dp))
        when (tab) {
            0 -> {
                val h = load("histids") { Api.history() }
                val l = h.v
                if (l == null) { if (h.failed) Empty("Couldn't load your history") else Spinner() } else if (l.isEmpty()) Empty("Nothing watched yet")
                else LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) { item { Mono("${l.size} WATCHED", C.dim, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }; items(l.size, key = { "h" + l[it] + it }) { i -> HistRow(l[i]) } }
            }
            1 -> { Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp)) { Pill("New playlist", true, "list") { Nav.newPl = 1 } }; GridTab("vpl", "") { Api.myPlaylists() } }
            else -> {
                val s = load("subs") { Api.subs() }
                val l = s.v
                if (l == null) { if (s.failed) Empty("Couldn't load your subscriptions") else Spinner() } else if (l.isEmpty()) Empty("No subscriptions yet")
                else LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) { items(l.size) { i ->
                    Row(Modifier.fillMaxWidth().press({ Nav.push(RChannel(l[i].id)) }, null, 0.985f).padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ChannelDot(l[i], 48); Spacer(Modifier.width(14.dp)); Txt(l[i].title, 15.sp, C.text, FontWeight.Medium, maxLines = 1)
                    } } }
            }
        }
    }
}

// =================== channel ===================
@Composable
fun ChannelScreen(id: String) {
    val scope = rememberCoroutineScope()
    val ch = load(id) { Api.channel(id) }
    val subs = load("subs-$id") { try { Api.subs().any { it.id == id } } catch (_: Exception) { false } }
    var isSub by remember(subs.v) { mutableStateOf(subs.v ?: false) }
    var tab by remember { mutableStateOf("home") }
    var sort by remember { mutableStateOf("newest") }
    var q by remember { mutableStateOf("") }
    var committed by remember { mutableStateOf("") }
    LaunchedEffect(q) { delay(450); committed = q.trim() }
    val items = remember(id, tab, sort, committed) { mutableStateOf<List<Item>>(emptyList()) }
    var cont by remember(id, tab, sort, committed) { mutableStateOf<String?>(null) }
    var busy by remember(id, tab, sort, committed) { mutableStateOf(true) }
    LaunchedEffect(id, tab, sort, committed) {
        busy = true
        try {
            if (committed.length >= 2) { items.value = Api.channelSearch(id, committed); cont = null }
            else when (tab) {
                "videos", "shorts", "streams" -> { val (l, c) = Api.channelTab(id, tab, null, sort); items.value = l; cont = c }
                "playlists" -> { val (l, c) = Api.channelTab(id, tab); items.value = l; cont = c }
                "home" -> { val (l, _) = Api.channelTab(id, "videos", null, "popular"); items.value = l; cont = null }
                "similar" -> { items.value = Api.similarChannels(id); cont = null }
                else -> { items.value = emptyList(); cont = null }
            }
        } catch (_: Exception) { items.value = emptyList() }
        busy = false
    }
    val j = ch.v ?: run { Column(Modifier.fillMaxSize()) { BackBar("channel"); if (ch.failed) Empty("Couldn't open this channel\n${ch.err}") else Spinner() }; return }
    val head = Api.channelItem(j)
    val banner = j.arr("authorBanners").maxByOrNull { it.optInt("width") }?.str("url")?.let { if (it.startsWith("//")) "https:$it" else it } ?: ""
    GlowFor(banner.ifEmpty { head.img })
    val avail = j.optJSONArray("tabs")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
    val tabs = listOf("home" to "Home", "videos" to "Videos", "shorts" to "Shorts", "streams" to "Live", "playlists" to "Playlists", "similar" to "Channels", "about" to "About")
        .filter { (k, _) -> k in listOf("home", "similar", "about") || avail.isEmpty() || k in avail }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
            item {
                Box(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp).height(if (banner.isNotEmpty()) 118.dp else 56.dp).clip(RoundedCornerShape(22.dp)).background(C.card2)) {
                    if (banner.isNotEmpty()) Art(banner, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), 900)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0x99000000))))
                }
            }
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).offset(y = (-22).dp)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        ChannelDot(head, 84)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f).padding(bottom = 4.dp)) { Dot(head.title, 24.sp, maxLines = 2); Mono(head.sub.uppercase(), C.sub) }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f).clip(CircleShape).background(if (isSub) C.card2 else C.video).press({ isSub = !isSub; scope.launch { try { Api.subscribe(id, isSub); Nav.say(if (isSub) "Subscribed" else "Unsubscribed") } catch (_: Exception) { isSub = !isSub; Nav.say("Couldn't update the subscription") } } }).padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                            Txt(if (isSub) "Subscribed" else "Subscribe", 15.sp, if (isSub) C.text else Color.White, FontWeight.SemiBold) }
                        val cx = LocalContext.current; var bell by remember(id) { mutableStateOf(!ReleaseWatch.isMuted(cx, "c:$id")) }
                        Box(Modifier.size(50.dp).clip(CircleShape).background(C.card2).press({ bell = ReleaseWatch.toggle(cx, "c:$id"); Nav.say(if (bell) "You'll get notified about new videos" else "Notifications off for this channel") }, null, 0.9f), contentAlignment = Alignment.Center) { Ic(if (bell) "bell" else "bellx", 22.dp, if (bell) C.video else C.dim) }
                    }
                    Spacer(Modifier.height(12.dp))
                    Field(q, { q = it }, "search ${head.title}")
                    Spacer(Modifier.height(12.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(tabs.size) { Pill(tabs[it].second, tab == tabs[it].first && committed.length < 2) { tab = tabs[it].first; q = "" } } }
                    if (committed.length < 2 && tab in listOf("videos", "shorts", "streams")) { Spacer(Modifier.height(10.dp)); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((k, n) in listOf("newest" to "Latest", "popular" to "Popular", "oldest" to "Oldest")) Pill(n, sort == k) { sort = k } } }
                }
            }
            val l = items.value
            if (committed.length < 2 && tab == "about") {
                item {
                    Column(Modifier.padding(horizontal = 20.dp).offset(y = (-20).dp)) {
                        Txt(j.str("description").ifEmpty { "No description." }, 14.sp, Color(0xFFC8C8CE), lineHeight = 21.sp)
                        Spacer(Modifier.height(16.dp))
                        Mono("STATS", C.sub); Spacer(Modifier.height(6.dp))
                        Txt(head.sub.ifEmpty { "—" }, 14.sp, C.text)
                        if (j.optLong("totalViews") > 0) Txt("%,d views".format(j.optLong("totalViews")), 14.sp, C.text)
                        if (j.optLong("joined") > 0) Txt("Joined " + java.text.SimpleDateFormat("d MMMM yyyy", java.util.Locale.ENGLISH).format(java.util.Date(j.optLong("joined") * 1000)), 14.sp, C.text)
                        val links = Regex("https?://\\S+").findAll(j.str("description")).map { it.value.trimEnd('.', ',', ')') }.distinct().take(8).toList()
                        if (links.isNotEmpty()) { Spacer(Modifier.height(16.dp)); Mono("LINKS", C.sub); for (u in links) Txt(u.removePrefix("https://").removePrefix("http://").removePrefix("www."), 14.sp, C.video, modifier = Modifier.press({ try { Nav.openUrl(u) } catch (_: Exception) {} }).padding(vertical = 5.dp), maxLines = 1) }
                    }
                }
            } else if (committed.length < 2 && tab == "home") {
                val latest = j.arr("latestVideos").mapNotNull(Api::video).take(8)
                if (latest.isNotEmpty()) item { Section("Latest uploads") { Rail(latest, { Nav.open(it) }, { Nav.menu = it }, wide = true) } }
                if (busy) item { Spinner() } else if (l.isNotEmpty()) { item { Section("Popular videos") {} }; items(l.take(10).size, key = { "hp" + l[it].id }) { i -> VideoRow(l[i], { Nav.open(l[i]) }, { Nav.menu = l[i] }) } }
                else if (latest.isEmpty()) item { Empty("Nothing here") }
            } else if (committed.length < 2 && tab == "similar") {
                if (busy) item { Spinner() } else if (l.isEmpty()) item { Empty("Not enough data to find similar channels") } else item { Box(Modifier.padding(top = 4.dp)) { Rail(l, { Nav.open(it) }) } }
            } else {
                if (busy) item { Spinner() }
                else if (l.isEmpty()) item { Empty(if (committed.length >= 2) "Nothing found in this channel." else "Nothing here") }
                else if (tab == "shorts" && committed.length < 2) { val rows = l.chunked(3); items(rows.size, key = { "sg" + rows[it].first().id + it }) { r -> Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (k in 0 until 3) { val s = rows[r].getOrNull(k); if (s == null) Spacer(Modifier.weight(1f)) else Box(Modifier.weight(1f).aspectRatio(9f / 16f).clip(RoundedCornerShape(14.dp)).background(C.card2).press({ Nav.push(RShort(l, r * 3 + k)) }, null, 0.97f)) { Art(s.img, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), 400); Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color(0xCC000000)))); Txt(s.title, 11.sp, Color.White, maxLines = 2, lineHeight = 14.sp, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)) } } } } }
                else items(l.size, key = { "c$tab$sort" + l[it].id + it }) { i ->
                    if (l[i].kind == K.PLAYLIST) Box(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) { Row(Modifier.fillMaxWidth().press({ Nav.open(l[i]) }), verticalAlignment = Alignment.CenterVertically) { Art(l[i].img, Modifier.width(120.dp).aspectRatio(16f / 9f), RoundedCornerShape(12.dp), 300); Spacer(Modifier.width(12.dp)); Column { Txt(l[i].title, 15.sp, C.text, FontWeight.Medium, maxLines = 2); Mono("${l[i].count} VIDEOS", C.sub) } } }
                    else VideoRow(l[i], { Nav.open(l[i]) }, { Nav.menu = l[i] })
                }
                if (cont != null && !busy) item { Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { Pill("Load more") { scope.launch { try { val (m, c) = Api.channelTab(id, tab, cont, if (tab == "playlists") "" else sort); items.value = items.value + m; cont = c } catch (_: Exception) {} } } } }
            }
        }
        Box(Modifier.statusBarsPadding().padding(start = 6.dp, top = 6.dp).size(42.dp).clip(CircleShape).background(Color(0x66000000)), contentAlignment = Alignment.Center) { IconBtn("back", { Nav.pop() }, 22.dp) }
    }
}

// =================== watch ===================
fun parseVtt(s: String): List<Triple<Long, Long, String>> {
    val out = ArrayList<Triple<Long, Long, String>>()
    val rx = Regex("""(?:(\d+):)?(\d+):(\d+)[.,](\d+)\s+-->\s+(?:(\d+):)?(\d+):(\d+)[.,](\d+)""")
    fun ms(h: String, m: String, sec: String, f: String) = ((if (h.isEmpty()) 0 else h.toLong()) * 3600 + m.toLong() * 60 + sec.toLong()) * 1000 + f.padEnd(3, '0').take(3).toLong()
    val lines = s.lines(); var i = 0
    while (i < lines.size) {
        val m = rx.find(lines[i])
        if (m != null) {
            val g = m.groupValues; val sb = StringBuilder(); i++
            while (i < lines.size && lines[i].isNotBlank()) { sb.append(lines[i].replace(Regex("<[^>]+>"), "")).append('\n'); i++ }
            out.add(Triple(ms(g[1], g[2], g[3], g[4]), ms(g[5], g[6], g[7], g[8]), sb.toString().trim()))
        } else i++
    }
    return out
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WatchScreen(item: Item) {
    GlowFor(item.img)
    val pip = Nav.pip
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(item.id) { if (Playback.current == null) Playback.playOne(item) }
    val info = load(item.id) { Api.videoInfo(item.id) }
    val more = load("upm" + item.id) { try { Api.forYou() } catch (_: Exception) { emptyList() } }
    val full = Nav.fullscreen || pip
    val me = Playback.current?.takeIf { it.id == item.id } ?: item
    // the picture only decodes while this screen shows; in the background it is sound only
    DisposableEffect(Unit) {
        fun video(on: Boolean) { val p = Playback.player; p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_VIDEO, !on).build() }
        video(true)
        onDispose { if (Nav.fullscreen) { Nav.fullscreen = false } }
    }
    var ui by remember { mutableStateOf(true) }
    val ovA by androidx.compose.animation.core.animateFloatAsState(if (ui) 1f else 0f, label = "ov")
    var hideAt by remember { mutableStateOf(0L) }
    LaunchedEffect(ui, Playback.playing) { if (ui && Playback.playing) { delay(3500); ui = false } }
    var menu by remember { mutableStateOf("") }
    var ccLang by remember { mutableStateOf("") }
    var cues by remember { mutableStateOf<List<Triple<Long, Long, String>>>(emptyList()) }
    var width by remember { mutableStateOf(1) }
    val caps = info.v?.arr("captions") ?: emptyList()
    LaunchedEffect(ccLang) {
        cues = emptyList(); if (ccLang.isEmpty()) return@LaunchedEffect
        val c = caps.firstOrNull { it.str("language_code") == ccLang } ?: return@LaunchedEffect
        val u = c.str("url").let { if (it.startsWith("/api/v1/captions")) "/companion$it" else it }
        try { cues = parseVtt(Api.call(u, ttl = 600_000)) } catch (_: Exception) { Nav.say("Captions failed to load") }
    }
    var heights by remember { mutableStateOf<List<Int>>(emptyList()) }
    var cap by remember { mutableStateOf(Prefs.vq) }
    LaunchedEffect(Prefs.vq) { val p = Playback.player; p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setMaxVideoSize(Int.MAX_VALUE, if (Prefs.vq > 0) Prefs.vq else Int.MAX_VALUE).build() }
    var audioOnly by remember { mutableStateOf(false) }
    var pv by remember { mutableStateOf<PlayerView?>(null) }
    var fill by remember { mutableStateOf(false) }
    LaunchedEffect(full) { if (!full) fill = false }
    // the screen stays on for as long as the picture plays
    val act = ctx as? YtActivity
    DisposableEffect(Playback.playing) {
        if (Playback.playing) act?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { act?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    // the glow follows the picture: a tiny frame is sampled about once a second
    LaunchedEffect(pv, pip) {
        while (!pip) {
            try {
                val sv = pv?.videoSurfaceView
                if (Playback.playing && sv is android.view.TextureView && sv.isAvailable) sv.getBitmap(48, 28)?.let { Nav.liveGlow = glowOf(it) }
                else if (Playback.playing && sv is android.view.SurfaceView && sv.holder.surface.isValid && sv.width > 0) {
                    val bmp = android.graphics.Bitmap.createBitmap(48, 28, android.graphics.Bitmap.Config.ARGB_8888)
                    val ok = kotlinx.coroutines.suspendCancellableCoroutine<Boolean> { c -> android.view.PixelCopy.request(sv, bmp, { r -> if (c.isActive) c.resume(r == android.view.PixelCopy.SUCCESS) {} }, android.os.Handler(android.os.Looper.getMainLooper())) }
                    if (ok) Nav.liveGlow = glowOf(bmp)
                }
            } catch (_: Exception) {}
            delay(700)
        }
    }
    DisposableEffect(Unit) { onDispose { Nav.liveGlow = null } }
    Column(Modifier.fillMaxSize().background(if (full) C.bg else Color.Transparent)) {
        Box(Modifier.let { m -> if (full) m.fillMaxSize() else m.fillMaxWidth().statusBarsPadding().aspectRatio(16f / 9f) }.background(Color.Black).onSizeChanged { width = it.width }
            // pinch out: fill the screen, then zoom to fill; pinch in: back to fit, then back to the page
            .pointerInput(Unit) { awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false); var d0 = 0f; var done = false
                do {
                    val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); val ps = ev.changes.filter { it.pressed }
                    if (ps.size >= 2) {
                        if (!done) { val d = (ps[0].position - ps[1].position).getDistance(); if (d0 == 0f) d0 = d else { val r = d / d0
                            if (r > 1.2f) { done = true; if (!Nav.fullscreen) Nav.fullscreen = true else fill = true } else if (r < 0.82f) { done = true; if (fill) fill = false else if (Nav.fullscreen) Nav.fullscreen = false } } }
                        ev.changes.forEach { it.consume() }
                    }
                } while (ev.changes.any { it.pressed })
            } }
            .pointerInput(Unit) { var acc = 0f; detectVerticalDragGestures(onDragStart = { acc = 0f }, onDragEnd = { if (acc > 140f) { if (Nav.fullscreen) Nav.fullscreen = false else Nav.pop() } else if (acc < -110f && !Nav.fullscreen) Nav.fullscreen = true }, onVerticalDrag = { _, d -> acc += d }) }
            .pointerInput(Unit) { detectTapGestures(onTap = { ui = !ui }, onDoubleTap = { o -> if (o.x < width / 2f) Playback.skipBy(-10_000) else Playback.skipBy(10_000); ui = true }) }) {
            AndroidView(factory = { c -> (android.view.LayoutInflater.from(c).inflate(`in`.adi.jellstrip.R.layout.player_tex, null) as PlayerView).apply { resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT; setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER); player = Playback.player
                setShutterBackgroundColor(android.graphics.Color.BLACK); pv = this } },
                update = { it.player = Playback.player; it.resizeMode = if (fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT }, onRelease = { it.player = null; if (pv === it) pv = null }, modifier = Modifier.fillMaxSize())
            val t = Playback.posMs; val cue = cues.firstOrNull { t >= it.first && t <= it.second }
            if (cue != null) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = if (ui) 64.dp else 18.dp, start = 20.dp, end = 20.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xB3000000)).padding(horizontal = 10.dp, vertical = 4.dp)) { Txt(cue.third, 15.sp, Color.White, align = TextAlign.Center) }
            if (Playback.buffering) Box(Modifier.align(Alignment.Center)) { Mono("···", Color.White, 28.sp) }
            val sk = Playback.note; if (sk.startsWith("Skipped")) Box(Modifier.align(Alignment.TopCenter).padding(top = 14.dp).clip(CircleShape).background(Color(0xCC30D158)).padding(horizontal = 14.dp, vertical = 6.dp)) { Txt(sk, 12.sp, Color.Black, FontWeight.Medium) }
            if (ovA > 0.01f && !pip) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = ovA }.background(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent, Color(0xB3000000))))) {
                    Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconBtn("down", { if (full) { Nav.fullscreen = false } else Nav.pop() }, 26.dp, Color.White)
                        Column(Modifier.weight(1f).padding(horizontal = 6.dp)) { Txt(me.title, 14.sp, Color.White, FontWeight.SemiBold, maxLines = 1); Txt(me.sub, 11.sp, Color(0xCCFFFFFF), maxLines = 1) }
                        IconBtn("connect", { Nav.devices = true }, 22.dp, Color.White)
                        IconBtn("more", { menu = "main" }, 22.dp, Color.White)
                    }
                    Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(26.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(52.dp).clip(CircleShape).background(Color(0x44000000)).press({ Playback.prev() }, null, 0.9f), contentAlignment = Alignment.Center) { Ic("prev", 24.dp, Color.White) }
                        Box(Modifier.size(68.dp).clip(CircleShape).background(Color(0x66000000)).press({ Playback.toggle() }, null, 0.92f), contentAlignment = Alignment.Center) { Ic(if (Playback.playing) "pause" else "play", 32.dp, Color.White) }
                        Box(Modifier.size(52.dp).clip(CircleShape).background(Color(0x44000000)).press({ Playback.next() }, null, 0.9f), contentAlignment = Alignment.Center) { Ic("next", 24.dp, Color.White) }
                    }
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp)) {
                        Seek(Playback.posMs, Playback.durMs, { Playback.seek(it) }, marks = Playback.segments.filter { Playback.durMs > 0 }.map { it.first.toFloat() / Playback.durMs to it.second.toFloat() / Playback.durMs }, tint = C.video)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBtn("prev", { Playback.prev() }, 18.dp, Color.White, 34.dp)
                            IconBtn(if (Playback.playing) "pause" else "play", { Playback.toggle() }, 20.dp, Color.White, 34.dp)
                            IconBtn("next", { Playback.next() }, 18.dp, Color.White, 34.dp)
                            Spacer(Modifier.width(6.dp)); Mono(fmt(Playback.posMs) + " / " + fmt(Playback.durMs), Color.White)
                            Spacer(Modifier.weight(1f))
                            Box(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x33FFFFFF)).press({ val tr = Playback.player.currentTracks; heights = tr.groups.filter { g -> g.type == MC.TRACK_TYPE_VIDEO }.flatMap { g -> (0 until g.length).map { i -> g.getTrackFormat(i).height } }.filter { h -> h > 0 }.distinct().sortedDescending(); menu = "quality" }, null, 0.92f).padding(horizontal = 8.dp, vertical = 4.dp)) { Mono(if (cap == 0) "auto" else "${cap}p", Color.White, 11.sp) }
                            IconBtn("cc", { if (caps.isNotEmpty()) menu = "cc" else Nav.say("No captions for this video") }, 20.dp, if (ccLang.isNotEmpty()) C.video else Color.White, 36.dp)
                            IconBtn("gear", { menu = "main" }, 20.dp, Color.White, 36.dp)
                            IconBtn("pip", { (ctx as? YtActivity)?.enterPip() }, 20.dp, Color.White, 36.dp)
                            IconBtn("full", { Nav.fullscreen = !full }, 20.dp, Color.White, 36.dp)
                        }
                    }
                }
            }
            if (menu.isNotEmpty() && !pip) androidx.compose.ui.window.Dialog(onDismissRequest = { menu = "" }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
                Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { menu = "" } }, contentAlignment = Alignment.BottomCenter) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(Color(0xFF141418)).navigationBarsPadding().pointerInput(Unit) { detectTapGestures { } }.padding(bottom = 12.dp)) {
                        Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp, bottom = 6.dp).size(width = 40.dp, height = 4.dp).clip(CircleShape).background(C.dim))
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 20.dp, top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (menu != "main") IconBtn("back", { menu = "main" }, 20.dp, C.text, 38.dp) else Spacer(Modifier.width(8.dp))
                            Dot(when (menu) { "quality" -> "Quality"; "cc" -> "Captions"; "speed" -> "Speed"; "sleep" -> "Sleep timer"; else -> "Player" }, 22.sp)
                        }
                        Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                            @Composable fun opt(icon: String?, label: String, value: String = "", on: Boolean = false, close: Boolean = true, f: () -> Unit) {
                                Row(Modifier.fillMaxWidth().press({ f(); if (close) menu = "" }, null, 0.985f).padding(horizontal = 20.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (icon != null) { Ic(icon, 20.dp, if (on) C.video else C.text); Spacer(Modifier.width(16.dp)) }
                                    Txt(label, 15.sp, if (on) C.video else C.text, FontWeight.Medium, modifier = Modifier.weight(1f))
                                    if (value.isNotEmpty()) Mono(value.uppercase(), C.sub)
                                    if (on && value.isEmpty()) Ic("check", 18.dp, C.video)
                                }
                            }
                            when (menu) {
                                "quality" -> { opt(null, "Auto", on = cap == 0) { cap = 0; val p = Playback.player; p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE).build() }
                                    for (h in heights) opt(null, "${h}p", on = cap == h) { cap = h; val p = Playback.player; p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setMaxVideoSize(Int.MAX_VALUE, h).build() } }
                                "cc" -> { opt(null, "Off", on = ccLang.isEmpty()) { ccLang = "" }; for (c in caps.take(14)) opt(null, c.str("label"), on = ccLang == c.str("language_code")) { ccLang = c.str("language_code") } }
                                "speed" -> for (s in listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)) opt(null, "${s}x".replace(".0x", "x"), on = Playback.speed == s) { Playback.changeSpeed(s) }
                                "sleep" -> for (m in listOf(0, 15, 30, 45, 60, 90)) opt(null, if (m == 0) "Off" else "$m minutes", on = if (m == 0) Playback.sleepAt == 0L else false) { Playback.sleepIn(m) }
                                else -> {
                                    opt("bolt", "Speed", "${Playback.speed}x".replace(".0x", "x"), close = false) { menu = "speed" }
                                    opt("sliders", "Quality", if (cap == 0) "auto" else "${cap}p", close = false) { val tr = Playback.player.currentTracks; heights = tr.groups.filter { g -> g.type == MC.TRACK_TYPE_VIDEO }.flatMap { g -> (0 until g.length).map { i -> g.getTrackFormat(i).height } }.filter { h -> h > 0 }.distinct().sortedDescending(); menu = "quality" }
                                    if (caps.isNotEmpty()) opt("cc", "Captions", if (ccLang.isEmpty()) "off" else ccLang, close = false) { menu = "cc" }
                                    opt("loop", "Loop", if (Playback.repeat == 0) "off" else "on", close = false) { Playback.cycleRepeat() }
                                    opt("moon", "Sleep timer", if (Playback.sleepAt > 0) "on" else "off", close = false) { menu = "sleep" }
                                    opt("shield", "SponsorBlock", if (Prefs.sbCats.isEmpty()) "off" else "on", close = false) { Prefs.sbCats = if (Prefs.sbCats.isEmpty()) setOf("sponsor", "selfpromo", "interaction", "intro", "outro") else emptySet(); Prefs.save() }
                                    opt("audio", "Audio only", if (audioOnly) "on" else "off", close = false) { audioOnly = !audioOnly; val p = Playback.player; p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_VIDEO, audioOnly).build() }
                                    opt("pip", "Picture in picture") { (ctx as? YtActivity)?.enterPip() }
                                    opt("connect", "Play on another device") { Nav.devices = true }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (!full) {
            val j = info.v
            var descOpen by remember(item.id) { mutableStateOf(false) }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
                item {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                        Txt(j?.str("title") ?: me.title, 19.sp, C.text, FontWeight.SemiBold, lineHeight = 25.sp)
                        Spacer(Modifier.height(6.dp))
                        if (j != null) { val when_ = if (descOpen && j.optLong("published") > 0) java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.ENGLISH).format(java.util.Date(j.optLong("published") * 1000)) else j.str("publishedText")
                            androidx.compose.animation.AnimatedContent(when_, transitionSpec = { androidx.compose.animation.fadeIn(tween(220)) togetherWith androidx.compose.animation.fadeOut(tween(160)) }, label = "when") { w -> Mono(listOf(Api.compact(j.optLong("viewCount")) + " VIEWS", w.uppercase()).filter { it.isNotBlank() }.joinToString(" · "), C.sub) } }
                    }
                }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { Pill("Play on", false, "connect") { Nav.devices = true } }
                        item { Pill("Save", false, "list") { Nav.picker = me } }
                        item { Pill("Queue", false, "queue") { Playback.enqueue(me); Nav.say("Added to queue") } }
                        item { Pill("Share", false, "share") { val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, "https://youtu.be/${item.id}"); ctx.startActivity(android.content.Intent.createChooser(i, "Share").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }
                    }
                }
                if (j != null) {
                    item { ChannelStrip(j) }
                    item { Description(j.str("description"), descOpen) { descOpen = !descOpen } }
                    item { Comments(item.id) }
                    val rel = (j.arr("recommendedVideos").mapNotNull { Api.video(it) }.filter { !it.isShortish } + (more.v ?: emptyList()).filter { !it.isShortish && it.id != item.id }).distinctBy { it.id }.filter { Block.ok(it) }.take(60)
                    item { Section("Up next") {} }
                    items(rel.size, key = { "r" + rel[it].id + it }) { i -> VideoRow(rel[i], { Playback.playOne(rel[i]); Nav.stack.removeAt(Nav.stack.size - 1); Nav.push(RWatch(rel[i])) }, { Nav.menu = rel[i] }) }
                } else item { if (info.failed) Empty("Couldn't load the details") else Spinner() }
            }
        }
    }
}

@Composable
fun ChannelStrip(j: JSONObject) {
    val scope = rememberCoroutineScope()
    val c = Api.channelItem(j)
    val subs = load("subs-" + c.id) { try { Api.subs().any { it.id == c.id } } catch (_: Exception) { false } }
    var isSub by remember(subs.v) { mutableStateOf(subs.v ?: false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).press({ Nav.push(RChannel(c.id)) }), verticalAlignment = Alignment.CenterVertically) {
            ChannelDot(c, 44); Spacer(Modifier.width(12.dp))
            Column { Txt(c.title, 15.sp, C.text, FontWeight.SemiBold, maxLines = 1); if (c.sub.isNotEmpty()) Txt(c.sub, 12.sp, C.sub, maxLines = 1) }
        }
        Box(Modifier.clip(CircleShape).background(if (isSub) C.card2 else C.white).press({ isSub = !isSub; scope.launch { try { Api.subscribe(c.id, isSub) } catch (_: Exception) { isSub = !isSub; Nav.say("Couldn't update that") } } }).padding(horizontal = 16.dp, vertical = 9.dp)) {
            Txt(if (isSub) "Subscribed" else "Subscribe", 13.sp, if (isSub) C.text else Color.Black, FontWeight.SemiBold) }
    }
}

@Composable
fun Description(d: String, more: Boolean, toggle: () -> Unit) {
    if (d.isBlank()) return
    Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.card).press({ toggle() }, null, 0.99f).animateContentSize().padding(16.dp)) {
        Txt(d, 13.sp, Color(0xFFC8C8CE), maxLines = if (more) 400 else 3, lineHeight = 19.sp)
        Spacer(Modifier.height(6.dp)); Mono(if (more) "LESS" else "MORE", C.sub)
    }
}

@Composable
fun Comments(id: String) {
    var open by remember { mutableStateOf(false) }
    var list by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var count by remember { mutableStateOf(0) }
    var cont by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun more() { if (busy) return; busy = true; scope.launch { try { val (l, c, n) = Api.comments(id, cont); list = list + l; cont = c; if (n > 0) count = n } catch (_: Exception) { Nav.say("Couldn't load comments") }; busy = false } }
    Column(Modifier.padding(top = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).clip(RoundedCornerShape(18.dp)).background(C.card).press({ open = !open; if (open && list.isEmpty()) more() }, null, 0.99f).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Ic("lyrics", 20.dp, C.text); Spacer(Modifier.width(12.dp)); Txt("Comments", 15.sp, C.text, FontWeight.Medium, modifier = Modifier.weight(1f))
            if (count > 0) Mono(Api.compact(count.toLong()), C.sub); Spacer(Modifier.width(8.dp)); Ic("down", 18.dp, C.sub)
        }
        if (open) {
            for ((ci, c) in list.withIndex()) {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    var th = c.arr("authorThumbnails").lastOrNull()?.str("url") ?: ""; if (th.startsWith("//")) th = "https:$th" else if (th.startsWith("/")) th = Api.url(th)
                    if (th.isNotEmpty() || ci >= 40 || c.str("authorId").isEmpty()) Box(Modifier.size(34.dp).clip(CircleShape).background(C.card2), contentAlignment = Alignment.Center) { if (th.isNotEmpty()) Art(th, Modifier.fillMaxSize(), CircleShape, 100) else Txt(c.str("author").removePrefix("@").take(1).uppercase(), 14.sp, C.sub, FontWeight.SemiBold) }
                    else Box(Modifier.clip(CircleShape).press({ Nav.push(RChannel(c.str("authorId"))) }, null, 0.9f)) { ChannelDot(Item(c.str("authorId"), K.CHANNEL, c.str("author").removePrefix("@")), 34) }
                    Spacer(Modifier.width(12.dp))
                    Column { Mono(c.str("author") + " · " + c.str("publishedText"), C.sub); Spacer(Modifier.height(3.dp)); Txt(c.str("content").ifEmpty { c.str("contentHtml").replace(Regex("<[^>]+>"), "") }, 14.sp, C.text, lineHeight = 20.sp)
                        if (c.optInt("likeCount") > 0) { Spacer(Modifier.height(4.dp)); Mono("♥ " + Api.compact(c.optLong("likeCount")), C.dim) } }
                }
            }
            if (busy) Spinner() else if (cont != null) Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) { Pill("More comments") { more() } }
        }
    }
}

// =================== shorts ===================
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ShortsScreen() {
    val d = load("shorts") { Api.shorts() }
    val list = d.v
    if (list == null) { Box(Modifier.fillMaxSize()) { Column { TopBar("Shorts", "from your subscriptions"); if (d.failed) Empty("Couldn't load shorts") else Spinner() } }; return }
    if (list.isEmpty()) { Box(Modifier.fillMaxSize()) { Column { TopBar("Shorts", "from your subscriptions"); Empty("Subscribe to channels that post shorts and they show up here") } }; return }
    ShortsPager(list, 0, false)
}

/** the shorts player; opened from a channel it borrows the player and hands the full video back when you leave */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ShortsPager(list: List<Item>, start: Int, overlay: Boolean) {
    val st = rememberPagerState(initialPage = start.coerceIn(0, list.size - 1), pageCount = { list.size })
    val scope = rememberCoroutineScope()
    val snap = remember { if (overlay) Triple(Playback.queue.toList(), Playback.index, Playback.posMs) else null }
    DisposableEffect(Unit) {
        val p = Playback.player; val old = p.repeatMode; p.repeatMode = Player.REPEAT_MODE_ONE
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_VIDEO, false).build()
        onDispose {
            p.repeatMode = old; p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_VIDEO, true).build()
            if (snap != null) { if (snap.first.isNotEmpty()) Playback.play(snap.first, snap.second, snap.third) else Playback.stop(); Playback.dropParked() }
        }
    }
    LaunchedEffect(st.settledPage) { Playback.playOne(list[st.settledPage]) }
    VerticalPager(st, Modifier.fillMaxSize().background(Color.Black)) { page ->
        val it = list[page]
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { Playback.toggle() }) }) {
            Art(it.img, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), 700)
            if (st.settledPage == page && Playback.current?.id == it.id) AndroidView(factory = { c -> PlayerView(c).apply { useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM; setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER); player = Playback.player; setShutterBackgroundColor(android.graphics.Color.TRANSPARENT) } },
                update = { v -> v.player = Playback.player }, onRelease = { v -> v.player = null }, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color(0xCC000000))))
            Column(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = 84.dp, bottom = 170.dp)) {
                Mono(it.sub.uppercase(), Color(0xCCFFFFFF)); Spacer(Modifier.height(4.dp)); Txt(it.title, 16.sp, Color.White, FontWeight.SemiBold, maxLines = 3, lineHeight = 21.sp)
            }
            Column(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 170.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                IconBtn("connect", { Nav.devices = true }, 26.dp, Color.White, 52.dp)
                IconBtn("list", { Nav.picker = it }, 26.dp, Color.White, 52.dp)
                IconBtn("user", { if (it.artistId.isNotEmpty()) Nav.push(RChannel(it.artistId)) }, 26.dp, Color.White, 52.dp)
                IconBtn("more", { Nav.menu = it }, 24.dp, Color.White, 52.dp)
            }
        }
    }
    if (overlay) Box(Modifier.statusBarsPadding().padding(start = 6.dp, top = 6.dp).size(42.dp).clip(CircleShape).background(Color(0x66000000)), contentAlignment = Alignment.Center) { IconBtn("back", { Nav.pop() }, 22.dp) }
    else Column(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, top = 12.dp)) { Dot("Shorts", 26.sp, Color.White) }
}

// =================== search ===================
@Composable
fun SearchScreen() {
    val ctx = LocalContext.current
    var q by remember { mutableStateOf(Nav.query) }
    var committed by remember { mutableStateOf(Nav.query) }
    var scopeSel by remember { mutableStateOf(if (Nav.mode == Mode.Music) 0 else 1) }
    LaunchedEffect(q) { delay(380); committed = q.trim() }
    var sect by remember { mutableStateOf(0) }
    val vmode = Nav.mode == Mode.Video
    var fDate by remember { mutableStateOf("") }; var fDur by remember { mutableStateOf("") }; var fSort by remember { mutableStateOf("") }; var fType by remember { mutableStateOf(0) }; var fShorts by remember { mutableStateOf(false) }
    val extra = (if (fDate.isNotEmpty()) "&date=$fDate" else "") + (if (fDur.isNotEmpty()) "&duration=$fDur" else "") + (if (fSort.isNotEmpty()) "&sort_by=$fSort" else "")
    val sug = load(q to scopeSel) { if (scopeSel == 1 && q.length >= 2 && q.trim() != committed) Api.suggestions(q) else emptyList() }
    val res = load(listOf(committed, scopeSel, extra, fShorts)) {
        if (committed.length < 2) null
        else if (scopeSel == 0) coroutineScope {
            // understand what you mean from what you play: "calm" is an artist you know, not a mood
            val log = async { Api.playsLog().filter { it.optInt("v") == 0 } }
            val (s0, a0, ar0) = Api.searchLoose(committed); val (s, a, ar) = rankSearch(committed, s0, a0, ar0, log.await()); Api.warm(s.take(4))
            val lg = log.await(); val hist = lg.map { it.str("a").substringBefore(",").trim().lowercase() }.filter { it.isNotEmpty() }.toHashSet()
            val ql = committed.lowercase().trim()
            val artistHit = ar.firstOrNull { it.title.equals(committed, true) } ?: ar.firstOrNull { it.title.lowercase() in hist && it.title.lowercase().startsWith(ql) }
            val name = artistHit?.title ?: hist.firstOrNull { it == ql }
            val seedSong = if (name == null) null else (s.firstOrNull { it.sub.contains(name, true) }?.title ?: lg.firstOrNull { it.str("a").contains(name, true) }?.str("t"))
            val mvq = if (name != null) "$name ${seedSong ?: "songs"} official music video" else committed
            val mv = async { try { Api.searchVideos(mvq).take(12) } catch (_: Exception) { emptyList() } }
            val songs = (if (name != null) s.sortedByDescending { if (it.sub.contains(name, true)) 1 else 0 } else s).distinctBy { songKey(it) }
            val qtok = committed.lowercase().split(" ").filter { it.length > 1 }
            val pl = async { val own = try { Api.playlists().filter { p -> qtok.all { t -> p.title.lowercase().contains(t) } } } catch (_: Exception) { emptyList() }
                val yt = try { Api.searchPlaylists(committed).filter { p -> p.count > 2 }.take(8) } catch (_: Exception) { emptyList() }; own + yt }
            listOf(songs, a, if (artistHit != null) listOf(artistHit) + ar.filter { it.id != artistHit.id } else ar, mv.await(), pl.await())
        }
        else coroutineScope { val lib = async { emptyList<Item>() }; val v = async { (1..3).map { pg -> async { try { if (extra.isEmpty()) Api.searchVideos(committed + (if (fShorts) " #shorts" else ""), pg) else Api.searchV(committed + (if (fShorts) " #shorts" else ""), extra + "&page=$pg") } catch (_: Exception) { emptyList<Item>() } } }.flatMap { it.await() }.distinctBy { it.id }.let { l -> if (fShorts) l.filter { s -> s.short } else l } }; val c = async { try { Api.searchChannels(committed) } catch (_: Exception) { emptyList() } }; val p = async { try { Api.searchPlaylists(committed) } catch (_: Exception) { emptyList() } }; listOf(v.await(), c.await(), p.await(), lib.await()) }
    }
    Column(Modifier.fillMaxSize()) {
        Header("Search", if (scopeSel == 0) "your music" else "youtube", inset = true)
        Box(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) { Field(q, { q = it; Nav.query = it; if (it.isEmpty()) committed = "" }, if (scopeSel == 0) "songs, albums, artists" else "search YouTube") }
        LaunchedEffect(Unit) { Hist.refresh(); Hist.refreshQ() }
        LaunchedEffect(committed) { if (committed.length >= 2) { delay(2500); if (q.trim() == committed) Hist.addQ(committed, scopeSel == 1) } }
        var showF by remember { mutableStateOf(false) }
        if (scopeSel == 1) {
            val nF = listOf(fDate, fDur, fSort).count { it.isNotEmpty() } + (if (fShorts) 1 else 0)
            Row(Modifier.padding(horizontal = 20.dp, vertical = 2.dp)) { Pill(if (nF > 0) "Filters · $nF" else "Filters", showF || nF > 0, "sliders") { showF = !showF } }
          androidx.compose.animation.AnimatedVisibility(showF, enter = androidx.compose.animation.expandVertically(androidx.compose.animation.core.spring(0.85f, 400f)) + androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) { Column {
            val fl = listOf(Triple("When", listOf("" to "Any", "hour" to "Hour", "today" to "Today", "week" to "Week", "month" to "Month", "year" to "Year"), 0), Triple("Length", listOf("" to "Any", "short" to "< 4 min", "medium" to "4–20 min", "long" to "> 20 min"), 1), Triple("Sort", listOf("" to "Relevance", "upload_date" to "Newest", "view_count" to "Most viewed", "rating" to "Rating"), 2))
            for ((lab, opts, k) in fl) LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 3.dp)) {
                item { Mono(lab.uppercase(), C.dim, modifier = Modifier.padding(end = 4.dp, top = 9.dp)) }
                items(opts.size) { i -> val (v, n) = opts[i]; val on = (if (k == 0) fDate else if (k == 1) fDur else fSort) == v
                    Pill(n, on) { when (k) { 0 -> fDate = v; 1 -> fDur = v; else -> fSort = v } } } }
            Row(Modifier.padding(horizontal = 20.dp, vertical = 2.dp)) { Pill("Shorts only", fShorts, "bolt") { fShorts = !fShorts } }
          } }
        }
        val r = res.v
        LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
            val sg = sug.v ?: emptyList()
            if (q.trim() != committed && sg.isNotEmpty()) items(sg.take(6).size) { i -> Row(Modifier.fillMaxWidth().press({ q = sg[i]; committed = sg[i]; Nav.query = sg[i] }, null, 0.985f).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) { Ic("search", 16.dp, C.sub); Spacer(Modifier.width(14.dp)); Txt(sg[i], 15.sp, C.text, maxLines = 1) } }
            else if (r == null) {
                if (committed.length >= 2) item { if (res.failed) Empty("Couldn't search right now") else SearchSkeleton() }
                else {
                    val hl = Hist.list.filter { (it.kind == K.VIDEO || it.kind == K.CHANNEL || it.kind == K.PLAYLIST && it.id.length > 20) == (scopeSel == 1) }
                    val ql = (Hist.queries.filter { it.second == (scopeSel == 1) }.map { it.first } + (if (scopeSel == 1) Prefs.searchesV else Prefs.searchesM)).distinctBy { it.lowercase() }.take(12)
                    if (ql.isNotEmpty()) {
                        item { Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) { Mono("SEARCHES", C.sub) } }
                        item { LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(ql.size) { i -> Pill(ql[i], false, "search") { q = ql[i]; committed = ql[i]; Nav.query = ql[i] } } } }
                    }
                    if (hl.isEmpty() && ql.isEmpty()) item { Empty("Type to search") }
                    else if (hl.isNotEmpty()) {
                        item { Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Mono("RECENT", C.sub, modifier = Modifier.weight(1f)); Mono("CLEAR", C.red, modifier = Modifier.press({ Hist.clear(scopeSel == 1) })) } }
                        items(hl.size, key = { "sh" + hl[it].id }) { i -> val h = hl[i]
                            Row(Modifier.fillMaxWidth().press({ Hist.add(h); if (h.kind == K.SONG) Playback.playOne(h) else Nav.open(h) }, null, 0.985f).padding(start = 20.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Art(h.img, Modifier.size(50.dp), if (h.kind == K.ARTIST || h.kind == K.CHANNEL) CircleShape else RoundedCornerShape(10.dp), 150)
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) { Txt(h.title, 15.sp, C.text, FontWeight.Medium, maxLines = 1); Txt((when (h.kind) { K.SONG -> "Song"; K.ALBUM -> "Album"; K.ARTIST -> "Artist"; K.PLAYLIST -> "Playlist"; K.CHANNEL -> "Channel"; else -> "Video" }) + (if (h.sub.isNotEmpty() && h.kind != K.ARTIST && h.kind != K.CHANNEL) " · " + h.sub else ""), 12.sp, C.sub, maxLines = 1) }
                                IconBtn("close", { Hist.remove(h) }, 15.dp, C.sub, 40.dp)
                            } }
                    }
                }
            }
            else if (scopeSel == 0) {
                val songs = r[0]; val albums = r[1].map { al -> al.copy(sub = listOf(al.sub, if (al.year > 0) "${al.year}" else "", albumKind(al)).filter { x -> x.isNotEmpty() }.joinToString(" · ")) }; val artists = r[2]
                val mvs = r.getOrNull(3) ?: emptyList(); val pls = r.getOrNull(4) ?: emptyList()
                if (songs.isEmpty() && albums.isEmpty() && artists.isEmpty() && pls.isEmpty()) item { Empty("Nothing found for “$committed”\nTry fewer words, or check the spelling") }
                else {
                // what you most likely meant decides the order of sections
                val intent = when { artists.firstOrNull()?.title?.equals(committed.trim(), true) == true -> "artist"
                    r[1].firstOrNull()?.title?.equals(committed.trim(), true) == true && songs.none { it.title.equals(committed.trim(), true) } -> "album"; else -> "song" }
                item { LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    val tabs = listOf("All", "Songs", "Artists", "Albums", "Playlists", "Videos"); items(tabs.size) { i -> Pill(tabs[i], sect == i) { sect = i } } } }
                if (sect == 0) { val top = topResult(committed, songs, r[1], artists); if (top != null) item { Mono("TOP RESULT", C.sub, modifier = Modifier.padding(start = 20.dp, top = 10.dp)); TopCard(top, songs) } }
                val order = when (intent) { "artist" -> listOf("artists", "songs", "albums", "playlists"); "album" -> listOf("albums", "songs", "artists", "playlists"); else -> listOf("songs", "artists", "albums", "playlists") }
                for (s in order) when (s) {
                    "songs" -> if (songs.isNotEmpty() && (sect == 0 || sect == 1)) {
                        val shown = if (sect == 0) songs.take(5) else songs
                        item { Section("Songs", action = if (sect == 0 && songs.size > 5) "See all" else null, onAction = if (sect == 0 && songs.size > 5) ({ sect = 1 }) else null) {
                            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pill("Play all", true, "play") { Playback.play(songs, 0) }; Pill("Shuffle", false, "shuffle") { Playback.play(songs.shuffled(), 0) } } } }
                        songRows(shown) { Hist.add(shown[it]); Playback.play(songs, songs.indexOf(shown[it]).coerceAtLeast(0)) } }
                    "artists" -> if (artists.isNotEmpty() && (sect == 0 || sect == 2)) item { Section("Artists") { Rail(artists, { Hist.add(it); Nav.open(it) }) } }
                    "albums" -> if (albums.isNotEmpty() && (sect == 0 || sect == 3)) item { Section("Albums") { Rail(albums, { Hist.add(it); Nav.open(it) }, { Nav.menu = it }) } }
                    "playlists" -> if (pls.isNotEmpty() && (sect == 0 || sect == 4)) item { Section("Playlists") { Rail(pls.map { p -> if (p.extra == "yt") p.copy(sub = listOf(p.sub, if (p.count > 0) "${p.count} videos" else "").filter { x -> x.isNotEmpty() }.joinToString(" · ")) else p.copy(sub = "Your playlist · " + p.sub) }, { Hist.add(it); Nav.open(it) }, { Nav.menu = it }) } }
                }
                if (mvs.isNotEmpty() && (sect == 0 || sect == 5)) { item { Section("Music videos") {} }
                    items(mvs.size, key = { "mv" + mvs[it].id + it }) { i -> VideoCard(mvs[i], Modifier.padding(horizontal = 20.dp, vertical = 12.dp), { Hist.add(mvs[i]); Nav.open(mvs[i]) }, { Nav.menu = mvs[i] }) } }
                }
            } else {
                val vids = r[0]; val chans = r[1]; val pls = r[2]
                if (vids.isEmpty() && chans.isEmpty()) item { Empty("Nothing found for “$committed”") }
                val libs = r.getOrNull(3) ?: emptyList()
                if (chans.isNotEmpty()) item { Section("Channels") { Rail(chans.take(10), { Hist.add(it); Nav.open(it) }) } }
                items(vids.size, key = { "sv" + vids[it].id + it }) { i -> VideoCard(vids[i], Modifier.padding(horizontal = 20.dp, vertical = 12.dp), { Hist.add(vids[i]); Nav.open(vids[i]) }, { Nav.menu = vids[i] }) }
                if (pls.isNotEmpty()) item { Section("Playlists") { Rail(pls.take(10), { Nav.open(it) }) } }
            }
        }
    }
}


private fun sim(q: String, t: String): Double {
    val a = q.lowercase().trim(); val b = t.lowercase().trim(); if (a.isEmpty() || b.isEmpty()) return 0.0
    if (a == b) return 1.0; if (b.startsWith(a)) return 0.9; if (b.contains(a)) return 0.75
    val qs = a.split(Regex("\\s+")).toSet(); val ts = b.split(Regex("\\s+")).toSet(); return qs.intersect(ts).size.toDouble() / qs.size * 0.6
}

/** the one thing you most likely meant, like the web's best-match card */
private fun topResult(q: String, songs: List<Item>, albums: List<Item>, artists: List<Item>): Item? {
    val c = ArrayList<Pair<Item, Double>>()
    songs.take(5).forEachIndexed { i, s -> c.add(s to (maxOf(sim(q, s.title), sim(q, s.title + " " + s.sub) * 0.95) - i * 0.05 + 0.05)) }
    artists.take(3).forEachIndexed { i, a -> c.add(a to (sim(q, a.title) - i * 0.05)) }
    albums.take(3).forEachIndexed { i, a -> c.add(a to (sim(q, a.title) - i * 0.05 - 0.02)) }
    return c.maxByOrNull { it.second }?.takeIf { it.second >= 0.75 }?.first
}

@Composable
private fun TopCard(it: Item, songs: List<Item>) {
    val col = artColor(it.img)
    val label = when (it.kind) { K.ARTIST -> "ARTIST"; K.ALBUM -> "ALBUM"; else -> "SONG" }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).rise(0, 18f).fillMaxWidth().clip(RoundedCornerShape(26.dp))
        .background(Brush.linearGradient(listOf(col.copy(alpha = 0.5f), col.copy(alpha = 0.12f), Color(0xFF0C0C0F))))
        .border(1.dp, col.copy(alpha = 0.3f), RoundedCornerShape(26.dp))
        .press({ Hist.add(it); if (it.kind == K.SONG) Playback.playOne(it) else Nav.open(it) }, null, 0.985f).padding(18.dp)) {
        Mono("TOP RESULT · $label", Color(0xCCFFFFFF))
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Art(it.img, Modifier.size(96.dp), if (it.kind == K.ARTIST) CircleShape else RoundedCornerShape(18.dp), 300)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Dot(it.title, 22.sp, maxLines = 2)
                if (it.sub.isNotEmpty()) Txt(it.sub, 14.sp, Color(0xFFD0D0D6), maxLines = 1)
            }
            Box(Modifier.size(52.dp).clip(CircleShape).background(C.white), contentAlignment = Alignment.Center) { Ic(if (it.kind == K.ARTIST || it.kind == K.ALBUM) "right" else "play", 22.dp, Color.Black) }
        }
    }
}

@Composable
fun HistRow(id: String) {
    val d = load("hv$id") { Api.video(Api.videoInfo(id)) }
    val v = d.v
    if (v == null) Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp).height(74.dp), contentAlignment = Alignment.CenterStart) { if (!d.failed) Mono("···", C.dim) else Mono("unavailable", C.dim) }
    else VideoRow(v, { Nav.open(v) }, { Nav.menu = v })
}


/** search ranking: relevance first (exact > strong > partial match), then a modest lift from what you actually do —
 *  artists you play, songs you've played or liked, results you picked before — and a push down for what you keep skipping */
/** how a word sounds, so Hinglish spellings meet: aaja = ajaa, dil = dill, shaam = sham, pyaar = pyar, bhai = bai */
fun phon(w: String): String {
    var x = w.lowercase().replace("ph", "f").replace("w", "v").replace("z", "j").replace("q", "k").replace("ck", "k").replace("sh", "s").replace("ee", "i").replace("oo", "u")
    x = x.replace(Regex("([bcdgjkpt])h"), "$1").replace(Regex("(.)\\1+"), "$1").replace(Regex("y$"), "i").replace("ya", "a")
    return x
}
/** edit distance of at most one */
fun near1(a: String, b: String): Boolean {
    if (kotlin.math.abs(a.length - b.length) > 1) return false
    var i = 0; var j = 0; var e = 0
    while (i < a.length && j < b.length) { if (a[i] == b[j]) { i++; j++; continue }; if (++e > 1) return false; when { a.length > b.length -> i++; a.length < b.length -> j++; else -> { i++; j++ } } }
    return e + (a.length - i) + (b.length - j) <= 1
}
/** a title answers the query, spelling aside */
fun sounds(title: String, q: String): Boolean {
    val tw = title.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.map(::phon)
    val qw = q.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }.map(::phon)
    return qw.isNotEmpty() && qw.all { t -> tw.any { it == t || it.startsWith(t) || (t.length >= 4 && near1(it, t)) } }
}
fun rankSearch(q: String, s: List<Item>, a: List<Item>, ar: List<Item>, log: List<org.json.JSONObject>): Triple<List<Item>, List<Item>, List<Item>> {
    fun norm(x: String) = x.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").split(" ").filter { it.isNotEmpty() }
    val qt = norm(q).filter { it.length > 1 }.ifEmpty { norm(q) }; val qj = qt.joinToString(" ")
    // what you play now counts more than what you played months ago (a play halves in weight every 30 days)
    val plays = HashMap<String, Double>(); val songPlays = HashMap<String, Int>(); val now = System.currentTimeMillis()
    for (o in log) { songPlays[o.optString("id")] = (songPlays[o.optString("id")] ?: 0) + 1; val w = Math.pow(0.5, (now - o.optLong("at", now)) / 86_400_000.0 / 30.0)
        for (n in o.optString("a").split(",")) { val k = n.trim().lowercase(); if (k.isNotEmpty()) plays[k] = (plays[k] ?: 0.0) + w } }
    val qp = qt.map(::phon); val qpj = qp.joinToString(" ")
    val picked = Hist.list.map { it.id }.toHashSet()
    fun rel(title: String, other: String): Double { if (qt.isEmpty()) return 1.0; val tw = norm(title); val ow = norm(other); var h = 0.0
        val tp = tw.map(::phon); val op = ow.map(::phon)
        for ((n, t) in qt.withIndex()) { val p = qp[n]
            h += if (tw.any { it == t }) 1.0 else if (tw.any { it.startsWith(t) }) 0.85 else if (tp.any { it == p }) 0.8 else if (p.length >= 3 && tp.any { it.startsWith(p) }) 0.7
                else if (p.length >= 4 && tp.any { near1(it, p) }) 0.65 else if (ow.any { it.startsWith(t) }) 0.6 else if (op.any { it == p }) 0.5 else 0.0 }
        val tj = tw.joinToString(" "); val tpj = tp.joinToString(" ")
        return h / qt.size + (if (tj == qj) 0.4 else if (tj.startsWith(qj)) 0.2 else if (tpj == qpj) 0.3 else if (tpj.startsWith(qpj)) 0.15 else 0.0) }
    fun fan(names: String) = names.split(",", "&").maxOfOrNull { minOf(1.0, (plays[it.trim().lowercase()] ?: 0.0) / 5.0) } ?: 0.0
    fun personal(it: Item, names: String) = 0.30 * fan(names) + 0.15 * minOf(1.0, (songPlays[it.id] ?: 0) / 4.0) + (if (Likes.has(it)) 0.15 else 0.0) + (if (it.id in picked) 0.12 else 0.0) - 0.3 * Taste.penalty(it)
    // the relevance tier always wins; personal signals only order results inside a tier
    fun <T> pick(l: List<T>, score: (T) -> Pair<Double, Double>): List<T> { val sc = l.map { it to score(it) }; val good = sc.filter { it.second.first >= 0.6 }
        fun tier(r: Double) = if (r >= 1.3) 3 else if (r >= 1.0) 2 else if (r >= 0.8) 1 else 0
        return (if (good.isNotEmpty()) good else sc.take(3)).sortedWith(compareByDescending<Pair<T, Pair<Double, Double>>> { tier(it.second.first) }.thenByDescending { it.second.first + it.second.second }).map { it.first } }
    return Triple(pick(s) { rel(it.title, it.sub + " " + it.album) to personal(it, it.sub) }, pick(a) { rel(it.title, it.sub) to 0.3 * fan(it.sub) }, pick(ar) { rel(it.title, "") to 0.3 * fan(it.title) })
}

/** album, EP or single, from how many songs it has */
fun albumKind(it: Item) = when (it.count) { in 1..3 -> "Single"; in 4..6 -> "EP"; 0 -> ""; else -> "Album" }

@Composable
fun SearchSkeleton() {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "sk")
    val a by t.animateFloat(0.35f, 0.7f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(800), androidx.compose.animation.core.RepeatMode.Reverse), label = "ska")
    Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp).graphicsLayer { alpha = a }) {
        Box(Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(22.dp)).background(C.card2)); Spacer(Modifier.height(22.dp))
        repeat(4) { Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(C.card2)); Spacer(Modifier.width(14.dp))
            Column { Box(Modifier.width(180.dp).height(14.dp).clip(CircleShape).background(C.card2)); Spacer(Modifier.height(8.dp)); Box(Modifier.width(120.dp).height(11.dp).clip(CircleShape).background(C.card2)) } } }
        Spacer(Modifier.height(18.dp)); Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { repeat(3) { Box(Modifier.size(130.dp).clip(RoundedCornerShape(16.dp)).background(C.card2)) } }
    }
}

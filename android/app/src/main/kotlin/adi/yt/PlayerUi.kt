package adi.yt

import androidx.compose.ui.draw.blur
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** the line you drag to move through a song or video */
@Composable
fun Seek(pos: Long, dur: Long, onSeek: (Long) -> Unit, marks: List<Pair<Float, Float>> = emptyList(), tint: Color = C.white, h: Float = 5f) {
    var drag by remember { mutableStateOf<Float?>(null) }
    var w by remember { mutableStateOf(1f) }
    val frac = drag ?: if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
    Box(Modifier.fillMaxWidth().height(30.dp).onSizeChanged { w = it.width.toFloat().coerceAtLeast(1f) }
        .pointerInput(dur) { detectTapGestures { o -> if (dur > 0) onSeek((o.x / w * dur).toLong()) } }
        .pointerInput(dur) { detectHorizontalDragGestures(onDragStart = { drag = (it.x / w).coerceIn(0f, 1f) }, onDragEnd = { drag?.let { f -> onSeek((f * dur).toLong()) }; drag = null }, onDragCancel = { drag = null }) { c, _ -> drag = (c.position.x / w).coerceIn(0f, 1f) } }) {
        Canvas(Modifier.fillMaxSize()) {
            val cy = size.height / 2; val th = (if (drag != null) h * 1.8f else h).dp.toPx()
            drawLine(Color(0x33FFFFFF), Offset(0f, cy), Offset(size.width, cy), th, StrokeCap.Round)
            for (m in marks) drawLine(Color(0xFF30D158), Offset(m.first * size.width, cy), Offset(m.second * size.width, cy), th, StrokeCap.Butt)
            drawLine(Brush.horizontalGradient(listOf(tint.copy(alpha = 0.55f), tint), 0f, (size.width * frac).coerceAtLeast(1f)), Offset(0f, cy), Offset(size.width * frac, cy), th, StrokeCap.Round)
            drawCircle(tint.copy(alpha = if (drag != null) 0.28f else 0.14f), (if (drag != null) 17 else 12).dp.toPx(), Offset(size.width * frac, cy))
            drawCircle(tint, (if (drag != null) 8 else 6).dp.toPx(), Offset(size.width * frac, cy))
        }
    }
}

@Composable
fun NowPlaying() {
    val scope = rememberCoroutineScope()
    val r = Connect.remote; val rs = r?.st
    if (Connect.clock < 0) return
    val cur = Playback.current
    val remote = r != null && rs != null
    val title = if (remote) rs!!.title else cur?.title ?: ""
    val sub = if (remote) rs!!.author else cur?.sub ?: ""
    val img = if (remote) rs!!.img else cur?.img ?: ""
    val playing = if (remote) rs!!.playing else Playback.playing
    val pos = if (remote) rs!!.pos() else Playback.posMs
    val dur = if (remote) rs!!.dur * 1000 else Playback.durMs
    val glow = artColor(img)
    var lyrics by remember { mutableStateOf(false) }
    var touch by remember { mutableStateOf(0) }
    var idle by remember { mutableStateOf(false) }
    LaunchedEffect(lyrics, touch) { idle = false; if (lyrics) { kotlinx.coroutines.delay(4500); idle = true } }
    val artScale by animateFloatAsState(if (playing) 1f else 0.9f, tween(380), label = "art")
    val song = if (remote) (if (rs!!.kind == "song" && rs.id.startsWith("nd:")) Item(rs.id, K.SONG, rs.title, rs.author.substringBefore(" · on "), rs.img, album = "") else null) else cur?.takeIf { it.kind == K.SONG }
    val liked = song != null && Likes.has(song)

    val dragA = remember { androidx.compose.animation.core.Animatable(0f) }
    val hxA = remember { Animatable(0f) }; var wPx by remember { mutableStateOf(1000f) }
    val qi = load("npq" + (song?.id ?: "")) { if (song != null && song.isNd) Api.songInfo(song.ndId) else null }
    val qual = qi.v?.let { j -> j.optString("suffix").uppercase() + (if (j.optInt("bitDepth") > 16) " · ${j.optInt("bitDepth")}-BIT" else "") } ?: ""
    Box(Modifier.fillMaxSize().onSizeChanged { wPx = it.width.toFloat().coerceAtLeast(1f) }.graphicsLayer { translationY = dragA.value; alpha = 1f - (dragA.value / 1400f).coerceIn(0f, 0.6f); val k = 1f - (dragA.value / 5000f).coerceIn(0f, 0.08f); scaleX = k; scaleY = k }.background(C.bg)
        .pointerInput(Unit) { detectVerticalDragGestures(onDragEnd = { if (dragA.value > 240f) Nav.np = false else scope.launch { dragA.animateTo(0f, androidx.compose.animation.core.spring(0.7f, 400f)) } }, onDragCancel = { scope.launch { dragA.animateTo(0f) } }) { c, d -> c.consume(); scope.launch { dragA.snapTo((dragA.value + d).coerceAtLeast(0f)) } } }
        .pointerInput(Unit) { detectHorizontalDragGestures(
            onDragEnd = { val v = hxA.value; scope.launch {
                if (v < -wPx * 0.16f) { hxA.animateTo(-wPx * 0.45f, tween(130)); Connect.next(); hxA.snapTo(wPx * 0.45f); hxA.animateTo(0f, androidx.compose.animation.core.spring(0.78f, 380f)) }
                else if (v > wPx * 0.16f) { hxA.animateTo(wPx * 0.45f, tween(130)); Connect.prev(); hxA.snapTo(-wPx * 0.45f); hxA.animateTo(0f, androidx.compose.animation.core.spring(0.78f, 380f)) }
                else hxA.animateTo(0f, androidx.compose.animation.core.spring(0.8f, 400f)) } },
            onDragCancel = { scope.launch { hxA.animateTo(0f) } }) { c, d -> c.consume(); scope.launch { hxA.snapTo(hxA.value + d * 0.85f) } } }
        .pointerInput(Unit) { detectTapGestures { } }
        .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); touch++ } } }) {
        val gA by animateFloatAsState(if (lyrics && song != null) 1f else 0.6f, tween(500), label = "lg")
        if (gA > 0.01f) Box(Modifier.fillMaxSize().drawBehind {
            drawRect(Brush.radialGradient(listOf(glow.copy(alpha = 0.7f * gA), Color.Transparent), Offset(size.width * 0.85f, 0f), size.width * 1.3f))
            drawRect(Brush.radialGradient(listOf(glow.copy(alpha = 0.45f * gA), Color.Transparent), Offset(0f, size.height * 0.95f), size.width * 1.2f))
        })
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
            androidx.compose.animation.AnimatedVisibility(!idle, enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(500)) + androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(500))) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn("down", { Nav.np = false }, 26.dp)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Mono(if (remote) "PLAYING ON" else "PLAYING FROM", C.sub)
                    Txt(if (remote) r!!.name else (cur?.album?.ifEmpty { null } ?: if (cur?.kind == K.VIDEO) "YouTube" else "Your library"), 13.sp, C.text, FontWeight.Medium, maxLines = 1)
                }
                IconBtn("more", { cur?.let { Nav.menu = it } }, 22.dp)
            }
            }
            Spacer(Modifier.height(14.dp))
            Box(Modifier.weight(1f).fillMaxWidth().graphicsLayer { translationX = hxA.value; alpha = 1f - (kotlin.math.abs(hxA.value) / wPx * 1.5f).coerceIn(0f, 0.85f) }, contentAlignment = Alignment.Center) {
                if (lyrics && song != null) Lyrics(song, pos) else
                    Art(img, Modifier.fillMaxWidth().aspectRatio(1f).graphicsLayer { scaleX = artScale; scaleY = artScale }.shadow(28.dp, RoundedCornerShape(30.dp), ambientColor = glow, spotColor = glow), RoundedCornerShape(30.dp), 900)
            }
            Column {
            Spacer(Modifier.height(18.dp))
            Row(Modifier.graphicsLayer { translationX = hxA.value * 0.6f; alpha = 1f - (kotlin.math.abs(hxA.value) / wPx * 1.5f).coerceIn(0f, 0.85f) }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Dot(title.ifEmpty { "Nothing playing" }, 24.sp, maxLines = 2, modifier = Modifier.press({ cur?.albumId?.takeIf { it.isNotEmpty() && cur.kind == K.SONG }?.let { a -> Nav.np = false; Nav.push(RAlbum(a)) } }, null, 0.98f))
                    Spacer(Modifier.height(4.dp))
                    Txt(sub, 16.sp, Color(0xFFD0D0D6), maxLines = 1, modifier = Modifier.press({ cur?.artistId?.takeIf { it.isNotEmpty() }?.let { a -> Nav.np = false; Nav.push(if (cur.kind == K.VIDEO) RChannel(a) else RArtist(a)) } }))
                }
                if (song != null) IconBtn("heart", { scope.launch { Likes.toggle(song) } }, 26.dp, if (liked) C.red else C.text, fill = liked)
            }
            Spacer(Modifier.height(8.dp))
            Seek(pos, dur, { Connect.seek(it) }, marks = if (cur?.kind == K.VIDEO && !remote && dur > 0) Playback.segments.map { it.first.toFloat() / dur to it.second.toFloat() / dur } else emptyList())
            Box(Modifier.fillMaxWidth()) { Row(Modifier.fillMaxWidth()) { Mono(fmt(pos), C.sub); Spacer(Modifier.weight(1f)); Mono("-" + fmt((dur - pos).coerceAtLeast(0)), C.sub) }; if (qual.isNotEmpty()) Mono(qual, C.dim, modifier = Modifier.align(Alignment.Center)) }
            if (remote) {
                var vol by remember { mutableStateOf(0.7f) }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Ic("volume", 18.dp, C.sub); Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) { Seek((vol * 1000).toLong(), 1000, { vol = it / 1000f; Connect.ctl(r!!, "volset", v = (it / 1000.0)) }) }
                }
            }
            Spacer(Modifier.height(6.dp))
            }
            androidx.compose.animation.AnimatedVisibility(!idle, enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(500)) + androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(500))) {
            Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconBtn("shuffle", { Playback.toggleShuffle() }, 24.dp, if (Playback.shuffle) C.red else C.sub, 52.dp)
                IconBtn("prev", { Connect.prev() }, 34.dp, C.white, 60.dp)
                Box(Modifier.size(82.dp).clip(CircleShape).background(C.white).press({ Connect.toggle() }, null, 0.92f), contentAlignment = Alignment.Center) {
                    if (Playback.buffering && !remote) Mono("···", Color.Black, 22.sp) else Ic(if (playing) "pause" else "play", 34.dp, Color.Black)
                }
                IconBtn("next", { Connect.next() }, 34.dp, C.white, 60.dp)
                IconBtn("repeat", { Playback.cycleRepeat() }, 24.dp, if (Playback.repeat != 0) C.red else C.sub, 52.dp)
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (song != null) IconBtn("lyrics", { lyrics = !lyrics }, 22.dp, if (lyrics) C.red else C.sub) else if (cur?.kind == K.VIDEO) IconBtn("film", { Nav.np = false; Nav.push(RWatch(cur)) }, 22.dp, C.sub) else Spacer(Modifier.size(44.dp))
                Row(Modifier.clip(CircleShape).background(Color(0x22FFFFFF)).press({ Nav.devices = true }).padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ic(if (remote) (if (r!!.kind == "tv") "tv" else "laptop") else "connect", 17.dp, if (remote) C.red else C.text); Spacer(Modifier.width(8.dp))
                    Txt(if (remote) r!!.name else "This phone", 12.sp, C.text, FontWeight.Medium, maxLines = 1)
                }
                Row { if (remote && r!!.kind == "tv") IconBtn("tv", { Nav.np = false; Nav.push(RRemote(r.id.removePrefix("tv:"), r.name)) }, 22.dp, C.red); IconBtn("queue", { Nav.np = false; Nav.push(RQueue) }, 22.dp, C.sub) }
            }
            NpActions(song ?: cur)
            }
            }
        }
    }
}

@Composable
fun SleepRow() {
    val left = if (Playback.sleepAt > 0) ((Playback.sleepAt - System.currentTimeMillis()) / 60000).toInt() + 1 else 0
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Playback.sleepAt) { while (Playback.sleepAt > 0) { kotlinx.coroutines.delay(20000); tick++ } }
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        val o = listOf(0, 15, 30, 60)
        Mono("SLEEP", C.dim); Spacer(Modifier.width(10.dp))
        for (m in o) {
            val on = if (m == 0) Playback.sleepAt == 0L else left in (m - 14)..m && Playback.sleepAt > 0
            Box(Modifier.padding(horizontal = 4.dp).clip(CircleShape).background(if (on) C.white else Color(0x22FFFFFF)).press({ Playback.sleepIn(m) }).padding(horizontal = 11.dp, vertical = 5.dp)) { Mono(if (m == 0) "OFF" else "${m}M", if (on) Color.Black else C.sub) }
        }
        Spacer(Modifier.width(6.dp)); val sp = listOf(0.75f, 1f, 1.25f, 1.5f)
        Mono("SPEED", C.dim); Spacer(Modifier.width(6.dp))
        Box(Modifier.clip(CircleShape).background(Color(0x22FFFFFF)).press({ Playback.changeSpeed(sp[(sp.indexOf(Playback.speed).let { if (it < 0) 1 else it } + 1) % sp.size]) }).padding(horizontal = 11.dp, vertical = 5.dp)) { Mono("${Playback.speed}x".replace(".0x", "x"), C.text) }
    }
}

@Composable
fun Lyrics(song: Item, pos: Long) {
    val d = load(song.id) { Api.lyrics(song) }
    val lines = d.v
    val gc = artColor(song.img)
    if (lines == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Mono(if (d.failed) "NO LYRICS FOUND" else "LOOKING FOR LYRICS…", C.sub) }; return }
    if (lines.isEmpty()) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Mono("NO LYRICS FOUND", C.sub) }; return }
    val synced = lines.first().first >= 0
    var off by remember(song.id) { mutableStateOf(0L) }
    var active = 0
    if (synced) { for (i in lines.indices) if (lines[i].first <= pos + 250 + off) active = i }
    val st = rememberLazyListState()
    LaunchedEffect(active, synced) { if (synced) try { st.animateScrollToItem((active - 2).coerceAtLeast(0)) } catch (_: Exception) {} }
    Box(Modifier.fillMaxSize()) {
    var tune by remember(song.id) { mutableStateOf(false) }
    LaunchedEffect(tune, off) { if (tune) { delay(4000); tune = false } }
    if (synced) Row(Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(CircleShape).background(Color(if (tune) 0x99000000 else 0x00000000)).animateContentSize(), verticalAlignment = Alignment.CenterVertically) {
        if (tune) {
            Box(Modifier.press({ off -= 500 }).padding(horizontal = 10.dp, vertical = 6.dp)) { Mono("−", C.text, 14.sp) }
            Mono(if (off == 0L) "SYNC" else "%+.1fs".format(off / 1000.0), if (off == 0L) C.dim else C.red, 10.sp)
            Box(Modifier.press({ off += 500 }).padding(horizontal = 10.dp, vertical = 6.dp)) { Mono("+", C.text, 14.sp) }
        } else Box(Modifier.press({ tune = true }, null, 0.85f).padding(10.dp)) { Ic("sliders", 18.dp, if (off == 0L) Color(0x55FFFFFF) else C.red) }
    }
    LazyColumn(Modifier.fillMaxSize(), st, contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 40.dp)) {
        items(lines.size) { i ->
            val on = !synced || i == active
            val a by animateFloatAsState(if (on) 1f else 0.42f, tween(350), label = "ly")
            val far = if (synced) minOf(kotlin.math.abs(i - active), 4) else 0
            val bl by androidx.compose.animation.core.animateDpAsState(if (on) 0.dp else (1.5f + far * 1.1f).dp, tween(350), label = "lyb")
            Txt(lines[i].second.ifEmpty { "♪" }, if (synced) 26.sp else 18.sp, Color.White.copy(alpha = a), FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().padding(vertical = if (synced) 9.dp else 4.dp).blur(bl, androidx.compose.ui.draw.BlurredEdgeTreatment.Unbounded).press({ if (synced) Playback.seek(lines[i].first) }, null, 0.98f),
                lineHeight = if (synced) 32.sp else 24.sp, glow = if (on && synced) gc else null)
        }
    }
    }
}

// =================== Connect: every device and what it plays ===================
@Composable
fun DevicesSheet() {
    val me = Playback.current
    Box(Modifier.fillMaxSize().background(Color(0xFF08080A)).pointerInput(Unit) { detectTapGestures { } }) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Mono("CONNECT", C.sub); Dot("Devices", 34.sp) }
                IconBtn("down", { Nav.devices = false }, 26.dp)
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 40.dp)) {
                val devs = visibleDevices(Connect.devices)
                val pn = visibleDevices(Connect.playing)
                item {
                    Section("Output") {
                        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            val remoteId = Connect.remote?.id
                            OutputRow("phone", "This phone", if (me != null) (if (Playback.playing) "Playing · ${me.title}" + (devs.firstOrNull { !it.me && it.st?.playing == true && it.st.title == me.title }?.let { " · also on ${it.name}" } ?: "") else "Paused · ${me.title}") else "Ready", remoteId == null) { if (remoteId != null) Connect.dev(remoteId)?.let { Connect.pull(it) } }
                            for (d in devs.filter { !it.me && it.canPlay }) {
                                val s = d.st
                                OutputRow(alt = { Connect.target = d.id; Connect.shared = false; Nav.say("Controlling ${d.name} on its own") }, altLabel = "Play separately", icon = if (d.kind == "tv") "tv" else if (d.kind == "phone") "phone" else "laptop", name = d.name, status = if (s != null && s.title.isNotEmpty()) (if (s.playing) (if (me != null && s.title == me.title && Playback.playing) "Playing through this phone · " else "Playing · ") else "Paused · ") + s.title else if (d.kind == "tv" && !d.online) "Tap to wake it and play" else "Ready", on = remoteId == d.id) {
                                    if (Playback.current != null && (Playback.playing || s == null)) Connect.handOff(d) else { Connect.target = d.id; Connect.shared = false }
                                    Nav.say("Playing on ${d.name}")
                                }
                            }
                            if (devs.none { !it.me && it.canPlay }) Txt("No other device is online. TVs and your Mac show up here when they're on.", 13.sp, C.sub)
                        }
                    }
                }
                val tvList = devs.filter { it.kind == "tv" }
                if (tvList.isNotEmpty()) item { Section("TV remote") { Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (t in tvList) Pill(t.name, false, "tv") { Nav.devices = false; Nav.np = false; Nav.push(RRemote(t.id.removePrefix("tv:"), t.name)) } } } }
                if (pn.any { !it.me }) item { Section("Playing around the house") {} }
                items(pn.filter { !it.me }.size) { i ->
                    val d = pn.filter { !it.me }[i]; val s = d.st ?: return@items
                    NowCard(d, s)
                }
                val idle = devs.filter { !it.me && !it.online && it.kind != "tv" }
                if (idle.isNotEmpty()) item { Section("Offline") { Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (d in idle) Row(verticalAlignment = Alignment.CenterVertically) { Ic(if (d.kind == "tv") "tv" else if (d.kind == "phone") "phone" else "laptop", 18.dp, C.dim); Spacer(Modifier.width(12.dp)); Txt(d.name, 14.sp, C.dim) } } } }
            }
        }
    }
}

@Composable
fun OutputRow(icon: String, name: String, status: String, on: Boolean, alt: (() -> Unit)? = null, altLabel: String = "", onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (on) Color(0xFF1B1B20) else C.card).press(onClick, null, 0.985f).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(if (on) C.white else C.card2), contentAlignment = Alignment.Center) { Ic(icon, 22.dp, if (on) Color.Black else C.text) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) { Txt(name, 16.sp, C.text, FontWeight.SemiBold, maxLines = 1); Txt(status, 13.sp, if (on) C.red else C.sub, maxLines = 1) }
        if (alt != null && !on) Box(Modifier.clip(CircleShape).background(Color(0x22FFFFFF)).press({ alt() }).padding(horizontal = 10.dp, vertical = 7.dp)) { Txt(altLabel, 11.sp, C.text, FontWeight.Medium, maxLines = 1) }
        if (on) Box(Modifier.size(9.dp).clip(CircleShape).background(C.red))
    }
}

/** what another device plays right now, with controls */
@Composable
fun NowCard(d: Dev, s: RState) {
    if (Connect.clock < 0) return
    Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(C.card).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ic(if (d.kind == "tv") "tv" else if (d.kind == "phone") "phone" else "laptop", 15.dp, C.red); Spacer(Modifier.width(8.dp)); Mono(d.name.uppercase(), C.sub)
            Spacer(Modifier.weight(1f)); if (d.bat != null) Mono("${d.bat}%", C.dim)
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Art(s.img, Modifier.size(64.dp), RoundedCornerShape(14.dp), 200); Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) { Txt(s.title, 16.sp, C.text, FontWeight.SemiBold, maxLines = 2); Txt(s.author, 13.sp, C.sub, maxLines = 1) }
        }
        Spacer(Modifier.height(6.dp))
        Seek(s.pos(), s.dur * 1000, { Connect.ctl(d, "seek", t = it / 1000) }, h = 3f)
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn("prev", { Connect.ctl(d, "prev") }, 22.dp, C.white); IconBtn(if (s.playing) "pause" else "play", { Connect.ctl(d, "toggle") }, 24.dp, C.white); IconBtn("next", { Connect.ctl(d, "next") }, 22.dp, C.white)
            Spacer(Modifier.weight(1f))
            Pill("Play here", true, "phone") { Connect.pull(d); Nav.say("Playing here") }
        }
    }
}

// =================== song info ===================
@Composable
fun SongInfoSheet(song: Item) {
    val d = load("si" + song.id) { Api.songInfo(song.ndId) }
    val notes = load("sn" + song.albumId) { if (song.albumId.isEmpty()) "" else Api.albumNotes(song.albumId) }
    val j = d.v
    val sc = rememberCoroutineScope(); val dragA = remember { Animatable(0f) }
    Box(Modifier.fillMaxSize().graphicsLayer { translationY = dragA.value; alpha = 1f - (dragA.value / 1400f).coerceIn(0f, 0.6f) }.background(Color(0xF2050506))
        .pointerInput(Unit) { detectVerticalDragGestures(onDragEnd = { if (dragA.value > 220f) Nav.info = null else sc.launch { dragA.animateTo(0f, androidx.compose.animation.core.spring(0.7f, 400f)) } }, onDragCancel = { sc.launch { dragA.animateTo(0f) } }) { c, dy -> c.consume(); sc.launch { dragA.snapTo((dragA.value + dy).coerceAtLeast(0f)) } } }
        .pointerInput(Unit) { detectTapGestures { Nav.info = null } }) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().pointerInput(Unit) { detectTapGestures { } }) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Mono("SONG INFO", C.sub); Dot(song.title, 26.sp, maxLines = 2) }
                IconBtn("down", { Nav.info = null }, 26.dp)
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 40.dp)) {
                item { Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { Art(song.img, Modifier.fillMaxWidth(0.62f).aspectRatio(1f), RoundedCornerShape(24.dp), 700) } }
                val rows = ArrayList<Triple<String, String, (() -> Unit)?>>()
                rows.add(Triple("ARTIST", song.sub, if (song.artistId.isNotEmpty()) ({ Nav.info = null; Nav.np = false; Nav.push(RArtist(song.artistId)) }) else null))
                rows.add(Triple("ALBUM", song.album, if (song.albumId.isNotEmpty()) ({ Nav.info = null; Nav.np = false; Nav.push(RAlbum(song.albumId)) }) else null))
                if (j != null) {
                    val yr = j.optInt("year"); if (yr > 0) rows.add(Triple("YEAR", "$yr", null))
                    val g = j.optString("genre"); if (g.isNotEmpty()) rows.add(Triple("GENRE", g, { Nav.info = null; Nav.np = false; Nav.push(RGenre(g)) }))
                    val tn = j.optInt("track"); if (tn > 0) rows.add(Triple("TRACK", "$tn" + (if (j.optInt("discNumber") > 1) " · disc ${j.optInt("discNumber")}" else ""), null))
                    rows.add(Triple("LENGTH", fmt(j.optLong("duration") * 1000), null))
                    val fmtS = j.optString("suffix").uppercase(); val br = j.optInt("bitRate")
                    if (fmtS.isNotEmpty()) rows.add(Triple("FORMAT", fmtS + (if (br > 0) " · $br kbps" else "") + (if (j.optInt("samplingRate") > 0) " · ${j.optInt("samplingRate") / 1000.0} kHz" else "") + (if (j.optInt("bitDepth") > 0) " · ${j.optInt("bitDepth")}-bit" else ""), null))
                    val sz = j.optLong("size"); if (sz > 0) rows.add(Triple("SIZE", String.format("%.1f MB", sz / 1048576.0), null))
                    val pc = j.optInt("playCount"); if (pc > 0) rows.add(Triple("PLAYS", "$pc", null))
                    val path = j.optString("path"); if (path.isNotEmpty()) rows.add(Triple("FILE", path.substringAfterLast('/'), null))
                }
                items(rows.size) { i ->
                    val (k, v, a) = rows[i]
                    Row(Modifier.fillMaxWidth().let { m -> if (a != null) m.press(a, null, 0.985f) else m }.padding(horizontal = 20.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Mono(k, C.sub, modifier = Modifier.width(84.dp)); Txt(v, 15.sp, if (a != null) C.red else C.text, FontWeight.Medium, modifier = Modifier.weight(1f)); if (a != null) Ic("right", 16.dp, C.sub)
                    }
                }
                val n = notes.v
                if (!n.isNullOrEmpty()) item { Section("About the album") { Txt(n, 14.sp, Color(0xFFC8C8CE), modifier = Modifier.padding(horizontal = 20.dp), lineHeight = 21.sp) } }
            }
        }
    }
}

@Composable
fun SleepSpeedBar() {
    var open by remember { mutableStateOf(0) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Playback.sleepAt) { while (Playback.sleepAt > 0) { kotlinx.coroutines.delay(20000); tick++ } }
    val left = if (Playback.sleepAt > 0 && tick >= 0) ((Playback.sleepAt - System.currentTimeMillis()) / 60000).toInt() + 1 else 0
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp).animateContentSize(androidx.compose.animation.core.spring(0.8f, 350f)), horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.animation.AnimatedVisibility(open != 0, enter = androidx.compose.animation.expandVertically(androidx.compose.animation.core.spring(0.75f, 380f)) + androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
            Row(Modifier.padding(bottom = 10.dp).clip(RoundedCornerShape(24.dp)).background(Color(0x26FFFFFF)).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (open == 1) for (m in listOf(0, 15, 30, 45, 60, 90)) {
                    val on = if (m == 0) Playback.sleepAt == 0L else left in (m - 14)..m
                    Box(Modifier.clip(CircleShape).background(if (on) Color.White else Color.Transparent).press({ Playback.sleepIn(m); open = 0 }, null, 0.9f).padding(horizontal = 13.dp, vertical = 9.dp)) { Mono(if (m == 0) "OFF" else "${m}M", if (on) Color.Black else C.text, 12.sp) }
                } else for (v in listOf(0.75f, 1f, 1.25f, 1.5f, 2f)) {
                    val on = Playback.speed == v
                    Box(Modifier.clip(CircleShape).background(if (on) Color.White else Color.Transparent).press({ Playback.changeSpeed(v); open = 0 }, null, 0.9f).padding(horizontal = 13.dp, vertical = 9.dp)) { Mono("${v}x".replace(".0x", "x"), if (on) Color.Black else C.text, 12.sp) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val a1 = Playback.sleepAt > 0; val a2 = Playback.speed != 1f
            Row(Modifier.clip(CircleShape).background(if (open == 1 || a1) C.red.copy(alpha = 0.25f) else Color(0x22FFFFFF)).press({ open = if (open == 1) 0 else 1 }, null, 0.93f).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) { Ic("moon", 16.dp, if (a1) C.red else C.text); Spacer(Modifier.width(7.dp)); Mono(if (a1) "${left}M LEFT" else "SLEEP", if (a1) C.red else C.text, 11.sp) }
            Row(Modifier.clip(CircleShape).background(if (open == 2 || a2) C.red.copy(alpha = 0.25f) else Color(0x22FFFFFF)).press({ open = if (open == 2) 0 else 2 }, null, 0.93f).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) { Ic("bolt", 16.dp, if (a2) C.red else C.text); Spacer(Modifier.width(7.dp)); Mono(("SPEED " + "${Playback.speed}x").replace(".0x", "x"), if (a2) C.red else C.text, 11.sp) }
            Row(Modifier.clip(CircleShape).background(if (Prefs.automix) C.red.copy(alpha = 0.25f) else Color(0x22FFFFFF)).press({ Prefs.automix = !Prefs.automix; Prefs.save(); Nav.say(if (Prefs.automix) "Automix on — songs blend into each other" else "Automix off") }, null, 0.93f).padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) { Ic("shuffle", 16.dp, if (Prefs.automix) C.red else C.text); Spacer(Modifier.width(7.dp)); Mono("AUTOMIX", if (Prefs.automix) C.red else C.text, 11.sp) }
        }
    }
}

/** a few things worth reaching from the player, in the same quiet pill style */
@Composable
fun NpActions(it: Item?) {
    if (it == null) return
    @Composable fun androidx.compose.foundation.layout.RowScope.pill(icon: String, label: String, f: () -> Unit) {
        Row(Modifier.weight(1f).clip(CircleShape).background(Color(0x22FFFFFF)).press(f, null, 0.92f).padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) { Ic(icon, 16.dp, C.text); Spacer(Modifier.width(7.dp)); Mono(label, C.text, 11.sp) }
    }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        pill("list", "PLAYLIST") { Nav.picker = it }
        if (it.kind == K.SONG) { pill("radio", "RADIO") { Playback.startRadio(); Nav.say("Radio from ${it.title}") }; if (it.albumId.isNotEmpty()) pill("library", "ALBUM") { Nav.np = false; Nav.push(RAlbum(it.albumId)) } }
        else pill("film", "WATCH") { Nav.np = false; Nav.push(RWatch(it)) }
    }
}

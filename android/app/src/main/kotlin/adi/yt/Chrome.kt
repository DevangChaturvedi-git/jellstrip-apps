package adi.yt

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.border
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

object Likes {
    var ids by mutableStateOf<Set<String>>(emptySet())
    private var plId: String? = null
    suspend fun refresh() {
        try {
            val pl = Api.playlists().firstOrNull { it.title == "Liked songs" }; plId = pl?.id
            ids = if (pl != null) Api.playlistSongs(pl.id).second.map { it.ndId }.toSet() else Api.starred().map { it.ndId }.toSet()
        } catch (_: Exception) {}
    }
    fun has(it: Item) = it.ndId in ids
    suspend fun toggle(it: Item): Boolean {
        val on = !has(it)
        try {
            var id = plId
            if (id == null && on) { id = Api.createPlaylist("Liked songs"); plId = id }
            if (id != null) {
                if (on) Api.addToPlaylist(id, it.ndId)
                else { val idx = Api.playlistSongs(id).second.indexOfFirst { s -> s.ndId == it.ndId }; if (idx >= 0) Api.nd("updatePlaylist", "playlistId" to id, "songIndexToRemove" to idx) }
            }
            try { Api.star(it.ndId, on) } catch (_: Exception) {}
            ids = if (on) ids + it.ndId else ids - it.ndId; Api.forget()
            return on
        } catch (_: Exception) { Nav.say("Couldn't update Liked songs"); return !on }
    }
}

@Composable
fun ModeToggle() {
    Row(Modifier.clip(CircleShape).background(C.card2).padding(3.dp)) {
        for (m in Mode.values()) {
            val on = Nav.mode == m
            Box(Modifier.clip(CircleShape).background(if (on) C.white else Color.Transparent).press({ Nav.switch(m) }, null, 0.9f).padding(horizontal = 12.dp, vertical = 7.dp)) {
                Ic(if (m == Mode.Music) "note" else "film", 17.dp, if (on) Color.Black else C.sub)
            }
        }
    }
}

@Composable
fun ConnectBtn() {
    if (!Api.HUB) return
    val active = Connect.playing.any { !it.me } || Connect.remote != null
    Box(Modifier.size(44.dp).press({ Nav.devices = true }, null, 0.88f), contentAlignment = Alignment.Center) {
        Ic("connect", 26.dp, C.text)
        if (active) Box(Modifier.align(Alignment.TopEnd).padding(top = 9.dp, end = 8.dp).size(8.dp).clip(CircleShape).background(C.red))
    }
}

/** the top of every home screen: big dotted title, and the two switches */
@Composable
fun TopBar(title: String, sub: String) {
    Nav.update?.let { v ->
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(C.card2)
            .press({ Nav.openUrl(Api.base + if (`in`.adi.jellstrip.BuildConfig.HUB) "/adi/jellstrip.apk" else "/adi/adi-yt.apk") }, null, 0.985f).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Txt("Update ready", 14.sp, C.text, FontWeight.SemiBold); Mono("ADI@YT $v · TAP TO DOWNLOAD", C.sub, 10.sp) }
            Ic("download", 20.dp, C.text)
        }
    }
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Mono(sub.uppercase(), C.sub); Spacer(Modifier.height(2.dp)); Dot(title, 30.sp, maxLines = 1) }
        val sc = rememberCoroutineScope()
        IconBtn("bolt", { Nav.say("Surprise!"); sc.launch { try { if (Nav.mode == Mode.Music) Playback.play(Api.randomSongs(60)) else Api.forYou().filter { !it.short }.randomOrNull()?.let { v -> Playback.playOne(v); Nav.push(RWatch(v)) } } catch (_: Exception) { Nav.say("Couldn't surprise you right now") } } }, 22.dp, C.red); ConnectBtn(); Spacer(Modifier.width(2.dp)); ModeToggle(); Spacer(Modifier.width(8.dp))
        Box(Modifier.size(38.dp).clip(CircleShape).background(C.card2).border(1.5.dp, C.red, CircleShape).press({ Nav.push(RProfile) }, null, 0.88f), contentAlignment = Alignment.Center) { Txt(Prefs.emoji, 18.sp) }
    }
}

@Composable
fun BackBar(title: String = "", trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 6.dp, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBtn("back", { Nav.pop() }, 24.dp)
        Spacer(Modifier.weight(1f))
        if (title.isNotEmpty()) Mono(title.uppercase(), C.sub)
        Spacer(Modifier.weight(1f))
        trailing()
        if (true) Spacer(Modifier.width(1.dp))
    }
}

fun playFrom(list: List<Item>, i: Int) = Playback.play(list, i)

// ---------- the sheet behind every "more" button ----------
@Composable
fun ItemMenu(it: Item) {
    val scope = rememberCoroutineScope()
    val shown = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
    fun close() { scope.launch { shown.targetState = false; kotlinx.coroutines.delay(230); Nav.menu = null } }
    val fm = androidx.compose.ui.platform.LocalFocusManager.current; val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { fm.clearFocus(); kb?.hide() }
    androidx.activity.compose.BackHandler { close() }
    var pickDev by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    val isSong = it.kind == K.SONG; val isVideo = it.kind == K.VIDEO
    val devs = visibleDevices(Connect.devices).filter { d -> !d.me && (d.online || d.kind == "tv") }
    if (renaming) RenameDialog(it) { renaming = false; Nav.menu = null }
    val scrim by androidx.compose.animation.core.animateFloatAsState(if (shown.targetState) 0.6f else 0f, androidx.compose.animation.core.tween(220), label = "scrim")
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = scrim)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() }, contentAlignment = Alignment.BottomCenter) {
        androidx.compose.animation.AnimatedVisibility(shown, enter = androidx.compose.animation.slideInVertically(androidx.compose.animation.core.spring(0.78f, 380f)) { h -> h } + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(160)), exit = androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(220)) { h -> h } + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200))) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).background(Color(0xFF121215)).border(1.dp, C.line, RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .navigationBarsPadding().padding(bottom = 14.dp).animateContentSize(androidx.compose.animation.core.spring(0.85f, 420f))) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp, bottom = 6.dp).width(38.dp).height(4.dp).clip(CircleShape).background(C.line))
            Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Art(it.img, Modifier.size(54.dp), if (it.kind == K.ARTIST || it.kind == K.CHANNEL) CircleShape else RoundedCornerShape(12.dp), 200)
                Spacer(Modifier.width(14.dp))
                Column { Txt(it.title, 16.sp, C.text, FontWeight.SemiBold, maxLines = 1); Txt(it.sub, 13.sp, C.sub, maxLines = 1) }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(C.line))
            @Composable fun row(ic: String, label: String, onClick: () -> Unit) {
                Row(Modifier.fillMaxWidth().press({ close(); onClick() }, null, 0.985f).padding(horizontal = 22.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ic(ic, 22.dp, C.text); Spacer(Modifier.width(18.dp)); Txt(label, 15.sp, C.text)
                }
            }
            if (isSong || isVideo) {
                row("play", "Play next") { Playback.playNext(it); Nav.say("Plays next") }
                row("queue", "Add to queue") { Playback.enqueue(it); Nav.say("Added to queue") }
            }
            if (isSong) {
                val liked = Likes.has(it)
                row("heart", if (liked) "Remove from Liked songs" else "Add to Liked songs") { scope.launch { Nav.say(if (Likes.toggle(it)) "Added to Liked songs" else "Removed from Liked songs") } }
                row("list", "Add to playlist") { Nav.picker = it }
                row("radio", "Start radio") { Playback.playOne(it); Nav.say("Radio from ${it.title}") }
                row("bookmark", if (Saves.has(it)) "Remove from Saved" else "Save for later") { scope.launch { Nav.say(if (Saves.toggle(it)) "Saved for later" else "Removed from Saved") } }
                if (Offline.has(it)) row("trash", "Remove download") { Offline.remove(listOf(it)); Nav.say("Removed from this phone") }
                else row("down", if (it.id in Offline.progress) "Downloading…" else "Download") { Offline.download(listOf(it)) }
                row("info", "Song details") { Nav.info = it }
                row("share", "Share…") { Export.share("${it.title} – ${it.sub}", it.title) }
                if (it.albumId.isNotEmpty()) row("disc", "Go to album") { Nav.np = false; Nav.push(RAlbum(it.albumId)) }
                if (it.artistId.isNotEmpty()) row("user", "Go to artist") { Nav.np = false; Nav.push(RArtist(it.artistId)) }
            }
            if (isVideo) {
                row("close", "Not interested") { Block.hideVideo(it.id); Nav.say("Got it — you won't see this again") }
                if (it.artistId.isNotEmpty()) row("close", "Don't recommend this channel") { Block.hideChannel(it.artistId); Nav.say("${it.sub} won't be recommended") }
                row("list", "Save to playlist") { Nav.picker = it }
                if (it.artistId.isNotEmpty()) row("user", "Go to channel") { Nav.np = false; Nav.push(RChannel(it.artistId)) }
                row("share", "Share link") {
                    val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, "https://youtu.be/${it.id}")
                    Playback.app.startActivity(android.content.Intent.createChooser(i, "Share").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            if (it.kind == K.PLAYLIST && it.extra != "yt" && it.id.isNotEmpty()) {
                var confirm by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().press({ renaming = true }, null, 0.985f).padding(horizontal = 22.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) { Ic("edit", 22.dp, C.text); Spacer(Modifier.width(18.dp)); Txt("Rename", 15.sp, C.text) }
                row("disc", "Change cover") { Nav.coverFor = it }
                if (Covers.coverOf(it.id).isNotEmpty()) row("disc", "Use automatic cover") { scope.launch { Covers.setCover(Playback.app, it, null) } }
                row("share", "Export · copy as list") { scope.launch { try { val s = Api.playlistSongs(it.id).second; Export.copy(Export.asText(s)); Nav.say("Copied ${s.size} songs") } catch (_: Exception) { Nav.say("Couldn't read the playlist") } } }
                row("share", "Export · share CSV (Spotify / Apple importers)") { scope.launch { try { val s = Api.playlistSongs(it.id).second; Export.share(Export.asCsv(s), it.title) } catch (_: Exception) { Nav.say("Couldn't read the playlist") } } }
                Row(Modifier.fillMaxWidth().press({ if (confirm) { close(); scope.launch { try { Api.nd("deletePlaylist", "id" to it.id); Api.forget(); Nav.say("Deleted “${it.title}”"); if (Nav.stack.lastOrNull().let { r -> r is RPlaylist }) Nav.pop() } catch (e: Exception) { Nav.say("Couldn't delete: " + (e.message ?: "not allowed")) } } } else confirm = true }, null, 0.985f).padding(horizontal = 22.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ic("trash", 22.dp, C.red); Spacer(Modifier.width(18.dp)); Txt(if (confirm) "Tap again to delete for good" else "Delete playlist", 15.sp, C.red)
                }
            }
            if (it.kind == K.ALBUM || it.kind == K.PLAYLIST) {
                row("play", "Play") { scope.launch { try { val l = if (it.kind == K.ALBUM) Api.albumSongs(it.id).second else if (it.extra == "yt") Api.ytPlaylist(it.id).second else Api.playlistSongs(it.id).second; Playback.play(l) } catch (_: Exception) { Nav.say("Couldn't load that") } } }
                row("shuffle", "Shuffle") { scope.launch { try { val l = if (it.kind == K.ALBUM) Api.albumSongs(it.id).second else if (it.extra == "yt") Api.ytPlaylist(it.id).second else Api.playlistSongs(it.id).second; Playback.play(l.shuffled()) } catch (_: Exception) { Nav.say("Couldn't load that") } } }
            }
            if (isSong || isVideo) {
                Row(Modifier.fillMaxWidth().press({ pickDev = !pickDev }, null, 0.985f).padding(horizontal = 22.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ic("connect", 22.dp, if (pickDev) C.red else C.text); Spacer(Modifier.width(18.dp)); Txt("Play on a device", 15.sp, if (pickDev) C.red else C.text, modifier = Modifier.weight(1f))
                    Ic(if (pickDev) "down" else "right", 16.dp, C.sub)
                }
                androidx.compose.animation.AnimatedVisibility(pickDev, enter = androidx.compose.animation.expandVertically(androidx.compose.animation.core.spring(0.85f, 420f)) + androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
                    Column(Modifier.padding(horizontal = 14.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xFF1A1A1F))) {
                        if (devs.isEmpty()) Box(Modifier.padding(18.dp)) { Txt("No other device is online right now.", 13.sp, C.sub) }
                        for (d in devs) {
                            val pd = Connect.playable(d)
                            Row(Modifier.fillMaxWidth().press({ if (pd != null) { Connect.playOn(pd, it); Connect.target = d.id; Connect.shared = false; Nav.say("Playing on ${d.name}"); close() } else Nav.say("${d.name} can't start playback") }, null, 0.985f).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(38.dp).clip(CircleShape).background(C.card2), contentAlignment = Alignment.Center) { Ic(if (d.kind == "tv") "tv" else if (d.kind == "phone") "phone" else "laptop", 18.dp, if (pd != null) C.text else C.dim) }
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) { Txt(d.name, 14.sp, if (pd != null) C.text else C.dim, FontWeight.Medium, maxLines = 1); Mono(if (d.st?.playing == true) "PLAYING · ${d.st.title}" else if (pd != null) "READY" else "CAN'T START PLAYBACK", C.sub, maxLines = 1) }
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
fun RenameDialog(it: Item, done: () -> Unit) {
    var name by remember { mutableStateOf(it.title) }; val scope = rememberCoroutineScope()
    androidx.compose.ui.window.Dialog(onDismissRequest = done) {
        Column(Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xFF141418)).padding(20.dp)) {
            Dot("Rename playlist", 22.sp); Spacer(Modifier.height(12.dp)); Field(name, { v -> name = v }, "name")
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) { Pill("Save", true) { val n = name.trim(); if (n.isNotEmpty()) scope.launch { try { Api.nd("updatePlaylist", "playlistId" to it.id, "name" to n); Api.forget(); Nav.say("Renamed") } catch (_: Exception) { Nav.say("Couldn't rename") }; done() } }; Pill("Cancel") { done() } }
        }
    }
}

@Composable
fun PlaylistPicker(it: Item) {
    val scope = rememberCoroutineScope()
    val yt = it.kind == K.VIDEO
    val pls = load(yt) { if (yt) Api.myPlaylists() else Api.playlists().filter { !Api.isRadio(it) } }
    var name by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    fun close() { if (!shown) return; shown = false; scope.launch { kotlinx.coroutines.delay(230); Nav.picker = null } }
    val scrim by androidx.compose.animation.core.animateFloatAsState(if (shown) 1f else 0f, androidx.compose.animation.core.tween(240), label = "pks")
    Box(Modifier.fillMaxSize().background(Color(0x99000000).copy(alpha = 0.6f * scrim)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() }, contentAlignment = Alignment.BottomCenter) {
      androidx.compose.animation.AnimatedVisibility(shown, enter = androidx.compose.animation.slideInVertically(androidx.compose.animation.core.spring(0.82f, 380f)) { it } + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)), exit = androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(220)) { it } + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200))) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).background(Color(0xFF121215)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .navigationBarsPadding().padding(bottom = 16.dp)) {
            Spacer(Modifier.height(18.dp)); Box(Modifier.padding(horizontal = 22.dp)) { Dot("Add to playlist", 22.sp) }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Field(name, { name = it }, "new playlist", modifier = Modifier.weight(1f)); Spacer(Modifier.width(10.dp))
                Box(Modifier.clip(CircleShape).background(if (name.isNotBlank()) C.white else C.card2).press({
                    if (name.isBlank()) return@press
                    scope.launch {
                        try {
                            if (yt) { val id = Api.createYtPlaylist(name.trim(), it.id); Nav.say(if (id != null) "Saved to ${name.trim()}" else "Couldn't create it") }
                            else { val id = Api.createPlaylist(name.trim(), listOf(it.ndId)); Api.forget(); Nav.say(if (id != null) "Saved to ${name.trim()}" else "Couldn't create it") }
                        } catch (_: Exception) { Nav.say("Couldn't create it") }
                        close()
                    }
                }).padding(horizontal = 18.dp, vertical = 15.dp)) { Txt("Create", 14.sp, if (name.isNotBlank()) Color.Black else C.sub, FontWeight.SemiBold) }
            }
            Spacer(Modifier.height(8.dp))
            val list = pls.v?.filter { p -> p.title != "Liked songs" } ?: emptyList()
            if (pls.v == null) Spinner() else if (list.isEmpty()) Empty("No playlists yet")
            LazyColumn(Modifier.height((minOf(list.size, 5) * 64).dp)) {
                items(list.size) { i ->
                    val p = list[i]
                    Row(Modifier.fillMaxWidth().press({
                        scope.launch { try { if (yt) Api.addToYtPlaylist(p.id, it.id) else Api.addToPlaylist(p.id, it.ndId); Api.forget(); Nav.say("Saved to ${p.title}") } catch (_: Exception) { Nav.say("Couldn't save it") } }
                        close()
                    }, null, 0.985f).padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ItemArt(p, Modifier.size(48.dp), RoundedCornerShape(10.dp), 150); Spacer(Modifier.width(14.dp))
                        Column { Txt(p.title, 15.sp, C.text, FontWeight.Medium, maxLines = 1); Txt(p.sub, 12.sp, C.sub) }
                    }
                }
            }
        }
      }
    }
}

@Composable
fun NewPlaylistSheet(kind: Int) {
    val scope = rememberCoroutineScope()
    var smart by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    val shown = remember { androidx.compose.animation.core.MutableTransitionState(false).apply { targetState = true } }
    fun close() { scope.launch { shown.targetState = false; kotlinx.coroutines.delay(220); Nav.newPl = null } }
    val scrim by androidx.compose.animation.core.animateFloatAsState(if (shown.targetState) 0.6f else 0f, androidx.compose.animation.core.tween(220), label = "nps")
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = scrim)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() }, contentAlignment = Alignment.BottomCenter) {
        androidx.compose.animation.AnimatedVisibility(shown, enter = androidx.compose.animation.slideInVertically(androidx.compose.animation.core.spring(0.8f, 380f)) { it } + androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(200)) { it } + androidx.compose.animation.fadeOut()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).background(Color(0xFF121215)).border(1.dp, C.line, RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}.imePadding().navigationBarsPadding().padding(22.dp)) {
                Mono(if (kind == 1) "NEW VIDEO PLAYLIST" else "NEW PLAYLIST", C.red)
                Spacer(Modifier.height(6.dp)); Dot(if (smart) "Smart playlist" else "Name it", 26.sp)
                if (kind == 0) { Spacer(Modifier.height(12.dp)); Row(Modifier.fillMaxWidth().clip(CircleShape).background(C.card2).padding(4.dp)) {
                    for ((s, label) in listOf(false to "Regular", true to "Smart")) {
                        val bg by androidx.compose.animation.animateColorAsState(if (smart == s) C.white else Color.Transparent, label = "seg")
                        Box(Modifier.weight(1f).clip(CircleShape).background(bg).press({ smart = s }, null, 0.96f).padding(vertical = 10.dp), contentAlignment = Alignment.Center) { Txt(label, 14.sp, if (smart == s) Color.Black else C.sub, FontWeight.SemiBold) }
                    }
                }
                if (smart) { Spacer(Modifier.height(10.dp)); Txt("Fills itself from rules you pick: genres, artists, years, how often you play them.", 13.sp, C.sub, lineHeight = 18.sp) } }
                if (!smart) { Spacer(Modifier.height(14.dp)); Field(name, { name = it }, "playlist name") }
                Spacer(Modifier.height(16.dp))
                Box(Modifier.fillMaxWidth().clip(CircleShape).background(if (smart || name.isNotBlank()) C.white else C.card2).press({
                    if (smart) { close(); Nav.push(RSmartEdit("")); return@press }
                    if (name.isBlank()) return@press
                    scope.launch { val id = if (kind == 1) Api.createYtPlaylist(name.trim()) else Api.createPlaylist(name.trim()); Api.forget(); Nav.say(if (id != null) "Created ${name.trim()}" else "Couldn't create it"); close() }
                }, null, 0.97f).padding(vertical = 15.dp), contentAlignment = Alignment.Center) { Txt(if (smart) "Set up rules" else "Create playlist", 15.sp, if (smart || name.isNotBlank()) Color.Black else C.sub, FontWeight.SemiBold) }
            }
        }
    }
}

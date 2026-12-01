package adi.yt

import kotlinx.coroutines.async
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class YtActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Playback.ensure(this)
        // covers saved before the server stopped stamping its logo on them: drop them once
        getSharedPreferences("adiyt", MODE_PRIVATE).let { sp -> if (sp.getInt("covers_v", 0) < 2) { try { coil.Coil.imageLoader(this).let { l -> l.memoryCache?.clear(); l.diskCache?.clear() } } catch (_: Exception) {}; sp.edit().putInt("covers_v", 2).apply() } }
        ReleaseWatch.start(this)
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 5)
        getSharedPreferences("adiyt", MODE_PRIVATE).getString("mode", null)?.let { Nav.mode = if (it == "Video") Mode.Video else Mode.Music }
        Nav.signedIn = Api.token.isNotEmpty()
        if (Nav.signedIn) { val ac = applicationContext; Api.ndReady = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).async { Api.syncNd(ac) } }
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { Api.checkUpdate() }
        setContent { Root() }
        handle(intent)
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }
    private fun handle(i: Intent?) {
        if (i?.getStringExtra("open") == "requests") { Nav.push(RRequests); return }
        val u = i?.data ?: return
        val v = u.getQueryParameter("v") ?: u.fragment?.substringAfter("v=", "")?.substringBefore("&")
        if (!v.isNullOrEmpty()) Connect.loadAndPlay("video", v, 0)
    }
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Nav.stack.lastOrNull() is RWatch && Playback.current?.kind == K.VIDEO && Playback.playing && !Nav.np) enterPip()
    }
    fun enterPip() { try { if (Build.VERSION.SDK_INT >= 26) enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build()) } catch (_: Exception) {} }
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig); Nav.pip = isInPictureInPictureMode
    }
    override fun onStart() { super.onStart(); Connect.watch(true) }
    override fun onStop() { super.onStop(); Connect.watch(false) }
    override fun onPause() { super.onPause(); getSharedPreferences("adiyt", MODE_PRIVATE).edit().putString("mode", Nav.mode.name).apply() }

    fun landscape(on: Boolean) {
        requestedOrientation = if (on) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (on) { c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; c.hide(WindowInsetsCompat.Type.systemBars()) } else c.show(WindowInsetsCompat.Type.systemBars())
    }
}

@Composable
fun Root() {
    Box(Modifier.fillMaxSize().background(C.bg)) {
        if (!Nav.signedIn) LoginScreen { Nav.signedIn = true } else Shell()
    }
}

@Composable
fun Shell() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { Api.probe(); Connect.hello(); Covers.loadMeta() }
    val inWatch = Nav.stack.lastOrNull() is RWatch
    BackHandler(Nav.devices && Nav.menu == null) { Nav.devices = false }
    BackHandler(Nav.np && !Nav.devices && Nav.menu == null) { Nav.np = false }
    BackHandler(Nav.info != null && Nav.menu == null) { Nav.info = null }
    BackHandler(Nav.fullscreen && !Nav.np) { Nav.fullscreen = false; (ctx as? YtActivity)?.landscape(false) }
    BackHandler(!Nav.np && !Nav.fullscreen && Nav.stack.isNotEmpty()) { Nav.pop() }
    BackHandler(!Nav.np && Nav.stack.isEmpty() && Nav.tab != "home") { Nav.tab = "home" }
    BackHandler(Nav.menu != null || Nav.picker != null) { if (Nav.picker != null) Nav.picker = null else Nav.menu = null }
    LaunchedEffect(Nav.fullscreen) { (ctx as? YtActivity)?.landscape(Nav.fullscreen) }

    Box(Modifier.fillMaxSize()) {
        val top = Nav.stack.lastOrNull()
        if (!Nav.pip) Ambient()
        Screens()

        // one dock: other devices' playback, this phone's player, and the tabs, together
        if (!Nav.fullscreen && !inWatch && !Nav.pip) Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 12.dp, end = 12.dp, bottom = 3.dp)) {
            OthersStrip()
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Brush.verticalGradient(listOf(Color(0xFF1A1A1F), Color(0xFF0E0E11)))).border(1.dp, Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x0FFFFFFF))), RoundedCornerShape(28.dp)).animateContentSize(spring(0.85f, 400f))) {
                ParkedBar()
                MiniPlayer()
                TabBar()
            }
        }
        AnimatedVisibility(Nav.np, enter = slideInVertically(tween(320)) { it } + fadeIn(tween(200)), exit = slideOutVertically(tween(260)) { it } + fadeOut(tween(200))) { NowPlaying() }
        AnimatedVisibility(Nav.info != null, enter = slideInVertically(tween(280)) { it } + fadeIn(), exit = slideOutVertically(tween(220)) { it } + fadeOut()) { Nav.info?.let { SongInfoSheet(it) } }
        AnimatedVisibility(Nav.devices, enter = slideInVertically(tween(280)) { it } + fadeIn(), exit = slideOutVertically(tween(220)) { it } + fadeOut()) { DevicesSheet() }
        val pickCtx = androidx.compose.ui.platform.LocalContext.current; val pickScope = rememberCoroutineScope()
        val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri -> val pl = Nav.coverFor; Nav.coverFor = null; if (pl != null && uri != null) pickScope.launch { Covers.setCover(pickCtx, pl, uri) } }
        androidx.compose.runtime.LaunchedEffect(Nav.coverFor) { if (Nav.coverFor != null) picker.launch("image/*") }
        Nav.menu?.let { ItemMenu(it) }
        Nav.picker?.let { PlaylistPicker(it) }
        Nav.newPl?.let { NewPlaylistSheet(it) }
        Toasts()
    }
}

@Composable
fun Toasts() {
    val msg = Nav.toast.ifEmpty { Playback.note }
    LaunchedEffect(msg) { if (msg.isNotEmpty()) { delay(2600); Nav.toast = ""; Playback.note = "" } }
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 150.dp), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(msg.isNotEmpty(), enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
            Box(Modifier.clip(RoundedCornerShape(50)).background(C.white).padding(horizontal = 18.dp, vertical = 10.dp)) { Txt(msg, 13.sp, Color.Black, FontWeight.Medium) }
        }
    }
}

private data class Scr(val route: Route?, val tab: String, val depth: Int, val mode: Mode)

@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
fun Screens() {
    val s = Scr(Nav.stack.lastOrNull(), Nav.tab, Nav.stack.size, Nav.mode)
    AnimatedContent(s, Modifier.fillMaxSize(), transitionSpec = {
        val push = targetState.depth > initialState.depth; val pop = targetState.depth < initialState.depth
        when {
            push -> (slideInHorizontally(tween(380, easing = FastOutSlowInEasing)) { it / 4 } + fadeIn(tween(320))) togetherWith (slideOutHorizontally(tween(320, easing = FastOutSlowInEasing)) { -it / 8 } + fadeOut(tween(220)))
            pop -> (slideInHorizontally(tween(360, easing = FastOutSlowInEasing)) { -it / 8 } + fadeIn(tween(320))) togetherWith (slideOutHorizontally(tween(320, easing = FastOutSlowInEasing)) { it / 4 } + fadeOut(tween(220)))
            targetState.mode != initialState.mode -> (fadeIn(tween(260, easing = LinearOutSlowInEasing))) togetherWith (fadeOut(tween(200, easing = LinearEasing)))
            else -> { val order = listOf("home", "explore", "subs", "shorts", "library", "search"); val dir = if (order.indexOf(targetState.tab) >= order.indexOf(initialState.tab)) 1 else -1
                (fadeIn(tween(300)) + slideInHorizontally(tween(340, easing = FastOutSlowInEasing)) { dir * it / 10 }) togetherWith (fadeOut(tween(160)) + slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { -dir * it / 14 }) }
        }
    }, label = "screens") { sc -> if (sc.route != null) RouteScreen(sc.route) else TabContent(sc.tab) }
}

@Composable
fun TabContent(tab: String) {
    LaunchedEffect(Nav.topTick) { if (Nav.topTick > 0) Nav.allLists().forEach { try { it.animateScrollToItem(0) } catch (_: Exception) {} } }
    val music = Nav.mode == Mode.Music
    val t = if (tab in Prefs.hiddenTabs) "home" else tab
    if (music) when (t) { "explore" -> MusicExplore(); "library" -> MusicLibrary(); "search" -> SearchScreen(); else -> MusicHome() }
    else when (t) { "subs" -> SubsScreen(); "shorts" -> ShortsScreen(); "library" -> VideoLibrary(); "search" -> SearchScreen(); else -> VideoHome() }
}

@Composable
fun TabBar() {
    val music = Nav.mode == Mode.Music
    val tabs = (if (music) listOf(Triple("home", "home", "For you"), Triple("explore", "explore", "Explore"), Triple("library", "library", "Library"), Triple("search", "search", "Search"))
        else listOf(Triple("home", "home", "For you"), Triple("subs", "film", "Subs"), Triple("shorts", "bolt", "Shorts"), Triple("library", "library", "Library"), Triple("search", "search", "Search"))).filter { it.first !in Prefs.hiddenTabs && !(it.first == "shorts" && Prefs.hideShorts) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        for ((id, ic, name) in tabs) {
            val on = Nav.tab == id
            val bg by animateColorAsState(if (on) C.red.copy(alpha = 0.2f) else Color.Transparent, tween(260), label = "tb")
            val pw by animateFloatAsState(if (on) 1f else 0.55f, spring(0.75f, 420f), label = "tbw")
            val tint by animateColorAsState(if (on) C.red else Color(0xFF8E8E96), tween(200), label = "tbc")
            Column(Modifier.weight(1f).press({ if (Nav.tab == id && Nav.stack.isEmpty() && !Nav.np) Nav.topTick++ else { Nav.tab = id; Nav.stack.clear(); Nav.np = false } }, null, 0.92f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(32.dp).fillMaxWidth(0.62f).clip(CircleShape).background(Color.Transparent), contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxWidth(pw).fillMaxSize().clip(CircleShape).background(bg))
                    val bounce by animateFloatAsState(if (on) 1.14f else 1f, spring(0.35f, 520f), label = "tbs")
                    Box(Modifier.graphicsLayer { scaleX = bounce; scaleY = bounce; translationY = if (on) -1.5f else 0f }) { Ic(ic, 23.dp, tint, fill = false) }
                }
                Spacer(Modifier.height(3.dp))
                Txt(name, 11.sp, tint, if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

@Composable
fun OthersStrip() {
    if (Connect.clock < 0) return
    val mine = Playback.current?.title
    val o = visibleDevices(Connect.devices).filter { !it.me && it.online && it.st?.playing == true && it.st.title.isNotEmpty() && it.st.title != mine && it.id != Connect.remote?.id }
    AnimatedVisibility(o.isNotEmpty(), enter = androidx.compose.animation.expandVertically() + fadeIn(), exit = androidx.compose.animation.shrinkVertically() + fadeOut()) {
        Column(Modifier.padding(bottom = 6.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
            for (d in o.take(2)) {
                val s = d.st ?: continue
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0xF2151518)).border(1.dp, C.line, RoundedCornerShape(22.dp)).press({ Nav.devices = true }, null, 0.985f).padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ic(if (d.kind == "tv") "tv" else if (d.kind == "phone") "phone" else "laptop", 15.dp, C.red); Spacer(Modifier.width(10.dp))
                    Txt("${d.name} · ${s.title}", 12.sp, C.text, FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f))
                    IconBtn(if (s.playing) "pause" else "play", { Connect.ctl(d, "toggle") }, 18.dp, C.white, 40.dp)
                    IconBtn("next", { Connect.ctl(d, "next") }, 16.dp, C.white, 40.dp)
                }
            }
        }
    }
}

@Composable
fun MiniPlayer() {
    val it = Playback.current; val r = Connect.remote
    val rs = r?.st
    if (Connect.clock < 0) return
    val title = if (r != null && rs != null) rs.title else it?.title
    val sub = if (r != null && rs != null) rs.author else it?.sub
    val img = if (r != null && rs != null) rs.img else it?.img
    val playing = if (r != null && rs != null) rs.playing else Playback.playing
    AnimatedVisibility(!title.isNullOrEmpty(), enter = slideInVertically(spring(0.8f, 300f)) { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
    val title = title ?: ""
    val vid = r == null && it?.kind == K.VIDEO
    Box(Modifier.fillMaxWidth().pointerInput(Unit) { var hx = 0f; detectHorizontalDragGestures(onDragStart = { hx = 0f }, onDragEnd = { if (hx < -90f) { Connect.next() } else if (hx > 90f) { Connect.prev() } }, onHorizontalDrag = { _, d -> hx += d }) }.press({ if (vid) Nav.push(RWatch(it!!)) else Nav.np = true }, null, 0.985f)) {
        Row(Modifier.padding(start = 8.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (vid) {
                Box(Modifier.width(82.dp).height(46.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
                    LaunchedEffect(Unit) { val p = Playback.player; p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, false).build() }
                    androidx.compose.ui.viewinterop.AndroidView(factory = { c -> androidx.media3.ui.PlayerView(c).apply { useController = false; resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM; setShowBuffering(androidx.media3.ui.PlayerView.SHOW_BUFFERING_NEVER); player = Playback.player
                        setShutterBackgroundColor(android.graphics.Color.BLACK) } }, update = { v -> v.player = Playback.player }, onRelease = { v -> v.player = null }, modifier = Modifier.fillMaxSize())
                }
            } else Art(img ?: "", Modifier.size(46.dp), RoundedCornerShape(14.dp), 150)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Txt(title, 14.sp, C.text, FontWeight.Medium, maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (r != null) { Ic(if (r.kind == "tv") "tv" else if (r.kind == "phone") "phone" else "laptop", 12.dp, C.red); Spacer(Modifier.width(5.dp)) }
                    Txt(if (r != null) r.name else sub ?: "", 12.sp, C.sub, maxLines = 1)
                }
            }
            if (r != null) Row(Modifier.clip(CircleShape).background(Color(0x33FFFFFF)).press({ Connect.pull(r) }).padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) { Ic("phone", 14.dp, C.text); Spacer(Modifier.width(5.dp)); Txt("This phone", 11.sp, C.text, FontWeight.Medium, maxLines = 1) }
            IconBtn("prev", { Connect.prev() }, 20.dp, C.white)
            IconBtn(if (playing) "pause" else "play", { Connect.toggle() }, 24.dp, C.white)
            IconBtn("next", { Connect.next() }, 20.dp, C.white)
            if (vid) IconBtn("close", { Playback.closeCurrent(); Nav.say("Closed") }, 18.dp, C.sub)
        }
        val frac = if (r != null && rs != null) (if (rs.dur > 0) rs.pos().toFloat() / (rs.dur * 1000) else 0f) else if (Playback.durMs > 0) Playback.posMs.toFloat() / Playback.durMs else 0f
        Box(Modifier.align(Alignment.BottomStart).padding(horizontal = 22.dp).fillMaxWidth().height(2.dp)) {
            Box(Modifier.fillMaxSize().background(Color(0x22FFFFFF)))
            Box(Modifier.fillMaxWidth(frac.coerceIn(0f, 1f)).fillMaxSize().background(C.red))
        }
    }
    }
}

@Composable
fun LoginScreen(done: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val sp = remember { ctx.getSharedPreferences("adiyt", android.content.Context.MODE_PRIVATE) }
    // "in" = sign in, "ask" = request access, "wait" = waiting for the owner to approve
    var step by remember { mutableStateOf(if ((sp.getString("pend_u", "") ?: "").isNotEmpty()) "wait" else "in") }
    var name by remember { mutableStateOf(sp.getString("pend_u", "") ?: "") }; var pass by remember { mutableStateOf("") }
    var real by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    fun pend(u: String, p: String) = sp.edit().putString("pend_u", u).putString("pend_p", p).apply()
    fun finish() { pend("", ""); Api.save(ctx); done() }
    if (step == "wait") LaunchedEffect(Unit) {
        val u = sp.getString("pend_u", "") ?: ""; val p = sp.getString("pend_p", "") ?: ""
        while (true) {
            when (Api.regStatus(u)) {
                "approved" -> { if (Api.signIn(u, p) == null) { finish(); return@LaunchedEffect } }
                "declined", "none" -> { pend("", ""); err = "Your request was not approved."; step = "in"; return@LaunchedEffect }
            }
            kotlinx.coroutines.delay(6000)
        }
    }
    androidx.compose.animation.AnimatedContent(step, transitionSpec = { (fadeIn(androidx.compose.animation.core.tween(260)) togetherWith fadeOut(androidx.compose.animation.core.tween(180))) }, label = "login") { st ->
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(28.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
        Spacer(Modifier.height(40.dp))
        Mono("ADI@YT", C.sub)
        Spacer(Modifier.height(6.dp))
        when (st) {
            "wait" -> {
                Dot("Waiting for approval", 40.sp)
                Spacer(Modifier.height(10.dp))
                Txt("Your request reached the owner. Keep this screen open or come back later. You'll go straight in once it's approved.", 14.sp, C.sub)
                Spacer(Modifier.height(30.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val pa by androidx.compose.animation.core.rememberInfiniteTransition(label = "w").animateFloat(0.3f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900), androidx.compose.animation.core.RepeatMode.Reverse), label = "wa")
                    Box(Modifier.size(9.dp).graphicsLayer { alpha = pa; scaleX = 0.6f + pa * 0.5f; scaleY = 0.6f + pa * 0.5f }.clip(CircleShape).background(C.red))
                    Spacer(Modifier.width(12.dp)); Mono("@" + (sp.getString("pend_u", "") ?: ""), C.sub)
                }
                Spacer(Modifier.height(30.dp))
                Box(Modifier.fillMaxWidth().clip(CircleShape).background(C.card2).press({ pend("", ""); name = ""; step = "in" }).padding(vertical = 16.dp), contentAlignment = Alignment.Center) { Txt("Use another account", 15.sp, C.text, FontWeight.Medium) }
            }
            "ask" -> {
                Dot("Request access", 40.sp)
                Spacer(Modifier.height(10.dp))
                Txt("Pick a username and password. The owner approves new people before they can listen or watch.", 14.sp, C.sub)
                Spacer(Modifier.height(26.dp))
                Field(real, { real = it }, "your name")
                Spacer(Modifier.height(12.dp))
                Field(name, { name = it.lowercase().filter { c -> c.isLetterOrDigit() || c in "._-" }.take(30) }, "username")
                Spacer(Modifier.height(12.dp))
                Field(pass, { pass = it }, "password (6+ characters)", password = true)
                Spacer(Modifier.height(12.dp))
                Field(note, { note = it.take(200) }, "note for the owner (optional)")
                Spacer(Modifier.height(18.dp))
                if (err.isNotEmpty()) { Txt(err, 13.sp, C.red); Spacer(Modifier.height(10.dp)) }
                val ok = name.length >= 2 && pass.length >= 6 && real.isNotBlank()
                Box(Modifier.fillMaxWidth().clip(CircleShape).background(if (ok) C.white else C.card2).press({
                    if (!ok || busy) return@press
                    busy = true; err = ""
                    scope.launch {
                        val e = Api.register(name.trim(), pass, real.trim(), note.trim())
                        busy = false
                        if (e == null) { pend(name.trim(), pass); step = "wait" } else err = e
                    }
                }).padding(vertical = 16.dp), contentAlignment = Alignment.Center) { Txt(if (busy) "Sending…" else "Send request", 16.sp, if (ok) Color.Black else C.sub, FontWeight.SemiBold) }
                Spacer(Modifier.height(16.dp))
                Box(Modifier.fillMaxWidth().press({ err = ""; step = "in" }).padding(vertical = 10.dp), contentAlignment = Alignment.Center) { Txt("I already have an account", 14.sp, C.sub) }
            }
            else -> {
                Dot("Who's watching?", 40.sp)
                Spacer(Modifier.height(10.dp))
                Txt("Sign in to your profile. Your likes, history and subscriptions follow it on every device.", 14.sp, C.sub)
                Spacer(Modifier.height(30.dp))
                Field(name, { name = it }, "username")
                Spacer(Modifier.height(12.dp))
                Field(pass, { pass = it }, "password", password = true)
                Spacer(Modifier.height(18.dp))
                if (err.isNotEmpty()) { Txt(err, 13.sp, C.red); Spacer(Modifier.height(10.dp)) }
                Box(Modifier.fillMaxWidth().clip(CircleShape).background(if (name.length >= 2) C.white else C.card2).press({
                    if (name.length < 2 || busy) return@press
                    busy = true; err = ""
                    scope.launch {
                        Api.probe()
                        val e = Api.signIn(name.trim().lowercase(), pass)
                        busy = false
                        when (e) { null -> finish(); Api.PENDING -> { pend(name.trim().lowercase(), pass); step = "wait" }; else -> err = e }
                    }
                }).padding(vertical = 16.dp), contentAlignment = Alignment.Center) { Txt(if (busy) "Signing in…" else "Continue", 16.sp, if (name.length >= 2) Color.Black else C.sub, FontWeight.SemiBold) }
                Spacer(Modifier.height(16.dp))
                Box(Modifier.fillMaxWidth().press({ err = ""; pass = ""; step = "ask" }).padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                    Row { Txt("New here? ", 14.sp, C.sub); Txt("Request access", 14.sp, C.text, FontWeight.SemiBold) }
                }
            }
        }
        Spacer(Modifier.height(40.dp))
    }
    }
}

@Composable
fun Field(v: String, on: (String) -> Unit, hint: String, password: Boolean = false, modifier: Modifier = Modifier) {
    val fm = androidx.compose.ui.platform.LocalFocusManager.current
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card2).padding(start = 16.dp, end = if (v.isNotEmpty() && !password) 4.dp else 16.dp, top = if (password) 15.dp else 6.dp, bottom = if (password) 15.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).padding(vertical = if (password) 0.dp else 9.dp)) {
            if (v.isEmpty()) Txt(hint, 15.sp, C.dim)
            BasicTextField(v, on, singleLine = true, textStyle = TextStyle(color = C.text, fontSize = 15.sp), cursorBrush = SolidColor(C.red),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = if (password) androidx.compose.ui.text.input.ImeAction.Done else androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { fm.clearFocus() }, onDone = { fm.clearFocus() }),
                visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None, modifier = Modifier.fillMaxWidth())
        }
        if (v.isNotEmpty() && !password) IconBtn("close", { on("") }, 16.dp, C.sub, 38.dp)
    }
}

/** the other kind (music or video) waiting paused behind what plays now */
@Composable
fun ParkedBar() {
    val p = Playback.parked
    AnimatedVisibility(p != null && Connect.remote == null, enter = androidx.compose.animation.expandVertically() + fadeIn(), exit = androidx.compose.animation.shrinkVertically() + fadeOut()) {
        val it = p?.queue?.getOrNull(p.index)
        if (it != null) Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 6.dp).press({ Playback.resumeParked() }, null, 0.985f), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) { Art(it.img, Modifier.fillMaxSize(), RoundedCornerShape(10.dp), 100) }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) { Mono(if (it.kind == K.VIDEO) "VIDEO PAUSED" else "MUSIC PAUSED", C.dim, 9.sp); Txt(it.title, 12.sp, C.sub, maxLines = 1) }
            IconBtn("play", { Playback.resumeParked() }, 18.dp, C.white, 40.dp)
            IconBtn("close", { Playback.dropParked() }, 16.dp, C.dim, 40.dp)
        }
    }
}

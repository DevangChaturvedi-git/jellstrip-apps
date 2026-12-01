package adi.yt

import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.layout.onSizeChanged
import android.graphics.Typeface
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult

object C {
    val bg = Color(0xFF000000); val card = Color(0xFF111114); val card2 = Color(0xFF1A1A1F); val line = Color(0xFF26262B)
    val text = Color(0xFFF5F5F7); val sub = Color(0xFF8E8E93); val dim = Color(0xFF55555B)
    val red: Color get() = Color(if (Nav.mode == Mode.Music) Prefs.musicColor else Prefs.videoColor)
    val video: Color get() = Color(Prefs.videoColor)
    val white = Color.White
}

object Fonts {
    private fun load(vararg names: String): Typeface? {
        for (d in listOf("/system/fonts/", "/product/fonts/", "/system_ext/fonts/")) for (n in names) {
            val f = java.io.File(d + n); if (f.exists()) try { return Typeface.createFromFile(f) } catch (_: Exception) {}
        }
        return null
    }
    val dot: FontFamily by lazy { load("NDot57Caps.otf", "NDot55Caps.otf")?.let { FontFamily(androidx.compose.ui.text.font.Typeface(it)) } ?: FontFamily.Default }
    val lyric: FontFamily by lazy { load("GoogleSansText-Bold.ttf", "GoogleSans-Bold.ttf", "GoogleSansFlex-Regular.ttf", "NType82-Regular.otf")?.let { FontFamily(androidx.compose.ui.text.font.Typeface(it)) } ?: FontFamily(androidx.compose.ui.text.font.Typeface(android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD))) }
    val mono: FontFamily by lazy { load("LetteraMonoLL-Regular.otf", "LetteraMono-Regular.otf")?.let { FontFamily(androidx.compose.ui.text.font.Typeface(it)) } ?: FontFamily.Monospace }
}

@Composable
fun Txt(s: String, size: TextUnit = 15.sp, color: Color = C.text, weight: FontWeight = FontWeight.Normal, font: FontFamily? = null, modifier: Modifier = Modifier,
        maxLines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Start, lineHeight: TextUnit = TextUnit.Unspecified, spacing: TextUnit = TextUnit.Unspecified, glow: Color? = null) {
    BasicText(s, modifier, TextStyle(color = color, fontSize = size, fontWeight = weight, fontFamily = font, textAlign = align, lineHeight = lineHeight, letterSpacing = spacing, shadow = glow?.let { androidx.compose.ui.graphics.Shadow(it.copy(alpha = 0.95f), Offset.Zero, 28f) }),
        maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}
/** the dotted display type for big titles */
@Composable fun Dot(s: String, size: TextUnit = 28.sp, color: Color = C.text, modifier: Modifier = Modifier, maxLines: Int = 2) = Txt(s, size, color, FontWeight.Normal, Fonts.dot, modifier, maxLines)
/** small mono labels */
@Composable fun Mono(s: String, color: Color = C.sub, size: TextUnit = 11.sp, modifier: Modifier = Modifier, maxLines: Int = 1) = Txt(s, size, color, FontWeight.Normal, Fonts.mono, modifier, maxLines, spacing = 0.6.sp)

// ---------- icons ----------
private val PATHS = mapOf(
    "home" to "M3 11l9-8 9 8M5 10v10h5v-6h4v6h5V10", "search" to "M11 4a7 7 0 1 0 0 14a7 7 0 1 0 0-14zM21 21l-4.3-4.3",
    "library" to "M5 3v18M10 3v18M15 5l5 15", "explore" to "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM15.5 8.5l-2 5-5 2 2-5z",
    "play" to "M7 4v16l13-8z", "pause" to "M6 4h4v16H6zM14 4h4v16h-4z", "next" to "M5 4l11 8L5 20zM18 4h2v16h-2z", "prev" to "M19 4L8 12l11 8zM4 4h2v16H4z",
    "shuffle" to "M16 3h5v5M4 20L21 3M21 16v5h-5M15 15l6 6M4 4l5 5", "repeat" to "M17 2l4 4-4 4M3 11V9a3 3 0 0 1 3-3h15M7 22l-4-4 4-4M21 13v2a3 3 0 0 1-3 3H3",
    "heart" to "M12 21s-8-5.5-8-11a4.5 4.5 0 0 1 8-2.8A4.5 4.5 0 0 1 20 10c0 5.5-8 11-8 11z", "queue" to "M4 6h14M4 12h14M4 18h9M19 15v6M16 18h6",
    "lyrics" to "M4 5h11a3 3 0 0 1 3 3v5a3 3 0 0 1-3 3H9l-4 3v-3.2A3 3 0 0 1 4 13z", "tv" to "M3 5h18v12H3zM8 21h8M12 17v4",
    "phone" to "M7 3h10a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1zM11 18h2", "laptop" to "M4 5h16v11H4zM2 19h20",
    "cast" to "M3 7V5h18v14h-7M3 11a8 8 0 0 1 8 8M3 15a4 4 0 0 1 4 4M3 19h.01", "back" to "M15 5l-7 7 7 7", "down" to "M6 9l6 6 6-6", "right" to "M9 5l7 7-7 7",
    "info" to "M12 3a9 9 0 1 0 0.01 0zM12 11v6M12 7.5v.5", "more" to "M5 12a1.4 1.4 0 1 0 2.8 0a1.4 1.4 0 1 0-2.8 0M10.6 12a1.4 1.4 0 1 0 2.8 0a1.4 1.4 0 1 0-2.8 0M16.2 12a1.4 1.4 0 1 0 2.8 0a1.4 1.4 0 1 0-2.8 0",
    "plus" to "M12 5v14M5 12h14", "refresh" to "M20 12a8 8 0 1 1-2.34-5.66M20 4v5h-5", "check" to "M5 12l5 5 9-10", "close" to "M6 6l12 12M18 6L6 18", "download" to "M12 4v12M7 11l5 5 5-5M5 20h14",
    "share" to "M12 15V3M7 8l5-5 5 5M5 13v6a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-6", "clock" to "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM12 7v5l3 2",
    "like" to "M7 11v10H3V11zM7 11l4-8a2 2 0 0 1 2 2v4h6a2 2 0 0 1 2 2l-1.5 7a2 2 0 0 1-2 1.5H7", "film" to "M3 5h18v14H3zM10 9v6l5-3z",
    "note" to "M9 18V5l12-2v13M9 18a3 3 0 1 1-6 0a3 3 0 0 1 6 0zM21 16a3 3 0 1 1-6 0a3 3 0 0 1 6 0z", "bolt" to "M13 2L4 14h7l-1 8 9-12h-7z",
    "user" to "M12 4a4 4 0 1 0 0 8a4 4 0 1 0 0-8zM4 21a8 8 0 0 1 16 0", "full" to "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5", "moon" to "M20 14A8 8 0 1 1 10 4a6.5 6.5 0 0 0 10 10z",
    "volume" to "M4 9v6h4l5 4V5L8 9zM17 8a5 5 0 0 1 0 8", "bookmark" to "M6 3h12v18l-6-4-6 4z", "bell" to "M6 9a6 6 0 0 1 12 0c0 6 2 7 2 7H4s2-1 2-7M10 20a2 2 0 0 0 4 0", "bellx" to "M6 9a6 6 0 0 1 12 0c0 6 2 7 2 7H4s2-1 2-7M10 20a2 2 0 0 0 4 0M3 3l18 18", "edit" to "M4 20h4L19 9l-4-4L4 16zM13 7l4 4", "grip" to "M9 6h.01M15 6h.01M9 12h.01M15 12h.01M9 18h.01M15 18h.01", "radio" to "M12 12m-2 0a2 2 0 1 0 4 0a2 2 0 1 0-4 0M7.8 7.8a6 6 0 0 0 0 8.4M16.2 7.8a6 6 0 0 1 0 8.4M4.9 4.9a10 10 0 0 0 0 14.2M19.1 4.9a10 10 0 0 1 0 14.2", "sliders" to "M4 7h9M17 7h3M4 17h3M11 17h9M15 4v6M9 14v6", "cc" to "M3 5h18v14H3zM8 11h3M8 15h3M14 11h3M14 15h3",
    "trash" to "M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3", "list" to "M8 6h13M8 12h13M8 18h13M3 6h.01M3 12h.01M3 18h.01", "disc" to "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM12 10a2 2 0 1 0 0 4a2 2 0 1 0 0-4z",
    "mic" to "M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3zM5 11a7 7 0 0 0 14 0M12 18v3", "radio" to "M4 9h16v11H4zM8 9l9-5M8 15h.01M13 14h4M13 17h4",
    "star" to "M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1L3.2 9.5l6.1-.9z", "connect" to "M12 11a1 1 0 1 0 0 2a1 1 0 1 0 0-2zM8.5 8.5a5 5 0 0 0 0 7M15.5 8.5a5 5 0 0 1 0 7M5.5 5.5a9 9 0 0 0 0 13M18.5 5.5a9 9 0 0 1 0 13", "up" to "M6 15l6-6 6 6", "speed" to "M12 4a9 9 0 0 0-9 9h18a9 9 0 0 0-9-9zM12 13l4-5"
)
private val PATHS2 = mapOf(
    "play" to "M8 5.5v13l11-6.5z",
    "cc" to "M6 5h12a3 3 0 0 1 3 3v8a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V8a3 3 0 0 1 3-3zM10 10.5a2 2 0 1 0 0 3M16.5 10.5a2 2 0 1 0 0 3",
    "gear" to "M9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0M19.4 15a1.6 1.6 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.6 1.6 0 0 0-1.8-.3 1.6 1.6 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.6 1.6 0 0 0-1-1.5 1.6 1.6 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.6 1.6 0 0 0 .3-1.8 1.6 1.6 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.6 1.6 0 0 0 1.5-1 1.6 1.6 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.6 1.6 0 0 0 1.8.3H9a1.6 1.6 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.6 1.6 0 0 0 1 1.5 1.6 1.6 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.6 1.6 0 0 0-.3 1.8V9a1.6 1.6 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.6 1.6 0 0 0-1.5 1z",
    "back10" to "M4 4v5h5M4.5 9A8.5 8.5 0 1 1 3.5 13",
    "fwd10" to "M20 4v5h-5M19.5 9A8.5 8.5 0 1 0 20.5 13",
    "pause" to "M7 5h2a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zM15 5h2a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1h-2a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z",
    "next" to "M6 5.5v13l9-6.5zM16.5 5h1.5a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1h-1.5a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z",
    "prev" to "M18 5.5v13l-9-6.5zM6 5h1.5a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z",
    "shuffle" to "M16 4h4v4M4 20l16-16M20 16v4h-4M15 15l5 5M4 4l5 5",
    "repeat" to "M17 2l4 4-4 4M3 11v-1a4 4 0 0 1 4-4h14M7 22l-4-4 4-4M21 13v1a4 4 0 0 1-4 4H3",
    "full" to "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5",
    "lyrics" to "M4 5h11a3 3 0 0 1 3 3v5a3 3 0 0 1-3 3H9l-4 3v-3.2A3 3 0 0 1 4 13zM8 9.5h6M8 12.5h4",
    "queue" to "M4 6h12M4 11h12M4 16h7M16 14v7l5-3.5z",
    "heart" to "M12 20s-7-4.5-7-10a4 4 0 0 1 7-2.6A4 4 0 0 1 19 10c0 5.5-7 10-7 10z",
    "pip" to "M3 6.5A2.5 2.5 0 0 1 5.5 4h13A2.5 2.5 0 0 1 21 6.5v11a2.5 2.5 0 0 1-2.5 2.5h-13A2.5 2.5 0 0 1 3 17.5zM12 11h7v6h-7z",
    "audio" to "M4 15v-3a8 8 0 0 1 16 0v3M4 15h3v5H5a1 1 0 0 1-1-1zM20 15h-3v5h2a1 1 0 0 0 1-1z",
    "loop" to "M17 2l4 4-4 4M3 11v-1a4 4 0 0 1 4-4h14M7 22l-4-4 4-4M21 13v1a4 4 0 0 1-4 4H3",
    "shield" to "M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z"
)
private val FILLED = setOf("play", "pause", "next", "prev", "more")
private val parsed = HashMap<String, androidx.compose.ui.graphics.Path>()

@Composable
fun Ic(name: String, size: Dp = 22.dp, tint: Color = C.text, fill: Boolean = false, stroke: Float = 2f) {
    val d = PATHS2[name] ?: PATHS[name] ?: return
    val path = parsed.getOrPut(name) { PathParser().parsePathString(d).toPath() }
    Canvas(Modifier.size(size)) {
        scale(this.size.width / 24f, Offset.Zero) {
            if (name in FILLED || fill) drawPath(path, tint, style = Fill)
            if (name !in FILLED) drawPath(path, tint, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

// ---------- entrance: things rise and fade in the first time they show ----------
fun Modifier.rise(delayMs: Int = 0, dy: Float = 28f): Modifier = composed {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(delayMs.toLong()); a.animateTo(1f, tween(460, easing = FastOutSlowInEasing)) }
    this.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * dy * density }
}

// ---------- touch ----------
fun Modifier.press(onClick: () -> Unit, onLong: (() -> Unit)? = null, depth: Float = 0.96f): Modifier = composed {
    var down by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (down) depth else 1f, spring(dampingRatio = 0.6f, stiffness = 900f), label = "press")
    // the newest lambdas, never the ones from the first composition (a tab or row that changes meaning must not keep its old action)
    val click by androidx.compose.runtime.rememberUpdatedState(onClick)
    val long by androidx.compose.runtime.rememberUpdatedState(onLong)
    this.graphicsLayer { scaleX = sc; scaleY = sc }.pointerInput(onLong != null) {
        detectTapGestures(onPress = { down = true; tryAwaitRelease(); down = false }, onTap = { click() }, onLongPress = if (onLong != null) { _ -> long?.invoke() } else null)
    }
}

@Composable
fun IconBtn(name: String, onClick: () -> Unit, size: Dp = 24.dp, tint: Color = C.text, box: Dp = 44.dp, fill: Boolean = false, onLong: (() -> Unit)? = null) {
    Box(Modifier.size(box).press(onClick, onLong, 0.88f), contentAlignment = Alignment.Center) { Ic(name, size, tint, fill) }
}

@Composable
fun Pill(label: String, on: Boolean = false, icon: String? = null, onClick: () -> Unit) {
    val bg = if (on) C.white else C.card2; val fg = if (on) Color.Black else C.text
    Row(Modifier.clip(CircleShape).background(bg).press(onClick).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Ic(icon, 15.dp, fg); Spacer(Modifier.width(6.dp)) }
        Txt(label, 13.sp, fg, FontWeight.Medium, maxLines = 1)
    }
}

@Composable
fun Art(url: String, modifier: Modifier = Modifier, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(12.dp), size: Int = 300) {
    // streamed covers can be missing on the very first ask while the server fetches them: try again quietly
    var retry by remember(url) { mutableStateOf(0) }; val scope = rememberCoroutineScope()
    Box(modifier.clip(shape).background(C.card2)) {
        if (url.isNotEmpty()) AsyncImage(model = ImageRequest.Builder(LocalContext.current).data(Api.art(url, size).let { if (retry > 0) it + (if ('?' in it) "&" else "?") + "rt=$retry" else it }).crossfade(180).build(), contentDescription = null,
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), onError = { if (retry < 3) scope.launch { kotlinx.coroutines.delay(1200L + retry * 1500L); retry++ } })
    }
}

private val ART_COLORS = HashMap<String, Color>(); private var lastArtColor = Color(0xFF2A2A2E)

/** the web's glow colour: a saturation-weighted average of a 24x14 thumbnail, lifted to a bright level */
fun glowOf(bmp: android.graphics.Bitmap): Color {
    val sm = android.graphics.Bitmap.createScaledBitmap(bmp, 24, 14, true)
    var rs = 0.0; var g = 0.0; var bl = 0.0; var w = 0.0
    for (y in 0 until 14) for (x in 0 until 24) { val px = sm.getPixel(x, y); val R = (px shr 16) and 255; val G = (px shr 8) and 255; val B = px and 255
        val mx = maxOf(R, G, B); val mn = minOf(R, G, B); val sat = if (mx > 0) (mx - mn).toDouble() / mx else 0.0; val lum = (mx + mn) / 2.0
        val wt = 0.2 + sat * 1.6 * (if (lum > 25 && lum < 235) 1.0 else 0.2); rs += R * wt; g += G * wt; bl += B * wt; w += wt }
    val m = maxOf(rs, g, bl) / w; val k = minOf(1.8, 215.0 / maxOf(m, 1.0))
    return Color(minOf(255.0, rs / w * k).toInt(), minOf(255.0, g / w * k).toInt(), minOf(255.0, bl / w * k).toInt())
}

/** a colour taken from the cover, for the glow behind Now Playing */
@Composable
fun artColor(url: String): Color {
    val ctx = LocalContext.current
    var c by remember { mutableStateOf(ART_COLORS[url] ?: lastArtColor) }
    LaunchedEffect(url) {
        if (url.isEmpty()) return@LaunchedEffect
        ART_COLORS[url]?.let { c = it; lastArtColor = it; return@LaunchedEffect }
        try {
            val r = ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(Api.art(url, 120)).size(96).allowHardware(false).build())
            val bmp = (r as? SuccessResult)?.drawable?.toBitmap() ?: return@LaunchedEffect
            c = glowOf(bmp); ART_COLORS[url] = c; lastArtColor = c; return@LaunchedEffect
            val sm = android.graphics.Bitmap.createScaledBitmap(bmp, 24, 14, true)
            var rs = 0.0; var g = 0.0; var bl = 0.0; var w = 0.0
            for (y in 0 until 14) for (x in 0 until 24) { val px = sm.getPixel(x, y); val R = (px shr 16) and 255; val G = (px shr 8) and 255; val B = px and 255
                val mx = maxOf(R, G, B); val mn = minOf(R, G, B); val sat = if (mx > 0) (mx - mn).toDouble() / mx else 0.0; val lum = (mx + mn) / 2.0
                val wt = 0.2 + sat * 1.6 * (if (lum > 25 && lum < 235) 1.0 else 0.2); rs += R * wt; g += G * wt; bl += B * wt; w += wt }
            val m = maxOf(rs, g, bl) / w; val k = minOf(1.8, 215.0 / maxOf(m, 1.0))
            c = Color((minOf(255.0, rs / w * k)).toInt(), (minOf(255.0, g / w * k)).toInt(), (minOf(255.0, bl / w * k)).toInt()); ART_COLORS[url] = c; lastArtColor = c
        } catch (_: Exception) {}
    }
    return animateColorAsState(c, label = "artc").value
}

@Composable
fun Section(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Column(modifier.rise().padding(top = 26.dp)) {
        Row(Modifier.fillMaxWidth().let { m -> if (onAction != null) m.press(onAction, null, 0.985f) else m }.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Dot(title, 19.sp, modifier = Modifier.weight(1f))
            if (onAction != null) { Mono((action ?: "See all").uppercase(), C.sub); Spacer(Modifier.width(2.dp)); Ic("right", 16.dp, C.sub) }
        }
        Spacer(Modifier.height(12.dp)); content()
    }
}

@Composable
fun Rail(items: List<Item>, onClick: (Item) -> Unit, onLong: ((Item) -> Unit)? = null, wide: Boolean = false) {
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
        items(items.size, key = { items[it].kind.name + items[it].id + it }) { i -> val it = items[i]; if (wide) VideoCard(it, Modifier.width(260.dp), onClick = { onClick(it) }, onLong = onLong?.let { f -> { f(it) } }) else Card(it, 148.dp, { onClick(it) }, onLong?.let { f -> { f(it) } }) }
    }
}

/** square card: album, playlist, artist (round), channel (round) */
@Composable
fun Card(it: Item, w: Dp, onClick: () -> Unit, onLong: (() -> Unit)? = null) {
    val round = it.kind == K.ARTIST || it.kind == K.CHANNEL
    Column(Modifier.rise().width(w).press(onClick, onLong)) {
        ItemArt(it, Modifier.size(w), if (round) CircleShape else RoundedCornerShape(16.dp), 400)
        Spacer(Modifier.height(8.dp))
        Txt(it.title, 13.sp, C.text, FontWeight.Medium, maxLines = 1, align = if (round) TextAlign.Center else TextAlign.Start, modifier = Modifier.fillMaxWidth())
        if (it.sub.isNotEmpty()) Txt(it.sub, 12.sp, C.sub, maxLines = 1, align = if (round) TextAlign.Center else TextAlign.Start, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun SongRow(it: Item, onClick: () -> Unit, onMore: (() -> Unit)? = null, index: Int? = null, playing: Boolean = false, modifier: Modifier = Modifier) {
    Row(modifier.rise(dy = 16f).fillMaxWidth().then(if (playing) Modifier.padding(horizontal = 8.dp).clip(RoundedCornerShape(18.dp)).background(C.red.copy(alpha = 0.13f)) else Modifier).press(onClick, onMore, 0.985f).padding(horizontal = if (playing) 12.dp else 20.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (index != null) Box(Modifier.width(28.dp)) { if (playing) Ic("play", 12.dp, C.red) else Mono("%02d".format(index + 1), C.dim) }
        Art(it.img, Modifier.size(50.dp), RoundedCornerShape(10.dp), 150)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Txt(it.title, 15.sp, if (playing) C.red else C.text, FontWeight.Medium, maxLines = 1)
            Txt(listOf(it.sub, it.album).filter { s -> s.isNotEmpty() }.distinct().joinToString(" · "), 13.sp, C.sub, maxLines = 1)
        }
        if (it.dur > 0) { Spacer(Modifier.width(8.dp)); Mono(fmt(it.dur * 1000L), C.dim) }
        if (onMore != null) IconBtn("more", onMore, 20.dp, C.sub, 40.dp)
    }
}

@Composable
fun VideoCard(it: Item, modifier: Modifier = Modifier, onClick: () -> Unit, onLong: (() -> Unit)? = null) {
    Column(modifier.rise().press(onClick, onLong, 0.98f)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(C.card2)) {
            AsyncImage(model = ImageRequest.Builder(LocalContext.current).data(Api.art(it.img, 400)).crossfade(180).build(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (it.live) Box(Modifier.padding(8.dp).clip(RoundedCornerShape(6.dp)).background(C.red).padding(horizontal = 6.dp, vertical = 2.dp).align(Alignment.TopStart)) { Mono("LIVE", Color.White, 10.sp) }
            if (it.id in Api.watchedIds) Box(Modifier.padding(8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xCC000000)).padding(horizontal = 6.dp, vertical = 2.dp).align(Alignment.TopEnd)) { Mono("✓ WATCHED", C.sub, 9.sp) }
            else if (it.dur > 0) Box(Modifier.padding(8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xCC000000)).padding(horizontal = 6.dp, vertical = 2.dp).align(Alignment.BottomEnd)) { Mono(fmt(it.dur * 1000L), Color.White, 11.sp) }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Top) {
            if (it.kind == K.VIDEO && it.artistId.isNotEmpty()) { Box(Modifier.clip(CircleShape).press({ Nav.push(RChannel(it.artistId)) }, null, 0.88f)) { ChannelDot(Item(it.artistId, K.CHANNEL, it.sub), 36) }; Spacer(Modifier.width(12.dp)) }
            Column(Modifier.weight(1f)) {
                Txt(it.title, 15.sp, C.text, FontWeight.Medium, maxLines = 2, lineHeight = 20.sp)
                Spacer(Modifier.height(3.dp))
                Txt(listOf(it.sub, it.extra).filter { s -> s.isNotEmpty() }.joinToString(" · "), 12.sp, C.sub, maxLines = 1)
            }
        }
    }
}

fun fmt(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); val h = s / 3600; val m = (s % 3600) / 60; val x = s % 60; return if (h > 0) "%d:%02d:%02d".format(h, m, x) else "%d:%02d".format(m, x) }

@Composable
fun Header(title: String, sub: String? = null, inset: Boolean = false, subColor: Color = C.sub, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().let { m -> if (inset) m.statusBarsPadding() else m }.padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (sub != null) Mono(sub.uppercase(), subColor)
            Dot(title, 34.sp, maxLines = 1)
        }
        trailing()
    }
}

@Composable
fun Empty(text: String, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { Txt(text, 14.sp, C.sub, align = TextAlign.Center) }

@Composable
fun Spinner(modifier: Modifier = Modifier) {
    val a by rememberInfiniteTransition(label = "sp").animateFloat(0.3f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "spa")
    Box(modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(8.dp).graphicsLayer { alpha = a; scaleX = 0.6f + a * 0.6f; scaleY = 0.6f + a * 0.6f }.clip(CircleShape).background(C.red)); Spacer(Modifier.width(10.dp)); Mono("LOADING…", C.sub) } }
}

/** the same seeded waveform the web player draws; tap or drag to seek */
fun waveAmps(seed: String): FloatArray {
    var h = 2166136261L.toInt(); for (c in seed) h = (h xor c.code) * 16777619
    fun rnd(): Double { val a = (h xor (h ushr 15)) * 2246822507L.toInt(); val b = (h xor (h ushr 13)) * 3266489909L.toInt(); h = a xor b; return (h.toLong() and 0xFFFFFFFFL) / 4294967296.0 }
    val n = 110; val ch = doubleArrayOf(0.28 + rnd() * 0.06, 0.55 + rnd() * 0.06, 0.8 + rnd() * 0.05)
    var prev = 0.5; val out = FloatArray(n)
    for (i in 0 until n) {
        val x = i.toDouble() / n; val intro = minOf(1.0, x / 0.07); val outro = minOf(1.0, (1 - x) / 0.06)
        val lift = ch.sumOf { c -> Math.exp(-((x - c) * (x - c)) / 0.004) * 0.35 }
        var a = (0.38 + lift + rnd() * 0.42) * intro * outro; a = prev * 0.35 + a * 0.65; prev = a
        out[i] = (maxOf(2.0, minOf(28.0, a * 30)) / 30.0).toFloat()
    }
    return out
}

@Composable
fun Wave(seed: String, pos: Long, dur: Long, onSeek: (Long) -> Unit, tint: Color = Color.White) {
    val amps = remember(seed) { waveAmps(seed) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var w by remember { mutableStateOf(1) }
    val frac = drag ?: if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
    Canvas(Modifier.fillMaxWidth().height(46.dp).onSizeChanged { w = it.width.coerceAtLeast(1) }
        .pointerInput(dur) { detectTapGestures { o -> if (dur > 0) onSeek((o.x / w * dur).toLong().coerceIn(0, dur)) } }
        .pointerInput(dur) { detectHorizontalDragGestures(onDragStart = { o -> drag = (o.x / w).coerceIn(0f, 1f) }, onDragEnd = { drag?.let { if (dur > 0) onSeek((it * dur).toLong()) }; drag = null }, onDragCancel = { drag = null }) { c, _ -> c.consume(); drag = (c.position.x / w).coerceIn(0f, 1f) } }) {
        val n = amps.size; val step = size.width / n; val bw = step * 0.66f
        for (i in 0 until n) {
            val hh = (amps[i] * size.height).coerceAtLeast(3f); val on = (i + 0.5f) / n <= frac
            drawRoundRect(if (on) tint else Color(0x40FFFFFF), Offset(i * step, (size.height - hh) / 2), androidx.compose.ui.geometry.Size(bw, hh), androidx.compose.ui.geometry.CornerRadius(bw / 2))
        }
    }
}

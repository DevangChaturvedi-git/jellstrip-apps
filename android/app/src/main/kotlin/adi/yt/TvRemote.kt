package adi.yt

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject

/** The TV remote of the web app, on the phone: d-pad, back / home / settings, transport, TV volume, type & search, sign the TV in. */
private suspend fun rc(ip: String, body: JSONObject): JSONObject? = try {
    JSONObject(Api.call("/store/tvcmd", "POST", body.put("ip", ip).put("from", android.os.Build.MODEL).toString()))
} catch (_: Exception) { Nav.say("The TV didn’t answer"); null }

@Composable
fun TvRemoteScreen(ip: String, name: String) {
    val scope = rememberCoroutineScope()
    val hap = LocalHapticFeedback.current
    var vol by remember { mutableStateOf(0) }; var max by remember { mutableStateOf(15) }
    var text by remember { mutableStateOf("") }
    LaunchedEffect(ip) { rc(ip, JSONObject().put("cmd", "vol"))?.let { if (it.has("vol")) { vol = it.optInt("vol"); max = it.optInt("max", 15) } } }
    fun send(cmd: String, key: String? = null) { hap.performHapticFeedback(HapticFeedbackType.TextHandleMove); scope.launch { val b = JSONObject().put("cmd", cmd); if (key != null) b.put("key", key); rc(ip, b)?.let { if (it.has("vol")) { vol = it.optInt("vol"); max = it.optInt("max", vol.coerceAtLeast(15)) } } } }
    Column(Modifier.fillMaxSize()) {
        BackBar("tv remote")
        LazyColumn(Modifier.fillMaxSize(), contentPadding = BOTTOM) {
            item { Header(name, "remote") }
            item {
                Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(264.dp).clip(CircleShape).background(C.card2), contentAlignment = Alignment.Center) {
                        Box(Modifier.align(Alignment.TopCenter).padding(top = 8.dp)) { IconBtn("up", { send("key", "up") }, 30.dp, C.text, 64.dp) }
                        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)) { IconBtn("down", { send("key", "down") }, 30.dp, C.text, 64.dp) }
                        Box(Modifier.align(Alignment.CenterStart).padding(start = 8.dp)) { IconBtn("back", { send("key", "left") }, 30.dp, C.text, 64.dp) }
                        Box(Modifier.align(Alignment.CenterEnd).padding(end = 8.dp)) { IconBtn("right", { send("key", "right") }, 30.dp, C.text, 64.dp) }
                        Box(Modifier.size(96.dp).clip(CircleShape).background(C.white).press({ send("key", "ok") }, null, 0.93f), contentAlignment = Alignment.Center) { Txt("OK", 20.sp, androidx.compose.ui.graphics.Color.Black, androidx.compose.ui.text.font.FontWeight.Bold) }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RKey("Back", "back", Modifier.weight(1f)) { send("key", "back") }
                    RKey("Home", "home", Modifier.weight(1f)) { send("home") }
                    RKey("Settings", "gear", Modifier.weight(1f)) { send("settings") }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RKey("Prev", "prev", Modifier.weight(1f)) { send("prev") }
                    RKey("Play / pause", "play", Modifier.weight(1.4f)) { send("toggle") }
                    RKey("Next", "next", Modifier.weight(1f)) { send("next") }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    Mono("TV VOLUME  $vol / $max", C.sub)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBtn("volume", { send("mute") }, 22.dp, C.sub)
                        Box(Modifier.weight(1f)) { Seek(vol.toLong(), max.toLong(), { v -> vol = v.toInt(); scope.launch { rc(ip, JSONObject().put("cmd", "volset").put("v", vol)) } }) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                        Pill("Volume −") { send("voldown") }; Pill("Volume +") { send("volup") }
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    Mono("TYPE OR SEARCH ON THE TV", C.sub); Spacer(Modifier.height(8.dp))
                    Field(text, { text = it }, "type something…")
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("Search videos", true) { val q = text.trim(); if (q.isNotEmpty()) scope.launch { rc(ip, JSONObject().put("cmd", "search").put("q", q).put("music", false)); Nav.say("Searching on the TV"); text = "" } }
                        Pill("Search music") { val q = text.trim(); if (q.isNotEmpty()) scope.launch { rc(ip, JSONObject().put("cmd", "search").put("q", q).put("music", true)); Nav.say("Searching on the TV"); text = "" } }
                        Pill("Type into TV") { val q = text.trim(); if (q.isNotEmpty()) scope.launch { rc(ip, JSONObject().put("cmd", "text").put("text", q)); Nav.say("Typed on the TV"); text = "" } }
                    }
                    Spacer(Modifier.height(14.dp))
                    Pill("Sign the TV in with my account", false, "user") {
                        scope.launch { val r = rc(ip, JSONObject().put("cmd", "login").put("token", Api.token).put("user", Api.user).put("name", Prefs.dispName.ifEmpty { Api.user }).put("emoji", Prefs.emoji)); if (r != null) Nav.say("The TV is signing in with your account") }
                    }
                    Spacer(Modifier.height(10.dp))
                    Txt("Arrows and OK work in adi@tv, the home screen and Android settings. Volume is the TV’s own.", 12.sp, C.dim, lineHeight = 16.sp)
                }
            }
        }
    }
}

@Composable
private fun RKey(label: String, icon: String, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(C.card2).press(onClick, null, 0.94f).padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Ic(icon, 22.dp, C.text); Spacer(Modifier.height(4.dp)); Txt(label, 11.sp, C.sub, maxLines = 1)
    }
}

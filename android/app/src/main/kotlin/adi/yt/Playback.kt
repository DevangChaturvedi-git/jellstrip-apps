package adi.yt

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** the one player of the app: music, video, and what other devices hand to this phone */
object Playback {
    lateinit var app: Context
    lateinit var player: ExoPlayer
    @Volatile private var inited = false
    val main = Handler(Looper.getMainLooper())
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val queue = mutableStateListOf<Item>()
    var index by mutableIntStateOf(0)
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(false)
    var posMs by mutableLongStateOf(0L)
    var durMs by mutableLongStateOf(0L)
    var shuffle by mutableStateOf(false)
    var repeat by mutableIntStateOf(0)
    var speed by mutableFloatStateOf(1f)
    var note by mutableStateOf("")          // small message to show ("skipped a sponsor", "couldn't play")
    var sleepAt by mutableLongStateOf(0L)
    var segments: List<Triple<Long, Long, String>> = emptyList()
        val current: Item? get() = queue.getOrNull(index)
    val isVideo: Boolean get() = current?.kind == K.VIDEO
    private var scrobbled = ""
    private var fallbackFor = ""

    fun ensure(c: Context) {
        if (inited) return
        if (Looper.myLooper() == Looper.getMainLooper()) init(c) else {
            val l = CountDownLatch(1); main.post { try { init(c) } finally { l.countDown() } }; l.await(4, TimeUnit.SECONDS)
        }
    }

    private fun init(c: Context) {
        if (inited) return
        app = c.applicationContext
        Api.load(app); Prefs.init(app); Stats.init(app); Offline.init(app)
        // streamed (Octo) songs can take ~10 s to start the first time while the server fetches them: wait for them instead of failing at 8 s
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory().setConnectTimeoutMs(15_000).setReadTimeoutMs(45_000).setAllowCrossProtocolRedirects(true)
        player = ExoPlayer.Builder(app).setLooper(Looper.getMainLooper())
            .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(app, http)))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_NETWORK).build()
        player.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { sync() }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING; sync()
                if (state == Player.STATE_ENDED) ended()
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                index = player.currentMediaItemIndex.coerceAtLeast(0); segments = emptyList(); scrobbled = ""; fallbackFor = ""
                val it = current
                if (it != null && radio && it.kind == K.SONG && queue.size - index <= 2) extend(it)
                // warm the next two songs on the server so they start at once
                Api.warm(queue.drop(index + 1).take(3))
                if (it != null) { loadSegments(it); if (it.kind == K.VIDEO) { Stats.logPlay(it); scope.launch { Api.markWatched(it.id) } } }
                Connect.changed()
            }
            override fun onPlayerError(error: PlaybackException) { failed(error) }
            override fun onRepeatModeChanged(repeatMode: Int) { repeat = repeatMode }
            override fun onShuffleModeEnabledChanged(on: Boolean) { shuffle = on }
        })
        inited = true
        Connect.init(app)
        try {
            MediaController.Builder(app, SessionToken(app, ComponentName(app, PlayerService::class.java))).buildAsync()
        } catch (_: Exception) {}
        tick()
    }

    private fun sync() {
        playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED && player.playbackState != Player.STATE_IDLE
        Connect.changed()
    }

    class Parked(val queue: List<Item>, val index: Int, val pos: Long)
    /** what was playing before the other kind (music / video) took over: it waits here, paused, like the web's second bar */
    var parked by mutableStateOf<Parked?>(null)
    fun resumeParked() { val p = parked ?: return; parked = null; play(p.queue, p.index, p.pos) }
    fun dropParked() { parked = null }
    /** the X on the bar: stop what plays, and put the parked one back (paused) */
    fun closeCurrent() {
        val p = parked; stop(); parked = null
        if (p != null) { play(p.queue, p.index, p.pos); player.pause() }
    }
    private var fader: ExoPlayer? = null
    private var mixJob: Job? = null
    private var mixFor = ""
    fun cancelMix() { mixJob?.cancel(); mixJob = null; try { fader?.let { it.stop(); it.clearMediaItems() }; if (::player.isInitialized) player.volume = 1f } catch (_: Exception) {} }
    private var autoJumped = ""
    /** Automix: a second player starts the next song underneath the end of this one, the two cross-fade, then the main player carries on from there.
     *  It blends by volume; it does not match tempo or beats. */
    private fun automixStep(it: Item?) {
        if (!Prefs.automix || it == null || it.kind != K.SONG || durMs <= 0 || !player.isPlaying || Connect.remote != null) { if (mixJob == null && player.volume != 1f) player.volume = 1f; return }
        val rem = durMs - posMs
        val nx = queue.getOrNull(index + 1)
        if (mixJob == null && nx != null && nx.kind == K.SONG && rem in 1500..9000 && mixFor != it.id && durMs > 40_000) { mixFor = it.id; startMix(nx) }
    }
    private fun startMix(nx: Item) {
        val f = fader ?: ExoPlayer.Builder(app).setLooper(Looper.getMainLooper())
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false).build().also { fader = it }
        val from = index
        f.volume = 0f; f.setMediaItem(mediaItem(nx)); f.prepare(); f.playWhenReady = true
        mixJob = scope.launch {
            var w = 0; while (f.playbackState != Player.STATE_READY && w < 30) { delay(100); w++ }
            val total = (durMs - player.currentPosition).coerceIn(1500, 9000)
            val t0 = System.currentTimeMillis(); var ok = true
            while (true) {
                val x = ((System.currentTimeMillis() - t0) / total.toFloat()).coerceIn(0f, 1f)
                player.volume = Math.cos(x * Math.PI / 2).toFloat(); f.volume = Math.sin(x * Math.PI / 2).toFloat()
                if (!player.isPlaying && x < 1f) { ok = false; break }
                if (x >= 1f) break
                delay(50)
            }
            if (!ok || index != from && index != from + 1) { cancelMix(); return@launch }
            // hand over: the main player jumps to the same place in the next song while the second one keeps playing, then they swap
            val target = f.currentPosition + 450
            if (player.currentMediaItemIndex == from) player.seekTo(from + 1, target) else player.seekTo(target)
            var t = 0; while ((player.playbackState != Player.STATE_READY) && t < 50) { delay(100); t++ }
            player.volume = 1f; f.volume = 0f; f.stop(); f.clearMediaItems()
            mixJob = null
        }
    }

    private fun tick() {
        try {
            if (player.currentMediaItem != null) {
                posMs = player.currentPosition.coerceAtLeast(0); durMs = player.duration.let { if (it == C.TIME_UNSET || it < 0) (current?.dur ?: 0) * 1000L else it }
                val it = current
                if (it != null && it.kind == K.SONG && scrobbled != it.id && player.isPlaying && (posMs > 30_000 || (durMs > 0 && posMs > durMs / 2))) { scrobbled = it.id; Stats.logPlay(it); scope.launch { Api.scrobble(it.ndId) } }
                if (player.isPlaying) Stats.add(isVideo, 0.3)
                automixStep(it)
                if (isVideo && player.isPlaying) for (s in segments) if (posMs in s.first until s.second - 300 && s.third in Prefs.sbCats) { player.seekTo(s.second); note = "Skipped ${s.third}"; break }
                if (sleepAt > 0 && System.currentTimeMillis() > sleepAt) { sleepAt = 0; player.pause() }
            }
        } catch (_: Exception) {}
        try { Connect.syncShared() } catch (_: Exception) {}
        if (Connect.target != null || Nav.devices || Nav.np) Connect.clock = System.currentTimeMillis()
        main.postDelayed({ tick() }, 300)
    }

    // ---------- what to play ----------
    fun mediaItem(it: Item): MediaItem {
        val md = MediaMetadata.Builder().setTitle(it.title).setArtist(it.sub).setAlbumTitle(it.album)
            .setArtworkUri(Uri.parse(Api.art(it.img, 500))).build()
        val b = MediaItem.Builder().setMediaId(it.id).setMediaMetadata(md)
        val local = if (it.kind == K.SONG) Offline.file(it) else null
        if (local != null) b.setUri(Uri.fromFile(local))       // downloaded: plays from the phone, no connection needed
        else if (it.kind == K.SONG) b.setUri(Api.streamUrl(it.ndId))
        else b.setUri(Api.url("/companion/api/manifest/dash/id/${it.id}?local=true")).setMimeType(MimeTypes.APPLICATION_MPD)
        return b.build()
    }

    /** play a list from one position; this phone becomes the player */
    fun play(items: List<Item>, start: Int = 0, at: Long = 0, shuffled: Boolean = false) {
        if (items.isEmpty()) return
        val list = items.filter { it.kind == K.SONG || it.kind == K.VIDEO }.distinctBy { it.id }
        if (list.isEmpty()) return
        // while another device is the one being steered, new songs play THERE, not on this phone
        var shareTo: Dev? = null
        Connect.remote?.let { d ->
            val it0 = list[start.coerceIn(0, list.size - 1)]; val rk = d.st?.kind
            // a video must not be thrown at a device that is busy with music (and vice versa): play here, and come back to this phone
            val same = rk == null || rk.isEmpty() || (rk == "song") == (it0.kind == K.SONG)
            val pd = Connect.playable(d)
            if (same && pd != null) {
                if (!Connect.shared) { Connect.playOn(pd, it0, at); Nav.say("Playing on ${d.name}"); return }
                shareTo = pd      // one common queue: it lives here, the other device plays from it
            } else Connect.leaveRemote()
        }
        // starting the other kind (a video while music plays, or music while a video plays) parks what was playing, to come back to
        val cur0 = current
        if (shareTo == null && cur0 != null && queue.isNotEmpty() && cur0.kind != list[start.coerceIn(0, list.size - 1)].kind) parked = Parked(queue.toList(), index, player.currentPosition.coerceAtLeast(0))
        cancelMix()
        queue.clear(); queue.addAll(list); index = start.coerceIn(0, list.size - 1); note = ""
        player.setMediaItems(list.map(::mediaItem), index, if (shareTo != null) 0 else at)
        player.shuffleModeEnabled = shuffled; shuffle = shuffled
        if (shareTo != null) { player.prepare(); player.pause(); Connect.playOn(shareTo!!, list[index], at); Nav.say("Playing on ${shareTo!!.name}"); radio = list.all { it.kind == K.SONG }; if (radio && list.size == 1) extend(list[0]); return }
        player.prepare(); player.play()
        radio = list.all { it.kind == K.SONG }; if (radio && list.size == 1) extend(list[0])
    }
    /** a lone song keeps going with songs like it, again and again */
    var radio = false; private var extending = false
    fun extend(seed: Item) {
        if (extending || seed.kind != K.SONG) return; extending = true
        scope.launch {
            try {
                val have = queue.map { it.id }.toHashSet()
                val l = Api.radioBatch(seed, have).filter { n -> queue.none { q -> q.id == n.id } }
                if (l.isNotEmpty() && queue.isNotEmpty()) { queue.addAll(l); player.addMediaItems(l.map(::mediaItem)) }
            } catch (_: Exception) {} finally { extending = false }
        }
    }
    /** replace what's next with songs like the one playing */
    fun startRadio() {
        val cur = queue.getOrNull(index) ?: return
        if (cur.kind != K.SONG) { Nav.say("Radio works with songs"); return }
        Nav.say("Starting radio from ${cur.title}")
        scope.launch {
            try {
                val l = Api.radioBatch(cur, queue.take(index + 1).map { it.id }.toSet())
                if (l.isEmpty()) return@launch
                while (queue.size > index + 1) { queue.removeAt(queue.size - 1); player.removeMediaItem(queue.size) }
                queue.addAll(l); player.addMediaItems(l.map(::mediaItem)); radio = true
            } catch (_: Exception) {}
        }
    }
    fun playOne(it: Item, at: Long = 0) = play(listOf(it), 0, at)
    fun playNext(it: Item) { if (queue.isEmpty()) return playOne(it); val ex = queue.indexOfFirst { q -> q.id == it.id }; if (ex >= 0) { if (ex != index) move(ex, if (ex > index) (index + 1) else index); return }; val i = (index + 1).coerceAtMost(queue.size); queue.add(i, it); player.addMediaItem(i, mediaItem(it)) }
    fun enqueue(it: Item) { if (queue.isEmpty()) return playOne(it); if (queue.any { q -> q.id == it.id }) { Nav.say("Already in the queue"); return }; queue.add(it); player.addMediaItem(mediaItem(it)) }
    fun removeAt(i: Int) { if (i !in queue.indices || queue.size <= 1) return; queue.removeAt(i); player.removeMediaItem(i); index = player.currentMediaItemIndex }
    fun move(from: Int, to: Int) { if (from !in queue.indices || to !in queue.indices) return; queue.add(to, queue.removeAt(from)); player.moveMediaItem(from, to); index = player.currentMediaItemIndex }
    fun jump(i: Int) { if (Connect.remote != null && Connect.shared) { Connect.goTo(i); return }; if (i in queue.indices) { cancelMix(); player.seekTo(i, 0); player.play() } }

    fun toggle() { Connect.leaveRemote(); if (player.playWhenReady && player.playbackState != Player.STATE_ENDED) player.pause() else { if (player.playbackState == Player.STATE_ENDED) player.seekTo(0); player.play() } }
    fun pause() = player.pause()
    fun resume() = player.play()
    fun next() { current?.let { c -> if (c.kind == K.SONG && posMs in 1..29_999 && durMs > 60_000) Taste.skip(c) }; cancelMix(); if (player.hasNextMediaItem()) player.seekToNextMediaItem() else if (isVideo) autoplayNext() else if (player.repeatMode == Player.REPEAT_MODE_ALL) player.seekTo(0, 0) }
    fun prev() { cancelMix(); if (player.currentPosition > 4000 || !player.hasPreviousMediaItem()) player.seekTo(0) else player.seekToPreviousMediaItem() }
    fun seek(ms: Long) { cancelMix(); player.seekTo(ms.coerceAtLeast(0)); posMs = ms }
    fun skipBy(ms: Long) = seek((player.currentPosition + ms).coerceIn(0, if (durMs > 0) durMs else Long.MAX_VALUE))
    fun toggleShuffle() { player.shuffleModeEnabled = !player.shuffleModeEnabled }
    fun cycleRepeat() { player.repeatMode = when (player.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF } }
    fun changeSpeed(s: Float) { speed = s; player.setPlaybackSpeed(s) }
    fun setIndexQuiet(i: Int) { if (i in queue.indices) { index = i; player.seekTo(i, 0) } }
    fun stop() { cancelMix(); player.stop(); player.clearMediaItems(); queue.clear(); playing = false }
    fun sleepIn(min: Int) { sleepAt = if (min <= 0) 0 else System.currentTimeMillis() + min * 60_000L }

    private fun ended() {
        val it = current ?: return
        if (it.kind == K.VIDEO && queue.size - 1 == index && player.repeatMode == Player.REPEAT_MODE_OFF) autoplayNext()
        else if (it.kind == K.SONG && index == queue.size - 1 && player.repeatMode == Player.REPEAT_MODE_OFF) autoRadio(it)
    }
    /** after a video, move on to what the video suggests */
    fun autoplayNext() {
        val it = current ?: return
        scope.launch {
            try {
                val info = Api.videoInfo(it.id)
                val next = info.arr("recommendedVideos").mapNotNull { r -> Api.video(r) }.firstOrNull { r -> !r.short && queue.none { q -> q.id == r.id } } ?: return@launch
                queue.add(next); player.addMediaItem(mediaItem(next)); player.seekToNextMediaItem(); player.play()
            } catch (_: Exception) {}
        }
    }
    /** a song queue that runs out keeps going with similar songs */
    private fun autoRadio(it: Item) {
        scope.launch {
            val more = Api.similar(it.ndId, 25).filter { s -> queue.none { q -> q.id == s.id } }
            if (more.isEmpty()) return@launch
            val start = queue.size; queue.addAll(more); player.addMediaItems(more.map(::mediaItem)); player.seekTo(start, 0); player.play()
        }
    }

    private fun failed(e: PlaybackException) {
        android.util.Log.e("adiyt", "player error " + e.errorCodeName, e)
        val it = current ?: return
        if (it.kind == K.SONG && fallbackFor != it.id) {
            // the library copy won't play: quietly use another version of the same song (e.g. the Octo one)
            fallbackFor = it.id
            scope.launch {
                try {
                    val alt = Api.search3(it.title + " " + it.sub.substringBefore(","), 10, 0, 0).first.firstOrNull { s -> s.id != it.id && s.title.equals(it.title, true) } ?: throw IllegalStateException("none")
                    val i = index; queue[i] = alt; player.replaceMediaItem(i, mediaItem(alt)); player.prepare(); player.play()
                    note = "Playing another version"
                } catch (_: Exception) { note = "Couldn't play this song"; Nav.say("Couldn't play ${it.title}"); if (player.hasNextMediaItem()) player.seekToNextMediaItem() }
            }
            return
        }
        if (it.kind == K.VIDEO && fallbackFor != it.id) {
            fallbackFor = it.id
            scope.launch {
                try {
                    val info = Api.videoInfo(it.id)
                    val f = info.arr("formatStreams").lastOrNull() ?: throw IllegalStateException("none")
                    val u = fixStream(f.str("url"))
                    val pos = player.currentPosition
                    val mi = MediaItem.Builder().setMediaId(it.id).setUri(u).setMediaMetadata(player.mediaMetadata).build()
                    player.replaceMediaItem(index, mi); player.prepare(); player.seekTo(pos); player.play()
                    note = "Playing a simpler version"
                    return@launch
                } catch (_: Exception) {}
                note = "Couldn't play this video"
            }
            return
        }
        note = (if (it.kind == K.SONG) "Couldn't play this song" else "Couldn't play this video") + " (" + e.errorCodeName.removePrefix("ERROR_CODE_").lowercase() + ")"
        player.prepare()
    }
    fun fixStream(u: String): String {
        if (u.startsWith("/")) return Api.base + u
        val x = Uri.parse(u); val b = Uri.parse(Api.base)
        return if (x.host != b.host && (x.path ?: "").startsWith("/videoplayback")) Api.base + x.path + (x.encodedQuery?.let { "?$it" } ?: "") else u
    }

    // ---------- SponsorBlock ----------
    private fun loadSegments(it: Item) {
        if (it.kind != K.VIDEO) return
        scope.launch {
            try {
                val hash = java.security.MessageDigest.getInstance("SHA-256").digest(it.id.toByteArray()).joinToString("") { b -> "%02x".format(b) }.take(4)
                val cats = enc("""["sponsor","selfpromo","interaction","intro","outro","preview","music_offtopic","filler"]""")
                val body = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    Api.http.newCall(okhttp3.Request.Builder().url("https://sponsor.ajay.app/api/skipSegments/$hash?categories=$cats").build()).execute().use { r -> if (r.code == 200) r.body?.string() else null }
                } ?: return@launch
                val arr = org.json.JSONArray(body)
                val out = ArrayList<Triple<Long, Long, String>>()
                for (v in arr.objs()) if (v.str("videoID") == it.id) for (s in v.arr("segments")) {
                    val seg = s.optJSONArray("segment") ?: continue
                    out.add(Triple((seg.getDouble(0) * 1000).toLong(), (seg.getDouble(1) * 1000).toLong(), s.str("category")))
                }
                if (current?.id == it.id) segments = out
            } catch (_: Exception) {}
        }
    }
}

class PlayerService : MediaSessionService() {
    private var session: MediaSession? = null
    override fun onCreate() {
        super.onCreate()
        Playback.ensure(this)
        val pi = PendingIntent.getActivity(this, 0, Intent(this, YtActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, Playback.player).setSessionActivity(pi).setBitmapLoader(CoverLoader()).build()
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session
    override fun onTaskRemoved(rootIntent: Intent?) { if (!Playback.player.playWhenReady) stopSelf() }
    override fun onDestroy() { session?.release(); session = null; super.onDestroy() }
}

/** fetches cover art through the app's own HTTP client, so the notification and lock screen show it too */
class CoverLoader : androidx.media3.common.util.BitmapLoader {
    override fun supportsMimeType(mimeType: String) = true
    override fun decodeBitmap(data: ByteArray): com.google.common.util.concurrent.ListenableFuture<android.graphics.Bitmap> {
        val f = com.google.common.util.concurrent.SettableFuture.create<android.graphics.Bitmap>()
        val b = android.graphics.BitmapFactory.decodeByteArray(data, 0, data.size); if (b != null) f.set(b) else f.setException(IllegalStateException("bad image")); return f
    }
    override fun loadBitmap(uri: Uri): com.google.common.util.concurrent.ListenableFuture<android.graphics.Bitmap> {
        val f = com.google.common.util.concurrent.SettableFuture.create<android.graphics.Bitmap>()
        Thread {
            try {
                val r = Api.http.newCall(okhttp3.Request.Builder().url(uri.toString()).build()).execute()
                val bytes = r.use { it.body?.bytes() } ?: throw IllegalStateException("empty")
                val b = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size); if (b != null) f.set(b) else f.setException(IllegalStateException("bad image"))
            } catch (e: Exception) { f.setException(e) }
        }.start()
        return f
    }
}

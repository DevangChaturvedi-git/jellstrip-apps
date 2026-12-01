package adi.yt

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Quietly checks every half hour for new music from artists you play and new videos from channels you follow. */
object ReleaseWatch {
    private var started = false
    private const val CH = "releases"
    private fun sp(c: Context) = c.getSharedPreferences("adiyt-rel", Context.MODE_PRIVATE)
    fun artistsOn(c: Context) = sp(c).getBoolean("artists", true)
    fun channelsOn(c: Context) = sp(c).getBoolean("channels", true)
    fun set(c: Context, artists: Boolean? = null, channels: Boolean? = null) { sp(c).edit().apply { artists?.let { putBoolean("artists", it) }; channels?.let { putBoolean("channels", it) } }.apply() }

    fun isMuted(c: Context, key: String) = (sp(c).getStringSet("muted", emptySet()) ?: emptySet()).contains(key)
    /** returns true when notifications are now ON for this artist/channel */
    fun toggle(c: Context, key: String): Boolean { val s = HashSet(sp(c).getStringSet("muted", emptySet()) ?: emptySet()); val on = s.remove(key); if (!on) s.add(key); sp(c).edit().putStringSet("muted", s).apply(); return on }

    @JvmStatic fun start(c0: Context) {
        val c = c0.applicationContext
        if (started) return; started = true
        CoroutineScope(Dispatchers.IO).launch {
            delay(90_000)
            while (true) { try { check(c) } catch (_: Exception) {}; delay(30 * 60_000L) }
        }
    }

    private suspend fun check(c: Context) {
        if (Api.token.isEmpty()) Api.load(c)
        if (Api.token.isEmpty()) return
        val s = sp(c); val first = !s.contains("seeded")
        val seen = (s.getString("seen", "") ?: "").split(",").filter { it.isNotEmpty() }.toMutableList()
        class F(val key: String, val title: String, val text: String, val img: String, val video: Boolean)
        val fresh = ArrayList<F>()
        if (artistsOn(c)) {
            val mine = Api.playsLog().filter { it.optInt("v") == 0 }.map { it.str("a").substringBefore(",").trim().lowercase() }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount().filter { it.value >= 2 }.keys
            for (a in Api.albums("newest", 40)) if (a.id !in seen && a.sub.substringBefore(",").trim().lowercase() in mine && !isMuted(c, "a:" + a.sub.substringBefore(",").trim().lowercase())) { fresh.add(F(a.id, "New from " + a.sub.substringBefore(","), a.title, a.img, false)) }
            Api.albums("newest", 40).forEach { if (it.id !in seen) seen.add(it.id) }
        }
        if (channelsOn(c)) {
            for (v in Api.feed().filter { !it.short }.take(40)) if (v.id !in seen) { seen.add(v.id); if (!isMuted(c, "c:" + v.artistId)) fresh.add(F(v.id, v.sub, v.title, v.img, true)) }
        }
        s.edit().putString("seen", seen.takeLast(600).joinToString(",")).putBoolean("seeded", true).apply()
        if (first || fresh.isEmpty()) return
        val nm = c.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CH) == null) nm.createNotificationChannel(NotificationChannel(CH, "New releases", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(c, 7, c.packageManager.getLaunchIntentForPackage(c.packageName), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        Prefs.init(c)
        for ((i, f) in fresh.take(5).withIndex()) {
            val big = try { Api.http.newCall(okhttp3.Request.Builder().url(Api.art(f.img, 400)).build()).execute().use { it.body?.bytes() }?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) } } catch (_: Exception) { null }
            val acc = if (f.video) Prefs.videoColor else Prefs.musicColor
            val b = android.app.Notification.Builder(c, CH).setSmallIcon(android.R.drawable.stat_notify_more).setContentTitle(f.title).setContentText(f.text).setSubText(if (f.video) "New video" else "New music")
                .setColor(acc).setCategory(android.app.Notification.CATEGORY_RECOMMENDATION).setContentIntent(open).setAutoCancel(true).setGroup("releases")
            if (big != null) b.setLargeIcon(big).setStyle(android.app.Notification.BigPictureStyle().bigPicture(big).bigLargeIcon(null as android.graphics.Bitmap?))
            nm.notify(9100 + i, b.build())
        }
    }
}

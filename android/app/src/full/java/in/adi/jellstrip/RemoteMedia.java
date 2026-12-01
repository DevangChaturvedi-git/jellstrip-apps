package in.adi.jellstrip;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.URL;

/** What your Mac (or TV) is playing, in this phone's own media player: quick settings, lock screen, headphones' buttons. */
final class RemoteMedia {
    static MediaSession s; static String target = "", artFor = ""; static Bitmap art;
    static final int NID = 50; static final String CH = "nowplaying";

    static JSONObject pick(Context c) {
        JSONArray a = Hub.devices; String me = Hub.id(c); JSONObject best = null; int bestScore = -1;
        for (int i = 0; i < a.length(); i++) {
            JSONObject d = a.optJSONObject(i); if (d == null || me.equals(d.optString("id")) || !d.optBoolean("online")) continue;
            JSONObject st = d.optJSONObject("state"); if (st == null || st.optString("title").isEmpty()) continue;
            int score = (st.optBoolean("playing") ? 10 : 0) + ("mac".equals(d.optString("kind")) ? 3 : "web".equals(d.optString("kind")) ? 2 : 1);
            if (score > bestScore) { bestScore = score; best = d; }
        }
        return best;
    }
    static synchronized void update(Context c) {
        JSONObject d = pick(c);
        if (d == null) { stop(c); return; }
        JSONObject st = d.optJSONObject("state"); target = d.optString("id");
        boolean playing = st.optBoolean("playing");
        if (s == null) {
            s = new MediaSession(c, "jellstrip-remote");
            s.setCallback(new MediaSession.Callback() {
                @Override public void onPlay() { ctl(c, "play", 0); }
                @Override public void onPause() { ctl(c, "pause", 0); }
                @Override public void onSkipToNext() { ctl(c, "next", 0); }
                @Override public void onSkipToPrevious() { ctl(c, "prev", 0); }
                @Override public void onSeekTo(long pos) { ctl(c, "seek", pos / 1000.0); }
            });
            s.setActive(true);
        }
        String title = st.optString("title"), by = st.optString("author");
        String sub = (by.isEmpty() ? "" : by + " · ") + "on " + d.optString("name");
        MediaMetadata.Builder md = new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, sub).putLong(MediaMetadata.METADATA_KEY_DURATION, (long) (st.optDouble("dur", 0) * 1000));
        String img = st.optString("img");
        if (!img.isEmpty() && !img.equals(artFor)) { artFor = img; art = null; new Thread(() -> { art = fetch(img); update(c); }).start(); }
        if (art != null && img.equals(artFor)) md.putBitmap(MediaMetadata.METADATA_KEY_ART, art);
        s.setMetadata(md.build());
        s.setPlaybackState(new PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO)
            .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, (long) (st.optDouble("t", 0) * 1000), playing ? 1f : 0f).build());
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CH) == null) nm.createNotificationChannel(new NotificationChannel(CH, "Playing on your other devices", NotificationManager.IMPORTANCE_LOW));
        Notification.Builder n = new Notification.Builder(c, CH).setSmallIcon(R.drawable.ic_waves).setContentTitle(title).setContentText(sub)
            .setStyle(new Notification.MediaStyle().setMediaSession(s.getSessionToken()).setShowActionsInCompactView(0, 1, 2))
            .addAction(new Notification.Action.Builder(Icon.createWithResource(c, android.R.drawable.ic_media_previous), "Previous", pi(c, "prev", 31)).build())
            .addAction(new Notification.Action.Builder(Icon.createWithResource(c, playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play), playing ? "Pause" : "Play", pi(c, "toggle", 32)).build())
            .addAction(new Notification.Action.Builder(Icon.createWithResource(c, android.R.drawable.ic_media_next), "Next", pi(c, "next", 33)).build())
            .setOngoing(playing).setShowWhen(false).setColor(0xFF30D158);
        if (art != null) n.setLargeIcon(art);
        nm.notify(NID, n.build());
    }
    static PendingIntent pi(Context c, String cmd, int rc) {
        return PendingIntent.getBroadcast(c, rc, new Intent(c, ActionReceiver.class).setAction("ctl").putExtra("to", target).putExtra("cmd", cmd), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
    static void ctl(Context c, String cmd, double t) {
        Hub.optimistic(target, cmd);
        String to = target;
        new Thread(() -> { try { Hub.send(c, to, new JSONObject().put("type", "ctl").put("cmd", cmd).put("t", t)); } catch (Exception ignored) {} }).start();
    }
    static Bitmap fetch(String img) {
        try (InputStream in = new URL(img.startsWith("http") ? img : Hub.root() + img).openStream()) { return BitmapFactory.decodeStream(in); } catch (Exception e) { return null; }
    }
    static synchronized void stop(Context c) {
        if (s != null) { s.setActive(false); s.release(); s = null; }
        c.getSystemService(NotificationManager.class).cancel(NID);
    }
}

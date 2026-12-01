package in.adi.jellstrip;

import android.content.ComponentName;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.util.List;

/** This phone as a remote-controllable device: what any app here is playing, media keys, volume, and "find my phone". */
final class Remote {
    static MediaController top(Context c) {
        try {
            List<MediaController> l = new java.util.ArrayList<>(c.getSystemService(MediaSessionManager.class).getActiveSessions(new ComponentName(c, NotifListener.class)));
            l.removeIf(m -> c.getPackageName().equals(m.getPackageName()));   // not our own mirror of the Mac
            for (MediaController m : l) { PlaybackState s = m.getPlaybackState(); if (s != null && s.getState() == PlaybackState.STATE_PLAYING) return m; }
            return l.isEmpty() ? null : l.get(0);
        } catch (SecurityException e) { return null; }
    }
    /** what's playing on the phone (Spotify, YouTube Music, adi...), for the hub */
    static JSONObject state(Context c) {
        MediaController m = top(c); if (m == null) return null;
        MediaMetadata md = m.getMetadata(); PlaybackState ps = m.getPlaybackState();
        if (md == null || md.getString(MediaMetadata.METADATA_KEY_TITLE) == null) return null;
        try {
            String app; try { app = c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(m.getPackageName(), 0)).toString(); } catch (Exception e) { app = m.getPackageName(); }
            long pos = ps == null ? 0 : ps.getPosition();
            if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING && ps.getLastPositionUpdateTime() > 0)
                pos += (long) ((android.os.SystemClock.elapsedRealtime() - ps.getLastPositionUpdateTime()) * ps.getPlaybackSpeed());
            String artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST); if (artist == null) artist = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
            return new JSONObject().put("kind", "song").put("id", m.getPackageName() + ":" + md.getString(MediaMetadata.METADATA_KEY_TITLE))
                .put("title", md.getString(MediaMetadata.METADATA_KEY_TITLE)).put("author", artist == null ? "" : artist).put("app", app)
                .put("t", pos / 1000).put("dur", md.getLong(MediaMetadata.METADATA_KEY_DURATION) / 1000)
                .put("playing", ps != null && ps.getState() == PlaybackState.STATE_PLAYING);
        } catch (Exception e) { return null; }
    }
    static void ctl(Context c, JSONObject msg) {
        String cmd = msg.optString("cmd"); AudioManager am = c.getSystemService(AudioManager.class);
        switch (cmd) {
            case "volup": am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI); return;
            case "voldown": am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI); return;
            case "volset": am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round((float) msg.optDouble("v", 0.5) * am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), AudioManager.FLAG_SHOW_UI); return;
            case "ring": ring(c); return;
            case "torch": case "torchon": case "torchoff": torch(c, cmd); return;
            case "stopring": stopRing(); return;
        }
        MediaController m = top(c); if (m == null) return;
        MediaController.TransportControls t = m.getTransportControls(); PlaybackState s = m.getPlaybackState();
        switch (cmd) {
            case "toggle": if (s != null && s.getState() == PlaybackState.STATE_PLAYING) t.pause(); else t.play(); break;
            case "play": t.play(); break;
            case "pause": t.pause(); break;
            case "next": t.skipToNext(); break;
            case "prev": t.skipToPrevious(); break;
            case "seek": t.seekTo((long) (msg.optDouble("t", 0) * 1000)); break;
        }
    }
    static boolean torchOn;
    static void torch(Context c, String cmd) {
        try {
            android.hardware.camera2.CameraManager cm = c.getSystemService(android.hardware.camera2.CameraManager.class);
            for (String id : cm.getCameraIdList()) {
                Boolean f = cm.getCameraCharacteristics(id).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (f != null && f) { torchOn = cmd.equals("torch") ? !torchOn : cmd.equals("torchon"); cm.setTorchMode(id, torchOn); return; }
            }
        } catch (Exception ignored) {}
    }
    /** this phone's address on the home Wi-Fi (for the Mac's screen mirroring) */
    static String lan() { return lan(HubService.inst); }
    /** the phone's Tailscale address (100.64/10), so the Mac and the server reach it from anywhere */
    static String tailscale() {
        try { for (java.net.NetworkInterface ni : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces()))
            for (java.net.InetAddress a : java.util.Collections.list(ni.getInetAddresses()))
                if (a instanceof java.net.Inet4Address) { String h = a.getHostAddress(); if (h.startsWith("100.")) { int b = Integer.parseInt(h.split("\\.")[1]); if (b >= 64 && b < 128) return h; } }
        } catch (Exception ignored) {}
        return "";
    }
    static String lan(Context c) {
        try {   // the Wi-Fi the phone is joined to (not its own hotspot, which is also a wlan)
            android.net.ConnectivityManager cm = c == null ? null : c.getSystemService(android.net.ConnectivityManager.class);
            if (cm != null) for (android.net.Network n : cm.getAllNetworks()) {
                android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc == null || !nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) continue;
                android.net.LinkProperties lp = cm.getLinkProperties(n); if (lp == null) continue;
                for (android.net.LinkAddress la : lp.getLinkAddresses()) if (la.getAddress() instanceof java.net.Inet4Address) return la.getAddress().getHostAddress();
            }
        } catch (Exception ignored) {}
        try {
            for (java.net.NetworkInterface ni : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                if (!ni.getName().equals("wlan0")) continue;
                for (java.net.InetAddress a : java.util.Collections.list(ni.getInetAddresses())) if (a instanceof java.net.Inet4Address) return a.getHostAddress();
            }
        } catch (Exception ignored) {}
        return "";
    }
    // find my phone: rings loudly (even on silent) for 30 seconds, or until stopped
    static Ringtone ringing; static final Handler h = new Handler(Looper.getMainLooper());
    static void ring(Context c) {
        h.post(() -> {
            stopRing();
            AudioManager am = c.getSystemService(AudioManager.class);
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
            ringing = RingtoneManager.getRingtone(c, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE));
            if (ringing == null) return;
            ringing.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
            ringing.setLooping(true); ringing.play();
            h.postDelayed(Remote::stopRing, 30000);
        });
    }
    static void stopRing() { if (ringing != null) { try { ringing.stop(); } catch (Exception ignored) {} ringing = null; } }
}

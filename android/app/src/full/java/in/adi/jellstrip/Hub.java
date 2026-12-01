package in.adi.jellstrip;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** The JellsTrip hub on the home server: who is online, what they play, and messages between devices. */
public final class Hub {
    static final String[] BASES = {"https://yt.adi.arpa/hub", "http://192.168.1.90/hub", "http://100.90.206.118/hub"};
    static volatile String base = BASES[0];
    static volatile boolean online;
    static volatile JSONArray devices = new JSONArray(); static volatile long devAt;
    /** seconds since this device last told the server what it plays (a Mac that is really playing reports every few seconds) */
    static double stateAge(String id) { JSONObject d = device(id); return d == null ? 999 : d.optDouble("sage", 0) + (System.currentTimeMillis() - devAt) / 1000.0; }
    /** playing for real: it says so, and it said so recently */
    static boolean playing(String id, JSONObject st) { JSONObject d = device(id); return st != null && st.optBoolean("playing") && (d == null || !"mac".equals(d.optString("kind")) || (!d.optBoolean("frozen") && stateAge(id) < 75)); }
    static String kind(String id) { JSONObject d = device(id); return d == null ? "" : d.optString("kind"); }
    static volatile String lastRemoteClip = "", lastSentClip = "";
    static final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("jellstrip", Context.MODE_PRIVATE); }
    static String id(Context c) {
        SharedPreferences p = prefs(c); String id = p.getString("id", null);
        if (id == null) { id = "phone-" + Long.toString(Math.abs(new java.security.SecureRandom().nextLong()), 36).substring(0, 10); p.edit().putString("id", id).apply(); }
        return id;
    }
    static String name(Context c) {
        String n = Settings.Global.getString(c.getContentResolver(), Settings.Global.DEVICE_NAME);
        return n != null && !n.isEmpty() ? n : Build.MANUFACTURER + " " + Build.MODEL;
    }
    static void changed() { for (Runnable r : listeners) r.run(); }
    /** what plays on the Mac, the same answer for the widget, the dock and the Mac card:
     *  the Mac's own Now Playing, else adi@yt playing in a browser. Returns {deviceId, state} or null. */
    static Object[] macMedia() {
        JSONArray a = devices; JSONObject mac = null, web = null;
        for (int i = 0; i < a.length(); i++) {
            JSONObject d = a.optJSONObject(i); if (d == null || !d.optBoolean("online")) continue;
            JSONObject st = d.optJSONObject("state"); boolean has = st != null && !st.optString("title").isEmpty();
            if ("mac".equals(d.optString("kind")) && has) mac = d;
            if ("web".equals(d.optString("kind")) && has && (web == null || st.optBoolean("playing"))) web = d;
        }
        JSONObject d = mac != null && (mac.optJSONObject("state").optBoolean("playing") || web == null || !web.optJSONObject("state").optBoolean("playing")) ? mac : web;
        return d == null ? null : new Object[]{d.optString("id"), d.optJSONObject("state")};
    }
    /** flip play/pause on our copy right away (the device's own report follows a moment later) */
    static void optimistic(String id, String cmd) {
        JSONObject d = device(id); JSONObject st = d == null ? null : d.optJSONObject("state"); if (st == null) return;
        try {
            if ("toggle".equals(cmd)) st.put("playing", !st.optBoolean("playing"));
            else if ("play".equals(cmd)) st.put("playing", true); else if ("pause".equals(cmd)) st.put("playing", false); else return;
        } catch (Exception ignored) {}
        changed();
    }

    /** one request; returns the JSON body with "_code" added (0 when the server could not be reached) */
    static JSONObject call(String method, String path, JSONObject body, int timeoutMs) {
        JSONObject out;
        try {
            HttpURLConnection h = (HttpURLConnection) new URL(base + path).openConnection();
            h.setRequestMethod(method); h.setConnectTimeout(Math.min(timeoutMs, 6000)); h.setReadTimeout(timeoutMs); h.setUseCaches(false);
            if (body != null) {
                byte[] b = body.toString().getBytes("UTF-8"); h.setDoOutput(true);
                h.setRequestProperty("Content-Type", "application/json"); h.setFixedLengthStreamingMode(b.length);
                try (OutputStream o = h.getOutputStream()) { o.write(b); }
            }
            int code = h.getResponseCode();
            InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
            String s = in == null ? "" : read(in);
            out = s.trim().startsWith("{") ? new JSONObject(s) : new JSONObject();
            out.put("_code", code); h.disconnect();
        } catch (Exception e) {
            out = new JSONObject(); try { out.put("_code", 0); } catch (Exception ignored) {}
        }
        return out;
    }
    static String read(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] buf = new byte[16384]; int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n); in.close(); return b.toString("UTF-8");
    }
    /** the proper name first; the LAN and Tailscale addresses when the phone can't use it */
    static void pickBase() {
        for (String b : BASES) { base = b; if (call("GET", "/health", null, 4000).optInt("_code") == 200) return; }
        base = BASES[0];
    }
    static String root() { return base.endsWith("/hub") ? base.substring(0, base.length() - 4) : base; }

    static boolean hello(Context c) {
        try {
            JSONObject j = new JSONObject().put("id", id(c)).put("name", name(c)).put("kind", "phone")
                .put("caps", new JSONArray().put("share").put("clip").put("notify").put("control").put("calls").put("ring").put("play").put("audio").put("video"));
            online = call("POST", "/hello", j, 8000).optInt("_code") == 200;
        } catch (Exception e) { online = false; }
        return online;
    }
    static boolean send(Context c, String to, JSONObject m) {
        try { m.put("from", id(c)).put("to", to); } catch (Exception ignored) {}
        return call("POST", "/send", m, 15000).optInt("_code") == 200;
    }
    static JSONObject msg(String... kv) {
        JSONObject j = new JSONObject();
        try { for (int i = 0; i + 1 < kv.length; i += 2) j.put(kv[i], kv[i + 1]); } catch (Exception ignored) {}
        return j;
    }
    /** online devices other than this one that can take a capability (share, clip, control...) */
    static List<JSONObject> targets(Context c, String cap) {
        List<JSONObject> out = new ArrayList<>(); String me = id(c); JSONArray a = devices;
        for (int i = 0; i < a.length(); i++) {
            JSONObject d = a.optJSONObject(i); if (d == null || me.equals(d.optString("id")) || !d.optBoolean("online")) continue;
            JSONArray caps = d.optJSONArray("caps"); boolean ok = false;
            for (int k = 0; caps != null && k < caps.length(); k++) if (cap.equals(caps.optString(k))) ok = true;
            if (ok) out.add(d);
        }
        return out;
    }
    static JSONObject device(String id) {
        JSONArray a = devices;
        for (int i = 0; i < a.length(); i++) { JSONObject d = a.optJSONObject(i); if (d != null && id.equals(d.optString("id"))) return d; }
        return null;
    }
    /** text to every other device's clipboard (the universal clipboard) */
    static int sendClip(Context c, String text) {
        if (text == null || text.isEmpty()) return 0;
        lastSentClip = text; int n = 0;
        for (JSONObject d : targets(c, "clip")) {
            JSONObject m = msg("type", "share", "what", "clip", "text", text);
            if (send(c, d.optString("id"), m)) n++;
        }
        return n;
    }
    static boolean sendText(Context c, String to, String text) {
        String t = text.trim();
        boolean link = t.matches("^https?://\\S+$");
        return send(c, to, link ? msg("type", "share", "what", "link", "url", t) : msg("type", "share", "what", "text", "text", t));
    }
    /** uploads a file (any content:// uri) to the hub and sends it to a device */
    static boolean sendFile(Context c, String to, Uri uri) {
        ContentResolver cr = c.getContentResolver(); String name = "file"; long size = -1;
        try (Cursor q = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (q != null && q.moveToFirst()) { if (!q.isNull(0)) name = q.getString(0); if (!q.isNull(1)) size = q.getLong(1); }
        } catch (Exception ignored) {}
        String type = cr.getType(uri); if (type == null) type = "application/octet-stream";
        java.io.File tmp = null;
        try {
            if (size < 0) { // the hub needs the length up front: copy it to the cache first
                tmp = new java.io.File(c.getCacheDir(), "up-" + System.nanoTime());
                try (InputStream in = cr.openInputStream(uri); OutputStream o = new java.io.FileOutputStream(tmp)) { byte[] buf = new byte[1 << 16]; int n; while ((n = in.read(buf)) > 0) o.write(buf, 0, n); }
                size = tmp.length(); uri = Uri.fromFile(tmp);
            }
            HttpURLConnection h = (HttpURLConnection) new URL(base + "/file?name=" + URLEncoder.encode(name, "UTF-8") + "&type=" + URLEncoder.encode(type, "UTF-8")).openConnection();
            h.setRequestMethod("POST"); h.setDoOutput(true); h.setConnectTimeout(6000); h.setReadTimeout(120000);
            h.setFixedLengthStreamingMode(size);
            try (InputStream in = cr.openInputStream(uri); OutputStream o = h.getOutputStream()) {
                byte[] buf = new byte[1 << 16]; int n; while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            }
            if (h.getResponseCode() != 200) return false;
            JSONObject f = new JSONObject(read(h.getInputStream()));
            JSONObject m = new JSONObject().put("type", "share").put("what", "file").put("file", f);
            return send(c, to, m);
        } catch (Exception e) { return false; }
        finally { if (tmp != null) tmp.delete(); }
    }
}

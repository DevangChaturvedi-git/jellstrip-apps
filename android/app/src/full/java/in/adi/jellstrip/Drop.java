package in.adi.jellstrip;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.List;

/** JellsTrip Drop: files from people who aren't on your server (you accept or decline), and public links for files you send them. */
public class Drop {
    static final String API = "https://yt.adi.arpa/drop/api";

    static JSONObject req(String method, String path, JSONObject body) {
        try {
            HttpURLConnection h = (HttpURLConnection) new URL(API + path).openConnection();
            h.setRequestMethod(method); h.setConnectTimeout(6000); h.setReadTimeout(15000);
            if (body != null) { h.setDoOutput(true); h.setRequestProperty("Content-Type", "application/json"); try (OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes("UTF-8")); } }
            int code = h.getResponseCode(); InputStream in = code < 400 ? h.getInputStream() : h.getErrorStream();
            JSONObject j = new JSONObject(in == null ? "{}" : Hub.read(in)); j.put("_code", code); return j;
        } catch (Exception e) { try { return new JSONObject().put("_code", 0).put("error", String.valueOf(e.getMessage())); } catch (Exception x) { return new JSONObject(); } }
    }

    static int nid(String id) { return 5000 + (id.hashCode() & 0xfff); }
    static String size(long n) { return n < 1 << 20 ? Math.max(1, n >> 10) + " KB" : n < 1L << 30 ? String.format("%.1f MB", n / 1048576.0) : String.format("%.2f GB", n / 1073741824.0); }

    /** someone wants to send you files: a heads-up with Accept / Decline, like AirDrop */
    static void offer(Context c, JSONObject m) {
        JSONObject o = m.optJSONObject("offer"); if (o == null) return;
        String id = o.optString("id"), from = o.optString("from", "Someone"); JSONArray fs = o.optJSONArray("files"); int n = fs == null ? 0 : fs.length();
        StringBuilder names = new StringBuilder();
        for (int i = 0; fs != null && i < Math.min(3, n); i++) names.append(i > 0 ? ", " : "").append(fs.optJSONObject(i).optString("name"));
        if (n > 3) names.append(" +").append(n - 3);
        Notification.Builder b = new Notification.Builder(c, HubService.CH_IN).setSmallIcon(R.drawable.ic_waves).setColor(0xFF30D158)
            .setContentTitle(from + " wants to send you " + o.optString("what", n + " files"))
            .setContentText(size(o.optLong("size")) + " · " + names)
            .setStyle(new Notification.BigTextStyle().bigText(names + "\n" + size(o.optLong("size")) + " · from outside your devices, via Drop"))
            .setCategory(Notification.CATEGORY_MESSAGE).setOngoing(true).setTimeoutAfter(15 * 60 * 1000)
            .addAction(new Notification.Action.Builder(null, "Decline", pi(c, id, false)).build())
            .addAction(new Notification.Action.Builder(null, "Accept", pi(c, id, true)).build());
        c.getSystemService(NotificationManager.class).notify(nid(id), b.build());
    }
    static PendingIntent pi(Context c, String id, boolean accept) {
        Intent i = new Intent(c, ActionReceiver.class).setAction("drop").putExtra("id", id).putExtra("accept", accept);
        return PendingIntent.getBroadcast(c, nid(id) * 2 + (accept ? 1 : 0), i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
    static void done(Context c, JSONObject m) { c.getSystemService(NotificationManager.class).cancel(nid(m.optString("id"))); }

    /** returns null when it worked, otherwise what went wrong */
    static String act(Context c, String id, boolean accept) {
        c.getSystemService(NotificationManager.class).cancel(nid(id));
        try {
            JSONObject r = req("POST", "/offer/" + id + "/" + (accept ? "accept" : "decline"), new JSONObject().put("device", Hub.id(c)).put("name", Hub.name(c)));
            return r.optInt("_code") == 200 ? null : r.optString("error", "Couldn’t reach your server");
        } catch (Exception e) { return "Couldn’t reach your server"; }
    }

    /** upload files and return a public link anyone can open (expires after `days`), or null */
    static String link(Context c, List<Uri> files, int days) {
        try {
            JSONObject l = req("POST", "/link", new JSONObject().put("days", days));
            if (l.optInt("_code") != 200) return null;
            String id = l.optString("id"); ContentResolver cr = c.getContentResolver();
            for (Uri u : files) {
                String name = "file"; long size = -1;
                try (Cursor q = cr.query(u, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
                    if (q != null && q.moveToFirst()) { if (!q.isNull(0)) name = q.getString(0); if (!q.isNull(1)) size = q.getLong(1); }
                } catch (Exception ignored) {}
                String type = cr.getType(u); if (type == null) type = "application/octet-stream";
                java.io.File tmp = null;
                if (size < 0) {   // unknown size: spool to a temp file first so the server gets an exact length
                    tmp = java.io.File.createTempFile("drop", null, c.getCacheDir());
                    try (InputStream in = cr.openInputStream(u); OutputStream o = new java.io.FileOutputStream(tmp)) { byte[] b = new byte[1 << 16]; int k; while ((k = in.read(b)) > 0) o.write(b, 0, k); }
                    size = tmp.length();
                }
                HttpURLConnection h = (HttpURLConnection) new URL(API + "/link/" + id + "?name=" + URLEncoder.encode(name, "UTF-8") + "&type=" + URLEncoder.encode(type, "UTF-8")).openConnection();
                h.setRequestMethod("PUT"); h.setDoOutput(true); h.setFixedLengthStreamingMode(size); h.setConnectTimeout(6000); h.setReadTimeout(120000);
                try (InputStream in = tmp != null ? new java.io.FileInputStream(tmp) : cr.openInputStream(u); OutputStream o = h.getOutputStream()) {
                    byte[] b = new byte[1 << 16]; int k; while ((k = in.read(b)) > 0) o.write(b, 0, k);
                }
                int code = h.getResponseCode(); if (tmp != null) tmp.delete();
                if (code != 200) return null;
            }
            return l.optString("url");
        } catch (Exception e) { return null; }
    }
}

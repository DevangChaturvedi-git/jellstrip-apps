package in.adi.jellstrip;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The server's Homepage as a section of the Devices screen: every service, live status, one tap to open.
 *  Data: /adi/services.json, rebuilt every minute on the server from the Homepage config. */
final class HomeLab {
    static volatile JSONObject data; static volatile long at; static volatile boolean busy;
    static final Map<String, Bitmap> icons = Collections.synchronizedMap(new HashMap<>());
    static final Set<String> loading = Collections.synchronizedSet(new HashSet<>());

    static byte[] getBytes(String u) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(u).openConnection(); h.setConnectTimeout(4000); h.setReadTimeout(8000);
        try (InputStream in = h.getInputStream(); ByteArrayOutputStream o = new ByteArrayOutputStream()) {
            byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0) o.write(b, 0, n); return o.toByteArray();
        } finally { h.disconnect(); }
    }
    static void refresh(Runnable done) {
        if (busy) return; busy = true;
        new Thread(() -> {
            try { data = new JSONObject(new String(getBytes(Hub.root() + "/adi/services.json"), "UTF-8")); at = System.currentTimeMillis(); } catch (Exception ignored) {}
            busy = false; done.run();
        }).start();
    }
    static String iconUrl(String i) {
        if (i == null || i.isEmpty()) return ""; if (i.startsWith("http")) return i;
        return "https://cdn.jsdelivr.net/gh/homarr-labs/dashboard-icons/png/" + i.replace(".svg", "").replace(".png", "") + ".png";
    }
    static void loadIcon(String url, ImageView v) {
        if (url.isEmpty()) return;
        Bitmap c = icons.get(url); if (c != null) { v.setImageBitmap(c); return; }
        if (!loading.add(url)) return;
        new Thread(() -> {
            try { byte[] raw = getBytes(url); Bitmap b = BitmapFactory.decodeByteArray(raw, 0, raw.length); if (b != null) { icons.put(url, b); v.post(() -> v.setImageBitmap(b)); } } catch (Exception ignored) {}
            loading.remove(url);
        }).start();
    }
    static final String[][] PKGS = {
        {"jellyfin", "org.jellyfin.mobile"}, {"immich", "app.alextran.immich"}, {"home assistant", "io.homeassistant.companion.android"},
        {"adguard", "com.adguard.android"}, {"grafana", "com.grafana.mobile"}, {"proxmox", "com.proxmox.app"},
        {"navidrome", "org.d7z.symfonium"}, {"tailscale", "com.tailscale.ipn"}, {"portainer", "io.portainer.mobile"}
    };

    static String installedFor(Activity a, String name) {
        android.content.pm.PackageManager pm = a.getPackageManager();
        String n = name.toLowerCase();
        for (String[] k : PKGS) if (n.contains(k[0]) && pm.getLaunchIntentForPackage(k[1]) != null) return k[1];
        try {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(q, 0)) {
                String l = String.valueOf(r.loadLabel(pm)).toLowerCase().trim();
                if (l.length() < 4 || l.equals("jellstrip")) continue;
                if (l.equals(n) || (n.length() >= 4 && (n.equals(l) || l.startsWith(n + " ") || n.startsWith(l + " ")))) return r.activityInfo.packageName;
            }
        } catch (Exception ignored) {}
        return null;
    }

    static void open(Activity a, JSONObject s) {
        String h = s.optString("href"); if (h.isEmpty()) return;
        if (h.contains("music.adi.arpa") || h.contains("yt.adi.arpa") || s.optString("name").equalsIgnoreCase("adi@yt")) { a.startActivity(new Intent(a, adi.yt.YtActivity.class)); return; }
        try {
            String pkg = installedFor(a, s.optString("name"));
            if (pkg != null) { Intent i = a.getPackageManager().getLaunchIntentForPackage(pkg); if (i != null) { a.startActivity(i); return; } }
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(h)));
        } catch (Exception e) { Toast.makeText(a, "No app can open this", Toast.LENGTH_SHORT).show(); }
    }

    static View build(Activity a) {
        LinearLayout box = new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(0, Ui.dp(a, 12), 0, 0);
        JSONObject d = data;
        List<JSONObject> watched = new ArrayList<>(), down = new ArrayList<>(); int up = 0;
        JSONArray gs = d == null ? null : d.optJSONArray("groups");
        for (int i = 0; gs != null && i < gs.length(); i++) {
            JSONArray items = gs.optJSONObject(i).optJSONArray("items");
            for (int k = 0; items != null && k < items.length(); k++) {
                JSONObject s = items.optJSONObject(k);
                if (s == null || s.isNull("up") || stopped(s)) continue;
                watched.add(s); if (s.optBoolean("up")) up++; else down.add(s);
            }
        }
        // header as in the design: a dotted heading, the count on the right
        LinearLayout head = new LinearLayout(a); head.setGravity(Gravity.BOTTOM);
        head.addView(Ui.title(a, "Services", 26), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView st = Ui.mono(a, d == null ? "LOADING" : "ADI@NAS · " + up + " / " + watched.size() + " UP", 10, d != null && !down.isEmpty() ? 0xFFFF9F0A : 0xFF8E8E93); st.setLetterSpacing(0.1f); st.setPadding(0, 0, 0, Ui.dp(a, 4)); head.addView(st);
        box.addView(head); box.addView(new View(a), new LinearLayout.LayoutParams(1, Ui.dp(a, 10)));
        if (d == null) return box;

        // anything not answering goes first
        for (JSONObject s : down) {
            LinearLayout r = new LinearLayout(a); r.setGravity(Gravity.CENTER_VERTICAL); r.setBackground(Ui.round(0x22FF453A, Ui.dp(a, 16)));
            r.setPadding(Ui.dp(a, 14), Ui.dp(a, 11), Ui.dp(a, 14), Ui.dp(a, 11));
            r.addView(Ui.text(a, s.optString("name"), 14, 0xFFFFFFFF, true), new LinearLayout.LayoutParams(0, -2, 1f));
            TextView o = Ui.mono(a, "NOT ANSWERING", 10, 0xFFFF453A); r.addView(o);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = Ui.dp(a, 6);
            r.setOnClickListener(v -> open(a, s)); box.addView(r, lp);
        }
        for (int i = 0; gs != null && i < gs.length(); i++) {
            JSONObject g = gs.optJSONObject(i); JSONArray items = g.optJSONArray("items"); List<JSONObject> shown = new ArrayList<>();
            for (int k = 0; items != null && k < items.length(); k++) { JSONObject s = items.optJSONObject(k); if (s != null && !s.optString("href").isEmpty()) shown.add(s); }
            if (shown.isEmpty()) continue;
            TextView gl = Ui.mono(a, g.optString("name").toUpperCase(), 10, 0xFF8E8E93); gl.setLetterSpacing(0.14f); gl.setPadding(Ui.dp(a, 4), Ui.dp(a, 18), 0, Ui.dp(a, 8)); box.addView(gl);
            GridLayout grid = new GridLayout(a); grid.setColumnCount(3);
            for (JSONObject s : shown) grid.addView(tile(a, s), cell(a));
            box.addView(grid);
        }
        TextView t = Ui.mono(a, "UPDATED " + android.text.format.DateFormat.format("HH:mm", d.optLong("at") * 1000) + " · TAP TO OPEN · HOLD FOR ADDRESS", 9, 0x40FFFFFF); t.setLetterSpacing(0.12f); t.setPadding(Ui.dp(a, 4), Ui.dp(a, 16), 0, 0); box.addView(t);
        return box;
    }
    /** switched off on purpose (a stopped container), not broken */
    static boolean stopped(JSONObject s) { String st = s.optString("state"); return st.equals("exited") || st.equals("created") || st.equals("paused"); }
    static GridLayout.LayoutParams cell(Activity a) {
        GridLayout.LayoutParams gl = new GridLayout.LayoutParams(); gl.width = 0; gl.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
        int m = Ui.dp(a, 4); gl.setMargins(m, m, m, m); return gl;
    }
    static View tile(Activity a, JSONObject s) {
        LinearLayout t = new LinearLayout(a); t.setOrientation(LinearLayout.VERTICAL); t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setBackground(Ui.gcard(a, 18));
        t.setPadding(Ui.dp(a, 6), Ui.dp(a, 14), Ui.dp(a, 6), Ui.dp(a, 12));
        ImageView ic = new ImageView(a); ic.setScaleType(ImageView.ScaleType.FIT_CENTER); t.addView(ic, new LinearLayout.LayoutParams(Ui.dp(a, 34), Ui.dp(a, 34)));
        loadIcon(iconUrl(s.optString("icon")), ic);
        TextView nm = Ui.text(a, s.optString("name"), 11, 0xFFFFFFFF, false); nm.setMaxLines(1); nm.setEllipsize(TextUtils.TruncateAt.END); nm.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-1, -2); nl.topMargin = Ui.dp(a, 8); t.addView(nm, nl);
        LinearLayout stl = new LinearLayout(a); stl.setGravity(Gravity.CENTER); View dot = new View(a);
        boolean off = stopped(s); if (off) t.setAlpha(0.5f);
        int c = off || s.isNull("up") ? 0x44FFFFFF : s.optBoolean("up") ? Ui.GREEN : 0xFFFF453A; dot.setBackground(Ui.circle(c));
        stl.addView(dot, new LinearLayout.LayoutParams(Ui.dp(a, 5), Ui.dp(a, 5)));
        String stLine = off ? "  STOPPED" : "unhealthy".equals(s.optString("state")) ? "  UNHEALTHY" : s.isNull("up") ? "  —" : s.optBoolean("up") ? (s.optInt("ms") > 0 ? "  " + s.optInt("ms") + " MS" : "  RUNNING") : "  OFFLINE";
        TextView ms = Ui.mono(a, stLine, 9, 0xFF8E8E93); stl.addView(ms);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2); sl.topMargin = Ui.dp(a, 3); t.addView(stl, sl);
        t.setOnTouchListener((v, e) -> { int ac = e.getActionMasked(); if (ac == android.view.MotionEvent.ACTION_DOWN) v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90).start(); else if (ac == android.view.MotionEvent.ACTION_UP || ac == android.view.MotionEvent.ACTION_CANCEL) v.animate().scaleX(1f).scaleY(1f).setDuration(160).start(); return false; });
        t.setOnClickListener(v -> open(a, s));
        t.setOnLongClickListener(v -> {
            String href = s.optString("href");
            Ui.sheet(a, href.replace("https://", "").replace("http://", ""), s.optString("name"), new String[]{"Open", "Copy address"}, new int[]{R.drawable.d_open, R.drawable.d_copy}, -1, k -> {
                if (k == 0) open(a, s); else { a.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("address", href)); Toast.makeText(a, "Copied", Toast.LENGTH_SHORT).show(); }
            });
            return true; });
        return t;
    }
}

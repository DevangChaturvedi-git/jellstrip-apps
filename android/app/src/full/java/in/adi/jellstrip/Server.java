package in.adi.jellstrip;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** The server's live numbers (CPU, memory, temperature, disks, containers) and the notification history, both from the hub. */
final class Server {
    static volatile JSONObject data; static volatile JSONArray notes = new JSONArray(); static volatile boolean busy;
    static void refresh(Runnable done) {
        if (busy) return; busy = true;
        new Thread(() -> {
            JSONObject s = Hub.call("GET", "/server", null, 6000); if (s != null && s.has("cpu")) data = s;
            JSONObject n = Hub.call("GET", "/notes?n=120", null, 6000); if (n != null && n.optJSONArray("notes") != null) notes = n.optJSONArray("notes");
            busy = false; done.run();
        }).start();
    }
    static String gb(long b) { double g = b / 1073741824.0; return g >= 1000 ? String.format(java.util.Locale.US, "%.1f TB", g / 1024) : String.format(java.util.Locale.US, g >= 100 ? "%.0f GB" : "%.1f GB", g); }
    static String ago(long s) { return s < 3600 ? s / 60 + "m" : s < 86400 ? s / 3600 + "h" : s / 86400 + "d " + (s % 86400) / 3600 + "h"; }

    /** the server card: three dotted gauges, then disks and machines */
    static View card(Activity a) {
        JSONObject d = data;
        LinearLayout c = new LinearLayout(a); c.setOrientation(LinearLayout.VERTICAL); c.setBackground(Ui.gcard(a, 32)); int p = Ui.dp(a, 18); c.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = Ui.dp(a, 12); c.setLayoutParams(lp);
        LinearLayout head = new LinearLayout(a); head.setGravity(Gravity.CENTER_VERTICAL);
        TextView h = Ui.mono(a, "SERVER", 10, Ui.DIM); h.setLetterSpacing(0.16f); head.addView(h, new LinearLayout.LayoutParams(0, -2, 1f));
        boolean fresh = d != null && System.currentTimeMillis() / 1000 - d.optLong("at") < 300;
        TextView up = Ui.mono(a, d == null ? "LOADING" : !fresh ? "NO RECENT DATA" : "UP " + ago(d.optLong("up")).toUpperCase(), 10, fresh ? Ui.GREEN : 0xFFFF9F0A); up.setLetterSpacing(0.12f); head.addView(up);
        c.addView(head);
        if (d == null) return c;
        JSONObject m = d.optJSONObject("mem"); long mt = m.optLong("total"), ma = m.optLong("avail"); int memPct = mt > 0 ? (int) (100 - ma * 100 / mt) : 0;
        int cpu = d.optInt("cpu"), temp = d.optInt("temp");
        LinearLayout g = new LinearLayout(a); g.setPadding(0, Ui.dp(a, 14), 0, Ui.dp(a, 4));
        gauge(a, g, "CPU", cpu, cpu + "", "%", "LOAD " + d.optString("load"), cpu >= 85);
        gauge(a, g, "MEMORY", memPct, memPct + "", "%", gb(mt - ma).replace(" GB", "") + "/" + gb(mt), memPct >= 90);
        gauge(a, g, "TEMP", Math.min(100, temp), temp + "", "°", temp >= 80 ? "HOT" : temp >= 65 ? "WARM" : "COOL", temp >= 80);
        c.addView(g);
        JSONArray ds = d.optJSONArray("disks");
        for (int i = 0; ds != null && i < ds.length(); i++) {
            JSONObject x = ds.optJSONObject(i); long sz = x.optLong("size"), us = x.optLong("used"); int pc = sz > 0 ? (int) (us * 100 / sz) : 0;
            String nm = "/".equals(x.optString("name")) ? "SYSTEM" : x.optString("name").replace("/mnt/", "").toUpperCase();
            c.addView(row(a, nm, gb(us) + " / " + gb(sz), pc, pc >= 90));
        }
        JSONObject sw = d.optJSONObject("swap");
        if (sw != null && sw.optLong("total") > 0) { long st = sw.optLong("total"), su = st - sw.optLong("free"); c.addView(row(a, "SWAP", gb(su) + " / " + gb(st), (int) (su * 100 / st), false)); }
        // machines
        LinearLayout ms = new LinearLayout(a); ms.setPadding(0, Ui.dp(a, 12), 0, 0); JSONArray cts = d.optJSONArray("cts");
        JSONObject dk = d.optJSONObject("docker");
        if (dk != null) ms.addView(chip(a, "APPS " + dk.optInt("up") + "/" + dk.optInt("all"), dk.optInt("up") > 0));
        for (int i = 0; cts != null && i < cts.length(); i++) { JSONObject x = cts.optJSONObject(i); ms.addView(chip(a, x.optString("name").toUpperCase(), "running".equals(x.optString("state")))); }
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(a); hs.setHorizontalScrollBarEnabled(false); hs.addView(ms); c.addView(hs);
        return c;
    }
    static void gauge(Activity a, LinearLayout g, String label, int level, String num, String unit, String sub, boolean bad) {
        LinearLayout col = new LinearLayout(a); col.setOrientation(LinearLayout.VERTICAL); col.setGravity(Gravity.CENTER_HORIZONTAL);
        android.widget.FrameLayout f = new android.widget.FrameLayout(a); int sz = Ui.dp(a, 92);
        f.addView(new DotRings(a, new int[]{Math.max(0, level)}, new int[]{bad ? Ui.RED : 0xFFFFFFFF}), new android.widget.FrameLayout.LayoutParams(sz, sz, Gravity.CENTER));
        LinearLayout nr = new LinearLayout(a); nr.setGravity(Gravity.CENTER);
        TextView n = Ui.title(a, num, 24); if (bad) n.setTextColor(Ui.RED); nr.addView(n); TextView u = Ui.mono(a, unit, 10, 0xFF8E8E93); u.setPadding(Ui.dp(a, 2), Ui.dp(a, 6), 0, 0); nr.addView(u);
        f.addView(nr, new android.widget.FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        col.addView(f, new LinearLayout.LayoutParams(sz, sz));
        TextView l = Ui.mono(a, label, 9, 0xFFFFFFFF); l.setLetterSpacing(0.14f); l.setGravity(Gravity.CENTER); l.setPadding(0, Ui.dp(a, 10), 0, 0); col.addView(l, new LinearLayout.LayoutParams(-1, -2));
        TextView s = Ui.mono(a, sub, 8, 0xFF8E8E93); s.setLetterSpacing(0.04f); s.setGravity(Gravity.CENTER); s.setMaxLines(1); s.setEllipsize(android.text.TextUtils.TruncateAt.END); s.setPadding(Ui.dp(a, 2), Ui.dp(a, 3), Ui.dp(a, 2), 0); col.addView(s, new LinearLayout.LayoutParams(-1, -2));
        g.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
    }
    static View row(Activity a, String name, String val, int pct, boolean bad) {
        LinearLayout r = new LinearLayout(a); r.setOrientation(LinearLayout.VERTICAL); r.setPadding(0, Ui.dp(a, 12), 0, 0);
        LinearLayout t = new LinearLayout(a);
        t.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = Ui.mono(a, name, 9.5f, 0xFFFFFFFF); n.setLetterSpacing(0.12f); t.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView vv = Ui.mono(a, val, 9.5f, 0xFF8E8E93); vv.setPadding(0, 0, Ui.dp(a, 10), 0); t.addView(vv);
        TextView pp = Ui.mono(a, pct + "%", 9.5f, bad ? Ui.RED : 0xFFFFFFFF); pp.setGravity(Gravity.END); t.addView(pp, new LinearLayout.LayoutParams(Ui.dp(a, 34), -2)); r.addView(t);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = Ui.dp(a, 7);
        r.addView(new DotBar(a, pct, 24, false), bl); return r;
    }
    static View chip(Activity a, String s, boolean on) {
        LinearLayout c = new LinearLayout(a); c.setGravity(Gravity.CENTER_VERTICAL); c.setBackground(Ui.round(Ui.CHIP, Ui.dp(a, 14))); c.setPadding(Ui.dp(a, 10), Ui.dp(a, 6), Ui.dp(a, 12), Ui.dp(a, 6));
        View dot = new View(a); dot.setBackground(Ui.circle(on ? Ui.GREEN : Ui.RED)); c.addView(dot, new LinearLayout.LayoutParams(Ui.dp(a, 6), Ui.dp(a, 6)));
        TextView t = Ui.mono(a, "  " + s, 9, 0xCCFFFFFF); t.setLetterSpacing(0.1f); c.addView(t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.rightMargin = Ui.dp(a, 6); c.setLayoutParams(lp); return c;
    }

    /** one notification, in full: what it was, when, to which device, the whole text; copy it or open what it points at */
    static void detail(Activity a, JSONObject x, boolean alert) {
        android.app.Dialog dg = new android.app.Dialog(a); dg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(a); root.setOrientation(LinearLayout.VERTICAL); int m = Ui.dp(a, 10); root.setPadding(m, 0, m, Ui.dp(a, 14));
        LinearLayout c = new LinearLayout(a); c.setOrientation(LinearLayout.VERTICAL); c.setBackground(Ui.gcard(a, 28)); int p = Ui.dp(a, 22); c.setPadding(p, p, p, Ui.dp(a, 16));
        String k = x.optString("kind"); long at = x.optLong("at");
        String kind = "notify".equals(k) ? (alert ? "SERVER ALERT" : "NOTIFICATION") : "file".equals(k) ? "FILE" : "url".equals(k) ? "LINK" : "TEXT";
        LinearLayout kr = new LinearLayout(a); kr.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(a); dot.setBackground(Ui.circle(alert ? Ui.RED : "notify".equals(k) ? 0xFFFFFFFF : Ui.GREEN)); LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(Ui.dp(a, 7), Ui.dp(a, 7)); dl.rightMargin = Ui.dp(a, 8); kr.addView(dot, dl);
        TextView kt = Ui.mono(a, kind, 9.5f, 0xFF8E8E93); kt.setLetterSpacing(0.14f); kr.addView(kt); c.addView(kr);
        TextView t = Ui.text(a, x.optString("title"), 20, 0xFFFFFFFF, true); t.setPadding(0, Ui.dp(a, 10), 0, 0); t.setTextIsSelectable(true); c.addView(t);
        String body = x.optString("body");
        if (!body.isEmpty()) {
            TextView b = Ui.text(a, body, 15, 0xD9FFFFFF, false); b.setLineSpacing(Ui.dp(a, 4), 1f); b.setTextIsSelectable(true); b.setPadding(0, Ui.dp(a, 10), 0, 0);
            android.widget.ScrollView sv = new android.widget.ScrollView(a); sv.addView(b);
            c.addView(sv, new LinearLayout.LayoutParams(-1, body.length() > 600 ? Ui.dp(a, 300) : -2));
        }
        LinearLayout meta = new LinearLayout(a); meta.setOrientation(LinearLayout.VERTICAL); meta.setPadding(0, Ui.dp(a, 18), 0, Ui.dp(a, 4));
        meta.addView(metaRow(a, "WHEN", android.text.format.DateFormat.format("EEE d MMM · HH:mm", at).toString().toUpperCase()));
        if (!x.optString("to").isEmpty()) meta.addView(metaRow(a, "TO", x.optString("to").replace("Devang's ", "").toUpperCase()));
        if (!x.optString("from").isEmpty()) meta.addView(metaRow(a, "FROM", x.optString("from").replace("Devang's ", "").toUpperCase()));
        c.addView(meta);
        String url = x.optString("url"); if (url.isEmpty() && body.matches("https?://\\S+")) url = body;
        LinearLayout btns = new LinearLayout(a); btns.setPadding(0, Ui.dp(a, 12), 0, 0);
        btns.addView(button(a, R.drawable.d_copy, "Copy", false, () -> { a.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("note", body.isEmpty() ? x.optString("title") : body)); android.widget.Toast.makeText(a, "Copied", android.widget.Toast.LENGTH_SHORT).show(); dg.dismiss(); }), new LinearLayout.LayoutParams(0, Ui.dp(a, 50), 1f));
        if (!url.isEmpty()) {
            final String u = url.startsWith("/") ? Hub.root() + url : url; View sp = new View(a); btns.addView(sp, new LinearLayout.LayoutParams(Ui.dp(a, 8), 1));
            btns.addView(button(a, R.drawable.d_open, "Open", true, () -> { try { a.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u))); } catch (Exception ignored) {} dg.dismiss(); }), new LinearLayout.LayoutParams(0, Ui.dp(a, 50), 1f));
        }
        c.addView(btns); root.addView(c);
        Ui.sheetShow(dg, root);
    }
    static View metaRow(Activity a, String k, String v) {
        LinearLayout r = new LinearLayout(a); r.setPadding(0, Ui.dp(a, 5), 0, Ui.dp(a, 5));
        TextView kk = Ui.mono(a, k, 9.5f, 0xFF8E8E93); kk.setLetterSpacing(0.12f); r.addView(kk, new LinearLayout.LayoutParams(Ui.dp(a, 64), -2));
        TextView vv = Ui.mono(a, v, 9.5f, 0xFFFFFFFF); vv.setLetterSpacing(0.08f); r.addView(vv); return r;
    }
    static View button(Activity a, int icon, String label, boolean main, Runnable r) {
        LinearLayout b = new LinearLayout(a); b.setGravity(Gravity.CENTER); b.setBackground(main ? Ui.round(0xFFFFFFFF, Ui.dp(a, 20)) : Ui.round(Ui.CHIP, Ui.dp(a, 20)));
        b.addView(Ui.icon(a, icon, 18, main ? 0xFF000000 : 0xFFFFFFFF), new LinearLayout.LayoutParams(Ui.dp(a, 18), Ui.dp(a, 18)));
        TextView t = Ui.text(a, label, 14, main ? 0xFF000000 : 0xFFFFFFFF, true); t.setPadding(Ui.dp(a, 8), 0, 0, 0); b.addView(t);
        b.setOnClickListener(v -> r.run()); return b;
    }
    /** every alert and everything sent to your devices, newest first, by day */
    static View inbox(Activity a) {
        LinearLayout box = new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL); JSONArray n = notes;
        LinearLayout hd = new LinearLayout(a); hd.setGravity(Gravity.CENTER_VERTICAL); hd.setPadding(Ui.dp(a, 4), 0, 0, Ui.dp(a, 6));
        TextView kk = Ui.mono(a, "FROM YOUR SERVER · " + n.length(), 10, 0xFF8E8E93); kk.setLetterSpacing(0.14f); hd.addView(kk, new LinearLayout.LayoutParams(0, -2, 1f));
        if (n.length() > 0) {
            TextView clr = Ui.mono(a, "CLEAR ALL", 10, 0xFFFFFFFF); clr.setLetterSpacing(0.12f); clr.setBackground(Ui.round(Ui.CHIP, Ui.dp(a, 16))); clr.setPadding(Ui.dp(a, 12), Ui.dp(a, 7), Ui.dp(a, 12), Ui.dp(a, 7));
            clr.setOnClickListener(v -> Ui.sheet(a, "Inbox", "Clear every notification?", new String[]{"Clear all"}, new int[]{R.drawable.d_trash}, 0, w -> new Thread(() -> {
                Hub.call("DELETE", "/notes", null, 6000); notes = new JSONArray(); Hub.changed(); }).start()));
            hd.addView(clr);
        }
        box.addView(hd);
        if (n.length() == 0) { TextView e = Ui.text(a, "Nothing here. Alerts from your server (a container down, the disk filling up, access requests, updates) show up here.", 14, Ui.DIM, false); e.setPadding(0, Ui.dp(a, 14), 0, 0); box.addView(e); return box; }
        String day = ""; LinearLayout card = null;
        for (int i = 0; i < n.length(); i++) {
            JSONObject x = n.optJSONObject(i); long at = x.optLong("at");
            String dd = android.text.format.DateUtils.isToday(at) ? "TODAY" : android.text.format.DateFormat.format("EEE d MMM", at).toString().toUpperCase();
            if (!dd.equals(day)) {
                day = dd; TextView h = Ui.mono(a, dd, 10, Ui.DIM); h.setLetterSpacing(0.16f); h.setPadding(Ui.dp(a, 4), Ui.dp(a, i == 0 ? 6 : 18), 0, Ui.dp(a, 8)); box.addView(h);
                card = new LinearLayout(a); card.setOrientation(LinearLayout.VERTICAL); card.setBackground(Ui.gcard(a, 24)); card.setPadding(Ui.dp(a, 16), Ui.dp(a, 4), Ui.dp(a, 16), Ui.dp(a, 4)); box.addView(card);
            }
            String k = x.optString("kind"), title = x.optString("title"), body = x.optString("body");
            boolean alert = "notify".equals(k) && (title + body).toLowerCase().matches(".*(down|not running|fail|error|full|offline|hot).*");
            LinearLayout r = new LinearLayout(a); r.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 12));
            View dot = new View(a); dot.setBackground(Ui.circle(alert ? Ui.RED : "notify".equals(k) ? 0xFFFFFFFF : Ui.GREEN)); LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(Ui.dp(a, 7), Ui.dp(a, 7)); dl.topMargin = Ui.dp(a, 6); dl.rightMargin = Ui.dp(a, 12); r.addView(dot, dl);
            LinearLayout tx = new LinearLayout(a); tx.setOrientation(LinearLayout.VERTICAL);
            TextView t = Ui.text(a, title, 14, 0xFFFFFFFF, true); t.setMaxLines(2); tx.addView(t);
            if (!body.isEmpty()) { TextView b = Ui.text(a, body, 13, Ui.DIM, false); b.setMaxLines(3); b.setEllipsize(android.text.TextUtils.TruncateAt.END); b.setPadding(0, Ui.dp(a, 2), 0, 0); tx.addView(b); }
            TextView w = Ui.mono(a, android.text.format.DateFormat.format("HH:mm", at) + "  ·  " + x.optString("to").replace("Devang's ", "").toUpperCase(), 8.5f, 0x66FFFFFF); w.setLetterSpacing(0.1f); w.setPadding(0, Ui.dp(a, 5), 0, 0); tx.addView(w);
            r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
            final boolean al = alert; r.setOnClickListener(v -> detail(a, x, al));
            if (card.getChildCount() > 0) { View sep = new View(a); sep.setBackgroundColor(0x12FFFFFF); card.addView(sep, new LinearLayout.LayoutParams(-1, 1)); }
            card.addView(r);
        }
        return box;
    }
}

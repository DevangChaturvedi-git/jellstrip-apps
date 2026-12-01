package in.adi.jellstrip;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The Mac's controls, shared by its card and the full-screen dock: switches, sliders, favourite and open apps, shortcuts.
 *  What shows is yours to pick (Customize). */
final class MacPanel {
    /** key, label — everything that can be shown */
    static final String[][] ITEMS = {
        {"media", "Media controls"}, {"audio", "Phone audio to Mac"}, {"lock", "Lock"}, {"ring", "Find my Mac"},
        {"wifi", "Wi-Fi"}, {"bt", "Bluetooth"}, {"dark", "Dark mode"}, {"awake", "Keep awake"}, {"mute", "Mute"},
        {"vol", "Volume slider"}, {"bri", "Brightness slider"},
        {"dock", "Favourite apps"}, {"run", "Open apps (dock)"}, {"keys", "Shortcuts (dock)"}, {"acc", "Connected to the Mac"}};
    static final Map<String, Bitmap> ICONS = new HashMap<>(); static volatile int iconVer = -1; static volatile boolean fetching;
    static volatile boolean touching;

    static Set<String> hidden(Activity a) { return new HashSet<>(Hub.prefs(a).getStringSet("mac_hidden", new HashSet<>())); }
    static boolean shown(Activity a, String k) { return !hidden(a).contains(k); }

    static void ctl(Activity a, String id, String cmd) { Hub.optimistic(id, cmd); new Thread(() -> Hub.send(a, id, Hub.msg("type", "ctl", "cmd", cmd))).start(); }
    static void ctlV(Activity a, String id, String cmd, double v) {
        new Thread(() -> { try { Hub.send(a, id, new JSONObject().put("type", "ctl").put("cmd", cmd).put("v", v)); } catch (Exception ignored) {} }).start();
    }

    /** app icons come from the Mac through the hub, fetched again only when they change */
    static void icons(String id, int iv) {
        if (iv == iconVer || fetching) return; fetching = true;
        new Thread(() -> {
            JSONObject r = Hub.call("GET", "/icons?id=" + id, null, 10000); JSONObject ic = r.optJSONObject("icons");
            if (ic != null) {
                for (java.util.Iterator<String> it = ic.keys(); it.hasNext(); ) {
                    String n = it.next();
                    try { byte[] b = Base64.decode(ic.optString(n), 0); Bitmap bm = BitmapFactory.decodeByteArray(b, 0, b.length); if (bm != null) synchronized (ICONS) { ICONS.put(n, bm); } } catch (Exception ignored) {}
                }
                iconVer = r.optInt("iv", iv); Hub.changed();
            }
            fetching = false;
        }).start();
    }

    static final int[] ACCENT = {Ui.BLUE, Ui.BLUE, 0xFF5E5CE6, 0xFFFF9F0A, 0xFFFF453A};
    /** the Mac's controls; dock = the full-screen dock (every favourite, open apps, shortcuts), else the compact card */
    static void build(Activity a, LinearLayout c, JSONObject d, boolean dock, Runnable rerender) {
        String id = d.optString("id"); JSONObject tg = d.optJSONObject("tg"); Set<String> h = hidden(a);
        if (tg == null) return;
        icons(id, d.optInt("iv"));
        boolean wide = a.getResources().getConfiguration().screenWidthDp > 600;
        // switches: round tiles, coloured when on
        String[][] sw = {{"wifi", "Wi-Fi"}, {"bt", "Bluetooth"}, {"dark", "Dark"}, {"awake", "Awake"}, {"mute", "Mute"}};
        int[] swIc = {R.drawable.i_wifi, R.drawable.i_bt, R.drawable.i_dark, R.drawable.i_awake, R.drawable.i_mute};
        if (dock) c.addView(label(a, "Controls", null));
        LinearLayout tiles = row(a, dock ? 0 : 16);
        for (int i = 0; i < sw.length; i++) {
            String k = sw[i][0]; if (!tg.has(k) || h.contains(k)) continue;
            boolean isOn = tg.optBoolean(k);
            tiles.addView(Ui.tile(a, swIc[i], sw[i][1], isOn, ACCENT[i], () -> { try { tg.put(k, !isOn); } catch (Exception ignored) {} ctl(a, id, "tg:" + k + ":" + (isOn ? "0" : "1")); rerender.run(); }), weight());
        }
        if (tiles.getChildCount() > 0) c.addView(tiles);
        if (dock) {
            LinearLayout t2 = row(a, 16);
            if (!h.contains("lock")) t2.addView(Ui.tile(a, R.drawable.i_lock, "Lock", false, 0, () -> ctl(a, id, "lock")), weight());
            if (!h.contains("audio")) t2.addView(Ui.tile(a, R.drawable.i_speaker, "Audio", AudioTile.on, 0, () -> { AudioTile.on = !AudioTile.on; ctl(a, id, AudioTile.on ? "phoneaudioon" : "phoneaudiooff"); rerender.run(); }), weight());
            if (!h.contains("ring")) t2.addView(Ui.tile(a, R.drawable.i_bell, "Find", false, 0, () -> ctl(a, id, "ring")), weight());
            for (int i = t2.getChildCount(); i < 5 && t2.getChildCount() > 0; i++) t2.addView(new View(a), weight());
            if (t2.getChildCount() > 0) c.addView(t2);
        }
        // sliders
        if (tg.has("vol") && !h.contains("vol")) c.addView(bar(a, R.drawable.i_volup, tg.optInt("vol"), v -> ctlV(a, id, "volset", v)));
        if (tg.has("bri") && !h.contains("bri")) c.addView(bar(a, R.drawable.i_sun, tg.optInt("bri"), v -> ctlV(a, id, "briset", v)));
        // favourites: four on the card, all of them in the dock
        JSONArray dockApps = tg.optJSONArray("dock");
        if (dock && !h.contains("dock") && dockApps != null) {
            c.addView(label(a, "Favourites", () -> editDock(a, id, tg)));
            int cols = dock ? (wide ? 8 : 5) : 4, n = dock ? dockApps.length() : Math.min(4, dockApps.length());
            GridLayout ag = grid(a, cols);
            for (int i = 0; i < n; i++) { String nm = dockApps.optString(i); ag.addView(app(a, nm, dock, () -> ctl(a, id, "open:" + nm), null), cell(a)); }
            if (!dock) { LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = Ui.dp(a, 14); c.addView(ag, lp); } else c.addView(ag);
        }
        // open apps, each with a close button (dock only)
        JSONArray run = tg.optJSONArray("run");
        if (dock && !h.contains("run") && run != null && run.length() > 0) {
            c.addView(label(a, "Open on the Mac", null));
            GridLayout ag = grid(a, wide ? 8 : 5);
            for (int i = 0; i < run.length(); i++) {
                String nm = run.optString(i);
                ag.addView(app(a, nm, true, () -> ctl(a, id, "open:" + nm), () -> { ctl(a, id, "quit:" + nm); remove(run, nm); rerender.run(); }), cell(a));
            }
            c.addView(ag);
        }
        // shortcuts (dock only)
        if (dock && !h.contains("keys")) {
            c.addView(label(a, "Shortcuts", null));
            LinearLayout kr = row(a, 4);
            Object[][] keys = {{R.drawable.i_windows, "Mission", "mission"}, {R.drawable.i_search, "Spotlight", "spotlight"}, {R.drawable.i_grid, "Apps", "launchpad"},
                               {R.drawable.i_desktop, "Desktop", "desktop"}, {R.drawable.i_shot, "Capture", "shot"}};
            for (Object[] k : keys) kr.addView(Ui.tile(a, (Integer) k[0], (String) k[1], false, 0, () -> ctl(a, id, (String) k[2])), weight());
            c.addView(kr);
        }
        // what is connected to the Mac
        JSONArray acc = d.optJSONArray("acc");
        if (dock && !h.contains("acc") && acc != null && acc.length() > 0) {
            c.addView(label(a, "Bluetooth on this Mac", null));
            LinearLayout card = new LinearLayout(a); card.setOrientation(LinearLayout.VERTICAL); card.setBackground(Ui.gcard(a, 24)); int pp = Ui.dp(a, 16); card.setPadding(pp, Ui.dp(a, 4), pp, Ui.dp(a, 4));
            for (int i = 0; i < acc.length(); i++) {
                JSONObject x = acc.optJSONObject(i); if (x == null) continue; Bats.E e = Bats.acc(a, x);
                if (Bats.set(a, "bat_hide").contains(e.key)) continue;
                LinearLayout r = new LinearLayout(a); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(0, Ui.dp(a, 11), 0, Ui.dp(a, 11));
                ImageView ic = Ui.icon(a, e.icon, 20, 0xFFFFFFFF); LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(Ui.dp(a, 20), Ui.dp(a, 20)); il.rightMargin = Ui.dp(a, 14); r.addView(ic, il);
                LinearLayout tx = new LinearLayout(a); tx.setOrientation(LinearLayout.VERTICAL);
                TextView tn = Ui.text(a, e.name, 14, 0xFFFFFFFF, false); tn.setMaxLines(1); tx.addView(tn);
                if (!e.sub.isEmpty()) { TextView st = Ui.mono(a, e.sub, 10, e.l >= 0 && e.l <= 20 && !e.c ? Ui.RED : Ui.DIM); st.setLetterSpacing(0.08f); st.setPadding(0, Ui.dp(a, 3), 0, 0); tx.addView(st); }
                r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
                if (e.ac) { r.addView(Ui.icon(a, R.drawable.i_bolt, 14, Ui.GREEN)); TextView ac = Ui.title(a, "AC", 20); ac.setTextColor(Ui.GREEN); ac.setPadding(Ui.dp(a, 4), 0, 0, 0); r.addView(ac); }
                else if (e.l >= 0) { TextView n = Ui.title(a, String.valueOf(e.l), 22); n.setTextColor(Bats.color(e, 0xFFFFFFFF)); r.addView(n); TextView pc = Ui.mono(a, "%", 10, Ui.DIM); pc.setPadding(Ui.dp(a, 2), 0, 0, 0); r.addView(pc); }
                r.setOnLongClickListener(v -> { Bats.menu(a, e, () -> { if (a instanceof DockActivity) ((DockActivity) a).render(); }); return true; });
                if (card.getChildCount() > 0) { View sep = new View(a); sep.setBackgroundColor(0x12FFFFFF); card.addView(sep, new LinearLayout.LayoutParams(-1, 1)); }
                card.addView(r);
            }
            c.addView(card);
        }
    }
    static void remove(JSONArray arr, String v) { for (int i = arr.length() - 1; i >= 0; i--) if (v.equals(arr.optString(i))) arr.remove(i); }
    static LinearLayout row(Activity a, int top) { LinearLayout r = new LinearLayout(a); r.setPadding(0, Ui.dp(a, top), 0, 0); return r; }
    static LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1f); }

    interface V { void on(double v); }
    static View bar(Activity a, int icon, int val, V send) {
        PillSlider ps = new PillSlider(a, icon, val / 100.0, (v, done) -> send.on(v));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = Ui.dp(a, 12); ps.setLayoutParams(lp); return ps;
    }
    static View label(Activity a, String s, Runnable edit) {
        LinearLayout r = new LinearLayout(a); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(0, Ui.dp(a, 22), 0, Ui.dp(a, 8));
        TextView t = Ui.mono(a, s.toUpperCase(), 11, Ui.DIM); t.setLetterSpacing(0.12f);
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        if (edit != null) { TextView e = Ui.mono(a, "EDIT", 10, Ui.RED); e.setLetterSpacing(0.12f); e.setOnClickListener(v -> edit.run()); r.addView(e); }
        return r;
    }
    static GridLayout grid(Activity a, int cols) { GridLayout g = new GridLayout(a); g.setColumnCount(cols); return g; }
    static GridLayout.LayoutParams cell(Activity a) {
        GridLayout.LayoutParams gl = new GridLayout.LayoutParams(); gl.width = 0; gl.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f); gl.setMargins(0, Ui.dp(a, 4), 0, Ui.dp(a, 8)); return gl;
    }
    /** an app: its real Mac icon (or a quiet placeholder), its name; close != null adds the close badge */
    static View app(Activity a, String n, boolean big, Runnable tap, Runnable close) {
        android.widget.FrameLayout box = new android.widget.FrameLayout(a);
        LinearLayout col = new LinearLayout(a); col.setOrientation(LinearLayout.VERTICAL); col.setGravity(Gravity.CENTER_HORIZONTAL);
        Bitmap bm; synchronized (ICONS) { bm = ICONS.get(n); }
        int sz = big ? 54 : 50;
        ImageView iv = new ImageView(a); iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (bm != null) iv.setImageBitmap(bm); else { iv.setImageResource(R.drawable.i_app); iv.setColorFilter(Ui.DIM); int p = Ui.dp(a, 13); iv.setPadding(p, p, p, p); iv.setBackground(Ui.round(Ui.CHIP, Ui.dp(a, 14))); }
        col.addView(iv, new LinearLayout.LayoutParams(Ui.dp(a, sz), Ui.dp(a, sz)));
        TextView t = Ui.text(a, n, 11, 0xD9FFFFFF, false); t.setMaxLines(1); t.setEllipsize(android.text.TextUtils.TruncateAt.END); t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(a, 2), Ui.dp(a, 5), Ui.dp(a, 2), 0); col.addView(t, new LinearLayout.LayoutParams(-1, -2));
        box.addView(col, new android.widget.FrameLayout.LayoutParams(-1, -2));
        if (close != null) col.setOnLongClickListener(v -> {   // hold: a small menu, like a long-press on a home-screen icon
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            android.widget.PopupMenu pm = new android.widget.PopupMenu(new android.view.ContextThemeWrapper(a, android.R.style.Theme_DeviceDefault), v, Gravity.CENTER);
            pm.getMenu().add(0, 1, 0, "Show " + n); pm.getMenu().add(0, 2, 1, "Quit " + n);
            pm.setOnMenuItemClickListener(it -> { if (it.getItemId() == 2) close.run(); else tap.run(); return true; });
            pm.show(); return true;
        });
        col.setOnClickListener(v -> { v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80).withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(120)); tap.run(); });
        return box;
    }

    /** favourites: reorder (up/down), remove, add from everything installed on the Mac; the Mac keeps the list */
    static void editDock(Activity a, String id, JSONObject tg) {
        JSONArray all = tg.optJSONArray("apps"), cur = tg.optJSONArray("dock");
        if (all == null || all.length() == 0) return;
        List<String> sel = new ArrayList<>(); for (int i = 0; cur != null && i < cur.length(); i++) sel.add(cur.optString(i));
        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        LinearLayout box = new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL); int p = Ui.dp(a, 18); box.setPadding(p, Ui.dp(a, 6), p, p);
        sv.addView(box);
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            box.removeAllViews();
            box.addView(label(a, "Favourites · in order", null));
            for (int i = 0; i < sel.size(); i++) {
                String n = sel.get(i); int at = i;
                LinearLayout r = editRow(a, n);
                r.addView(iconBtn(a, R.drawable.i_up, at > 0, () -> { sel.remove(at); sel.add(at - 1, n); draw[0].run(); }));
                r.addView(iconBtn(a, R.drawable.i_down, at < sel.size() - 1, () -> { sel.remove(at); sel.add(at + 1, n); draw[0].run(); }));
                r.addView(iconBtn(a, R.drawable.i_close, true, () -> { sel.remove(at); draw[0].run(); }));
                box.addView(r);
            }
            box.addView(label(a, "Add from your Mac", null));
            for (int i = 0; i < all.length(); i++) {
                String n = all.optString(i); if (sel.contains(n)) continue;
                LinearLayout r = editRow(a, n); r.addView(iconBtn(a, R.drawable.i_add, true, () -> { sel.add(n); draw[0].run(); })); box.addView(r);
            }
        };
        draw[0].run();
        new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Favourite apps").setView(sv)
            .setPositiveButton("Save", (x, y) -> {
                try { tg.put("dock", new JSONArray(sel)); } catch (Exception ignored) {}
                ctl(a, id, "dock:" + String.join("\n", sel)); Hub.changed();
            })
            .setNegativeButton("Cancel", null).show();
    }
    static LinearLayout editRow(Activity a, String n) {
        LinearLayout r = new LinearLayout(a); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(0, Ui.dp(a, 5), 0, Ui.dp(a, 5));
        Bitmap bm; synchronized (ICONS) { bm = ICONS.get(n); }
        ImageView iv = new ImageView(a); if (bm != null) iv.setImageBitmap(bm); else { iv.setImageResource(R.drawable.i_app); iv.setColorFilter(Ui.DIM); }
        r.addView(iv, new LinearLayout.LayoutParams(Ui.dp(a, 32), Ui.dp(a, 32)));
        TextView t = Ui.text(a, n, 15, 0xFFFFFFFF, false); t.setPadding(Ui.dp(a, 12), 0, 0, 0); t.setMaxLines(1); t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        return r;
    }
    static View iconBtn(Activity a, int icon, boolean enabled, Runnable r) {
        ImageView v = new ImageView(a); v.setImageResource(icon); v.setColorFilter(enabled ? 0xFFFFFFFF : 0x33FFFFFF);
        int p = Ui.dp(a, 8); v.setPadding(p, p, p, p); v.setBackground(Ui.circle(enabled ? Ui.CHIP : 0x00000000));
        if (enabled) v.setOnClickListener(x -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(a, 36), Ui.dp(a, 36)); lp.leftMargin = Ui.dp(a, 6); v.setLayoutParams(lp);
        return v;
    }
    /** pick what the Mac card and the dock show */
    static void customize(Activity a, JSONObject d, Runnable rerender) {
        Set<String> h = hidden(a);
        String[] labels = new String[ITEMS.length]; boolean[] on = new boolean[ITEMS.length];
        for (int i = 0; i < ITEMS.length; i++) { labels[i] = ITEMS[i][1]; on[i] = !h.contains(ITEMS[i][0]); }
        new AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle("Show on the Mac card")
            .setMultiChoiceItems(labels, on, (x, i, b) -> { if (b) h.remove(ITEMS[i][0]); else h.add(ITEMS[i][0]); })
            .setPositiveButton("Done", (x, y) -> { Hub.prefs(a).edit().putStringSet("mac_hidden", h).apply(); rerender.run(); })
            .setNeutralButton("Favourite apps…", (x, y) -> { JSONObject tg = d.optJSONObject("tg"); if (tg != null) editDock(a, d.optString("id"), tg); })
            .setNegativeButton("Cancel", null).show();
    }
}

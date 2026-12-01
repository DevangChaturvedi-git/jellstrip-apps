package in.adi.jellstrip;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

/** Your devices: who's online, battery, what's playing; control them and send them things. */
public class MainActivity extends Activity {
    LinearLayout list; final Handler main = new Handler(Looper.getMainLooper());
    String pendingTo; static final int PICK = 7; static int tab = 0; boolean animate = true;
    final Runnable onChange = () -> main.post(() -> { if (!MacPanel.touching) render(); });

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        HubService.start(this);
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED || checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 3);
        ScrollView sv = new ScrollView(this); sv.setBackgroundColor(Ui.BG);
        list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20); list.setPadding(p, Ui.dp(this, 48), p, Ui.dp(this, 32));
        sv.addView(list); setContentView(sv);
        render();
    }
    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) {
        Hotspot.start(this); HubService s = HubService.inst; if (s != null) { s.locOn = false; s.startLoc(); new Thread(s::scanBt).start(); }
        if (r == 3 && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 4);
        render();
    }
    final Runnable labTick = new Runnable() { @Override public void run() { HomeLab.refresh(onChange); Server.refresh(onChange); Find.refresh(onChange); main.postDelayed(this, tab == 0 ? 30000 : 10000); } };
    @Override protected void onResume() { super.onResume(); Hub.listeners.add(onChange); render(); main.post(labTick); if (tab == 2) HubService.find(true); }
    @Override protected void onStop() { HubService.find(false); super.onStop(); }
    @Override protected void onPause() { main.removeCallbacks(labTick); Hub.listeners.remove(onChange); super.onPause(); }

    // the header (title, date, tabs) is built once and stays; only the panel under it changes, so switching tabs is one smooth move
    LinearLayout body; TextView titleTv, chipTv; View chipDot, ind; TextView[] tabTvs; LinearLayout tabRow;
    void header() {
        LinearLayout head = new LinearLayout(this); head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tw = new LinearLayout(this); tw.setGravity(Gravity.BOTTOM);
        titleTv = Ui.title(this, "Devices", 40); tw.addView(titleTv);
        View red = new View(this); red.setBackground(Ui.circle(Ui.RED)); LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(Ui.dp(this, 8), Ui.dp(this, 8)); rl.leftMargin = Ui.dp(this, 6); rl.bottomMargin = Ui.dp(this, 9); tw.addView(red, rl);
        head.addView(tw, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout chip = new LinearLayout(this); chip.setGravity(Gravity.CENTER_VERTICAL); chip.setBackground(Ui.round(Ui.CHIP, Ui.dp(this, 14)));
        chip.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        chipDot = new View(this); chip.addView(chipDot, new LinearLayout.LayoutParams(Ui.dp(this, 6), Ui.dp(this, 6)));
        chipTv = Ui.mono(this, "", 10, 0xFFFFFFFF); chipTv.setLetterSpacing(0.12f); chip.addView(chipTv);
        head.addView(chip); list.addView(head);
        TextView date = Ui.mono(this, android.text.format.DateFormat.format("EEE d MMM", System.currentTimeMillis()).toString().toUpperCase(), 11, 0xFF8E8E93);
        date.setLetterSpacing(0.14f); date.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 16)); list.addView(date);
        // tabs: a white pill under the labels that glides to the chosen one
        android.widget.FrameLayout fr = new android.widget.FrameLayout(this); fr.setBackground(Ui.round(Ui.CHIP, Ui.dp(this, 24))); int q = Ui.dp(this, 4); fr.setPadding(q, q, q, q);
        ind = new View(this); ind.setBackground(Ui.round(0xFFFFFFFF, Ui.dp(this, 20))); fr.addView(ind, new android.widget.FrameLayout.LayoutParams(0, -1));
        tabRow = new LinearLayout(this); fr.addView(tabRow, new android.widget.FrameLayout.LayoutParams(-1, -2));
        String[] names = {"DEVICES", "LAB", "FIND", "INBOX"}; tabTvs = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            final int k = i; TextView b = Ui.mono(this, names[i], 11, 0xB3FFFFFF); b.setLetterSpacing(0.14f); b.setGravity(Gravity.CENTER); b.setPadding(0, Ui.dp(this, 11), 0, Ui.dp(this, 11));
            b.setOnClickListener(v -> go(k)); tabTvs[i] = b; tabRow.addView(b, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = Ui.dp(this, 14); list.addView(fr, lp);
        tabRow.post(() -> placeInd(false));
        body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL); list.addView(body, new LinearLayout.LayoutParams(-1, -2));
    }
    void placeInd(boolean anim) {
        if (tabRow.getWidth() == 0) return; float cw = tabRow.getWidth() / (float) tabTvs.length;
        android.view.ViewGroup.LayoutParams il = ind.getLayoutParams(); if (il.width != Math.round(cw)) { il.width = Math.round(cw); ind.setLayoutParams(il); }
        if (anim) ind.animate().translationX(cw * tab).setDuration(380).setInterpolator(new android.view.animation.PathInterpolator(0.2f, 0.9f, 0.25f, 1.08f)).start(); else ind.setTranslationX(cw * tab);
        for (int i = 0; i < tabTvs.length; i++) tabTvs[i].setTextColor(i == tab ? 0xFF000000 : 0xB3FFFFFF);
    }
    /** switch tab: the pill glides, the old panel slips out and the new one slides in from the side you moved towards */
    void go(int k) {
        if (k == tab || switching) return; int d = k > tab ? 1 : -1; tab = k; switching = true;
        tabRow.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        Find.anim = true; HubService.find(k == 2); main.removeCallbacks(labTick); main.post(labTick);
        placeInd(true); titleTv.animate().alpha(0f).setDuration(110).withEndAction(() -> { titleTv.setText(new String[]{"DEVICES", "HOME LAB", "FIND", "INBOX"}[tab]); titleTv.animate().alpha(1f).setDuration(220).start(); }).start();
        float dx = Ui.dp(this, 36);
        body.animate().alpha(0f).translationX(-d * dx).setDuration(130).setInterpolator(new android.view.animation.AccelerateInterpolator(1.4f)).withLayer().withEndAction(() -> {
            fill(); body.setTranslationX(d * dx);
            body.animate().alpha(1f).translationX(0).setDuration(340).setInterpolator(new android.view.animation.DecelerateInterpolator(2.4f)).withLayer().withEndAction(() -> switching = false).start();
        }).start();
    }
    boolean switching;
    void render() {
        if (body == null) header();
        if (switching) return;
        titleTv.setText(new String[]{"DEVICES", "HOME LAB", "FIND", "INBOX"}[tab]);
        chipDot.setBackground(Ui.circle(Hub.online ? Ui.GREEN : 0xFFFF9F0A)); chipTv.setText(Hub.online ? "  ONLINE" : "  CONNECTING");
        placeInd(false);
        fill();
        if (animate) { animate = false; for (int i = 0; i < body.getChildCount(); i++) { View c = body.getChildAt(i); c.setAlpha(0f); c.setTranslationY(Ui.dp(this, 20));
            c.animate().alpha(1f).translationY(0).setStartDelay(60 + Math.min(i, 8) * 50L).setDuration(520).setInterpolator(new android.view.animation.DecelerateInterpolator(2.4f)).start(); } }
    }
    /** the panel for the chosen tab */
    void fill() {
        LinearLayout list = body; list.removeAllViews();
        if (tab == 1) { list.addView(Server.card(this)); list.addView(HomeLab.build(this)); return; }
        if (tab == 2) { list.addView(Find.build(this)); return; }
        if (tab == 3) { list.addView(Server.inbox(this)); return; }
        JSONArray a = Hub.devices; String me = Hub.id(this); int shown = 0;
        list.addView(hero(a));
        if (!clipAuto() && checkSelfPermission(Manifest.permission.READ_LOGS) != PackageManager.PERMISSION_GRANTED) list.addView(clipCard());
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject d = a.optJSONObject(i);
            if (d == null || me.equals(d.optString("id")) || "web".equals(d.optString("kind")) || !d.optBoolean("online")) continue;
            if (!seen.add(d.optString("kind") + "|" + d.optString("name"))) continue;
            list.addView(card(d)); shown++;
        }
        if (shown == 0) { TextView e = Ui.text(this, Hub.online ? "No other device online." : "Looking for your server…", 14, Ui.DIM, false); e.setPadding(Ui.dp(this, 4), Ui.dp(this, 12), 0, Ui.dp(this, 12)); list.addView(e); }
        list.addView(new View(this), new LinearLayout.LayoutParams(1, Ui.dp(this, 24)));
    }
    /** copies on the phone reach the Mac by themselves only with the clipboard helper on (Android hides the clipboard from background apps) */
    boolean clipAuto() {
        if (checkSelfPermission(android.Manifest.permission.READ_LOGS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return true;
        String on = android.provider.Settings.Secure.getString(getContentResolver(), android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return on != null && on.contains(getPackageName() + "/" + CopyWatch.class.getName());
    }
    View clipCard() {
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setBackground(Ui.card(this));
        int p = Ui.dp(this, 18); c.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = Ui.dp(this, 14); c.setLayoutParams(lp);
        c.addView(Ui.text(this, "Copy here, paste on your Mac", 16, 0xFFFFFFFF, true));
        TextView t = Ui.text(this, "Turn on JellsTrip clipboard in Accessibility so anything you copy goes to your Mac by itself. If the switch is greyed out: App info, the ⋮ menu, Allow restricted settings, then try again.", 13, Ui.DIM, false);
        t.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 12)); c.addView(t);
        TextView b = Ui.mono(this, "TURN ON", 11, 0xFF000000); b.setLetterSpacing(0.14f); b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.round(0xFFFFFFFF, Ui.dp(this, 20))); b.setPadding(Ui.dp(this, 18), Ui.dp(this, 11), Ui.dp(this, 18), Ui.dp(this, 11));
        b.setOnClickListener(v -> startActivity(new android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        c.addView(b, new LinearLayout.LayoutParams(-2, -2));
        return c;
    }
    /** the two panels: Devices and Home lab */
    static int lastTab = 0;
    View tabs() {
        android.widget.FrameLayout fr = new android.widget.FrameLayout(this); fr.setBackground(Ui.round(Ui.CHIP, Ui.dp(this, 24))); fr.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        View ind = new View(this); ind.setBackground(Ui.round(0xFFFFFFFF, Ui.dp(this, 20))); fr.addView(ind, new android.widget.FrameLayout.LayoutParams(0, -1));
        LinearLayout t = new LinearLayout(this); fr.addView(t, new android.widget.FrameLayout.LayoutParams(-1, -2));
        String[] names = {"DEVICES", "LAB", "FIND", "INBOX"};
        for (int i = 0; i < names.length; i++) {
            final int k = i; TextView b = Ui.mono(this, names[i], 11, tab == i ? 0xFF000000 : 0xB3FFFFFF); b.setLetterSpacing(0.14f); b.setGravity(Gravity.CENTER);
            b.setPadding(0, Ui.dp(this, 11), 0, Ui.dp(this, 11));
            b.setOnClickListener(v -> { if (tab != k) { dir = k > tab ? 1 : -1; v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); tab = k; animate = true; Find.anim = true; HubService.find(k == 2); render(); if (k > 0) { main.removeCallbacks(labTick); main.post(labTick); } } });
            t.addView(b, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = Ui.dp(this, 14); fr.setLayoutParams(lp);
        int from = lastTab, n = names.length; lastTab = tab;
        t.post(() -> {   // the white pill slides from the last tab to this one
            float cw = t.getWidth() / (float) n; android.view.ViewGroup.LayoutParams il = ind.getLayoutParams(); il.width = Math.round(cw); ind.setLayoutParams(il);
            ind.setTranslationX(cw * from);
            if (from != tab) ind.animate().translationX(cw * tab).setDuration(420).setInterpolator(new android.view.animation.OvershootInterpolator(0.9f)).start(); else ind.setTranslationX(cw * tab);
        });
        return fr;
    }
    /** cards rise in one after the other when a panel opens (not on every status update) */
    static int dir = 0;
    void finishRender() {
        if (!animate) return; animate = false; int d = dir; dir = 0;
        for (int i = 3; i < list.getChildCount(); i++) {   // the title, date and tabs stay put; the panel below moves
            View c = list.getChildAt(i); float a = c.getAlpha(); c.setAlpha(0f); c.setTranslationY(Ui.dp(this, d == 0 ? 18 : 8)); c.setTranslationX(Ui.dp(this, 28) * d); c.setScaleX(0.98f); c.setScaleY(0.98f);
            c.animate().alpha(a).translationY(0).translationX(0).scaleX(1).scaleY(1).setStartDelay(Math.min(i - 3, 8) * 45L).setDuration(460).setInterpolator(new android.view.animation.DecelerateInterpolator(2.2f)).start();
        }
    }
    /** every device and everything connected to them, as battery rings */
    View rings(JSONArray a) {
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this); hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this); row.setPadding(0, 0, 0, Ui.dp(this, 12)); hs.addView(row);
        for (int i = 0; i < a.length(); i++) {
            JSONObject d = a.optJSONObject(i); if (d == null || "web".equals(d.optString("kind")) || !(d.optBoolean("online") || Hub.id(this).equals(d.optString("id")))) continue;
            JSONObject b = d.optJSONObject("bat");
            ringItem(row, Ui.iconRes(d.optString("kind"), d.optString("name")), b == null ? -1 : b.optInt("l"), b != null && b.optBoolean("c"), Hub.id(this).equals(d.optString("id")) ? "This phone" : d.optString("name"));
            JSONArray acc = d.optJSONArray("acc");
            for (int k = 0; acc != null && k < acc.length(); k++) { JSONObject x = acc.optJSONObject(k); ringItem(row, Ui.iconRes(x.optString("kind"), x.optString("name")), x.has("l") ? x.optInt("l") : -1, false, x.optString("name")); }
        }
        return hs;
    }
    void ringItem(LinearLayout row, int icon, int level, boolean ch, String name) {
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(new Ring(this, icon, level, ch), new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 52)));
        TextView pct = Ui.mono(this, level < 0 ? "—" : level + "%", 12, 0xFFFFFFFF); pct.setGravity(Gravity.CENTER); col.addView(pct);
        TextView nm = Ui.text(this, name, 10, Ui.DIM, false); nm.setMaxLines(1); nm.setEllipsize(android.text.TextUtils.TruncateAt.END); nm.setGravity(Gravity.CENTER); col.addView(nm, new LinearLayout.LayoutParams(Ui.dp(this, 70), -2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 70), -2); lp.rightMargin = Ui.dp(this, 6); row.addView(col, lp);
    }
    /** a device: icon, name, one line of status, a settings button; under it one bar of round actions (the design's Mac card) */
    View card(JSONObject d) {
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.gcard(this, 26)); int p = Ui.dp(this, 16); c.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = Ui.dp(this, 10); c.setLayoutParams(lp);
        String id = d.optString("id"), name = d.optString("name").replace("Devang's ", "");
        boolean mac = "mac".equals(d.optString("kind")), tv = "tv".equals(d.optString("kind"));
        c.setOnLongClickListener(v -> { deviceMenu(d); return true; });
        LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.FrameLayout ib = new android.widget.FrameLayout(this); ib.setBackground(Ui.circle(Ui.CHIP));
        ib.addView(Ui.icon(this, Ui.iconRes(d.optString("kind"), d.optString("name")), 22, 0xFFFFFFFF), new android.widget.FrameLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22), Gravity.CENTER));
        LinearLayout.LayoutParams ibl = new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)); ibl.rightMargin = Ui.dp(this, 12); top.addView(ib, ibl);
        LinearLayout names = new LinearLayout(this); names.setOrientation(LinearLayout.VERTICAL);
        TextView nt = Ui.text(this, name, 17, 0xFFFFFFFF, true); nt.setMaxLines(1); nt.setEllipsize(android.text.TextUtils.TruncateAt.END); names.addView(nt);
        TextView sub = Ui.text(this, sub(d), 12, 0xFF8E8E93, false); sub.setMaxLines(1); sub.setEllipsize(android.text.TextUtils.TruncateAt.END); sub.setPadding(0, Ui.dp(this, 2), 0, 0); names.addView(sub);
        top.addView(names, new LinearLayout.LayoutParams(0, -2, 1f));
        android.widget.FrameLayout tune = new android.widget.FrameLayout(this); tune.setBackground(Ui.circle(Ui.CHIP));
        tune.addView(Ui.icon(this, R.drawable.d_tune, 18, 0xFFFFFFFF), new android.widget.FrameLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 18), Gravity.CENTER));
        tune.setOnClickListener(v -> { if (mac) openMac(); else deviceMenu(d); }); Ui.press(tune);
        top.addView(tune, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        c.addView(top);
        if (mac) { c.setOnClickListener(v -> openMac()); Ui.press(c); }
        // the bar: play/pause (white), next, audio, lock, ring, clipboard; only what this device can do
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL); row.setBackground(Ui.round(0x0FFFFFFF, Ui.dp(this, 26)));
        row.setPadding(Ui.dp(this, 6), Ui.dp(this, 5), Ui.dp(this, 6), Ui.dp(this, 5));
        String media = id; JSONObject st = d.optJSONObject("state");
        if (mac) { Object[] mm = Hub.macMedia(); if (mm != null) { media = (String) mm[0]; st = (JSONObject) mm[1]; } }
        final String mid = media; boolean playing = Hub.playing(media, st);
        if (mac || tv || (st != null && !st.optString("title").isEmpty())) {
            bar(row, playing ? R.drawable.d_pause : R.drawable.d_play, true, () -> ctl(mid, "toggle"));
            bar(row, R.drawable.d_next, false, () -> ctl(mid, "next"));
        }
        if (mac) bar(row, R.drawable.d_speaker, AudioTile.on, () -> { AudioTile.on = !AudioTile.on; ctl(id, AudioTile.on ? "phoneaudioon" : "phoneaudiooff"); toast(AudioTile.on ? "Phone audio now plays on the Mac" : "Phone audio back on the phone"); render(); });
        if (mac) bar(row, R.drawable.d_lock, false, () -> { ctl(id, "lock"); toast("Locked " + name); });
        if (Ui.can(d, "ring")) bar(row, R.drawable.d_bell, false, () -> { ctl(id, "ring"); toast("Ringing " + name); });
        if (Ui.can(d, "clip")) bar(row, R.drawable.d_clip, false, () -> sendClipTo(id, name));
        if (row.getChildCount() > 0) { LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2); rl.topMargin = Ui.dp(this, 14); c.addView(row, rl); }
        return c;
    }
    /** one action in the bar: plain white icon, or a white circle with a black icon for the main one (or one that is on) */
    void bar(LinearLayout row, int icon, boolean main, Runnable r) {
        LinearLayout f = new LinearLayout(this); f.setGravity(Gravity.CENTER);
        android.widget.FrameLayout b = new android.widget.FrameLayout(this); if (main) b.setBackground(Ui.circle(0xFFFFFFFF));
        b.addView(Ui.icon(this, icon, main ? 18 : 20, main ? 0xFF000000 : 0xFFFFFFFF), new android.widget.FrameLayout.LayoutParams(Ui.dp(this, main ? 18 : 20), Ui.dp(this, main ? 18 : 20), Gravity.CENTER));
        b.setOnClickListener(v -> { v.animate().scaleX(0.88f).scaleY(0.88f).setDuration(70).withEndAction(() -> v.animate().scaleX(1).scaleY(1).setDuration(120)); r.run(); });
        f.addView(b, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        row.addView(f, new LinearLayout.LayoutParams(0, -2, 1f));
    }
    void openMac() { startActivity(new Intent(this, DockActivity.class)); overridePendingTransition(R.anim.push_in, R.anim.push_out); }
    /** long-press on a device: send it things, or forget it */
    void deviceMenu(JSONObject d) {
        String id = d.optString("id"), name = d.optString("name").replace("Devang's ", "");
        java.util.List<String> it = new java.util.ArrayList<>(); java.util.List<Integer> ic = new java.util.ArrayList<>(); java.util.List<Runnable> run = new java.util.ArrayList<>();
        if ("mac".equals(d.optString("kind"))) { it.add("Open Mac controls"); ic.add(R.drawable.d_mac); run.add(this::openMac); }
        if (Ui.can(d, "share")) {
            it.add("Send a file"); ic.add(R.drawable.d_file); run.add(() -> { pendingTo = id; startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), PICK); });
            it.add("Send text or a link"); ic.add(R.drawable.d_text); run.add(() -> askText(id, name));
        }
        it.add("Remove this device"); ic.add(R.drawable.d_trash);
        run.add(() -> new Thread(() -> {
            Hub.call("DELETE", "/device/" + android.net.Uri.encode(id), null, 8000);
            JSONArray keep = new JSONArray(); for (int i = 0; i < Hub.devices.length(); i++) { JSONObject o = Hub.devices.optJSONObject(i); if (o != null && !id.equals(o.optString("id"))) keep.put(o); }
            Hub.devices = keep; main.post(this::render);
        }).start());
        int[] icons = new int[ic.size()]; for (int i = 0; i < icons.length; i++) icons[i] = ic.get(i);
        Ui.sheet(this, d.optString("kind").toUpperCase(), name, it.toArray(new String[0]), icons, it.size() - 1, k -> run.get(k).run());
    }
    void add(LinearLayout row, View v) {
        if (row.getBackground() != null) { LinearLayout f = new LinearLayout(this); f.setGravity(Gravity.CENTER); f.addView(v); row.addView(f, new LinearLayout.LayoutParams(0, -2, 1f)); return; }   // the action bar: spread out
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2); lp.rightMargin = Ui.dp(this, 8); row.addView(v, lp);
    }
    /** one line under a device's name: what it plays and its battery */
    String sub(JSONObject d) {
        if (!d.optBoolean("online")) return "Offline";
        java.util.List<String> p = new java.util.ArrayList<>(); JSONObject st = d.optJSONObject("state"), b = d.optJSONObject("bat");
        if (st != null && !st.optString("title").isEmpty()) p.add((Hub.playing(d.optString("id"), st) ? "Playing · " : "Paused · ") + st.optString("title"));
        if (b != null && b.optInt("l", -1) >= 0) p.add(b.optInt("l") + "%" + (b.optBoolean("c") ? " charging" : ""));
        if (p.isEmpty()) p.add("Online");
        return android.text.TextUtils.join(" · ", p);
    }
    /** every battery in one card: rings for the first three with a legend beside them, then tiles for the rest (AC for no battery) */
    View hero(JSONArray a) {
        java.util.List<Bats.E> all = Bats.all(this), ring = new java.util.ArrayList<>(), rest = new java.util.ArrayList<>();
        for (Bats.E e : all) if (ring.size() < 3 && e.l >= 0) ring.add(e); else rest.add(e);
        LinearLayout outer = new LinearLayout(this); outer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setBackground(Ui.gcard(this, 32)); int p = Ui.dp(this, 18); c.setPadding(p, p, p, p);
        int[] pal = {0xFFFFFFFF, Ui.GREEN, 0xFF8FB8FF};
        if (!ring.isEmpty()) {
            LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
            int n = ring.size(); int[] L = new int[n], C = new int[n];
            for (int i = 0; i < n; i++) { L[i] = ring.get(i).l; C[i] = Bats.color(ring.get(i), pal[i]); }
            android.widget.FrameLayout f = new android.widget.FrameLayout(this); int sz = Ui.dp(this, 150);
            f.addView(new DotRings(this, L, C), new android.widget.FrameLayout.LayoutParams(sz, sz, Gravity.CENTER));
            LinearLayout mid = new LinearLayout(this); mid.setOrientation(LinearLayout.VERTICAL); mid.setGravity(Gravity.CENTER);
            LinearLayout n0 = new LinearLayout(this); n0.setGravity(Gravity.BOTTOM); n0.addView(Ui.title(this, String.valueOf(L[0]), 34)); TextView p0 = Ui.mono(this, "%", 10, 0xFF8E8E93); p0.setPadding(Ui.dp(this, 2), 0, 0, Ui.dp(this, 3)); n0.addView(p0);
            mid.addView(n0, new LinearLayout.LayoutParams(-2, -2));
            TextView nm0 = Ui.mono(this, ring.get(0).name.toUpperCase(), 7.5f, 0xFF8E8E93); nm0.setLetterSpacing(0.14f); nm0.setPadding(0, Ui.dp(this, 4), 0, 0); mid.addView(nm0, new LinearLayout.LayoutParams(-2, -2));
            f.addView(mid, new android.widget.FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
            top.addView(f, new LinearLayout.LayoutParams(sz, sz));
            LinearLayout leg = new LinearLayout(this); leg.setOrientation(LinearLayout.VERTICAL); leg.setPadding(Ui.dp(this, 14), 0, 0, 0);
            for (int i = 0; i < n; i++) {
                Bats.E e = ring.get(i);
                LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(0, Ui.dp(this, 7), 0, Ui.dp(this, 7));
                View dot = new View(this); dot.setBackground(Ui.circle(C[i])); LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(Ui.dp(this, 8), Ui.dp(this, 8)); dl.rightMargin = Ui.dp(this, 10); r.addView(dot, dl);
                LinearLayout tx = new LinearLayout(this); tx.setOrientation(LinearLayout.VERTICAL);
                TextView t = Ui.mono(this, e.name.toUpperCase(), 9.5f, 0xFFFFFFFF); t.setLetterSpacing(0.1f); t.setMaxLines(1); t.setEllipsize(android.text.TextUtils.TruncateAt.END); tx.addView(t);
                if (!e.sub.isEmpty()) { TextView sb = Ui.mono(this, e.sub, 8, e.c ? Ui.GREEN : Ui.DIM); sb.setLetterSpacing(0.1f); sb.setMaxLines(1); sb.setPadding(0, Ui.dp(this, 3), 0, 0); tx.addView(sb); }
                r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
                LinearLayout num = new LinearLayout(this); num.setGravity(Gravity.BOTTOM);
                TextView v = Ui.title(this, String.valueOf(e.l), 24); v.setTextColor(Bats.color(e, 0xFFFFFFFF)); num.addView(v);
                TextView pc = Ui.mono(this, "%", 10, 0xFF8E8E93); pc.setPadding(Ui.dp(this, 2), 0, 0, Ui.dp(this, 2)); num.addView(pc); r.addView(num);
                r.setOnLongClickListener(x -> { Bats.menu(this, e, this::render); return true; });
                leg.addView(r);
            }
            top.addView(leg, new LinearLayout.LayoutParams(0, -2, 1f));
            c.addView(top); outer.addView(c);
        }
        if (!rest.isEmpty()) {
            android.widget.GridLayout g = new android.widget.GridLayout(this); g.setColumnCount(3); g.setPadding(0, Ui.dp(this, ring.isEmpty() ? 0 : 4), 0, 0);
            for (Bats.E e : rest) {
                LinearLayout t = new LinearLayout(this); t.setOrientation(LinearLayout.VERTICAL); t.setBackground(Ui.gcard(this, 22)); int q = Ui.dp(this, 12); t.setPadding(q, q, q, q);
                t.addView(Ui.icon(this, e.icon, 17, 0xFFFFFFFF), new LinearLayout.LayoutParams(Ui.dp(this, 17), Ui.dp(this, 17)));
                LinearLayout num = new LinearLayout(this); num.setGravity(Gravity.BOTTOM | Gravity.START); num.setPadding(0, Ui.dp(this, 12), 0, 0);
                if (e.ac) { TextView big = Ui.title(this, "AC", 22); big.setTextColor(Ui.GREEN); num.addView(big); android.widget.ImageView bolt = Ui.icon(this, R.drawable.i_bolt, 13, Ui.GREEN); LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(Ui.dp(this, 13), Ui.dp(this, 13)); bl.leftMargin = Ui.dp(this, 4); bl.bottomMargin = Ui.dp(this, 5); num.addView(bolt, bl); }
                else if (e.l < 0) { TextView big = Ui.mono(this, "NO READING", 9, 0x80FFFFFF); big.setLetterSpacing(0.1f); big.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4)); num.addView(big); }
                else { TextView big = Ui.title(this, String.valueOf(e.l), 22); big.setTextColor(Bats.color(e, 0xFFFFFFFF)); num.addView(big); TextView pc = Ui.mono(this, "%", 8, Ui.DIM); pc.setPadding(Ui.dp(this, 2), 0, 0, Ui.dp(this, 4)); num.addView(pc); if (e.c) { android.widget.ImageView bolt = Ui.icon(this, R.drawable.i_bolt, 12, Ui.GREEN); LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(Ui.dp(this, 12), Ui.dp(this, 12)); bl.leftMargin = Ui.dp(this, 3); bl.bottomMargin = Ui.dp(this, 5); num.addView(bolt, bl); } }
                t.addView(num);
                TextView nm = Ui.mono(this, e.name.toUpperCase(), 8, Ui.DIM); nm.setLetterSpacing(0.08f); nm.setMaxLines(1); nm.setEllipsize(android.text.TextUtils.TruncateAt.END); nm.setPadding(0, Ui.dp(this, 5), 0, 0); t.addView(nm);
                t.setOnLongClickListener(x -> { Bats.menu(this, e, this::render); return true; }); Ui.press(t);
                android.widget.GridLayout.LayoutParams gl = new android.widget.GridLayout.LayoutParams(); gl.width = 0; gl.columnSpec = android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f); int m = Ui.dp(this, 4); gl.setMargins(m == 0 ? 0 : m, m, m, m); g.addView(t, gl);
            }
            LinearLayout.LayoutParams gl0 = new LinearLayout.LayoutParams(-1, -2); gl0.leftMargin = gl0.rightMargin = -Ui.dp(this, 4); outer.addView(g, gl0);
        }
        return outer;
    }
    /** every device and what's connected to it, as square widgets: icon, big dotted %, a dot bar, the name */
    View batteries(JSONArray a) {
        android.widget.GridLayout g = new android.widget.GridLayout(this); g.setColumnCount(2);
        LinearLayout.LayoutParams gl0 = new LinearLayout.LayoutParams(-1, -2); gl0.bottomMargin = Ui.dp(this, 10); g.setLayoutParams(gl0);
        for (int i = 0; i < a.length(); i++) {
            JSONObject d = a.optJSONObject(i); if (d == null || "web".equals(d.optString("kind")) || !(d.optBoolean("online") || Hub.id(this).equals(d.optString("id")))) continue;
            JSONObject b = d.optJSONObject("bat");
            g.addView(widget(Ui.iconRes(d.optString("kind"), d.optString("name")), b == null ? -1 : b.optInt("l"), b != null && b.optBoolean("c"), Hub.id(this).equals(d.optString("id")) ? "This phone" : d.optString("name")), cell());
            JSONArray acc = d.optJSONArray("acc");
            for (int k = 0; acc != null && k < acc.length(); k++) { JSONObject x = acc.optJSONObject(k); g.addView(widget(Ui.iconRes(x.optString("kind"), x.optString("name")), x.has("l") ? x.optInt("l") : -1, false, x.optString("name")), cell()); }
        }
        return g;
    }
    android.widget.GridLayout.LayoutParams cell() {
        android.widget.GridLayout.LayoutParams gl = new android.widget.GridLayout.LayoutParams(); gl.width = 0; gl.columnSpec = android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f);
        int m = Ui.dp(this, 4); gl.setMargins(m, m, m, m); return gl;
    }
    View widget(int icon, int level, boolean ch, String name) {
        LinearLayout w = new LinearLayout(this); w.setOrientation(LinearLayout.VERTICAL); w.setBackground(Ui.card(this));
        int p = Ui.dp(this, 16); w.setPadding(p, p, p, p);
        LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(Ui.icon(this, icon, 24, 0xFFFFFFFF)); View sp = new View(this); top.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));
        if (ch || level < 0) top.addView(Ui.icon(this, R.drawable.i_bolt, 18, Ui.GREEN));
        w.addView(top);
        LinearLayout num = new LinearLayout(this); num.setGravity(Gravity.BOTTOM); num.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 8));
        TextView big = Ui.title(this, level < 0 ? "AC" : String.valueOf(level), level < 0 ? 40 : 48); big.setTextColor(level < 0 ? Ui.GREEN : level <= 20 && !ch ? Ui.RED : 0xFFFFFFFF); num.addView(big);
        if (level >= 0) { TextView pc = Ui.mono(this, "%", 14, Ui.DIM); pc.setPadding(Ui.dp(this, 4), 0, 0, Ui.dp(this, 7)); num.addView(pc); }
        w.addView(num);
        w.addView(new DotBar(this, level, 10, ch));
        TextView nm = Ui.mono(this, name.toUpperCase(), 10, Ui.DIM); nm.setLetterSpacing(0.06f); nm.setMaxLines(1); nm.setEllipsize(android.text.TextUtils.TruncateAt.END); nm.setPadding(0, Ui.dp(this, 8), 0, 0);
        w.addView(nm);
        return w;
    }
    void ctl(String id, String cmd) { Hub.optimistic(id, cmd); new Thread(() -> Hub.send(this, id, Hub.msg("type", "ctl", "cmd", cmd))).start(); }
    void sendClipTo(String id, String name) {
        ClipData c = getSystemService(ClipboardManager.class).getPrimaryClip();
        CharSequence t = c != null && c.getItemCount() > 0 ? c.getItemAt(0).coerceToText(this) : null;
        if (t == null || t.length() == 0) { Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show(); return; }
        String text = t.toString(); Hub.lastSentClip = text;
        new Thread(() -> { boolean ok = Hub.send(this, id, Hub.msg("type", "share", "what", "clip", "text", text)); toast(ok ? "Clipboard on " + name : "Couldn’t reach " + name); }).start();
    }
    void askText(String id, String name) {
        EditText e = new EditText(this); e.setHint("A link or some text");
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Send to " + name).setView(e)
            .setPositiveButton("Send", (dlg, w) -> { String t = e.getText().toString(); new Thread(() -> toast(Hub.sendText(this, id, t) ? "Sent" : "Couldn’t send")).start(); })
            .setNegativeButton("Cancel", null).show();
    }
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK || res != RESULT_OK || data == null || pendingTo == null) return;
        java.util.List<Uri> us = new java.util.ArrayList<>();
        if (data.getClipData() != null) for (int i = 0; i < data.getClipData().getItemCount(); i++) us.add(data.getClipData().getItemAt(i).getUri());
        else if (data.getData() != null) us.add(data.getData());
        String to = pendingTo; toast("Sending " + us.size() + (us.size() == 1 ? " file…" : " files…"));
        new Thread(() -> { boolean ok = true; for (Uri u : us) ok &= Hub.sendFile(this, to, u); toast(ok ? "Sent" : "Couldn’t send"); }).start();
    }
    void toast(String s) { main.post(() -> Toast.makeText(getApplicationContext(), s, Toast.LENGTH_SHORT).show()); }

    // what this phone still needs, shown only while it's missing
    void setup() {
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(0, Ui.dp(this, 20), 0, 0);
        PowerManager pm = getSystemService(PowerManager.class);
        if (!pm.isIgnoringBatteryOptimizations(getPackageName()))
            box.addView(tip("Keep JellsTrip connected in the background", "Allow", () -> startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())))));
        boolean logs = checkSelfPermission(Manifest.permission.READ_LOGS) == PackageManager.PERMISSION_GRANTED, overlay = Settings.canDrawOverlays(this);
        if (!logs) box.addView(tip("Universal clipboard: copy here, paste on your Mac. Needs a one-time setup from a computer (wireless debugging). Until then: the “Send clipboard” button in the notification or quick settings.", null, null));
        else if (!overlay) box.addView(tip("Universal clipboard needs “Display over other apps”", "Allow", () -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())))));
        else { TextView t = Ui.mono(this, "UNIVERSAL CLIPBOARD · ON", 10, Ui.DIM); t.setLetterSpacing(0.12f); t.setGravity(Gravity.CENTER); box.addView(t, new LinearLayout.LayoutParams(-1, -2)); }
        list.addView(box);
    }
    View tip(String text, String btn, Runnable r) {
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setBackground(Ui.card(this));
        int p = Ui.dp(this, 14); c.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = Ui.dp(this, 10); c.setLayoutParams(lp);
        c.addView(Ui.text(this, text, 13, 0xDDFFFFFF, false));
        if (btn != null) { TextView b = Ui.pill(this, btn, r); LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2); bl.topMargin = Ui.dp(this, 10); c.addView(b, bl); }
        return c;
    }
}

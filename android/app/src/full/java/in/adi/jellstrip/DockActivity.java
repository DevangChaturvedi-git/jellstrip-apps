package in.adi.jellstrip;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/** The Mac, as in the design: header, now playing (cover, progress, controls, volume), four controls,
 *  the phone hotspot, what's connected over Bluetooth, and send to Mac. Nothing else. */
public class DockActivity extends Activity {
    LinearLayout list; final Handler main = new Handler(Looper.getMainLooper());
    static final Map<String, Bitmap> ART = new HashMap<>();
    final Runnable onChange = () -> main.post(() -> { if (!this.dragging) render(); });
    // the playing position moves on its own between the Mac's reports
    View fill; TextView tNow, tDur; double posAt, posT, dur; boolean playing, dragging; String trackKey = "";
    final Runnable tick = new Runnable() { public void run() { progress(); main.postDelayed(this, 500); } };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); HubService.start(this);
        ScrollView sv = new ScrollView(this); sv.setBackgroundColor(Ui.BG); sv.setVerticalScrollBarEnabled(false);
        list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 20); list.setPadding(p, Ui.dp(this, 52), p, Ui.dp(this, 40));
        sv.addView(list); setContentView(sv); render();
    }
    @Override protected void onResume() { super.onResume(); Hub.listeners.add(onChange); main.post(tick); render(); Find.refresh(onChange); }
    @Override protected void onPause() { Hub.listeners.remove(onChange); main.removeCallbacks(tick); super.onPause(); }

    JSONObject mac() {
        JSONArray a = Hub.devices; JSONObject off = null;
        for (int i = 0; i < a.length(); i++) { JSONObject d = a.optJSONObject(i); if (d != null && "mac".equals(d.optString("kind"))) { if (d.optBoolean("online")) return d; if (off == null) off = d; } }
        return off;
    }
    void ctl(String to, String cmd) { MacPanel.ctl(this, to, cmd); }
    @Override public void finish() { super.finish(); overridePendingTransition(R.anim.pop_in, R.anim.pop_out); }
    boolean first = true;
    /** on open, the cards rise in one after another */
    void rise() {
        if (!first) return; first = false;
        for (int i = 0; i < list.getChildCount(); i++) { View c = list.getChildAt(i); c.setAlpha(0f); c.setTranslationY(Ui.dp(this, 22));
            c.animate().alpha(1f).translationY(0).setStartDelay(80 + Math.min(i, 10) * 40L).setDuration(480).setInterpolator(new android.view.animation.DecelerateInterpolator(2.2f)).start(); }
    }

    void render() {
        list.removeAllViews(); JSONObject d = mac();
        // header: back, name in dots, status in green
        LinearLayout head = new LinearLayout(this); head.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout back = circleBtn(R.drawable.d_back, 18, Ui.CHIP, 0xFFFFFFFF); back.setOnClickListener(v -> finish()); Ui.press(back);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)); bl.rightMargin = Ui.dp(this, 12); head.addView(back, bl);
        LinearLayout hn = new LinearLayout(this); hn.setOrientation(LinearLayout.VERTICAL);
        String nm = d == null ? "MAC" : d.optString("name").replace("Devang's ", "");
        TextView ti = Ui.title(this, nm, 26); ti.setMaxLines(1); hn.addView(ti);
        boolean on = d != null && d.optBoolean("online"); JSONObject tg = d == null ? null : d.optJSONObject("tg"); if (tg == null) tg = new JSONObject();
        JSONObject b = d == null ? null : d.optJSONObject("bat");
        String st = !on ? "OFFLINE" : "ONLINE" + (tg.optBoolean("wifi") ? " · ON WI-FI" : "") + (b != null && b.optInt("l", -1) >= 0 ? " · " + b.optInt("l") + "%" + (b.optBoolean("c") ? " CHARGING" : "") : "");
        TextView stv = Ui.mono(this, st, 10, on ? Ui.GREEN : 0xFFFF9F0A); stv.setLetterSpacing(0.12f); stv.setPadding(0, Ui.dp(this, 5), 0, 0); hn.addView(stv);
        head.addView(hn, new LinearLayout.LayoutParams(0, -2, 1f));
        list.addView(head);
        if (!on) { TextView w = Ui.text(this, Hub.online ? "Your Mac is not online." : "Connecting…", 15, 0xFF8E8E93, false); w.setPadding(Ui.dp(this, 4), Ui.dp(this, 40), 0, 0); list.addView(w); fill = null; return; }
        String id = d.optString("id");
        nowPlaying(id, tg);
        // controls
        list.addView(Ui.label(this, "Controls"));
        LinearLayout g = new LinearLayout(this); final JSONObject t = tg;
        g.addView(ctlTile(R.drawable.d_lock, "LOCK", false, () -> { ctl(id, "lock"); toast("Locked"); }), cell(0));
        g.addView(ctlTile(R.drawable.d_speaker, "AUDIO", AudioTile.on, () -> { AudioTile.on = !AudioTile.on; ctl(id, AudioTile.on ? "phoneaudioon" : "phoneaudiooff"); toast(AudioTile.on ? "Phone audio now plays on the Mac" : "Phone audio back on the phone"); render(); }), cell(1));
        g.addView(ctlTile(R.drawable.d_wifi, t.optBoolean("wifi") ? "WI-FI" : "WI-FI OFF", t.optBoolean("wifi"), () -> {
            if (t.optBoolean("wifi")) Ui.sheet(this, "Wi-Fi", "Turn off the Mac's Wi-Fi?", new String[]{"Turn off Wi-Fi"}, new int[]{R.drawable.d_wifi}, 0, k -> setTg(id, t, "wifi", false));
            else setTg(id, t, "wifi", true); }), cell(2));
        g.addView(ctlTile(R.drawable.d_bell, "RING", false, () -> { ctl(id, "ring"); toast("Ringing your Mac"); }), cell(3));
        list.addView(g);
        hotspot();
        bluetooth(d, id, t);
        where(d, id);
        // send to Mac
        list.addView(Ui.label(this, "Send to Mac"));
        LinearLayout snd = new LinearLayout(this);
        snd.addView(sendBtn(R.drawable.d_clip, "Clipboard", () -> sendClip(id, nm)), cell(0));
        snd.addView(sendBtn(R.drawable.d_file, "File", () -> { pendingTo = id; startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), 7); }), cell(1));
        snd.addView(sendBtn(R.drawable.d_text, "Text", () -> askText(id, nm)), cell(3));
        list.addView(snd);
        rise();
    }
    void setTg(String id, JSONObject tg, String k, boolean v) { try { tg.put(k, v); } catch (Exception ignored) {} ctl(id, "tg:" + k + ":" + (v ? 1 : 0)); render(); }

    // ---------- now playing ----------
    void nowPlaying(String macId, JSONObject tg) {
        Object[] mm = Hub.macMedia(); JSONObject st = mm == null ? null : (JSONObject) mm[1]; boolean has = st != null && !st.optString("title").isEmpty();
        String to = mm == null ? macId : (String) mm[0];
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setBackground(Ui.gcard(this, 26)); int p = Ui.dp(this, 16); c.setPadding(p, p, p, p);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2); cl.topMargin = Ui.dp(this, 20); list.addView(c, cl);
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
        ImageView cover = new ImageView(this); cover.setScaleType(ImageView.ScaleType.CENTER_CROP); cover.setClipToOutline(true);
        android.graphics.drawable.GradientDrawable ph = new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{0xFF2A2A30, 0xFF121215}); ph.setCornerRadius(Ui.dp(this, 16)); cover.setBackground(ph);
        String img = has ? st.optString("img") : "";
        if (!img.isEmpty()) { Bitmap bm = ART.get(img); if (bm != null) cover.setImageBitmap(bm); else loadArt(img); }
        else { cover.setImageResource(R.drawable.d_speaker); cover.setColorFilter(0x40FFFFFF); cover.setScaleType(ImageView.ScaleType.CENTER_INSIDE); int q = Ui.dp(this, 24); cover.setPadding(q, q, q, q); }
        LinearLayout.LayoutParams cv = new LinearLayout.LayoutParams(Ui.dp(this, 76), Ui.dp(this, 76)); cv.rightMargin = Ui.dp(this, 14); row.addView(cover, cv);
        LinearLayout tx = new LinearLayout(this); tx.setOrientation(LinearLayout.VERTICAL);
        String app = has ? st.optString("app") : "";
        TextView k = Ui.mono(this, !has ? "NOTHING PLAYING" : (Hub.playing(to, st) ? "NOW PLAYING ON MAC" : "PAUSED ON MAC") + (app.isEmpty() ? "" : " · " + app.toUpperCase()), 9.5f, 0xFF8E8E93); k.setLetterSpacing(0.12f); k.setMaxLines(1); tx.addView(k);
        TextView tt = Ui.text(this, has ? st.optString("title") : "Your Mac is quiet", 18, 0xFFFFFFFF, true); tt.setMaxLines(2); tt.setEllipsize(android.text.TextUtils.TruncateAt.END); tt.setLineSpacing(0, 1.05f); tt.setPadding(0, Ui.dp(this, 5), 0, 0); tx.addView(tt);
        String who = has ? st.optString("author", st.optString("artist")) : "Play something and it shows here";
        TextView ar = Ui.text(this, who, 13, 0xFF8E8E93, false); ar.setMaxLines(1); ar.setEllipsize(android.text.TextUtils.TruncateAt.END); ar.setPadding(0, Ui.dp(this, 2), 0, 0); tx.addView(ar);
        row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f)); c.addView(row);
        // progress (tap or drag to seek)
        dur = has ? st.optDouble("dur", 0) : 0; playing = has && Hub.playing(to, st);
        String key = has ? st.optString("title") + "|" + st.optDouble("t", 0) + "|" + playing : "";
        // the real position: what the Mac said, plus how long ago it said it (when playing)
        if (!key.equals(trackKey)) { trackKey = key; double age = Math.min(Hub.stateAge(to), 30); posT = has ? st.optDouble("t", 0) + (playing ? age : 0) : 0; posAt = System.currentTimeMillis(); }
        FrameLayout track = new FrameLayout(this); track.setBackground(Ui.round(0x1FFFFFFF, Ui.dp(this, 2)));
        fill = new View(this); fill.setBackground(Ui.round(0xFFFFFFFF, Ui.dp(this, 2))); track.addView(fill, new FrameLayout.LayoutParams(0, -1));
        FrameLayout hit = new FrameLayout(this); hit.addView(track, new FrameLayout.LayoutParams(-1, Ui.dp(this, 4), Gravity.CENTER_VERTICAL));
        hit.setOnTouchListener((v, e) -> {
            if (dur <= 0) return false; double f = Math.max(0, Math.min(1, e.getX() / v.getWidth()));
            if (e.getAction() == MotionEvent.ACTION_DOWN || e.getAction() == MotionEvent.ACTION_MOVE) { dragging = true; posT = f * dur; posAt = System.currentTimeMillis(); progress(); v.getParent().requestDisallowInterceptTouchEvent(true); }
            if (e.getAction() == MotionEvent.ACTION_UP) { dragging = false; double tSeek = f * dur; new Thread(() -> { try { Hub.send(this, to, new JSONObject().put("type", "ctl").put("cmd", "seek").put("t", tSeek)); } catch (Exception ignored) {} }).start(); }
            if (e.getAction() == MotionEvent.ACTION_CANCEL) dragging = false;
            return true;
        });
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, Ui.dp(this, 20)); hl.topMargin = Ui.dp(this, 8); c.addView(hit, hl);
        LinearLayout times = new LinearLayout(this);
        tNow = Ui.mono(this, "0:00", 10, 0xFF8E8E93); times.addView(tNow, new LinearLayout.LayoutParams(0, -2, 1f));
        tDur = Ui.mono(this, dur > 0 ? clock(dur) : "--:--", 10, 0xFF8E8E93); times.addView(tDur); c.addView(times);
        progress();
        // prev, play/pause, next
        LinearLayout ctl = new LinearLayout(this); ctl.setGravity(Gravity.CENTER); ctl.setPadding(0, Ui.dp(this, 6), 0, 0);
        ctl.addView(press(Ui.icon(this, R.drawable.d_prev, 26, 0xFFFFFFFF), () -> ctl(to, "prev")), new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        FrameLayout pp = circleBtn(playing ? R.drawable.d_pause : R.drawable.d_play, 22, 0xFFFFFFFF, 0xFF000000);
        press(pp, () -> { playing = !playing; posT = curPos(); posAt = System.currentTimeMillis(); trackKey = ""; ctl(to, "toggle"); });
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(Ui.dp(this, 56), Ui.dp(this, 56)); pl.leftMargin = pl.rightMargin = Ui.dp(this, 26); ctl.addView(pp, pl);
        ctl.addView(press(Ui.icon(this, R.drawable.d_next, 26, 0xFFFFFFFF), () -> ctl(to, "next")), new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        c.addView(ctl);
        // volume
        if (tg.has("vol")) {
            LinearLayout vr = new LinearLayout(this); vr.setGravity(Gravity.CENTER_VERTICAL); vr.setPadding(0, Ui.dp(this, 16), 0, 0);
            vr.addView(Ui.icon(this, R.drawable.d_vol, 18, 0xFF8E8E93), new LinearLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 18)));
            TextView vn = Ui.mono(this, String.valueOf(tg.optInt("vol")), 11, 0xFFFFFFFF); vn.setGravity(Gravity.END);
            FrameLayout vt = new FrameLayout(this); vt.setBackground(Ui.round(Ui.CHIP, Ui.dp(this, 14))); vt.setClipToOutline(true);
            View vf = new View(this); vf.setBackground(Ui.round(0xFFFFFFFF, Ui.dp(this, 14))); vt.addView(vf, new FrameLayout.LayoutParams(0, -1));
            vt.post(() -> setW(vf, (int) (vt.getWidth() * tg.optInt("vol") / 100.0)));
            vt.setOnTouchListener((v, e) -> {
                int pct = (int) Math.round(Math.max(0, Math.min(1, e.getX() / v.getWidth())) * 100);
                setW(vf, (int) (v.getWidth() * pct / 100.0)); vn.setText(String.valueOf(pct)); v.getParent().requestDisallowInterceptTouchEvent(true);
                if (e.getAction() == MotionEvent.ACTION_DOWN) dragging = true;
                if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) { dragging = false; try { tg.put("vol", pct); } catch (Exception ignored) {} MacPanel.ctlV(this, macId, "volset", pct / 100.0); }
                return true;
            });
            LinearLayout.LayoutParams vtl = new LinearLayout.LayoutParams(0, Ui.dp(this, 28), 1f); vtl.leftMargin = vtl.rightMargin = Ui.dp(this, 12); vr.addView(vt, vtl);
            vr.addView(vn, new LinearLayout.LayoutParams(Ui.dp(this, 28), -2)); c.addView(vr);
        }
    }
    double curPos() { double p = posT + (playing && !dragging ? (System.currentTimeMillis() - posAt) / 1000.0 : 0); return dur > 0 ? Math.min(dur, p) : p; }
    void progress() {
        if (fill == null || tNow == null) return; double p = curPos();
        tNow.setText(clock(p)); View tr = (View) fill.getParent(); int w = tr.getWidth();
        if (w == 0) { tr.post(this::progress); return; }
        setW(fill, dur > 0 ? (int) (w * p / dur) : 0);
    }
    static void setW(View v, int w) { android.view.ViewGroup.LayoutParams l = v.getLayoutParams(); if (l.width != w) { l.width = w; v.setLayoutParams(l); } }
    static String clock(double s) { int x = (int) s; return x / 60 + ":" + String.format(java.util.Locale.US, "%02d", x % 60); }
    void loadArt(String img) {
        synchronized (ART) { if (ART.containsKey(img)) return; ART.put(img, null); }
        new Thread(() -> {
            try (java.io.InputStream in = new java.net.URL(img.startsWith("http") ? img : Hub.root() + img).openStream()) {
                Bitmap b = android.graphics.BitmapFactory.decodeStream(in); if (b != null) { synchronized (ART) { ART.put(img, b); } main.post(this::render); }
            } catch (Exception e) { synchronized (ART) { ART.remove(img); } }
        }).start();
    }

    // ---------- phone hotspot ----------
    void hotspot() {
        JSONObject me = Hub.device(Hub.id(this)); String hs = me == null ? "" : me.optString("hs"); if (hs.isEmpty() || hs.equals("nohelper")) return;
        boolean on = hs.startsWith("on "); String ssid = hs.contains(" ") ? hs.substring(hs.indexOf(' ') + 1) : "";
        LinearLayout c = new LinearLayout(this); c.setGravity(Gravity.CENTER_VERTICAL); c.setBackground(Ui.gcard(this, 26)); int p = Ui.dp(this, 16); c.setPadding(p, p, p, p);
        FrameLayout ic = circleBtn(R.drawable.d_hotspot, 22, on ? 0x2930D158 : Ui.CHIP, on ? Ui.GREEN : 0xFFFFFFFF);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)); il.rightMargin = Ui.dp(this, 14); c.addView(ic, il);
        LinearLayout tx = new LinearLayout(this); tx.setOrientation(LinearLayout.VERTICAL);
        tx.addView(Ui.text(this, "Phone hotspot", 15, 0xFFFFFFFF, true));
        TextView s = Ui.text(this, on ? "On" + (ssid.isEmpty() ? "" : " · “" + ssid + "”") + " · your Mac can join it" : "Off · turn on to get your Mac online anywhere", 12, 0xFF8E8E93, false); s.setPadding(0, Ui.dp(this, 2), 0, 0); tx.addView(s);
        c.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
        FrameLayout sw = new FrameLayout(this); sw.setBackground(Ui.round(on ? Ui.GREEN : 0x33FFFFFF, Ui.dp(this, 14)));
        View knob = new View(this); knob.setBackground(Ui.circle(0xFFFFFFFF)); FrameLayout.LayoutParams kl = new FrameLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22), (on ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL); kl.leftMargin = kl.rightMargin = Ui.dp(this, 3); sw.addView(knob, kl);
        c.addView(sw, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 28)));
        c.setOnClickListener(v -> new Thread(() -> { String r = Hotspot.ask(this, on ? "off" : "on"); toast(r.startsWith("ok") || r.startsWith("on") || r.startsWith("off") ? (on ? "Hotspot off" : "Hotspot on") : "Couldn't switch the hotspot"); HubService.poke(this); }).start());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = Ui.dp(this, 10); list.addView(c, lp);
    }

    // ---------- bluetooth on this Mac ----------
    // ---------- where the Mac is ----------
    void where(JSONObject d, String id) {
        list.addView(Ui.label(this, "Location"));
        LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setBackground(Ui.gcard(this, 26)); int p = Ui.dp(this, 16); c.setPadding(p, p, p, p);
        JSONObject me = null; for (int i = 0; i < Find.locs.length(); i++) { JSONObject o = Find.locs.optJSONObject(i); if (o != null && id.equals(o.optString("id"))) me = o; }
        LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout ic = circleBtn(R.drawable.d_mac, 20, Ui.CHIP, 0xFFFFFFFF); LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)); il.rightMargin = Ui.dp(this, 14); r.addView(ic, il);
        LinearLayout tx = new LinearLayout(this); tx.setOrientation(LinearLayout.VERTICAL);
        double[] here = Find.me(this);
        String headline = me == null ? "Not known yet" : here == null ? "Location known" : Find.far(Find.dist(here, me.optDouble("lat"), me.optDouble("lon"))).replace("WITH YOU", "With you").replace(" AWAY", " away").replace("KM", "km").replace(" M ", " m ");
        tx.addView(Ui.text(this, headline, 15, 0xFFFFFFFF, true));
        TextView s = Ui.mono(this, me == null ? "ALLOW LOCATION ON THE MAC, THEN TAP LOCATE" : "± " + me.optInt("acc") + " M · FIX " + Find.ago(me.optLong("at")), 10, 0xFF8E8E93); s.setPadding(0, Ui.dp(this, 3), 0, 0); tx.addView(s);
        r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f)); c.addView(r);
        LinearLayout btns = new LinearLayout(this); btns.setPadding(0, Ui.dp(this, 14), 0, 0); final JSONObject fm = me;
        btns.addView(Server.button(this, R.drawable.d_hotspot, "Locate now", true, () -> { ctl(id, "locate"); toast("Asking your Mac where it is…"); main.postDelayed(() -> Find.refresh(onChange), 6000); main.postDelayed(() -> Find.refresh(onChange), 12000); }), new LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1f));
        if (me != null) { View sp = new View(this); btns.addView(sp, new LinearLayout.LayoutParams(Ui.dp(this, 8), 1));
            btns.addView(Server.button(this, R.drawable.d_open, "Maps", false, () -> { String geo = fm.optDouble("lat") + "," + fm.optDouble("lon"); try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:" + geo + "?q=" + geo + "(MacBook)"))); } catch (Exception e) { toast("No maps app"); } }), new LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1f)); }
        c.addView(btns); list.addView(c);
    }
    // ---------- bluetooth on this Mac: power, what is connected (tap to disconnect), what is paired (tap to connect) ----------
    void bluetooth(JSONObject d, String id, JSONObject tg) {
        LinearLayout hd = new LinearLayout(this); hd.setGravity(Gravity.CENTER_VERTICAL); hd.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 8));
        TextView lb = Ui.label(this, "Bluetooth on this Mac"); lb.setPadding(Ui.dp(this, 4), 0, 0, 0); hd.addView(lb, new LinearLayout.LayoutParams(0, -2, 1f));
        if (tg.has("bt")) {
            boolean on = tg.optBoolean("bt"); FrameLayout sw = new FrameLayout(this); sw.setBackground(Ui.round(on ? Ui.GREEN : 0x33FFFFFF, Ui.dp(this, 14)));
            View knob = new View(this); knob.setBackground(Ui.circle(0xFFFFFFFF)); FrameLayout.LayoutParams kl = new FrameLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22), (on ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL); kl.leftMargin = kl.rightMargin = Ui.dp(this, 3); sw.addView(knob, kl);
            sw.setOnClickListener(v -> { if (on) Ui.sheet(this, "Bluetooth", "Turn off Bluetooth on the Mac?", new String[]{"Turn off"}, new int[]{R.drawable.d_hotspot}, 0, k -> setTg(id, tg, "bt", false)); else setTg(id, tg, "bt", true); });
            LinearLayout.LayoutParams swl = new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 28)); swl.rightMargin = Ui.dp(this, 2); hd.addView(sw, swl);
        }
        list.addView(hd);
        bluetoothList(d, id);
    }
    void bluetoothList(JSONObject d, String id) {
        JSONArray acc = d.optJSONArray("acc"); if (acc == null) acc = new JSONArray();
        LinearLayout card = new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL); card.setBackground(Ui.gcard(this, 26)); card.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 16), Ui.dp(this, 6));
        java.util.Set<String> hide = Bats.set(this, "bat_hide");
        for (int i = 0; i < acc.length(); i++) {
            JSONObject x = acc.optJSONObject(i); if (x == null) continue; Bats.E e = Bats.acc(this, x); if (hide.contains(e.key)) continue;
            if (card.getChildCount() > 0) { View sep = new View(this); sep.setBackgroundColor(0x0FFFFFFF); card.addView(sep, new LinearLayout.LayoutParams(-1, 1)); }
            LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)); il.rightMargin = Ui.dp(this, 12); r.addView(Ui.icon(this, e.icon, 22, 0xFFFFFFFF), il);
            LinearLayout tx = new LinearLayout(this); tx.setOrientation(LinearLayout.VERTICAL);
            TextView n = Ui.med(this, e.name, 14, 0xFFFFFFFF); n.setMaxLines(1); n.setEllipsize(android.text.TextUtils.TruncateAt.END); tx.addView(n);
            String sub = e.sub;
            if (!sub.isEmpty()) { TextView sb = Ui.mono(this, sub, 10, 0xFF8E8E93); sb.setPadding(0, Ui.dp(this, 3), 0, 0); tx.addView(sb); }
            r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
            if (e.ac) { r.addView(Ui.icon(this, R.drawable.d_bolt, 14, Ui.GREEN), new LinearLayout.LayoutParams(Ui.dp(this, 14), Ui.dp(this, 14))); TextView ac = Ui.title(this, "AC", 22); ac.setTextColor(Ui.GREEN); ac.setPadding(Ui.dp(this, 6), 0, 0, 0); r.addView(ac); }
            else if (e.l >= 0) { LinearLayout num = new LinearLayout(this); num.setGravity(Gravity.BOTTOM); TextView v = Ui.title(this, String.valueOf(e.l), 26); v.setTextColor(Bats.color(e, 0xFFFFFFFF)); num.addView(v); TextView pc = Ui.mono(this, "%", 11, 0xFF8E8E93); pc.setPadding(Ui.dp(this, 1), 0, 0, Ui.dp(this, 3)); num.addView(pc); r.addView(num); }
            r.setOnLongClickListener(v -> { Bats.menu(this, e, this::render); return true; });
            final String nm = x.optString("name");
            r.setOnClickListener(v -> Ui.sheet(this, e.sub.isEmpty() ? "Connected" : e.sub, e.name, new String[]{"Disconnect from the Mac", e.ac ? "It has a battery" : "It has no battery", "Hide from batteries"},
                new int[]{R.drawable.d_hotspot, R.drawable.d_plug, R.drawable.d_eyeoff}, 0, k -> {
                    if (k == 0) { ctl(id, "btd:" + nm); toast("Disconnecting " + e.name); }
                    else { String key = k == 1 ? "bat_nobat" : "bat_hide"; java.util.Set<String> s = Bats.set(this, key); if (k == 1 && e.ac) s.remove(e.key); else s.add(e.key); Hub.prefs(this).edit().putStringSet(key, s).apply(); render(); Widget.render(this); }
                }));
            card.addView(r);
        }
        // paired but not connected: tap to connect
        JSONArray off = null;   // only what is connected now
        for (int i = 0; off != null && i < off.length(); i++) {
            String nm = off.optString(i); if (nm.isEmpty()) continue;
            if (card.getChildCount() > 0) { View sep = new View(this); sep.setBackgroundColor(0x0FFFFFFF); card.addView(sep, new LinearLayout.LayoutParams(-1, 1)); }
            LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER_VERTICAL); r.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12)); r.setAlpha(0.55f);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)); il.rightMargin = Ui.dp(this, 12); r.addView(Ui.icon(this, Ui.iconRes("", nm), 22, 0xFFFFFFFF), il);
            LinearLayout tx = new LinearLayout(this); tx.setOrientation(LinearLayout.VERTICAL); tx.addView(Ui.med(this, nm, 14, 0xFFFFFFFF));
            TextView sb = Ui.mono(this, "NOT CONNECTED · TAP TO CONNECT", 10, 0xFF8E8E93); sb.setPadding(0, Ui.dp(this, 3), 0, 0); tx.addView(sb); r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
            r.setOnClickListener(v -> { ctl(id, "btc:" + nm); toast("Connecting " + nm + "…"); });
            card.addView(r);
        }
        if (card.getChildCount() == 0) { TextView e = Ui.text(this, "Nothing connected.", 13, 0xFF8E8E93, false); e.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14)); card.addView(e); }
        list.addView(card);
    }

    // ---------- pieces ----------
    LinearLayout.LayoutParams cell(int i) { LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, -2, 1f); l.leftMargin = i == 0 ? 0 : Ui.dp(this, 4); l.rightMargin = i == 3 ? 0 : Ui.dp(this, 4); return l; }
    FrameLayout circleBtn(int icon, int size, int bg, int tint) {
        FrameLayout f = new FrameLayout(this); f.setBackground(Ui.circle(bg));
        f.addView(Ui.icon(this, icon, size, tint), new FrameLayout.LayoutParams(Ui.dp(this, size), Ui.dp(this, size), Gravity.CENTER)); return f;
    }
    <T extends View> T press(T v, Runnable r) { v.setOnClickListener(x -> { x.animate().scaleX(0.9f).scaleY(0.9f).setDuration(70).withEndAction(() -> x.animate().scaleX(1).scaleY(1).setDuration(120)); r.run(); }); return v; }
    View ctlTile(int icon, String label, boolean on, Runnable r) {
        LinearLayout t = new LinearLayout(this); t.setOrientation(LinearLayout.VERTICAL); t.setGravity(Gravity.CENTER);
        t.setBackground(on ? Ui.round(0xFFFFFFFF, Ui.dp(this, 22)) : Ui.gcard(this, 22)); t.setMinimumHeight(Ui.dp(this, 84));
        t.addView(Ui.icon(this, icon, 22, on ? 0xFF000000 : 0xFFFFFFFF), new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)));
        TextView l = Ui.mono(this, label, 9, on ? 0xFF000000 : 0xFF8E8E93); l.setLetterSpacing(0.08f); l.setGravity(Gravity.CENTER); l.setPadding(0, Ui.dp(this, 8), 0, 0); t.addView(l, new LinearLayout.LayoutParams(-1, -2));
        return press(t, r);
    }
    View sendBtn(int icon, String label, Runnable r) {
        LinearLayout b = new LinearLayout(this); b.setGravity(Gravity.CENTER); b.setBackground(Ui.gcard(this, 20)); b.setMinimumHeight(Ui.dp(this, 56));
        b.addView(Ui.icon(this, icon, 18, 0xFFFFFFFF), new LinearLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 18)));
        TextView t = Ui.text(this, label, 13, 0xFFFFFFFF, false); t.setPadding(Ui.dp(this, 8), 0, 0, 0); b.addView(t);
        return press(b, r);
    }
    void sendClip(String id, String nm) {
        ClipData cd = getSystemService(ClipboardManager.class).getPrimaryClip(); CharSequence t = cd != null && cd.getItemCount() > 0 ? cd.getItemAt(0).coerceToText(this) : null;
        if (t == null || t.length() == 0) { toast("Clipboard is empty"); return; }
        String tx = t.toString(); Hub.lastSentClip = tx; new Thread(() -> toast(Hub.send(this, id, Hub.msg("type", "share", "what", "clip", "text", tx)) ? "Clipboard on " + nm : "Couldn't reach " + nm)).start();
    }
    void askText(String id, String nm) {
        EditText e = new EditText(this); e.setHint("A link or some text");
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Send to " + nm).setView(e)
            .setPositiveButton("Send", (x, y) -> { String t = e.getText().toString(); new Thread(() -> toast(Hub.sendText(this, id, t) ? "Sent" : "Couldn't send")).start(); }).setNegativeButton("Cancel", null).show();
    }
    String pendingTo;
    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != 7 || res != RESULT_OK || data == null || pendingTo == null) return;
        java.util.List<Uri> us = new java.util.ArrayList<>();
        if (data.getClipData() != null) for (int i = 0; i < data.getClipData().getItemCount(); i++) us.add(data.getClipData().getItemAt(i).getUri()); else if (data.getData() != null) us.add(data.getData());
        String to = pendingTo; toast("Sending " + us.size() + (us.size() == 1 ? " file…" : " files…"));
        new Thread(() -> { boolean ok = true; for (Uri u : us) ok &= Hub.sendFile(this, to, u); toast(ok ? "Sent" : "Couldn't send"); }).start();
    }
    void toast(String s) { main.post(() -> Toast.makeText(getApplicationContext(), s, Toast.LENGTH_SHORT).show()); }
}

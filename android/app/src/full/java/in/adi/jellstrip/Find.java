package in.adi.jellstrip;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Where your phone and Mac are: a dotted radar around you, then each device with its distance.
 *  Positions go only to your own server, and only your own phone or Mac can read them back. */
final class Find {
    static boolean anim = true; static volatile boolean locating;
    /** fresh fix on this phone, ask the Mac for its fix, then read everything back */
    static void locate(Activity a) {
        if (locating) return; locating = true; anim = true;
        JSONObject mac = Widget.mac(a); if (mac != null) { String id = mac.optString("id"); new Thread(() -> Hub.send(a, id, Hub.msg("type", "ctl", "cmd", "locate"))).start(); }
        Runnable done = () -> new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> refresh(() -> { locating = false; Hub.changed(); }), 7000);
        HubService s = HubService.inst; if (s != null) s.preciseFix(done); else done.run();
        Hub.changed();
    } static volatile JSONArray locs = new JSONArray(); static volatile boolean busy; static volatile String err = "";
    static void refresh(Runnable done) {
        if (busy) return; busy = true;
        new Thread(() -> {
            JSONObject r = Hub.call("GET", "/loc", null, 6000);
            if (r != null && r.optJSONArray("loc") != null) { locs = r.optJSONArray("loc"); err = ""; } else err = r == null ? "" : r.optString("error");
            busy = false; done.run();
        }).start();
    }
    /** this phone's own fix first (fresher than the server's copy) */
    static double[] me(Context c) {
        HubService s = HubService.inst; if (s != null && s.lastLoc != null) return new double[]{s.lastLoc.getLatitude(), s.lastLoc.getLongitude()};
        String id = Hub.id(c); for (int i = 0; i < locs.length(); i++) { JSONObject o = locs.optJSONObject(i); if (id.equals(o.optString("id"))) return new double[]{o.optDouble("lat"), o.optDouble("lon")}; }
        return null;
    }
    static double dist(double[] a, double la, double lo) {
        double r = 6371000, p1 = Math.toRadians(a[0]), p2 = Math.toRadians(la), dp = p2 - p1, dl = Math.toRadians(lo - a[1]);
        double h = Math.sin(dp / 2) * Math.sin(dp / 2) + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2); return 2 * r * Math.asin(Math.sqrt(h));
    }
    static double bearing(double[] a, double la, double lo) {
        double p1 = Math.toRadians(a[0]), p2 = Math.toRadians(la), dl = Math.toRadians(lo - a[1]);
        return Math.atan2(Math.sin(dl) * Math.cos(p2), Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl));
    }
    static String far(double m) { return m < 80 ? "WITH YOU" : m < 1000 ? Math.round(m / 10) * 10 + " M AWAY" : (m < 10000 ? String.format(java.util.Locale.US, "%.1f", m / 1000) : String.valueOf(Math.round(m / 1000))) + " KM AWAY"; }
    static String ago(long at) { long s = Math.max(0, (System.currentTimeMillis() - at) / 1000); return s < 90 ? "NOW" : s < 3600 ? s / 60 + " MIN AGO" : s < 86400 ? s / 3600 + " H AGO" : s / 86400 + " D AGO"; }

    static View build(Activity a) {
        LinearLayout box = new LinearLayout(a); box.setOrientation(LinearLayout.VERTICAL);
        String me = Hub.id(a); double[] here = me(a);
        boolean perm = a.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (!perm) {
            box.addView(card(a, "Let this phone share where it is", "Your location goes only to your own server, so your Mac and phone can find each other. Nothing else sees it.", "ALLOW", () ->
                a.requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION}, 3)));
        } else if (a.checkSelfPermission(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            box.addView(card(a, "Keep it updated in the background", "Choose “Allow all the time” so the last place stays right when the app is closed.", "OPEN SETTINGS", () ->
                a.requestPermissions(new String[]{android.Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 4)));
        }
        android.location.LocationManager lm = a.getSystemService(android.location.LocationManager.class);
        if (perm && lm != null && !lm.isLocationEnabled())
            box.addView(card(a, "Location is off on this phone", "Turn it on so the phone knows where it is, and where your AirPods, keyboard and speaker were last with you. It still goes only to your own server.", "TURN ON", () ->
                a.startActivity(new Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))));
        box.addView(new Nearby(a));
        // one row per thing: an accessory seen on both the phone and the Mac keeps its freshest place
        java.util.Map<String, JSONObject> uniq = new java.util.LinkedHashMap<>();
        for (int i = 0; i < locs.length(); i++) {
            JSONObject o = locs.optJSONObject(i); if (o == null) continue; String k = o.optString("id").startsWith("acc:") ? "acc:" + Bats.norm(o.optString("name")) : o.optString("id");
            JSONObject was = uniq.get(k); if (was == null || o.optBoolean("online") && !was.optBoolean("online") || o.optLong("at") > was.optLong("at") && o.optBoolean("online") == was.optBoolean("online")) uniq.put(k, o);
        }
        JSONArray view = new JSONArray(); for (JSONObject o : uniq.values()) view.put(o);
        List<JSONObject> others = new ArrayList<>();
        for (int i = 0; i < view.length(); i++) { JSONObject o = view.optJSONObject(i); if (o != null && !me.equals(o.optString("id"))) others.add(o); }
        // radar
        LinearLayout rc = new LinearLayout(a); rc.setOrientation(LinearLayout.VERTICAL); rc.setBackground(Ui.gcard(a, 32)); int p = Ui.dp(a, 18); rc.setPadding(p, p, p, p);
        LinearLayout hd = new LinearLayout(a); hd.setGravity(Gravity.CENTER_VERTICAL);
        TextView h = Ui.mono(a, "AROUND YOU", 10, 0xFF8E8E93); h.setLetterSpacing(0.14f); hd.addView(h, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView hs = Ui.mono(a, locating ? "LOCATING…" : "LOCATE NOW", 10, 0xFF000000); hs.setLetterSpacing(0.12f); hs.setBackground(Ui.round(0xFFFFFFFF, Ui.dp(a, 16))); hs.setPadding(Ui.dp(a, 12), Ui.dp(a, 7), Ui.dp(a, 12), Ui.dp(a, 7));
        hs.setOnClickListener(v -> locate(a)); hd.addView(hs); rc.addView(hd);
        HubService hsv = HubService.inst; android.location.Location ll = hsv == null ? null : hsv.lastLoc;
        JSONObject meRow = null; for (int i = 0; i < locs.length(); i++) { JSONObject o = locs.optJSONObject(i); if (o != null && me.equals(o.optString("id"))) meRow = o; }
        TextView accTv = Ui.mono(a, ll == null ? (meRow != null && !meRow.optString("approx").isEmpty() ? "THIS PHONE: " + meRow.optString("approx").replace("Devang's ", "").toUpperCase() + " · ± " + meRow.optInt("acc") + " M" : "NO FIX FOR THIS PHONE YET · TRY LOCATE NOW OUTSIDE") : "THIS PHONE ± " + Math.round(ll.getAccuracy()) + " M · " + ago(ll.getTime()), 9.5f, ll == null && meRow == null ? 0xFFFF9F0A : Ui.GREEN); accTv.setLetterSpacing(0.08f); accTv.setPadding(0, Ui.dp(a, 8), 0, 0); rc.addView(accTv);
        Radar r = new Radar(a, here, others); int sz = Ui.dp(a, 280);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(sz, sz); rl.gravity = Gravity.CENTER_HORIZONTAL; rl.topMargin = Ui.dp(a, 10); rc.addView(r, rl);
        LinearLayout.LayoutParams rcl = new LinearLayout.LayoutParams(-1, -2); rcl.topMargin = Ui.dp(a, 4); box.addView(rc, rcl);
        // list
        box.addView(Ui.label(a, "Your devices"));
        LinearLayout ls = new LinearLayout(a); ls.setOrientation(LinearLayout.VERTICAL); ls.setBackground(Ui.gcard(a, 26)); ls.setPadding(Ui.dp(a, 16), Ui.dp(a, 4), Ui.dp(a, 16), Ui.dp(a, 4));
        if (view.length() == 0) { TextView e = Ui.text(a, err.isEmpty() ? "No locations yet. They show up once your phone and Mac report in." : "Only your own phone or Mac can see locations.", 13, 0xFF8E8E93, false); e.setPadding(0, Ui.dp(a, 14), 0, Ui.dp(a, 14)); ls.addView(e); }
        for (int i = 0; i < view.length(); i++) {
            JSONObject o = view.optJSONObject(i); if (o == null) continue; boolean self = me.equals(o.optString("id"));
            if (ls.getChildCount() > 0) { View sep = new View(a); sep.setBackgroundColor(0x0FFFFFFF); ls.addView(sep, new LinearLayout.LayoutParams(-1, 1)); }
            LinearLayout row = new LinearLayout(a); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(0, Ui.dp(a, 14), 0, Ui.dp(a, 14));
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(Ui.dp(a, 22), Ui.dp(a, 22)); il.rightMargin = Ui.dp(a, 14);
            row.addView(Ui.icon(a, Ui.iconRes(o.optString("kind"), o.optString("name")), 22, 0xFFFFFFFF), il);
            LinearLayout tx = new LinearLayout(a); tx.setOrientation(LinearLayout.VERTICAL);
            boolean acc = o.optString("id").startsWith("acc:");
            tx.addView(Ui.med(a, self ? "This phone" : o.optString("name").replace("Devang's ", "").replace("Devang’s ", ""), 14, 0xFFFFFFFF));
            String far = self || here == null ? (!o.optString("approx").isEmpty() ? o.optString("approx").toUpperCase() : o.optInt("acc") > 0 ? "± " + o.optInt("acc") + " M" : "") : far(dist(here, o.optDouble("lat"), o.optDouble("lon")));
            String line = acc && o.optBoolean("online") ? "CONNECTED TO " + short_(o.optString("with")) + " NOW" : (acc ? "LAST WITH " + short_(o.optString("via")) + " · " : "") + (far.isEmpty() ? "" : far + " · ") + ago(o.optLong("at"));
            TextView sb = Ui.mono(a, line, 10, acc && o.optBoolean("online") ? Ui.GREEN : 0xFF8E8E93); sb.setPadding(0, Ui.dp(a, 3), 0, 0); tx.addView(sb);
            row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
            View dot = new View(a); dot.setBackground(Ui.circle(o.optBoolean("online") ? Ui.GREEN : 0x55FFFFFF)); row.addView(dot, new LinearLayout.LayoutParams(Ui.dp(a, 7), Ui.dp(a, 7)));
            row.setOnClickListener(v -> menu(a, o));
            ls.addView(row);
        }
        box.addView(ls);
        box.addView(Ui.label(a, "How exact"));
        TextView how = Ui.text(a, "This phone: GPS, about 5 to 20 m outside, more indoors. Your Mac: Wi-Fi, about 20 to 100 m. AirPods, headphones, keyboard and speaker: the last place they were connected to your phone or Mac. To find AirPods in a room, use the Nearby card above and play a sound. Everything stays on your own server.", 13, 0xFF8E8E93, false);
        how.setLineSpacing(Ui.dp(a, 3), 1f); how.setPadding(Ui.dp(a, 4), 0, Ui.dp(a, 4), 0); box.addView(how);
        return box;
    }
    static String short_(String n) { n = n.replace("Devang's ", "").replace("Devang’s ", "").toUpperCase(); return n.contains("MAC") ? "MAC" : n.contains("PHONE") || n.contains("NOTHING") ? "PHONE" : n; }
    static volatile boolean chirping;
    /** are the AirPods (or any Bluetooth headphones named like them) this phone's audio output right now? */
    static boolean podsOnPhone(Context c) {
        android.media.AudioManager am = c.getSystemService(android.media.AudioManager.class);
        for (android.media.AudioDeviceInfo d : am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS))
            if ((d.getType() == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || d.getType() == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET) && d.getProductName().toString().toLowerCase().contains("airpods")) return true;
        return false;
    }
    /** play a sound only in the AirPods: through this phone if they are on it, through the Mac if they are on the Mac; never out loud on the phone */
    static void findSound(Activity a) {
        if (chirping) { chirping = false; Hub.changed(); return; }
        if (podsOnPhone(a)) { chirp(a); android.widget.Toast.makeText(a, "Playing a sound in your AirPods", android.widget.Toast.LENGTH_SHORT).show(); return; }
        JSONObject mac = Widget.mac(a); boolean onMac = false;
        if (mac != null) { org.json.JSONArray acc = mac.optJSONArray("acc"); for (int i = 0; acc != null && i < acc.length(); i++) if (acc.optJSONObject(i).optString("name").toLowerCase().contains("airpods")) onMac = true; }
        if (onMac) { String id = mac.optString("id"); new Thread(() -> Hub.send(a, id, Hub.msg("type", "ctl", "cmd", "ring"))).start(); android.widget.Toast.makeText(a, "Your AirPods are on the Mac: playing the sound there", android.widget.Toast.LENGTH_SHORT).show(); return; }
        android.widget.Toast.makeText(a, "Your AirPods aren't connected to your phone or Mac. Open the case near the phone and follow the signal.", android.widget.Toast.LENGTH_LONG).show();
    }
    /** a chirp every second for up to 30 seconds, until Stop */
    static void chirp(Context c) {
        chirping = true; Hub.changed();
        new Thread(() -> {
            android.media.AudioManager am = c.getSystemService(android.media.AudioManager.class); int st = android.media.AudioManager.STREAM_MUSIC, was = am.getStreamVolume(st);
            am.setStreamVolume(st, am.getStreamMaxVolume(st), 0);
            android.media.ToneGenerator tg = new android.media.ToneGenerator(st, 100);
            try { for (int i = 0; i < 30 && chirping && podsOnPhone(c); i++) { tg.startTone(android.media.ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 700); Thread.sleep(1000); } } catch (Exception ignored) {}
            tg.stopTone(); tg.release(); am.setStreamVolume(st, was, 0); chirping = false; Hub.changed();
        }).start();
    }
    static void menu(Activity a, JSONObject o) {
        if (o.optString("id").startsWith("acc:")) { accMenu(a, o); return; }
        String nm = o.optString("name").replace("Devang's ", ""); String geo = o.optDouble("lat") + "," + o.optDouble("lon");
        JSONObject d = Hub.device(o.optString("id")); boolean ring = d != null && Ui.can(d, "ring") && !Hub.id(a).equals(o.optString("id"));
        String[] items = ring ? new String[]{"Open in Maps", "Ring it", "Copy coordinates"} : new String[]{"Open in Maps", "Copy coordinates"};
        int[] icons = ring ? new int[]{R.drawable.d_open, R.drawable.d_bell, R.drawable.d_copy} : new int[]{R.drawable.d_open, R.drawable.d_copy};
        Ui.sheet(a, ago(o.optLong("at")) + (o.optInt("acc") > 0 ? " · ± " + o.optInt("acc") + " M" : ""), nm, items, icons, -1, k -> {
            String w = items[k];
            if (w.startsWith("Open")) try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:" + geo + "?q=" + geo + "(" + Uri.encode(nm) + ")"))); } catch (Exception e) { android.widget.Toast.makeText(a, "No maps app", android.widget.Toast.LENGTH_SHORT).show(); }
            else if (w.startsWith("Ring")) { String id = o.optString("id"); new Thread(() -> Hub.send(a, id, Hub.msg("type", "ctl", "cmd", "ring"))).start(); android.widget.Toast.makeText(a, "Ringing " + nm, android.widget.Toast.LENGTH_SHORT).show(); }
            else { a.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("where", geo)); android.widget.Toast.makeText(a, "Copied", android.widget.Toast.LENGTH_SHORT).show(); }
        });
    }
    static void accMenu(Activity a, JSONObject o) {
        String nm = o.optString("name").replace("Devang's ", "").replace("Devang’s ", ""), geo = o.optDouble("lat") + "," + o.optDouble("lon"), with = o.optString("with");
        boolean onPhone = o.optBoolean("online") && short_(with).equals("PHONE"), onMac = o.optBoolean("online") && short_(with).equals("MAC");
        List<String> it = new ArrayList<>(); List<Integer> ic = new ArrayList<>();
        if (onPhone || onMac) { it.add("Play a sound"); ic.add(R.drawable.d_speaker); }
        it.add("Open last place in Maps"); ic.add(R.drawable.d_open); it.add("Copy coordinates"); ic.add(R.drawable.d_copy);
        int[] icons = new int[ic.size()]; for (int i = 0; i < icons.length; i++) icons[i] = ic.get(i);
        Ui.sheet(a, o.optBoolean("online") ? "Connected to " + short_(with).toLowerCase() : "Last with " + short_(o.optString("via")).toLowerCase() + " · " + ago(o.optLong("at")).toLowerCase(), nm, it.toArray(new String[0]), icons, -1, k -> {
            String w = it.get(k);
            if (w.startsWith("Play")) {
                findSound(a);
            } else if (w.startsWith("Open")) try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:" + geo + "?q=" + geo + "(" + Uri.encode(nm) + ")"))); } catch (Exception e) { android.widget.Toast.makeText(a, "No maps app", android.widget.Toast.LENGTH_SHORT).show(); }
            else { a.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("where", geo)); android.widget.Toast.makeText(a, "Copied", android.widget.Toast.LENGTH_SHORT).show(); }
        });
    }

    /** AirPods nearby: their own Bluetooth signal, live. Walk around; the dots fill up as you get closer. Works even when they are not connected. */
    static final class Nearby extends LinearLayout {
        final TextView state, sub, num; final LinearLayout barBox; Runnable tick; TextView play;
        Nearby(Activity a) {
            super(a); setOrientation(VERTICAL); setBackground(Ui.gcard(a, 26)); int p = Ui.dp(a, 18); setPadding(p, p, p, p);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = Ui.dp(a, 10); setLayoutParams(lp);
            LinearLayout top = new LinearLayout(a); top.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(Ui.dp(a, 22), Ui.dp(a, 22)); il.rightMargin = Ui.dp(a, 12); top.addView(Ui.icon(a, R.drawable.d_headphones, 22, 0xFFFFFFFF), il);
            LinearLayout tx = new LinearLayout(a); tx.setOrientation(VERTICAL);
            TextView k = Ui.mono(a, "AIRPODS NEARBY", 9.5f, 0xFF8E8E93); k.setLetterSpacing(0.14f); tx.addView(k);
            state = Ui.text(a, "Looking…", 17, 0xFFFFFFFF, true); state.setPadding(0, Ui.dp(a, 4), 0, 0); tx.addView(state);
            sub = Ui.mono(a, "OPEN THE CASE OR TAKE ONE OUT", 9.5f, 0xFF8E8E93); sub.setPadding(0, Ui.dp(a, 3), 0, 0); tx.addView(sub);
            top.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
            num = Ui.title(a, "", 30); top.addView(num); addView(top);
            barBox = new LinearLayout(a); barBox.setPadding(0, Ui.dp(a, 14), 0, 0); addView(barBox, new LinearLayout.LayoutParams(-1, -2));
            TextView play = Ui.mono(a, "PLAY SOUND", 10, 0xFF000000); play.setLetterSpacing(0.14f); play.setGravity(Gravity.CENTER); play.setBackground(Ui.round(0xFFFFFFFF, Ui.dp(a, 18))); play.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 10));
            play.setOnClickListener(v -> findSound(a)); this.play = play;
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-2, -2); pl.topMargin = Ui.dp(a, 14); addView(play, pl);
            tick = () -> { update(a); postDelayed(this.tick, 700); };
        }
        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); post(tick); }
        @Override protected void onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow(); }
        void update(Activity a) {
            HubService s = HubService.inst; int[] p = s == null ? null : s.pods; long age = s == null ? Long.MAX_VALUE : System.currentTimeMillis() - s.podsAt;
            int level;
            if (p == null || age > 15000) { state.setText(age < 600000 && p != null ? "Out of range" : "Not seen yet"); sub.setText(age < 600000 && p != null ? "LAST HEARD " + ago(s.podsAt) : "OPEN THE CASE OR TAKE ONE OUT"); num.setText(""); level = 0; }
            else {
                int rs = p.length > 6 ? p[6] : -90;
                String st = rs > -50 ? "Right here" : rs > -62 ? "Very close" : rs > -72 ? "In this room" : rs > -82 ? "Nearby" : "Far, keep looking";
                state.setText(st); level = Math.max(4, Math.min(100, (rs + 95) * 100 / 50));
                String b = (p[0] >= 0 ? "L " + p[0] : "L --") + " · " + (p[1] >= 0 ? "R " + p[1] : "R --") + (p[2] >= 0 ? " · CASE " + p[2] : "");
                sub.setText(b + (p[3] + p[4] + p[5] > 0 ? " · CHARGING" : "")); num.setText(level + "%"); num.setTextColor(level > 70 ? Ui.GREEN : 0xFFFFFFFF);
            }
            barBox.removeAllViews(); barBox.addView(new DotBar(a, level, 24, level > 70), new LinearLayout.LayoutParams(-1, -2));
            if (play != null) { play.setText(chirping ? "STOP SOUND" : "PLAY SOUND"); play.setTextColor(chirping ? 0xFFFFFFFF : 0xFF000000); play.setBackground(Ui.round(chirping ? Ui.RED : 0xFFFFFFFF, Ui.dp(a, 18))); }
        }
    }
    static View card(Activity a, String t, String s, String btn, Runnable r) {
        LinearLayout c = new LinearLayout(a); c.setOrientation(LinearLayout.VERTICAL); c.setBackground(Ui.gcard(a, 24)); int p = Ui.dp(a, 16); c.setPadding(p, p, p, p);
        c.addView(Ui.text(a, t, 15, 0xFFFFFFFF, true)); TextView st = Ui.text(a, s, 12.5f, 0xFF8E8E93, false); st.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 12)); c.addView(st);
        TextView b = Ui.mono(a, btn, 10, 0xFF000000); b.setLetterSpacing(0.14f); b.setBackground(Ui.round(0xFFFFFFFF, Ui.dp(a, 18))); b.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 10)); b.setOnClickListener(v -> r.run());
        c.addView(b, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2); l.bottomMargin = Ui.dp(a, 10); c.setLayoutParams(l); return c;
    }

    /** dotted rings (100 m, 1 km, 10 km, 100 km+), you in the middle, each device a white dot with its name */
    static final class Radar extends View {
        final double[] here; final List<JSONObject> others; final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); float sweep;
        Radar(Context c, double[] here, List<JSONObject> o) { super(c); this.here = here; this.others = o; Ui.init(c);
            if (!anim) { sweep = 1; return; } anim = false;
            android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(0, 1); va.setDuration(900); va.addUpdateListener(x -> { sweep = (float) x.getAnimatedValue(); invalidate(); }); va.start(); }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), cx = w / 2, cy = getHeight() / 2, R = Math.min(cx, cy) - Ui.dp(getContext(), 6), dr = Ui.dp(getContext(), 1.6f);
            String[] lab = {"100 M", "1 KM", "10 KM", "100 KM"};
            for (int k = 1; k <= 4; k++) {
                float r = R * k / 4f; int n = (int) (2 * Math.PI * r / Ui.dp(getContext(), 9));
                p.setColor(0x2EFFFFFF); for (int i = 0; i < n; i++) { double an = i * 2 * Math.PI / n; c.drawCircle(cx + (float) Math.cos(an) * r, cy + (float) Math.sin(an) * r, dr, p); }
                p.setColor(0x59FFFFFF); p.setTypeface(Ui.MONO); p.setTextSize(Ui.dp(getContext(), 7.5f)); p.setLetterSpacing(0.1f); p.setTextAlign(Paint.Align.LEFT);
                c.drawText(lab[k - 1], cx + Ui.dp(getContext(), 4), cy - r + Ui.dp(getContext(), 10), p);
            }
            p.setColor(Ui.GREEN); c.drawCircle(cx, cy, Ui.dp(getContext(), 5) * (0.6f + 0.4f * sweep), p);
            p.setColor(0x3330D158); c.drawCircle(cx, cy, Ui.dp(getContext(), 12) * sweep, p);
            if (here == null) return;
            for (JSONObject o : others) {
                double d = dist(here, o.optDouble("lat"), o.optDouble("lon")), b = bearing(here, o.optDouble("lat"), o.optDouble("lon"));
                float rr = (float) (d < 10 ? 0 : Math.min(1, Math.max(0.08, (Math.log10(Math.max(d, 10)) - 1) / 4))) * R * sweep;
                float x = cx + (float) Math.sin(b) * rr, y = cy - (float) Math.cos(b) * rr;
                boolean acc = o.optString("id").startsWith("acc:"); if (acc && o.optBoolean("online")) continue;   // with you: it is where its device is
                p.setColor(acc ? 0xFF8FB8FF : o.optBoolean("online") ? 0xFFFFFFFF : 0x80FFFFFF); c.drawCircle(x, y, Ui.dp(getContext(), acc ? 4 : 5), p);
                p.setTextAlign(Paint.Align.CENTER); p.setTypeface(Ui.MONO); p.setTextSize(Ui.dp(getContext(), 8.5f)); p.setColor(0xFFFFFFFF);
                String nm = o.optString("kind").equals("mac") ? "MAC" : o.optString("name").replace("Devang's ", "").replace("Devang’s ", "").toUpperCase();
                if (nm.length() > 12) nm = nm.substring(0, 11) + "…";
                c.drawText(nm, x, y - Ui.dp(getContext(), 10), p);
            }
        }
    }
}

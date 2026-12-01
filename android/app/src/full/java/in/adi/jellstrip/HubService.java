package in.adi.jellstrip;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.MediaStore;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Keeps this phone on the hub: presence, incoming messages, battery, the universal clipboard and share targets. */
public class HubService extends Service {
    static final String CH_HUB = "hub-silent", CH_IN = "inbox";
    static volatile boolean running;
    final Handler main = new Handler(Looper.getMainLooper());
    volatile int ver = -1;
    volatile JSONObject bat = null;
    final Map<String, JSONObject> acc = Collections.synchronizedMap(new LinkedHashMap<>());
    long lastClipTrigger = 0;

    /** With notification access on, Android itself keeps this app's process alive (it holds the listener), so the
     *  service runs as a plain one: no "connected" notice at all. Without it, a foreground service is the only way. */
    static volatile boolean foreground;
    static boolean listenerOn(Context c) {
        String s = android.provider.Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(c.getPackageName());
    }
    public static void start(Context c) {
        Intent i = new Intent(c, HubService.class);
        if (listenerOn(c)) try { c.startService(i); return; } catch (Exception ignored) {}
        try { c.startForegroundService(i.putExtra("fg", true)); } catch (Exception ignored) {}
    }

    @Override public IBinder onBind(Intent i) { return null; }

    static HubService inst;
    /** ask the hotspot helper again and send the new state at once (after a switch from the app) */
    static void poke(Context c) { HubService s = inst; if (s == null) return; s.hsState = Hotspot.ask(s, "state"); s.report(); }

    // ---------- AirPods: left, right and case from their Bluetooth advert (Android only shows one number, if any) ----------
    // ---------- where this phone is (to your own server only), and keeping Wireless debugging on for the Mac's screen mirroring ----------
    volatile android.location.Location lastLoc; boolean locOn;
    final android.location.LocationListener locL = l -> { lastLoc = l; new Thread(this::report).start(); };
    void startLoc() {
        if (locOn || (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED)) return;
        try {
            android.location.LocationManager lm = getSystemService(android.location.LocationManager.class);
            for (String pv : new String[]{"fused", "network", "gps"}) try { android.location.Location l = lm.getLastKnownLocation(pv); if (l != null && (lastLoc == null || l.getTime() > lastLoc.getTime())) lastLoc = l; } catch (Exception ignored) {}
            String pv = lm.hasProvider("fused") ? "fused" : "network";
            lm.requestLocationUpdates(pv, 5 * 60 * 1000L, 100f, locL, Looper.getMainLooper()); locOn = true;
        } catch (Exception ignored) {}
    }
    void keepAdbWifi() {
        if (checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) return;
        try {
            android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
            android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (nc != null && nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) && android.provider.Settings.Global.getInt(getContentResolver(), "adb_wifi_enabled", 0) == 0)
                android.provider.Settings.Global.putInt(getContentResolver(), "adb_wifi_enabled", 1);
        } catch (Exception ignored) {}
    }
    volatile int[] pods; volatile long podsAt; static volatile boolean findMode;
    /** the Find tab is open: scan fast for AirPods even when they are not connected, so you can walk towards them */
    static void find(boolean on) { findMode = on; HubService s = inst; if (s == null) return; s.main.post(() -> { s.podScan(false); s.podScan(on || s.podsWanted); if (on) s.oneFix(); }); }
    /** Locate now: a fresh GPS fix (5-20 m outdoors), falling back to the network one */
    void preciseFix(Runnable done) {
        if (android.os.Build.VERSION.SDK_INT < 30 || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) { done.run(); return; }
        try {
            android.location.LocationManager lm = getSystemService(android.location.LocationManager.class); android.os.CancellationSignal cs = new android.os.CancellationSignal();
            String pv = lm.isProviderEnabled("gps") ? "gps" : lm.hasProvider("fused") ? "fused" : "network";
            main.postDelayed(cs::cancel, 40000);
            lm.getCurrentLocation(pv, cs, getMainExecutor(), l -> { if (l != null) lastLoc = l; new Thread(() -> { report(); main.post(done); }).start(); });
        } catch (Exception e) { done.run(); }
    }
    void oneFix() {
        if (android.os.Build.VERSION.SDK_INT < 30 || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        try {
            startLoc(); android.location.LocationManager lm = getSystemService(android.location.LocationManager.class);
            lm.getCurrentLocation(lm.hasProvider("fused") ? "fused" : "network", null, getMainExecutor(), l -> { if (l != null) { lastLoc = l; new Thread(this::report).start(); } });
        } catch (Exception ignored) {}
    }
    volatile boolean podsWanted; android.bluetooth.le.ScanCallback podCb;
    void podScan(boolean want) {
        try {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) return;
            android.bluetooth.le.BluetoothLeScanner sc = getSystemService(android.bluetooth.BluetoothManager.class).getAdapter().getBluetoothLeScanner(); if (sc == null) return;
            if (!want) { if (podCb != null) { sc.stopScan(podCb); podCb = null; } return; }
            if (podCb != null) return;
            android.bluetooth.le.ScanCallback cb = new android.bluetooth.le.ScanCallback() {
                @Override public void onScanResult(int t, android.bluetooth.le.ScanResult r) {
                    android.bluetooth.le.ScanRecord rec = r.getScanRecord(); if (rec == null) return;
                    byte[] d = rec.getManufacturerSpecificData(76); if (d == null || d.length < 9 || d[0] != 0x07) return;
                    boolean flip = (((d[5] >> 4) & 0x0F) & 0x02) == 0;
                    int hi6 = (d[6] >> 4) & 0x0F, lo6 = d[6] & 0x0F, chg = (d[7] >> 4) & 0x0F, cs = d[7] & 0x0F;
                    int left = flip ? hi6 : lo6, right = flip ? lo6 : hi6;
                    int[] old = pods; int rs = old != null && System.currentTimeMillis() - podsAt < 5000 ? (old[6] * 2 + r.getRssi()) / 3 : r.getRssi();
                    pods = new int[]{left > 10 ? -1 : left * 10, right > 10 ? -1 : right * 10, cs > 10 ? -1 : cs * 10,
                        (chg & (flip ? 0b10 : 0b01)) != 0 ? 1 : 0, (chg & (flip ? 0b01 : 0b10)) != 0 ? 1 : 0, (chg & 0b100) != 0 ? 1 : 0, rs};
                    boolean first = podsAt == 0; podsAt = System.currentTimeMillis();
                    if (first) android.util.Log.i("JellsTrip", "airpods advert len=" + d.length + " rssi=" + r.getRssi());
                    if (first) new Thread(() -> { scanBt(); report(); }).start();
                }
            };
            android.bluetooth.le.ScanFilter f = new android.bluetooth.le.ScanFilter.Builder().setManufacturerData(76, new byte[]{0x07}, new byte[]{(byte) 0xFF}).build();
            sc.startScan(java.util.Collections.singletonList(f), new android.bluetooth.le.ScanSettings.Builder().setScanMode(findMode ? android.bluetooth.le.ScanSettings.SCAN_MODE_LOW_LATENCY : android.bluetooth.le.ScanSettings.SCAN_MODE_BALANCED).build(), cb);
            podCb = cb;
        } catch (Exception e) { podCb = null; android.util.Log.w("JellsTrip", "pod scan: " + e); }
    }
    @Override public void onCreate() {
        super.onCreate(); running = true; inst = this; try { adi.yt.ReleaseWatch.start(getApplicationContext()); } catch (Throwable ignored) {}
        NotificationManager nm = getSystemService(NotificationManager.class);
        // the keep-alive notice Android requires, on a channel that never shows (the service keeps running)
        nm.deleteNotificationChannel("hub");
        NotificationChannel hub = new NotificationChannel(CH_HUB, "Keeps JellsTrip connected (hidden)", NotificationManager.IMPORTANCE_NONE); hub.setShowBadge(false);
        NotificationChannel in = new NotificationChannel(CH_IN, "From your devices", NotificationManager.IMPORTANCE_HIGH);
        nm.createNotificationChannel(hub); nm.createNotificationChannel(in);
        nm.cancel(1);

        int ex = Build.VERSION.SDK_INT >= 33 ? Context.RECEIVER_EXPORTED : 0;
        registerReceiver(power, new IntentFilter(Intent.ACTION_BATTERY_CHANGED), ex);
        IntentFilter bt = new IntentFilter("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED");
        bt.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED); bt.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        registerReceiver(btBattery, bt, ex);
        Hub.listeners.add(onDevices);
        getSystemService(ClipboardManager.class).addPrimaryClipChangedListener(clipChanged);

        threads();
        // any network change (Wi-Fi <-> cellular, hotspot, Tailscale): find the server again at once
        try {
            getSystemService(android.net.ConnectivityManager.class).registerDefaultNetworkCallback(new android.net.ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(android.net.Network n) { reconnect(); }
                @Override public void onLinkPropertiesChanged(android.net.Network n, android.net.LinkProperties lp) { reconnect(); }
            });
        } catch (Exception ignored) {}
        // watchdog: if nothing got through for a while, or a loop died, start over
        new Thread(() -> { while (running) { sleep(20000); try {
            if (System.currentTimeMillis() - lastOk > 70000) reconnect();
            threads();
        } catch (Throwable ignored) {} } }, "hub-watchdog").start();
        new Thread(this::stateLoop, "hub-state").start();
        if (checkSelfPermission(Manifest.permission.READ_LOGS) == PackageManager.PERMISSION_GRANTED) new Thread(this::clipWatch, "clip-watch").start();
        Hotspot.start(this);
    }
    @Override public int onStartCommand(Intent i, int f, int id) {
        if (i != null && i.getBooleanExtra("fg", false) && !foreground) {
            foreground = true; Notification n = ongoing();
            if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE); else startForeground(1, n);
        }
        return START_STICKY;
    }
    @Override public void onDestroy() {
        running = false; Hub.listeners.remove(onDevices);
        try { unregisterReceiver(power); unregisterReceiver(btBattery); } catch (Exception ignored) {}
        super.onDestroy();
    }

    // ---------- the hub ----------
    Thread poller, watcher; volatile long lastOk = System.currentTimeMillis(), lastKick;
    synchronized void threads() {
        if (poller == null || !poller.isAlive()) { poller = new Thread(this::pollLoop, "hub-poll"); poller.start(); }
        if (watcher == null || !watcher.isAlive()) { watcher = new Thread(this::watchLoop, "hub-devices"); watcher.start(); }
    }
    void reconnect() {
        if (System.currentTimeMillis() - lastKick < 3000) return; lastKick = System.currentTimeMillis();
        new Thread(() -> { try { Hub.pickBase(); if (Hub.hello(this)) { lastOk = System.currentTimeMillis(); report(); Hub.changed(); } } catch (Throwable ignored) {} }).start();
    }
    void pollLoop() {
        Hub.pickBase(); Hub.hello(this); report();
        while (running) try {
            JSONObject r = Hub.call("GET", "/poll?id=" + Hub.id(this) + "&wait=25", null, 35000);
            int code = r.optInt("_code");
            if (code == 404) { Hub.hello(this); report(); continue; }
            if (code != 200) {
                Hub.online = false; Hub.changed(); sleep(4000); Hub.pickBase(); Hub.hello(this); report(); continue;
            }
            lastOk = System.currentTimeMillis();
            if (!Hub.online) { Hub.online = true; Hub.changed(); }
            JSONArray msgs = r.optJSONArray("msgs");
            for (int i = 0; msgs != null && i < msgs.length(); i++) try { handle(msgs.optJSONObject(i)); } catch (Throwable ignored) {}   // one bad message never stops the loop
        } catch (Throwable t) { sleep(2000); }
    }
    void watchLoop() {
        while (running) try {
            long t0 = System.currentTimeMillis();
            JSONObject r = Hub.call("GET", "/devices?ver=" + ver + "&wait=25", null, 35000);
            JSONArray d = r.optJSONArray("devices");
            if (r.optInt("_code") == 200 && d != null) {
                ver = r.optInt("ver", ver); Hub.devices = d; Hub.devAt = System.currentTimeMillis(); Hub.changed();
                if (System.currentTimeMillis() - t0 < 800) sleep(1500);
            } else sleep(5000);
        } catch (Throwable t) { sleep(2000); }
    }
    static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) {} }

    final Runnable onDevices = () -> main.post(() -> { updateOngoing(); publishShareTargets(); Widget.render(this); RemoteMedia.update(this); shareHotspotKey(); });
    final java.util.Set<String> keyed = new java.util.HashSet<>();
    /** each Mac gets the Instant Hotspot key once per run (it keeps it for when there is no network) */
    void shareHotspotKey() {
        JSONArray a = Hub.devices;
        for (int i = 0; i < a.length(); i++) {
            JSONObject d = a.optJSONObject(i); if (d == null || !"mac".equals(d.optString("kind")) || !d.optBoolean("online") || !keyed.add(d.optString("id"))) continue;
            String to = d.optString("id");
            new Thread(() -> { try {
                String r = Hotspot.ask(this, "state"); String ssid = r.startsWith("on ") || r.startsWith("off ") ? r.substring(r.indexOf(' ') + 1) : "";
                String pw = Hotspot.ask(this, "pass"); if (pw.equals("denied") || pw.equals("nohelper") || pw.equals("error")) pw = "";
                Hub.send(this, to, new JSONObject().put("type", "hskey").put("key", Hotspot.key(this)).put("ssid", ssid).put("pass", pw));   // to your own Mac only, so it can join
            } catch (Exception ignored) {} }).start();
        }
    }
    // fires when this app may read the clipboard (it's in front); otherwise Android logs a refusal that clipWatch picks up
    final ClipboardManager.OnPrimaryClipChangedListener clipChanged = () -> {
        try {
            android.content.ClipData c = getSystemService(ClipboardManager.class).getPrimaryClip();
            if (c == null || c.getItemCount() == 0) return;
            CharSequence t = c.getItemAt(0).coerceToText(this); if (t == null) return;
            String s = t.toString(); if (s.equals(Hub.lastRemoteClip) || s.equals(Hub.lastSentClip)) return;
            new Thread(() -> Hub.sendClip(this, s)).start();
        } catch (Exception ignored) {}
    };
    // what's playing on this phone, every few seconds while something is
    String lastState = "";
    long btAt = 0;
    boolean wasPlaying = false;
    int playStreak = 0;
    long releasedAt = 0;
    /** are the AirPods on the Mac right now (the Mac reports its Bluetooth accessories to the hub)? */
    boolean podsOnMac() {
        org.json.JSONArray a = Hub.devices;
        for (int i = 0; a != null && i < a.length(); i++) { JSONObject d = a.optJSONObject(i); if (d == null || !"mac".equals(d.optString("kind"))) continue;
            org.json.JSONArray acc = d.optJSONArray("acc"); for (int k = 0; acc != null && k < acc.length(); k++) if (acc.optJSONObject(k).optString("name").toLowerCase().contains("airpods")) return true; }
        return false;
    }
    void stateLoop() {
        while (running) {
            if (System.currentTimeMillis() - btAt > 60000) { btAt = System.currentTimeMillis(); scanBt(); report(); }
            JSONObject st = Remote.state(this);
            String key = st == null ? "" : st.optString("id") + st.optBoolean("playing") + (st.optLong("t") / 5);
            // AirPods follow what's playing: music starts here while they're on the Mac → ask the Mac to let them go
            boolean playing = st != null && st.optBoolean("playing");
            // like Apple: only when you start playing here (screen on, you're using the phone) and it keeps playing
            playStreak = playing ? playStreak + 1 : 0;
            boolean using = getSystemService(android.os.PowerManager.class).isInteractive();
            if (playStreak == 2 && using && System.currentTimeMillis() - releasedAt > 30000 && !Find.podsOnPhone(this) && podsOnMac()) {
                releasedAt = System.currentTimeMillis();
                new Thread(() -> Hub.send(this, "mac-ashell", Hub.msg("type", "ctl", "cmd", "pods-release"))).start();
            }
            wasPlaying = playing;
            if (!key.equals(lastState)) {
                lastState = key;
                try { Hub.call("POST", "/state", new JSONObject().put("id", Hub.id(this)).put("state", st == null ? JSONObject.NULL : st), 8000); } catch (Exception ignored) {}
            }
            sleep(st != null && st.optBoolean("playing") ? 3000 : 6000);
        }
    }

    // ---------- incoming ----------
    void handle(JSONObject m) {
        if (m == null) return;
        String who = m.optString("fromName", "a device"), what = m.optString("what");
        switch (m.optString("type")) {
            case "share":
                if ("clip".equals(what)) {
                    String t = m.optString("text"); Hub.lastRemoteClip = t;
                    main.post(() -> {
                        ClipboardManager cm = getSystemService(ClipboardManager.class);
                        cm.setPrimaryClip(ClipData.newPlainText("From " + who, t));
                        Toast.makeText(this, "Copied from " + who, Toast.LENGTH_SHORT).show();
                    });
                } else if ("link".equals(what)) {
                    String u = m.optString("url");
                    inbox("Link from " + who, u, new Intent(Intent.ACTION_VIEW, Uri.parse(u)), u);
                } else if ("text".equals(what)) {
                    String t = m.optString("text");
                    inbox("Text from " + who, t, null, t);
                } else if ("pushed".equals(what)) {
                    // dropped on the phone's window on the Mac: already in Downloads — make it show up, and say so
                    String name = m.optString("name");
                    String path = new java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), name).getAbsolutePath();
                    android.media.MediaScannerConnection.scanFile(this, new String[]{path}, null, (p, uri) -> {
                        Intent open = uri == null ? null : new Intent(Intent.ACTION_VIEW).setDataAndType(uri, getContentResolver().getType(uri));
                        inbox(name, "From " + who + " · in Downloads", open, null);
                    });
                } else if ("file".equals(what)) {
                    JSONObject f = m.optJSONObject("file"); if (f != null) download(f, who);
                }
                break;
            case "ctl":
                if ("notifsync".equals(m.optString("cmd"))) { NotifListener l = NotifListener.inst; if (l != null) l.syncAll(); break; }
                if (m.optString("cmd").startsWith("hotspot:")) { String w = m.optString("cmd").substring(8); new Thread(() -> { Hotspot.ask(this, w); report(); }).start(); break; }
                if ("pods-take".equals(m.optString("cmd"))) {   // the Mac let the AirPods go: connect them here by itself (one tap if it can't)
                    Runnable note = () -> {
                        Intent bt = new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        getSystemService(NotificationManager.class).notify(98, new Notification.Builder(this, CH_IN).setSmallIcon(R.drawable.ic_waves)
                            .setContentTitle("Your AirPods are free").setContentText("Tap to connect them to this phone").setAutoCancel(true).setTimeoutAfter(60000)
                            .setContentIntent(PendingIntent.getActivity(this, 98, bt, PendingIntent.FLAG_IMMUTABLE)).build());
                    };
                    if (Find.podsOnPhone(this)) break;
                    CopyWatch cw = CopyWatch.inst;
                    if (cw != null) cw.podsToPhone(note); else note.run();
                    break;
                }
                if (adi.yt.Connect.onCtl(this, m)) break;
                Remote.ctl(this, m);
                if (m.optString("cmd").startsWith("torch")) new Thread(this::report).start();
                if ("ring".equals(m.optString("cmd"))) {
                    Intent stop = new Intent(this, ActionReceiver.class).setAction("stopring");
                    getSystemService(NotificationManager.class).notify(99, new Notification.Builder(this, CH_IN).setSmallIcon(R.drawable.ic_waves)
                        .setContentTitle("Ringing — " + who + " is looking for this phone").setContentText("Tap to stop").setAutoCancel(true)
                        .setContentIntent(PendingIntent.getBroadcast(this, 99, stop, PendingIntent.FLAG_IMMUTABLE)).build());
                }
                break;
            case "play":
                adi.yt.Connect.onPlay(this, m);
                break;
            case "drop-offer":
                Drop.offer(this, m);
                break;
            case "drop-done":
                Drop.done(this, m);
                break;
            case "notify-act":
                NotifListener.act(m);
                break;
            case "notify":
                Intent op = m.optString("open").isEmpty() ? null : new Intent(this, adi.yt.YtActivity.class).putExtra("open", m.optString("open"));
                inbox(m.optString("title", who), m.optString("body", m.optString("text")), op, null);
                break;
        }
    }
    int nid = 100;
    void inbox(String title, String body, Intent open, String copy) {
        int id = nid++;
        Notification.Builder b = new Notification.Builder(this, CH_IN).setSmallIcon(R.drawable.ic_waves).setContentTitle(title).setContentText(body)
            .setStyle(new Notification.BigTextStyle().bigText(body)).setAutoCancel(true).setColor(0xFF30D158);
        if (open != null) {
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            PendingIntent pi = PendingIntent.getActivity(this, id, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            b.setContentIntent(pi).addAction(new Notification.Action.Builder(null, "Open", pi).build());
        }
        if (copy != null) {
            Intent c = new Intent(this, ActionReceiver.class).setAction("copy").putExtra("text", copy).putExtra("nid", id);
            b.addAction(new Notification.Action.Builder(null, "Copy", PendingIntent.getBroadcast(this, id, c, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)).build());
        }
        getSystemService(NotificationManager.class).notify(id, b.build());
    }
    void download(JSONObject f, String who) {
        new Thread(() -> {
            String name = f.optString("name", "file"), type = f.optString("type", "application/octet-stream"), path = f.optString("url");
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(path.startsWith("http") ? path : Hub.root() + path).openConnection();
                h.setConnectTimeout(6000); h.setReadTimeout(60000);
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, name); v.put(MediaStore.Downloads.MIME_TYPE, type);
                v.put(MediaStore.Downloads.RELATIVE_PATH, "Download/JellsTrip"); v.put(MediaStore.Downloads.IS_PENDING, 1);
                Uri dest = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                try (InputStream in = h.getInputStream(); OutputStream o = getContentResolver().openOutputStream(dest)) {
                    byte[] buf = new byte[1 << 16]; int n; while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                }
                v.clear(); v.put(MediaStore.Downloads.IS_PENDING, 0); getContentResolver().update(dest, v, null, null);
                Hub.call("DELETE", path.replaceFirst("^.*?/hub", ""), null, 8000);
                Intent open = new Intent(Intent.ACTION_VIEW).setDataAndType(dest, type);
                inbox(name + " from " + who, "Saved to Downloads › JellsTrip", open, null);
            } catch (Exception e) { inbox("Couldn’t save " + name, "from " + who, null, null); }
        }, "download").start();
    }

    // ---------- the ongoing notification: who's online, and one tap to send the clipboard ----------
    Notification ongoing() {
        int on = 0; StringBuilder playing = new StringBuilder();
        JSONArray a = Hub.devices; String me = Hub.id(this);
        for (int i = 0; i < a.length(); i++) {
            JSONObject d = a.optJSONObject(i); if (d == null || me.equals(d.optString("id")) || !d.optBoolean("online")) continue; on++;
            JSONObject st = d.optJSONObject("state");
            if (st != null && st.optBoolean("playing") && playing.length() == 0) playing.append(" · ").append(d.optString("name")).append(" ▶ ").append(st.optString("title"));
        }
        String text = !Hub.online ? "Connecting to your server…" : (on == 0 ? "No other device online" : on + (on == 1 ? " device" : " devices") + " online") + playing;
        Intent clip = new Intent(this, ClipActivity.class).setAction("send").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return new Notification.Builder(this, CH_HUB).setSmallIcon(R.drawable.ic_waves).setContentTitle("JellsTrip").setContentText(text)
            .setOngoing(true).setShowWhen(false).setColor(0xFF30D158)
            .setContentIntent(PendingIntent.getActivity(this, 1, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
            .addAction(new Notification.Action.Builder(null, "Send clipboard", PendingIntent.getActivity(this, 2, clip, PendingIntent.FLAG_IMMUTABLE)).build())
            .build();
    }
    void updateOngoing() { if (foreground) getSystemService(NotificationManager.class).notify(1, ongoing()); }

    // ---------- your devices in the share sheet's top row (like AirDrop) ----------
    String shareKey = "";
    void publishShareTargets() {
        List<JSONObject> t = Hub.targets(this, "share");
        StringBuilder key = new StringBuilder(); for (JSONObject d : t) key.append(d.optString("id")).append(d.optString("name"));
        key.append(Widget.mac(this) != null);
        if (key.toString().equals(shareKey)) return; shareKey = key.toString();
        ShortcutManager sm = getSystemService(ShortcutManager.class); List<ShortcutInfo> list = new ArrayList<>(); int rank = 0;
        String[][] acts = {{"clip", "Send clipboard to Mac"}, {"toggle", "Play / pause Mac"}, {"lock", "Lock Mac"}};
        int[] ics = {R.drawable.i_clip, R.drawable.i_play, R.drawable.i_lock};
        if (Widget.mac(this) != null) for (int i = 0; i < acts.length; i++)
            list.add(new ShortcutInfo.Builder(this, "do:" + acts[i][0]).setShortLabel(acts[i][1]).setRank(rank++).setIcon(Icon.createWithResource(this, ics[i]))
                .setIntent(new Intent(Intent.ACTION_VIEW).setClass(this, QuickAction.class).putExtra("do", acts[i][0]).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)).build());
        for (JSONObject d : t) {
            if (rank >= 4) break;
            ShortcutInfo s = new ShortcutInfo.Builder(this, "dev:" + d.optString("id")).setShortLabel(d.optString("name")).setLongLived(true).setRank(rank++)
                .setIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
                .setCategories(Collections.singleton("in.adi.jellstrip.SHARE_TARGET"))
                .setIntent(new Intent(Intent.ACTION_DEFAULT).setClass(this, MainActivity.class)).build();
            list.add(s);
        }
        try { sm.setDynamicShortcuts(list); } catch (Exception ignored) {}
    }

    // ---------- batteries: this phone and the headphones connected to it ----------
    final BroadcastReceiver power = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), s = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100), st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            if (l < 0) return;
            int pct = Math.round(100f * l / s); boolean ch = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0 || st == BatteryManager.BATTERY_STATUS_CHARGING;   // plugged in = shown at once
            if (bat != null && bat.optInt("l") == pct && bat.optBoolean("c") == ch) return;
            try { bat = new JSONObject().put("l", pct).put("c", ch); } catch (Exception ignored) {}
            // our own tile changes at once; the hub hears it in the same instant
            try { JSONObject me = Hub.device(Hub.id(c)); if (me != null) { me.put("bat", bat); Hub.changed(); } } catch (Exception ignored) {}
            new Thread(HubService.this::report).start();
        }
    };
    // everything connected to this phone over Bluetooth (earbuds, watch, car, speaker…), with battery where it reports one
    final java.util.Map<String, Integer> btLevel = new java.util.HashMap<>();
    final BroadcastReceiver btBattery = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            BluetoothDevice dev = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (dev != null) { int l = i.getIntExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1); if (l >= 0) btLevel.put(dev.getAddress(), l); }
            main.postDelayed(() -> new Thread(() -> { scanBt(); report(); }).start(), 1500);
        }
    };
    static String btKind(BluetoothDevice d, String name) {
        String n = name.toLowerCase();
        if (n.contains("watch")) return "watch";
        if (n.contains("airpods") || n.contains("buds") || n.contains("pods") || n.contains("headphone") || n.contains("cmf") || n.contains("ear")) return "headphones";
        android.bluetooth.BluetoothClass bc = d.getBluetoothClass(); if (bc == null) return "other";
        switch (bc.getMajorDeviceClass()) {
            case android.bluetooth.BluetoothClass.Device.Major.WEARABLE: return "watch";
            case android.bluetooth.BluetoothClass.Device.Major.PERIPHERAL: return "input";
            case android.bluetooth.BluetoothClass.Device.Major.COMPUTER: return "computer";
            case android.bluetooth.BluetoothClass.Device.Major.PHONE: return "phone";
            case android.bluetooth.BluetoothClass.Device.Major.AUDIO_VIDEO:
                int dc = bc.getDeviceClass();
                return dc == android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO ? "car" : dc == android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER ? "speaker" : "headphones";
        }
        return "other";
    }
    synchronized void scanBt() {
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return;
        android.bluetooth.BluetoothAdapter ad = getSystemService(android.bluetooth.BluetoothManager.class).getAdapter();
        java.util.Map<String, JSONObject> now = new LinkedHashMap<>(); boolean anyPods = false;
        try {
            if (ad != null && ad.isEnabled()) for (BluetoothDevice d : ad.getBondedDevices()) {
                boolean on = false; try { on = (boolean) d.getClass().getMethod("isConnected").invoke(d); } catch (Exception ignored) {}
                if (!on) continue;
                String name = d.getAlias() != null ? d.getAlias() : d.getName() != null ? d.getName() : d.getAddress();
                Integer l = btLevel.get(d.getAddress());
                if (l == null) try { int x = (int) d.getClass().getMethod("getBatteryLevel").invoke(d); if (x >= 0) l = x; } catch (Exception ignored) {}
                JSONObject o = new JSONObject().put("name", name).put("kind", btKind(d, name)); if (l != null) o.put("l", l);
                if (name.toLowerCase().contains("airpods")) {
                    anyPods = true; int[] p = pods;
                    if (p != null && System.currentTimeMillis() - podsAt < 120000) {
                        if (p[0] >= 0) o.put("bl", p[0]); if (p[1] >= 0) o.put("br", p[1]); if (p[2] >= 0) o.put("bc", p[2]);
                        int lv = p[0] >= 0 && p[1] >= 0 ? Math.min(p[0], p[1]) : Math.max(p[0], p[1]); if (lv >= 0) o.put("l", lv);
                        o.put("c", p[3] + p[4] > 0);
                    }
                }
                now.put(d.getAddress(), o);
            }
        } catch (Exception ignored) {}
        synchronized (acc) { acc.clear(); acc.putAll(now); }
        podsWanted = anyPods; final boolean wantPods = anyPods || findMode; main.post(() -> podScan(wantPods));
    }
    volatile String hsState = "";
    Object locJson() {
        android.location.Location l = lastLoc; if (l == null) return JSONObject.NULL;
        try { return new JSONObject().put("lat", l.getLatitude()).put("lon", l.getLongitude()).put("acc", (int) l.getAccuracy()).put("at", l.getTime()); } catch (Exception e) { return JSONObject.NULL; }
    }
    synchronized void report() {
        if (bat == null) return;
        try {
            JSONArray a = new JSONArray(); synchronized (acc) { for (JSONObject o : acc.values()) a.put(o); }
            Hotspot.start(this);   // in case Bluetooth or its permission arrived after start
            startLoc(); keepAdbWifi();
            String hs = hsState;   // refreshed after, so a battery change goes out at once
            new Thread(() -> { String n = Hotspot.ask(this, "state"); if (!n.equals(hsState)) { hsState = n; report(); } }).start();   // "on devang" / "off devang" / nohelper
            Hub.call("POST", "/status", new JSONObject().put("id", Hub.id(this)).put("bat", bat).put("acc", a).put("lan", Remote.lan()).put("ts", Remote.tailscale()).put("torch", Remote.torchOn).put("hs", hs).put("loc", locJson()), 10000);
        } catch (Exception ignored) {}
    }

    // ---------- universal clipboard: notice a copy anywhere on the phone (needs the one-time grant from a computer) ----------
    void clipWatch() {
        // Android lets only the focused app read the clipboard. When something is copied, ClipboardService logs that it
        // kept it from us; on that line a see-through activity takes focus for a moment, reads it, and sends it on.
        while (running) {
            try {
                Process p = Runtime.getRuntime().exec(new String[]{"logcat", "-T", "1", "-v", "brief", "ClipboardService:E", "*:S"});
                BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                String line, me = getPackageName();
                while (running && (line = r.readLine()) != null) {
                    if (!line.contains(me)) continue;
                    long now = System.currentTimeMillis(); if (now - lastClipTrigger < 1500) continue; lastClipTrigger = now;
                    if (Hub.targets(this, "clip").isEmpty()) continue;
                    main.post(() -> {
                        try { startActivity(new Intent(this, ClipActivity.class).setAction("sync").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)); } catch (Exception ignored) {}
                    });
                }
                p.destroy();
            } catch (Exception e) { sleep(10000); }
        }
    }
}

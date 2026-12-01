package in.adi.jellstrip;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.telecom.TelecomManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/** Mirrors this phone's notifications (and incoming calls) to your Mac; replies, answers and dismissals come back. */
public class NotifListener extends NotificationListenerService {
    volatile boolean ringMuted = false;
    static volatile NotifListener inst;
    final Map<String, String> sent = new HashMap<>();   // key -> what we sent (so updates that change nothing aren't re-sent)

    @Override public void onListenerConnected() { inst = this; HubService.start(this); syncAll(); }
    /** everything currently in the phone's notification shade, sent again (the Mac rebuilds its notification centre from it) */
    void syncAll() {
        sent.clear();
        try { for (StatusBarNotification s : getActiveNotifications()) onNotificationPosted(s); } catch (Exception ignored) {}
    }
    @Override public void onListenerDisconnected() { inst = null; }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        if (getPackageName().equals(sbn.getPackageName())) return;
        Notification n = sbn.getNotification();
        boolean call = Notification.CATEGORY_CALL.equals(n.category);
        if (!call && (sbn.isOngoing() || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || (n.flags & Notification.FLAG_LOCAL_ONLY) != 0)) return;
        if (Notification.CATEGORY_TRANSPORT.equals(n.category) || Notification.CATEGORY_PROGRESS.equals(n.category) || Notification.CATEGORY_SERVICE.equals(n.category)) return;
        Bundle e = n.extras;
        String title = str(e.getCharSequence(Notification.EXTRA_TITLE)), text = str(e.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (text.isEmpty()) text = str(e.getCharSequence(Notification.EXTRA_TEXT));
        // chats (Instagram, WhatsApp…): the last few messages, so the Mac can show the whole conversation
        android.os.Parcelable[] ms = e.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (ms != null && ms.length > 1) {
            StringBuilder sb = new StringBuilder();
            for (int i = Math.max(0, ms.length - 6); i < ms.length; i++) if (ms[i] instanceof Bundle) {
                Bundle mb = (Bundle) ms[i]; String who = str(mb.getCharSequence("sender")), t = str(mb.getCharSequence("text"));
                if (t.isEmpty()) continue; if (sb.length() > 0) sb.append('\n'); if (!who.isEmpty() && !who.equals(title)) sb.append(who).append(": "); sb.append(t);
            }
            if (sb.length() > 0) text = sb.toString();
        } else if (text.isEmpty() && ms != null && ms.length == 1 && ms[0] instanceof Bundle) text = str(((Bundle) ms[0]).getCharSequence("text"));
        CharSequence[] lines = e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);   // inbox style (mail): every line
        if (lines != null && lines.length > 1) { StringBuilder sb = new StringBuilder(); for (CharSequence l : lines) { if (sb.length() > 0) sb.append('\n'); sb.append(l); } text = sb.toString(); }
        if (text.isEmpty()) text = str(n.tickerText);
        if (title.isEmpty()) title = str(e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE));
        android.util.Log.i("JT", "posted " + sbn.getPackageName() + " title=" + !title.isEmpty() + " text=" + !text.isEmpty() + " targets=" + Hub.targets(this, "notify").size());
        if (title.isEmpty() && text.isEmpty()) return;
        StringBuilder acts0 = new StringBuilder(); if (n.actions != null) for (Notification.Action a : n.actions) acts0.append(str(a.title)).append('|');
        String sig = title + "\u0000" + text + (call ? "call" + e.getInt("android.callType", 0) + sbn.isOngoing() + acts0 : "");
        if (sig.equals(sent.get(sbn.getKey()))) return; sent.put(sbn.getKey(), sig);
        String app;
        try { app = getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(sbn.getPackageName(), 0)).toString(); } catch (PackageManager.NameNotFoundException x) { app = sbn.getPackageName(); }
        int reply = -1; JSONArray acts = new JSONArray();
        if (n.actions != null) for (int i = 0; i < n.actions.length; i++) {
            Notification.Action a = n.actions[i]; acts.put(str(a.title));
            if (reply < 0 && a.getRemoteInputs() != null && a.getRemoteInputs().length > 0) reply = i;
        }
        try {
            // CallStyle: 1 = incoming, 2 = ongoing (on a call), 3 = screening
            int ct = e.getInt("android.callType", 0);
            String state = !call ? "" : ct == 2 || (ct == 0 && sbn.isOngoing() && !text.toLowerCase().contains("incoming")) ? "active" : "ringing";
            long since = state.equals("active") ? (n.when > 0 ? n.when : System.currentTimeMillis()) : 0;
            JSONObject m = new JSONObject().put("type", call ? "call" : "notify").put("state", call ? state : "").put("since", since).put("key", sbn.getKey())
                .put("app", app).put("pkg", sbn.getPackageName()).put("title", title).put("text", text).put("actions", acts).put("reply", reply);
            fanout(m);
            if (call && "active".equals(state)) watchCall(sbn.getKey());
        } catch (Exception ignored) {}
    }
    // while on a call: is the mic muted, is it on speaker or headphones (so the Mac's buttons show it)
    static volatile String callKey = null;
    void watchCall(String key) {
        if (key.equals(callKey)) return; callKey = key;
        new Thread(() -> {
            String last = "";
            while (key.equals(callKey)) {
                JSONObject st = callAudio(this);
                if (!st.toString().equals(last)) { last = st.toString(); try { fanout(st.put("type", "call-state").put("key", key)); } catch (Exception ignored) {} }
                try { Thread.sleep(1500); } catch (InterruptedException ignored) {}
            }
        }, "call-state").start();
    }
    static JSONObject callAudio(android.content.Context c) {
        android.media.AudioManager am = c.getSystemService(android.media.AudioManager.class); JSONObject o = new JSONObject();
        try {
            String route = "phone"; boolean speaker = am.isSpeakerphoneOn();
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                android.media.AudioDeviceInfo d = am.getCommunicationDevice();
                if (d != null) {
                    int t = d.getType(); speaker = t == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;
                    if (t == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO || t == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET) route = String.valueOf(d.getProductName());
                    else if (t == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET || t == android.media.AudioDeviceInfo.TYPE_USB_HEADSET) route = "headphones";
                    else if (speaker) route = "speaker";
                }
            }
            o.put("muted", am.isMicrophoneMute()).put("speaker", speaker).put("route", route);
        } catch (Exception ignored) {}
        return o;
    }
    @Override public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn.getKey().equals(callKey)) callKey = null;
        if (sent.remove(sbn.getKey()) == null) return;
        try { fanout(new JSONObject().put("type", "notify-gone").put("key", sbn.getKey())); } catch (Exception ignored) {}
        if (ringMuted) { ringMuted = false; try { getSystemService(android.media.AudioManager.class).adjustStreamVolume(android.media.AudioManager.STREAM_RING, android.media.AudioManager.ADJUST_UNMUTE, 0); } catch (Exception ignored) {} }
    }
    void fanout(JSONObject m) {
        new Thread(() -> {
            for (int tries = 0; tries < 10 && Hub.targets(this, "notify").isEmpty(); tries++) { try { Thread.sleep(1000); } catch (InterruptedException ignored) {} }
            for (JSONObject d : Hub.targets(this, "notify")) { if (!"phone".equals(d.optString("kind"))) { boolean ok = Hub.send(this, d.optString("id"), copy(m)); if (!ok) android.util.Log.w("JT", "send failed " + m.optString("type")); } }
        }).start();
    }
    static JSONObject copy(JSONObject m) { try { return new JSONObject(m.toString()); } catch (Exception e) { return m; } }
    /** fire a notification button, allowing it to open its app's screen (Android 14+ blocks that unless the sender allows it) */
    static void send(android.content.Context c, android.app.PendingIntent pi) throws android.app.PendingIntent.CanceledException {
        android.app.ActivityOptions o = android.app.ActivityOptions.makeBasic();
        if (android.os.Build.VERSION.SDK_INT >= 34) o.setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
        pi.send(c, 0, null, null, null, null, o.toBundle());
    }
    static String str(CharSequence c) { return c == null ? "" : c.toString().trim(); }

    /** from the Mac: dismiss, reply, answer/decline a call, or press one of the notification's buttons */
    static void act(JSONObject m) {
        NotifListener l = inst; String key = m.optString("key"), what = m.optString("act");
        if (l == null) return;
        StatusBarNotification sbn = null;
        try { for (StatusBarNotification s : l.getActiveNotifications()) if (s.getKey().equals(key)) sbn = s; } catch (Exception ignored) {}
        try {
            if ("dismiss".equals(what)) { l.cancelNotification(key); return; }
            Notification n = sbn == null ? null : sbn.getNotification();
            if ("press".equals(what)) {
                Notification nn = sbn == null ? null : sbn.getNotification(); int i = m.optInt("index", -1);
                if (nn != null && nn.actions != null && i >= 0 && i < nn.actions.length) {
                    send(l, nn.actions[i].actionIntent);
                    new Thread(() -> { try { Thread.sleep(600); l.fanout(callAudio(l).put("type", "call-state").put("key", key)); } catch (Exception ignored) {} }).start();
                }
                else if ("hangup".equals(m.optString("hint"))) l.getSystemService(TelecomManager.class).endCall();
                return;
            }
            if ("silence".equals(what)) {   // "ignore" from the Mac: the call keeps ringing, without sound
                try { android.media.AudioManager am = l.getSystemService(android.media.AudioManager.class); l.ringMuted = true;
                      am.adjustStreamVolume(android.media.AudioManager.STREAM_RING, android.media.AudioManager.ADJUST_MUTE, 0); } catch (Exception ignored) {}
                return;
            }
            if ("hangup".equals(what)) {
                Notification nn = sbn == null ? null : sbn.getNotification();
                if (nn != null && nn.actions != null) for (Notification.Action a : nn.actions) if (str(a.title).toLowerCase().matches(".*(hang|end|decline).*")) { send(l, a.actionIntent); return; }
                l.getSystemService(TelecomManager.class).endCall(); return;
            }
            if ("answer".equals(what) || "decline".equals(what)) {
                // a phone call: Telecom answers it directly (the dialer's own Answer button opens a screen, which Android
                // blocks from the background); other apps' calls (WhatsApp…): their button, allowed to open their screen
                boolean dialer = sbn != null && (sbn.getPackageName().contains("dialer") || sbn.getPackageName().contains("telecom") || sbn.getPackageName().contains("incallui"));
                if (dialer) { TelecomManager tm = l.getSystemService(TelecomManager.class); if ("answer".equals(what)) tm.acceptRingingCall(); else tm.endCall(); return; }
                if (n != null && n.actions != null) for (Notification.Action a : n.actions) {
                    String t = str(a.title).toLowerCase();
                    if ("answer".equals(what) ? t.matches(".*(answer|accept|pick).*") : t.matches(".*(decline|reject|hang|end|dismiss).*")) { send(l, a.actionIntent); return; }
                }
                TelecomManager tm = l.getSystemService(TelecomManager.class);
                if ("answer".equals(what)) tm.acceptRingingCall(); else tm.endCall();
                return;
            }
            if (n == null || n.actions == null) return;
            int i = m.optInt("index", -1); if (i < 0 || i >= n.actions.length) return;
            Notification.Action a = n.actions[i];
            if ("reply".equals(what) && a.getRemoteInputs() != null) {
                Intent fill = new Intent(); Bundle res = new Bundle();
                for (RemoteInput r : a.getRemoteInputs()) res.putCharSequence(r.getResultKey(), m.optString("text"));
                RemoteInput.addResultsToIntent(a.getRemoteInputs(), fill, res);
                a.actionIntent.send(l, 0, fill);
            } else send(l, a.actionIntent);
        } catch (PendingIntent.CanceledException | SecurityException ignored) {}
    }
}

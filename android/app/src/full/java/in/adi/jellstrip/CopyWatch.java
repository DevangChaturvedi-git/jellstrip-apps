package in.adi.jellstrip;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;

/**
 * Notices a copy anywhere on the phone: Android shows its "Copied" pop-up (or you tap Copy in a text menu).
 * It reads nothing itself; it just lets the see-through ClipActivity take focus for a moment to read the clipboard.
 */
public class CopyWatch extends AccessibilityService {
    long last; final Handler h = new Handler(Looper.getMainLooper());
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e == null) return;
        CharSequence pkg = e.getPackageName(), cls = e.getClassName();
        String text = e.getText() == null ? "" : e.getText().toString().toLowerCase();
        String desc = e.getContentDescription() == null ? "" : e.getContentDescription().toString().toLowerCase();
        boolean copied = false;
        if (e.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED && (text.matches(".*\\b(copy|copy text|copy link)\\b.*") || desc.matches(".*\\bcopy\\b.*"))) copied = true;
        if (pkg != null && "com.android.systemui".contentEquals(pkg) && ((cls != null && cls.toString().toLowerCase().contains("clipboard")) || text.contains("copied") || desc.contains("copied"))) copied = true;
        if (!copied || getPackageName().contentEquals(pkg == null ? "" : pkg)) return;
        long now = System.currentTimeMillis(); if (now - last < 1200) return; last = now;
        if (Hub.targets(this, "clip").isEmpty()) return;
        h.postDelayed(() -> {
            try { startActivity(new Intent(this, ClipActivity.class).setAction("sync").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)); } catch (Exception ignored) {}
        }, 250);
    }
    // ---- AirPods to this phone, hands-free: open Bluetooth, tap the AirPods, come back (what you'd do by hand) ----
    static volatile CopyWatch inst; volatile boolean busy;
    @Override protected void onServiceConnected() {
        inst = this;
        try { android.accessibilityservice.AccessibilityServiceInfo i = getServiceInfo();
            i.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS | android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS; setServiceInfo(i); } catch (Exception ignored) {}
    }
    @Override public boolean onUnbind(Intent i) { inst = null; return super.onUnbind(i); }
    static void log(android.content.Context c, String t) { new Thread(() -> Hub.send(c, "mac-ashell", Hub.msg("type", "log", "text", "pods: " + t))).start(); }
    static void nap(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ignored) {} }

    void podsToPhone(Runnable fallback) {
        if (busy) return; busy = true;
        new Thread(() -> {
            boolean ok = false;
            try {
                if (Find.podsOnPhone(this)) { ok = true; return; }
                boolean locked = getSystemService(android.app.KeyguardManager.class).isKeyguardLocked();
                log(this, "start locked=" + locked);
                if (!locked) {
                    startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS));
                    boolean tapped = tap("airpods", 5000, "com.android.settings");
                    nap(700); log(this, "settings tapped=" + tapped + " screen=" + screen("com.android.settings"));
                    ok = tapped && waitPods(6000);
                    if (tapped && !ok) {   // the Mac may still have been letting go: tap once more
                        tapped = tap("airpods", 1500, "com.android.settings"); log(this, "retap=" + tapped);
                        ok = waitPods(4000);
                    }
                    performGlobalAction(GLOBAL_ACTION_BACK);
                    if (!ok) ok = waitPods(6000);   // connecting can finish after we've left Settings
                } else {
                    android.bluetooth.BluetoothAdapter ad = getSystemService(android.bluetooth.BluetoothManager.class).getAdapter();
                    performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS); nap(900);
                    android.view.accessibility.AccessibilityNodeInfo tile = find("bluetooth", "com.android.systemui");
                    log(this, "qs tile=" + (tile != null));
                    if (tile != null) {
                        boolean was = ad != null && ad.isEnabled();
                        click(tile); nap(1100);
                        boolean tapped = tap("airpods", 2500, "com.android.systemui");
                        log(this, "qs tapped=" + tapped);
                        if (!tapped && was && ad != null && !ad.isEnabled()) { android.view.accessibility.AccessibilityNodeInfo t2 = find("bluetooth", "com.android.systemui"); if (t2 != null) click(t2); }   // tile toggled instead of opening: put it back
                        ok = tapped && waitPods(8000);
                    }
                    performGlobalAction(GLOBAL_ACTION_BACK); nap(250); performGlobalAction(GLOBAL_ACTION_BACK);
                }
            } catch (Exception e) { log(this, "error " + e); }
            finally { busy = false; log(this, "done ok=" + ok); if (!ok && fallback != null) fallback.run(); }
        }).start();
    }
    /** first few texts on screen, for the log (helps when a phone's Settings looks different) */
    String screen(String pkg) {
        StringBuilder o = new StringBuilder(); android.view.accessibility.AccessibilityNodeInfo r = getRootInActiveWindow();
        if (r == null) return "?"; o.append(r.getPackageName()).append(":");
        java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo> q = new java.util.ArrayDeque<>(); q.add(r); int n = 0;
        while (!q.isEmpty() && n < 10) { android.view.accessibility.AccessibilityNodeInfo x = q.poll();
            if (x.getText() != null && x.getText().length() > 0) { o.append(" | ").append(x.getText()); n++; }
            for (int i = 0; i < x.getChildCount(); i++) { android.view.accessibility.AccessibilityNodeInfo k = x.getChild(i); if (k != null) q.add(k); } }
        return o.toString();
    }
    boolean waitPods(long ms) { long end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { if (Find.podsOnPhone(this)) return true; nap(300); } return false; }
    boolean tap(String needle, long ms, String pkg) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) { android.view.accessibility.AccessibilityNodeInfo n = find(needle, pkg); if (n != null && click(n)) return true; nap(300); }
        return false;
    }
    android.view.accessibility.AccessibilityNodeInfo find(String needle, String pkg) {
        java.util.List<android.view.accessibility.AccessibilityNodeInfo> roots = new java.util.ArrayList<>();
        try { for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) { android.view.accessibility.AccessibilityNodeInfo r = w.getRoot(); if (r != null) roots.add(r); } } catch (Exception ignored) {}
        android.view.accessibility.AccessibilityNodeInfo a = getRootInActiveWindow(); if (a != null) roots.add(a);
        for (android.view.accessibility.AccessibilityNodeInfo r : roots) {
            if (r.getPackageName() == null || !pkg.contentEquals(r.getPackageName())) continue;
            java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo> q = new java.util.ArrayDeque<>(); q.add(r);
            while (!q.isEmpty()) {
                android.view.accessibility.AccessibilityNodeInfo n = q.poll();
                String t = (n.getText() == null ? "" : n.getText().toString()) + " " + (n.getContentDescription() == null ? "" : n.getContentDescription().toString());
                if (t.toLowerCase().contains(needle) && n.isVisibleToUser()) return n;
                for (int i = 0; i < n.getChildCount(); i++) { android.view.accessibility.AccessibilityNodeInfo k = n.getChild(i); if (k != null) q.add(k); }
            }
        }
        return null;
    }
    boolean click(android.view.accessibility.AccessibilityNodeInfo n) {
        android.view.accessibility.AccessibilityNodeInfo x = n;
        while (x != null && !x.isClickable()) x = x.getParent();
        if (x != null && x.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)) return true;
        android.graphics.Rect b = new android.graphics.Rect(); n.getBoundsInScreen(b); if (b.isEmpty()) return false;
        android.graphics.Path p = new android.graphics.Path(); p.moveTo(b.exactCenterX(), b.exactCenterY());
        return dispatchGesture(new android.accessibilityservice.GestureDescription.Builder().addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null);
    }
    @Override public void onInterrupt() {}
}

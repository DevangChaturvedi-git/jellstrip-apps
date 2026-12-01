package in.adi.jellstrip;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.widget.Toast;

/** See-through, focus for a moment: Android only lets the focused app read the clipboard. Reads it and sends it on. */
public class ClipActivity extends Activity {
    boolean done;
    @Override protected void onCreate(Bundle b) { super.onCreate(b); overridePendingTransition(0, 0); }
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (!focus || done) return; done = true;
        String text = null;
        try {
            ClipData c = getSystemService(ClipboardManager.class).getPrimaryClip();
            if (c != null && c.getItemCount() > 0) { CharSequence t = c.getItemAt(0).coerceToText(this); if (t != null) text = t.toString(); }
        } catch (Exception ignored) {}
        boolean manual = "send".equals(getIntent().getAction());
        final String t = text;
        if (t == null || t.isEmpty()) { if (manual) Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show(); finish(); return; }
        // what just arrived from another device, or what we already sent: nothing to do (unless asked by hand)
        if (!manual && (t.equals(Hub.lastRemoteClip) || t.equals(Hub.lastSentClip))) { finish(); return; }
        new Thread(() -> {
            int n = Hub.sendClip(getApplicationContext(), t);
            if (manual) runOnUiThread(() -> Toast.makeText(getApplicationContext(), n > 0 ? "Clipboard sent to " + n + (n == 1 ? " device" : " devices") : "No device online", Toast.LENGTH_SHORT).show());
        }).start();
        finish(); overridePendingTransition(0, 0);
    }
}

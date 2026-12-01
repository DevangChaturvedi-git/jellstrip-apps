package in.adi.jellstrip;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.widget.Toast;

import org.json.JSONObject;

/** The app icon's long-press actions: send the clipboard to the Mac, play/pause it, lock it, or ring it. */
public class QuickAction extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); HubService.start(this);
        String what = getIntent().getStringExtra("do"); if (what == null) what = "";
        JSONObject mac = Widget.mac(this);
        if (mac == null) { toast("Your Mac isn't online"); finish(); return; }
        String id = mac.optString("id"), name = mac.optString("name").replace("Devang's ", "");
        switch (what) {
            case "clip": {
                ClipData c = getSystemService(ClipboardManager.class).getPrimaryClip();
                CharSequence t = c != null && c.getItemCount() > 0 ? c.getItemAt(0).coerceToText(this) : null;
                if (t == null || t.length() == 0) { toast("Clipboard is empty"); break; }
                String text = t.toString(); Hub.lastSentClip = text;
                new Thread(() -> toast(Hub.send(this, id, Hub.msg("type", "share", "what", "clip", "text", text)) ? "Clipboard on " + name : "Couldn't reach " + name)).start();
                break;
            }
            case "toggle": { Object[] mm = Hub.macMedia(); String to = mm == null ? id : (String) mm[0]; ctl(to, "toggle"); toast("Play / pause on " + name); break; }
            case "lock": ctl(id, "lock"); toast("Locked " + name); break;
            case "ring": ctl(id, "ring"); toast("Ringing " + name); break;
        }
        finish(); overridePendingTransition(0, 0);
    }
    void ctl(String to, String cmd) { Hub.optimistic(to, cmd); new Thread(() -> Hub.send(getApplicationContext(), to, Hub.msg("type", "ctl", "cmd", cmd))).start(); }
    void toast(String s) { runOnUiThread(() -> Toast.makeText(getApplicationContext(), s, Toast.LENGTH_SHORT).show()); }
}

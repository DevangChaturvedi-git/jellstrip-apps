package in.adi.jellstrip;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** "Send with JellsTrip" from any app's share sheet or text selection; your devices also sit in the share sheet's top row. */
public class ShareActivity extends Activity {
    final List<Uri> files = new ArrayList<>(); String text;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); HubService.start(this);
        Intent i = getIntent(); String a = i.getAction();
        if (Intent.ACTION_PROCESS_TEXT.equals(a)) { CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT); text = t == null ? null : t.toString(); }
        else if (Intent.ACTION_SEND.equals(a)) {
            Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM); if (u != null) files.add(u);
            CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_TEXT); if (u == null && t != null) text = t.toString();
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(a)) {
            ArrayList<Uri> us = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM); if (us != null) files.addAll(us);
        }
        if (text == null && files.isEmpty()) { finish(); return; }
        String sc = i.getStringExtra(Intent.EXTRA_SHORTCUT_ID);
        if (sc != null && sc.startsWith("dev:")) { JSONObject d = Hub.device(sc.substring(4)); go(sc.substring(4), d != null ? d.optString("name") : "your device"); return; }
        waitAndPick(0);
    }
    void waitAndPick(int tries) {
        // just opened: give the service a moment to fetch who's online
        if (Hub.targets(this, "share").isEmpty() && tries < 15) { new Handler(Looper.getMainLooper()).postDelayed(() -> waitAndPick(tries + 1), 200); return; }
        pick();
    }
    void pick() {
        List<JSONObject> t = Hub.targets(this, "share");
        List<String> labels = new ArrayList<>(); List<String> ids = new ArrayList<>(); List<String> names = new ArrayList<>();
        if (text != null && !Hub.targets(this, "clip").isEmpty()) { labels.add("Paste on all my devices"); ids.add("clip"); names.add("your devices"); }
        for (JSONObject d : t) { labels.add(d.optString("name")); ids.add(d.optString("id")); names.add(d.optString("name")); }
        if (!files.isEmpty()) { labels.add("Anyone — make a link (24 h)"); ids.add("link"); names.add("a link"); }
        if (ids.isEmpty()) { Toast.makeText(this, Hub.online ? "No other device is online" : "Can’t reach your server", Toast.LENGTH_SHORT).show(); finish(); return; }
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(files.isEmpty() ? "Send to" : "Send " + (files.size() == 1 ? "1 file" : files.size() + " files") + " to")
            .setItems(labels.toArray(new String[0]), (dlg, w) -> go(ids.get(w), names.get(w)))
            .setOnCancelListener(dlg -> finish()).show();
    }
    void go(String to, String name) {
        Toast.makeText(this, (files.isEmpty() ? "Sending to " : "Sending " + files.size() + (files.size() == 1 ? " file" : " files") + " to ") + name + "…", Toast.LENGTH_SHORT).show();
        final List<Uri> fs = new ArrayList<>(files); final String t = text; final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            boolean ok;
            if ("link".equals(to)) {
                String url = Drop.link(app, fs, 1); ok = url != null;
                if (ok) new Handler(Looper.getMainLooper()).post(() -> {
                    getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("Drop link", url));
                    try { startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), "Link copied — send it to")); } catch (Exception ignored) {}
                });
            } else if ("clip".equals(to)) ok = Hub.sendClip(app, t) > 0;
            else if (t != null) ok = Hub.sendText(app, to, t);
            else { ok = true; for (Uri u : fs) ok &= Hub.sendFile(app, to, u); }
            final boolean fine = ok;
            new Handler(Looper.getMainLooper()).post(() -> { Toast.makeText(app, fine ? ("link".equals(to) ? "Link copied" : "Sent to " + name) : "Couldn’t send to " + name, Toast.LENGTH_SHORT).show(); if (!fs.isEmpty()) finish(); });
        }).start();
        // files are read from the sharing app while this (see-through) screen is alive, so it stays until they're sent
        if (fs.isEmpty()) finish();
    }
}

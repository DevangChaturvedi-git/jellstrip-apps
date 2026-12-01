package in.adi.jellstrip;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

/** "Receive with Drop": a QR anyone nearby can scan to send you files (you still accept each one). */
public class DropActivity extends Activity {
    String url = ""; JSONArray matrix; View qr; TextView link, sub; Switch sw; boolean setting;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        float d = getResources().getDisplayMetrics().density;
        LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); v.setGravity(Gravity.CENTER_HORIZONTAL);
        v.setPadding((int) (24 * d), (int) (22 * d), (int) (24 * d), (int) (18 * d));
        GradientDrawable bg = new GradientDrawable(); bg.setColor(0xFF121212); bg.setCornerRadius(28 * d); v.setBackground(bg);
        TextView t = new TextView(this); t.setText("Receive with Drop"); t.setTextColor(Color.WHITE); t.setTextSize(20); t.setTypeface(Typeface.DEFAULT_BOLD); v.addView(t);
        sub = new TextView(this); sub.setText("Anyone can scan this to send you files. You still accept each one."); sub.setTextColor(0xFF9A9A9A); sub.setTextSize(14);
        sub.setGravity(Gravity.CENTER); sub.setPadding(0, (int) (6 * d), 0, (int) (16 * d)); v.addView(sub);
        qr = new View(this) {
            final Paint p = new Paint();
            @Override protected void onDraw(Canvas c) {
                p.setColor(Color.WHITE); c.drawRoundRect(0, 0, getWidth(), getHeight(), 18 * d, 18 * d, p);
                if (matrix == null) return;
                int n = matrix.length(); float pad = 14 * d, cell = (getWidth() - 2 * pad) / n; p.setColor(Color.BLACK);
                for (int y = 0; y < n; y++) { String r = matrix.optString(y); for (int x = 0; x < r.length(); x++) if (r.charAt(x) == '1') c.drawRect(pad + x * cell, pad + y * cell, pad + (x + 1) * cell + .5f, pad + (y + 1) * cell + .5f, p); }
            }
        };
        int s = (int) (230 * d); v.addView(qr, new LinearLayout.LayoutParams(s, s));
        link = new TextView(this); link.setTextColor(0xFF30D158); link.setTextSize(13.5f); link.setGravity(Gravity.CENTER); link.setPadding(0, (int) (12 * d), 0, (int) (6 * d)); v.addView(link);
        sw = new Switch(this); sw.setText("Receiving from anyone"); sw.setTextColor(Color.WHITE); sw.setTextSize(15); sw.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
        sw.setOnCheckedChangeListener((x, on) -> { if (setting) return; new Thread(() -> { try { Drop.req("POST", "/receive", new JSONObject().put("on", on)); } catch (Exception ignored) {} }).start();
            sub.setText(on ? "Anyone can scan this to send you files. You still accept each one." : "Drop is off — nobody can send you files."); });
        v.addView(sw, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout row = new LinearLayout(this); row.setPadding(0, (int) (8 * d), 0, 0);
        row.addView(btn("Copy link", () -> { getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Drop", url)); Toast.makeText(this, "Link copied", Toast.LENGTH_SHORT).show(); }), new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(btn("Share link", () -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Send me files: " + url), "Share your Drop link"))), new LinearLayout.LayoutParams(0, -2, 1));
        v.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(v);
        new Thread(() -> {
            JSONObject info = Drop.req("GET", "/info", null); url = info.optString("public");
            JSONObject q = Drop.req("GET", "/qr.json", null);
            runOnUiThread(() -> {
                if (info.optInt("_code") != 200) { sub.setText("Can’t reach your server"); return; }
                matrix = q.optJSONArray("m"); qr.invalidate(); link.setText(url.replace("https://", ""));
                setting = true; sw.setChecked(info.optBoolean("receive")); setting = false;
            });
        }).start();
    }
    Button btn(String label, Runnable r) {
        Button b = new Button(this); b.setText(label); b.setAllCaps(false); b.setTextColor(Color.WHITE); b.setOnClickListener(x -> r.run()); return b;
    }
}

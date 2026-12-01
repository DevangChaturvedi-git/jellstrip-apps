package in.adi.jellstrip;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

/** Home-screen widget: your Mac's battery and what it plays, with play/pause, next, send clipboard and lock. */
public class Widget extends AppWidgetProvider {
    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) { HubService.start(c); render(c); }

    static JSONObject mac(Context c) {
        JSONArray a = Hub.devices; String me = Hub.id(c); JSONObject best = null;
        for (int i = 0; i < a.length(); i++) {
            JSONObject d = a.optJSONObject(i); if (d == null || me.equals(d.optString("id"))) continue;
            if ("mac".equals(d.optString("kind")) && (best == null || d.optBoolean("online"))) best = d;
        }
        return best;
    }
    /** batteries only: up to eight dotted circles with a number in each (AC with a dashed green ring for things on power) */
    static void render(Context c) {
        AppWidgetManager wm = AppWidgetManager.getInstance(c);
        int[] ids = wm.getAppWidgetIds(new ComponentName(c, Widget.class)); if (ids.length == 0) return;
        java.util.List<Bats.E> all = Bats.all(c); if (all.size() > 8) all = all.subList(0, 8);
        for (int id : ids) {
            android.os.Bundle o = wm.getAppWidgetOptions(id);
            int w = Math.max(110, o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 300)), h = Math.max(50, o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110));
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
            v.setImageViewBitmap(R.id.w_bats, draw(c, all, w - 32, h - 28));
            v.setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(c, 15, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
            wm.updateAppWidget(id, v);
        }
    }
    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, android.os.Bundle o) { render(c); }
    /** the design's battery widgets, picked by shape: square = dotted rings with the phone in the middle,
     *  wide and short = a row of rings with numbers (ALL DEVICES), anything in between = rings with a list beside them */
    static android.graphics.Bitmap draw(Context c, java.util.List<Bats.E> es, int wDp, int hDp) {
        Ui.init(c); float k = 3f; int W = Math.max(1, (int) (wDp * k)), H = Math.max(1, (int) (hDp * k));
        android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(W, H, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(bm); android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        if (es.isEmpty()) { p.setTypeface(Ui.MONO); p.setTextSize(10 * k); p.setColor(0x8CFFFFFF); p.setLetterSpacing(0.14f); p.setTextAlign(android.graphics.Paint.Align.CENTER); cv.drawText(Hub.online ? "NO BATTERIES" : "CONNECTING", W / 2f, H / 2f, p); return bm; }
        float ratio = wDp / (float) hDp;
        if (ratio >= 2.3f || hDp < 100) row(c, cv, p, es, W, H, k);
        else if (ratio < 1.35f) rings(cv, p, es, W / 2f, H / 2f, Math.min(W, H) / 2f, true);
        else { float side = Math.min(H, W * 0.48f); rings(cv, p, es, side / 2f, H / 2f, side / 2f, true); list(cv, p, es, side + 14 * k, W, H, k); }
        return bm;
    }
    static final int[] PAL = {0xFFFFFFFF, 0xFF30D158, 0xFF8FB8FF};
    static java.util.List<Bats.E> known(java.util.List<Bats.E> es) { java.util.List<Bats.E> o = new java.util.ArrayList<>(); for (Bats.E e : es) if (e.l >= 0 && o.size() < 3) o.add(e); return o; }
    /** up to three dotted rings, outermost first, the first one's number in the middle */
    static void rings(android.graphics.Canvas cv, android.graphics.Paint p, java.util.List<Bats.E> all, float cx, float cy, float R, boolean centre) {
        java.util.List<Bats.E> es = known(all); if (es.isEmpty()) return;
        float step = R * 0.2f, dr = Math.max(4f, R * 0.026f), r = R - dr * 2;
        for (int i = 0; i < es.size(); i++, r -= step) {
            Bats.E e = es.get(i); int col = Bats.color(e, PAL[i]); int n = (int) (2 * Math.PI * r / (dr * 4.2f)), lit = Math.round(e.l / 100f * n);
            for (int q = 0; q < n; q++) { double an = -Math.PI / 2 + q * 2 * Math.PI / n; p.setColor(q < lit ? col : 0x29FFFFFF); cv.drawCircle(cx + (float) Math.cos(an) * r, cy + (float) Math.sin(an) * r, q < lit ? dr * 1.15f : dr * 0.9f, p); }
        }
        if (!centre) return;
        Bats.E e = es.get(0); p.setTextAlign(android.graphics.Paint.Align.CENTER);
        p.setTypeface(Ui.DOT); p.setLetterSpacing(0.02f); p.setTextSize(R * 0.36f); p.setColor(Bats.color(e, 0xFFFFFFFF)); cv.drawText(String.valueOf(e.l), cx, cy + R * 0.1f, p);
        p.setTypeface(Ui.MONO); p.setLetterSpacing(0.14f); p.setTextSize(R * 0.085f); p.setColor(0xFF8E8E93); cv.drawText(e.name.toUpperCase(), cx, cy + R * 0.3f, p);
    }
    /** the legend beside the rings: dot, name, big number */
    static void list(android.graphics.Canvas cv, android.graphics.Paint p, java.util.List<Bats.E> all, float x0, float W, float H, float k) {
        java.util.List<Bats.E> es = known(all); int n = es.size(); if (n == 0) return; float rh = Math.min(H / n, 38 * k), y = (H - rh * n) / 2f;
        for (int i = 0; i < n; i++, y += rh) {
            Bats.E e = es.get(i); float cy = y + rh / 2f;
            p.setColor(Bats.color(e, PAL[i])); cv.drawCircle(x0 + 4 * k, cy, 4 * k, p);
            p.setTextAlign(android.graphics.Paint.Align.LEFT); p.setTypeface(Ui.MONO); p.setLetterSpacing(0.1f); p.setTextSize(9.5f * k); p.setColor(0xFFFFFFFF);
            String nm = e.name.toUpperCase(); float maxW = W - x0 - 64 * k; while (nm.length() > 3 && p.measureText(nm) > maxW) nm = nm.substring(0, nm.length() - 2) + "…";
            cv.drawText(nm, x0 + 16 * k, cy + 3.5f * k, p);
            p.setTextAlign(android.graphics.Paint.Align.RIGHT); p.setTextSize(10 * k); p.setColor(0xFF8E8E93); cv.drawText("%", W - 2 * k, cy + 6 * k, p); float pw = p.measureText("%") + 4 * k;
            p.setTypeface(Ui.DOT); p.setLetterSpacing(0.02f); p.setTextSize(24 * k); p.setColor(Bats.color(e, 0xFFFFFFFF)); cv.drawText(String.valueOf(e.l), W - 2 * k - pw, cy + 8 * k, p);
        }
    }
    /** ALL DEVICES: a ring per device (level as an arc; AC as a dashed green ring with a bolt), its name under it */
    static void row(Context c, android.graphics.Canvas cv, android.graphics.Paint p, java.util.List<Bats.E> es, float W, float H, float k) {
        float label = 14 * k, d = Math.min(H - label - 6 * k, 54 * k); int fit = Math.max(1, Math.min(es.size(), (int) (W / (d + 14 * k))));
        float cw = W / fit;
        for (int i = 0; i < fit; i++) {
            Bats.E e = es.get(i); float cx = cw * i + cw / 2f, cy = (H - label) / 2f, r = d / 2f - 2 * k;
            boolean low = e.l >= 0 && e.l <= 20 && !e.c; int col = e.ac || e.c ? 0xFF30D158 : low ? Ui.RED : 0xFFFFFFFF;
            p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeWidth(3 * k); p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            android.graphics.RectF o = new android.graphics.RectF(cx - r, cy - r, cx + r, cy + r);
            if (e.ac) { p.setColor(col); p.setPathEffect(new android.graphics.DashPathEffect(new float[]{4 * k, 4 * k}, 0)); cv.drawCircle(cx, cy, r, p); p.setPathEffect(null); }
            else { p.setColor(0x26FFFFFF); cv.drawCircle(cx, cy, r, p); if (e.l > 0) { p.setColor(col); cv.drawArc(o, -90, 360f * e.l / 100f, false, p); } }
            p.setStyle(android.graphics.Paint.Style.FILL); p.setTextAlign(android.graphics.Paint.Align.CENTER);
            if (e.ac) { android.graphics.drawable.Drawable b = c.getDrawable(R.drawable.d_bolt).mutate(); b.setTint(0xFF30D158); int bs = (int) (r * 0.8f); b.setBounds((int) (cx - bs / 2f), (int) (cy - bs / 2f), (int) (cx + bs / 2f), (int) (cy + bs / 2f)); b.draw(cv); }
            else if (e.l < 0) { p.setColor(0x80FFFFFF); for (int q = -1; q <= 1; q++) cv.drawCircle(cx + q * 5 * k, cy, 1.6f * k, p); }
            else { p.setTypeface(Ui.DOT); p.setLetterSpacing(0.02f); p.setTextSize(r * 0.72f); p.setColor(low ? Ui.RED : 0xFFFFFFFF); cv.drawText(String.valueOf(e.l), cx, cy + r * 0.25f, p); }
            p.setTypeface(Ui.MONO); p.setLetterSpacing(0.1f); p.setTextSize(8.5f * k); p.setColor(0xFF8E8E93);
            String nm = e.name.toUpperCase(); while (nm.length() > 3 && p.measureText(nm) > cw - 4 * k) nm = nm.substring(0, nm.length() - 2) + "…";
            cv.drawText(nm, cx, cy + r + 13 * k, p);
        }
    }
    static PendingIntent ctl(Context c, String to, String cmd, int rc) {
        Intent i = new Intent(c, ActionReceiver.class).setAction("ctl").putExtra("to", to).putExtra("cmd", cmd);
        return PendingIntent.getBroadcast(c, rc, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}

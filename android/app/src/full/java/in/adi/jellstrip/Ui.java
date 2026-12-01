package in.adi.jellstrip;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

final class Ui {
    // OLED: true black, cards barely lifted, a hairline edge
    static final int GREEN = 0xFF30D158, RED = 0xFFD71921, BG = 0xFF000000, CARD = 0xFF0D0D10, DIM = 0x8CFFFFFF, EDGE = 0x14FFFFFF, BLUE = 0xFF0A84FF, CHIP = 0x1AFFFFFF;
    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
    static GradientDrawable round(int color, float r) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(r); return g; }
    static GradientDrawable card(Context c) { GradientDrawable g = round(CARD, dp(c, 26)); g.setStroke(Math.max(1, dp(c, 0.7f)), EDGE); return g; }
    /** the design's card: a dark gradient with a hairline edge */
    static GradientDrawable gcard(Context c, float r) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF17171C, 0xFF0B0B0E}); g.setCornerRadius(dp(c, r)); g.setStroke(Math.max(1, dp(c, 0.7f)), 0x17FFFFFF); return g;
    }
    /** a soft press: shrinks a little under the finger, springs back */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    static <T extends View> T press(T v) {
        v.setOnTouchListener((x, e) -> {
            int a = e.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN) x.animate().scaleX(0.97f).scaleY(0.97f).setDuration(120).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
            else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) x.animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start();
            return false;
        });
        return v;
    }
    static GradientDrawable circle(int color) { GradientDrawable g = new GradientDrawable(); g.setShape(GradientDrawable.OVAL); g.setColor(color); return g; }
    /** a Control Center style round button with its name under it */
    static android.widget.LinearLayout tile(Context c, int iconRes, String label, boolean on, int accent, Runnable r) {
        android.widget.LinearLayout col = new android.widget.LinearLayout(c); col.setOrientation(android.widget.LinearLayout.VERTICAL); col.setGravity(Gravity.CENTER_HORIZONTAL);
        android.widget.ImageView iv = new android.widget.ImageView(c); iv.setImageResource(iconRes); iv.setColorFilter(on ? 0xFF000000 : 0xFFFFFFFF);
        int p = dp(c, 14); iv.setPadding(p, p, p, p); iv.setBackground(circle(on ? 0xFFFFFFFF : CHIP));
        col.addView(iv, new android.widget.LinearLayout.LayoutParams(dp(c, 52), dp(c, 52)));
        TextView t = mono(c, label.toUpperCase(), 9, on ? 0xFFFFFFFF : DIM); t.setLetterSpacing(0.08f); t.setGravity(Gravity.CENTER); t.setMaxLines(1); t.setPadding(0, dp(c, 7), 0, 0);
        col.addView(t, new android.widget.LinearLayout.LayoutParams(-1, -2));
        col.setOnClickListener(v -> { v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(70).withEndAction(() -> v.animate().scaleX(1).scaleY(1).setDuration(110)); r.run(); });
        return col;
    }
    // Nothing's own type when the phone has it (NType for text, NDot for big titles), otherwise the phone's default
    static Typeface REG, HEAD, MED, DOT, MONO; static android.content.res.AssetManager AM;
    static void init(Context c) { if (AM == null) AM = c.getApplicationContext().getAssets(); fonts(); }
    static Typeface asset(String f, Typeface fb) { try { return AM == null ? fb : Typeface.createFromAsset(AM, "fonts/" + f); } catch (Exception e) { return fb; } }
    static Typeface font(String f, Typeface fb) {
        for (String d : new String[]{"/system/fonts/", "/product/fonts/"}) { java.io.File x = new java.io.File(d + f); if (x.exists()) try { return Typeface.createFromFile(x); } catch (Exception ignored) {} }
        return fb;
    }
    static void fonts() {
        if (REG != null || AM == null) { if (REG == null) { REG = Typeface.DEFAULT; HEAD = MED = Typeface.DEFAULT_BOLD; DOT = HEAD; MONO = Typeface.MONOSPACE; REG = null; } return; }
        // the design's type: Inter for text, Doto for dotted numbers and titles, Space Mono for labels
        REG = asset("inter.ttf", Typeface.DEFAULT); MED = asset("inter_medium.ttf", REG); HEAD = asset("inter_semibold.ttf", REG);
        DOT = asset("doto.ttf", HEAD); MONO = asset("space_mono.ttf", Typeface.MONOSPACE);
    }
    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        init(c); TextView t = new TextView(c); t.setText(s); t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, sp); t.setTextColor(color); t.setTypeface(bold ? HEAD : REG); t.setIncludeFontPadding(false); return t;
    }
    /** the big dotted Nothing title */
    static TextView title(Context c, String s, float sp) { TextView t = text(c, s.toUpperCase(), sp, 0xFFFFFFFF, false); t.setTypeface(DOT); t.setLetterSpacing(0.04f); return t; }
    static TextView mono(Context c, String s, float sp, int color) { TextView t = text(c, s, sp, color, false); t.setTypeface(MONO); return t; }
    static TextView med(Context c, String s, float sp, int color) { TextView t = text(c, s, sp, color, false); t.setTypeface(MED); return t; }
    /** a section label: mono caps, wide tracking, grey */
    static TextView label(Context c, String s) { TextView t = mono(c, s.toUpperCase(), 10, 0xFF8E8E93); t.setLetterSpacing(0.14f); t.setPadding(dp(c, 4), dp(c, 22), dp(c, 4), dp(c, 8)); return t; }
    /** the design's long-press menu: a dark sheet from the bottom with a title, rows with icons, and Cancel */
    static void sheet(android.app.Activity a, String kicker, String title, String[] items, int[] icons, int danger, java.util.function.IntConsumer pick) {
        android.app.Dialog dg = new android.app.Dialog(a); dg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        android.widget.LinearLayout root = new android.widget.LinearLayout(a); root.setOrientation(android.widget.LinearLayout.VERTICAL); int m = dp(a, 10); root.setPadding(m, 0, m, dp(a, 14));
        android.widget.LinearLayout card = new android.widget.LinearLayout(a); card.setOrientation(android.widget.LinearLayout.VERTICAL); card.setBackground(gcard(a, 28)); card.setPadding(dp(a, 20), dp(a, 18), dp(a, 20), dp(a, 6));
        if (kicker != null) { TextView k = mono(a, kicker.toUpperCase(), 9.5f, 0xFF8E8E93); k.setLetterSpacing(0.14f); card.addView(k); }
        if (title != null) { TextView t = text(a, title, 18, 0xFFFFFFFF, true); t.setPadding(0, dp(a, 5), 0, dp(a, 10)); card.addView(t); }
        for (int i = 0; i < items.length; i++) {
            final int k = i; android.widget.LinearLayout row = new android.widget.LinearLayout(a); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(0, dp(a, 14), 0, dp(a, 14));
            int col = i == danger ? 0xFFFF453A : 0xFFFFFFFF;
            if (icons != null && icons[i] != 0) { android.widget.ImageView iv = icon(a, icons[i], 20, col); android.widget.LinearLayout.LayoutParams il = new android.widget.LinearLayout.LayoutParams(dp(a, 20), dp(a, 20)); il.rightMargin = dp(a, 14); row.addView(iv, il); }
            row.addView(med(a, items[i], 15, col));
            row.setOnClickListener(v -> { dg.dismiss(); pick.accept(k); });
            View sep = new View(a); sep.setBackgroundColor(0x10FFFFFF); card.addView(sep, new android.widget.LinearLayout.LayoutParams(-1, 1)); card.addView(row);
        }
        root.addView(card);
        TextView cancel = text(a, "Cancel", 15, 0xFFFFFFFF, true); cancel.setGravity(Gravity.CENTER); cancel.setBackground(gcard(a, 22)); cancel.setPadding(0, dp(a, 16), 0, dp(a, 16));
        cancel.setOnClickListener(v -> dg.dismiss()); android.widget.LinearLayout.LayoutParams cl = new android.widget.LinearLayout.LayoutParams(-1, -2); cl.topMargin = dp(a, 8); root.addView(cancel, cl);
        sheetShow(dg, root);
    }
    static void sheetShow(android.app.Dialog dg, View root) {
        dg.setContentView(root); android.view.Window w = dg.getWindow();
        w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0)); w.setLayout(-1, -2); w.setGravity(Gravity.BOTTOM); w.setDimAmount(0.6f);
        root.setTranslationY(dp(root.getContext(), 300)); root.setAlpha(0f);
        dg.setOnShowListener(x -> root.animate().translationY(0).alpha(1f).setDuration(260).setInterpolator(new android.view.animation.DecelerateInterpolator(2f)).start());
        root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); dg.show();
    }
    static int iconRes(String kind, String name) {
        String n = name == null ? "" : name.toLowerCase();
        if (n.contains("watch")) return R.drawable.d_watch;
        if (n.contains("keyboard") || n.contains("hydra") || "input".equals(kind) && n.contains("key")) return R.drawable.d_keyboard;
        if (n.contains("mouse") || n.contains("trackpad")) return R.drawable.d_mouse;
        if (n.contains("airpods") || n.contains("buds") || n.contains("headphone")) return R.drawable.d_headphones;
        if (n.contains("party") || n.contains("speaker") || n.contains("aura") || n.contains("soundbar")) return R.drawable.d_speaker;
        if ("watch".equals(kind)) return R.drawable.d_watch;
        if ("keyboard".equals(kind)) return R.drawable.d_keyboard; if ("mouse".equals(kind)) return R.drawable.d_mouse;
        switch (kind) {
            case "tv": return R.drawable.d_tv; case "phone": return R.drawable.d_phone; case "mac": case "computer": return R.drawable.d_mac;
            case "web": return R.drawable.i_globe; case "watch": return R.drawable.i_watch; case "car": return R.drawable.i_car;
            case "speaker": return R.drawable.d_speaker; case "headphones": return R.drawable.d_headphones; case "input": return R.drawable.d_keyboard; default: return R.drawable.d_dot;
        }
    }
    static android.widget.ImageView icon(Context c, int res, int sizeDp, int tint) {
        android.widget.ImageView v = new android.widget.ImageView(c); v.setImageResource(res); v.setColorFilter(tint);
        v.setLayoutParams(new android.widget.LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp))); return v;
    }
    /** a rounded button: an icon, an icon + label, or just a label */
    static TextView pill(Context c, int iconRes, String label, boolean on, Runnable r) {
        TextView t = text(c, label == null ? "" : label, 13, on ? 0xFF000000 : 0xFFFFFFFF, false); t.setGravity(Gravity.CENTER);
        if (label == null) { t.setWidth(dp(c, 42)); t.setHeight(dp(c, 42)); t.setPadding(dp(c, 12), 0, 0, 0); t.setBackground(circle(on ? 0xFFFFFFFF : CHIP)); }
        else { int h = dp(c, 14); t.setPadding(h, dp(c, 10), h, dp(c, 10)); t.setBackground(round(on ? 0xFFFFFFFF : CHIP, dp(c, 22))); }
        if (iconRes != 0) {
            android.graphics.drawable.Drawable d = c.getDrawable(iconRes).mutate(); d.setBounds(0, 0, dp(c, 18), dp(c, 18)); d.setTint(on ? 0xFF000000 : 0xFFFFFFFF);
            t.setCompoundDrawablesRelative(d, null, null, null); t.setCompoundDrawablePadding(label == null ? 0 : dp(c, 7));
        }
        t.setOnClickListener(v -> r.run()); return t;
    }
    static TextView pill(Context c, String s, Runnable r) {
        TextView t = text(c, s, 13, 0xFFFFFFFF, true); t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 14), dp(c, 9), dp(c, 14), dp(c, 9)); t.setBackground(round(CHIP, dp(c, 20)));
        t.setOnClickListener(v -> r.run()); return t;
    }
    static String battery(JSONObject b) { return b == null ? "" : b.optInt("l") + "%" + (b.optBoolean("c") ? " charging" : ""); }
    static String sub(JSONObject d) {
        if (!d.optBoolean("online")) return "offline";
        StringBuilder s = new StringBuilder(); JSONObject st = d.optJSONObject("state");
        if (st != null && !st.optString("title").isEmpty()) s.append(st.optBoolean("playing") ? "Playing " : "Paused ").append(st.optString("title"));
        String b = battery(d.optJSONObject("bat")); if (!b.isEmpty()) s.append(s.length() > 0 ? "  ·  " : "").append(b);
        JSONArray acc = d.optJSONArray("acc");
        if (false) for (int i = 0; acc != null && i < acc.length(); i++) { JSONObject a = acc.optJSONObject(i); s.append("  ·  ").append(a.optString("name")).append(a.has("l") ? " " + a.optInt("l") + "%" : ""); }
        return s.length() == 0 ? "idle" : s.toString();
    }
    static boolean can(JSONObject d, String cap) { JSONArray a = d.optJSONArray("caps"); for (int i = 0; a != null && i < a.length(); i++) if (cap.equals(a.optString(i))) return true; return false; }
}

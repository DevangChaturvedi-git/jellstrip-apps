package in.adi.jellstrip;

import android.app.Activity;
import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Every battery the hub knows (this phone, the Mac, TVs, and what is connected to each), read the same way everywhere:
 *  the Devices screen, the Mac screen and the widget. A 0% from a speaker or keyboard almost always means "not reported";
 *  you can mark anything as having no battery (shows AC) or hide it (long-press). */
final class Bats {
    static final class E { String name, key, sub = ""; int l = -1, icon; boolean c, ac; }
    /** "Adi's CMF Headphone Pro" and "CMF Headphone Pro" are the same headphones */
    static String norm(String n) { return n.toLowerCase().replaceFirst("^[\\p{L}]+['’]s\\s+", "").replaceAll("[^a-z0-9]", ""); }
    static Set<String> set(Context c, String k) { return new HashSet<>(Hub.prefs(c).getStringSet(k, new HashSet<>())); }

    static E acc(Context c, JSONObject x) {
        E e = new E(); e.name = x.optString("name").trim(); e.key = norm(e.name); e.icon = Ui.iconRes(x.optString("kind"), e.name);
        boolean has = x.has("l") && x.optInt("l", -1) >= 0; e.l = has ? x.optInt("l") : -1; e.c = x.optBoolean("c");
        if (e.l == 0 && !e.c) e.l = -1;
        e.ac = set(c, "bat_nobat").contains(e.key); if (e.ac) e.l = -1;
        e.sub = x.has("bl") ? "L " + x.optInt("bl") + " · R " + x.optInt("br") + (x.has("bc") ? " · CASE " + x.optInt("bc") : "")
              : e.ac ? "NO BATTERY · ON POWER" : e.l < 0 ? "NO BATTERY READING" : e.l <= 20 && !e.c ? "LOW · CHARGE SOON" : e.c ? "CHARGING" : "";
        return e;
    }
    static E dev(Context c, JSONObject d, boolean self) {
        E e = new E(); String kind = d.optString("kind");
        e.name = self ? "Phone" : "mac".equals(kind) ? "Mac" : d.optString("name"); e.key = "dev:" + d.optString("id"); e.icon = Ui.iconRes(kind, d.optString("name"));
        JSONObject b = d.optJSONObject("bat");
        if (b != null && b.optInt("l", -1) >= 0) { e.l = b.optInt("l"); e.c = b.optBoolean("c"); e.sub = e.c ? "CHARGING" : e.l <= 20 ? "LOW" : ""; }
        else { e.ac = true; e.sub = "PLUGGED IN"; }
        if (set(c, "bat_nobat").contains(e.key)) { e.ac = true; e.l = -1; }
        return e;
    }
    /** this phone first, then the Mac, then everything else that's online; each followed by what's connected to it */
    static List<E> all(Context c) {
        JSONArray a = Hub.devices; String me = Hub.id(c); List<JSONObject> devs = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject d = a.optJSONObject(i); if (d == null || "web".equals(d.optString("kind")) || "tv".equals(d.optString("kind"))) continue;
            boolean self = me.equals(d.optString("id")); if (!self && !d.optBoolean("online")) continue;
            if (self) devs.add(0, d); else if ("mac".equals(d.optString("kind"))) devs.add(Math.min(1, devs.size()), d); else devs.add(d);
        }
        Set<String> hide = set(c, "bat_hide"); List<E> out = new ArrayList<>();
        for (JSONObject d : devs) {
            E e = dev(c, d, me.equals(d.optString("id"))); if (!hide.contains(e.key)) out.add(e);
            JSONArray acc = d.optJSONArray("acc");
            for (int k = 0; acc != null && k < acc.length(); k++) {
                JSONObject x = acc.optJSONObject(k); if (x == null) continue; E ea = acc(c, x); if (hide.contains(ea.key)) continue;
                E same = null; for (E o : out) if (o.key.equals(ea.key)) same = o;
                if (same == null) out.add(ea);
                else if (same.l < 0 && ea.l >= 0) out.set(out.indexOf(same), ea);   // keep the one that knows its battery
            }
        }
        return out;
    }
    /** long-press: say a thing has no battery, or hide it */
    static void menu(Activity a, E e, Runnable after) {
        boolean nb = set(a, "bat_nobat").contains(e.key);
        String now = e.ac ? "On power" : e.l >= 0 ? e.l + "%" + (e.c ? " · charging" : "") : "Battery not reported";
        Ui.sheet(a, now, e.name, new String[]{nb ? "It has a battery" : "No battery · show AC", "Hide from batteries", "Show hidden batteries again"},
            new int[]{R.drawable.d_plug, R.drawable.d_eyeoff, R.drawable.d_list}, -1, w -> {
                if (w == 2) Hub.prefs(a).edit().remove("bat_hide").apply();
                else { String k = w == 0 ? "bat_nobat" : "bat_hide"; Set<String> s = set(a, k); if (w == 0 && nb) s.remove(e.key); else s.add(e.key); Hub.prefs(a).edit().putStringSet(k, s).apply(); }
                after.run(); Widget.render(a);
            });
    }
    static int color(E e, int pal) { return e.l >= 0 && e.l <= 20 && !e.c ? Ui.RED : pal; }
}

import android.os.IBinder;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Wi-Fi hotspot on/off as the shell user, through the phone's tethering service (what the Quick Settings tile calls). */
public class Tether {
    static class L extends android.net.IIntResultListener.Stub {
        public void onResult(int r) { System.out.println("result=" + r); System.exit(r == 0 ? 0 : 2); }
    }
    static void set(Object o, String f, Object v) { try { Field x = o.getClass().getField(f); x.setAccessible(true); x.set(o, v); } catch (Throwable ignored) {} }
    static final String TOK = "/sdcard/Android/data/in.adi.jellstrip/files/hs.tok";
    /** stays running (started detached, survives the computer going away): the JellsTrip app asks it, over localhost,
     *  to switch the hotspot when the Mac asks over Bluetooth. Each request carries the token only the app can write. */
    static void serve() throws Exception {
        java.net.ServerSocket ss = new java.net.ServerSocket(47123, 4, java.net.InetAddress.getByName("127.0.0.1"));
        System.out.println("SERVING"); System.out.flush();
        while (true) {
            try (java.net.Socket c = ss.accept()) {
                c.setSoTimeout(4000);
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(c.getInputStream()));
                String line = r.readLine(); if (line == null) continue;
                String[] p = line.trim().split(" ");
                String tok = ""; try { tok = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(TOK))).trim(); } catch (Exception ignored) {}
                String out;
                if (p.length < 2 || tok.isEmpty() || !tok.equals(p[0])) out = "denied";
                else out = run(p[1]);
                c.getOutputStream().write((out + "\n").getBytes()); c.getOutputStream().flush();
            } catch (Throwable e) { System.out.println("ERR " + e); }
        }
    }
    static String sh(String cmd) throws Exception {
        Process pr = Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(); byte[] buf = new byte[4096]; int n;
        java.io.InputStream in = pr.getInputStream(); while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        pr.waitFor(); return bo.toString().trim();
    }
    static String pass() {
        try {
            IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "wifi");
            Object w = Class.forName("android.net.wifi.IWifiManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, b);
            for (Method m : w.getClass().getMethods()) if (m.getName().equals("getSoftApConfiguration") && m.getParameterCount() == 0) {
                Object cfg = m.invoke(w); Object p = cfg == null ? null : cfg.getClass().getMethod("getPassphrase").invoke(cfg); return p == null ? "" : p.toString();
            }
        } catch (Throwable ignored) {}
        return "";
    }
    static String run(String what) throws Exception {
        if (what.equals("pass")) return pass();
        String me = "CLASSPATH=/data/local/tmp/jt-tether.dex app_process / Tether ";
        if (what.equals("on") || what.equals("off")) sh(me + what);
        String n = sh("dumpsys tethering | grep -c -E '^ +[a-z_0-9]+ - TetheredState'");   // current interfaces only, not the history log
        return ("0".equals(n) ? "off" : "on") + " " + ssid();
    }
    static String ssid() {
        try {
            IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "wifi");
            Object w = Class.forName("android.net.wifi.IWifiManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, b);
            Object cfg = null;
            for (Method m : w.getClass().getMethods()) if (m.getName().equals("getSoftApConfiguration") && m.getParameterCount() == 0) cfg = m.invoke(w);
            if (cfg == null) return "";
            Object ws = cfg.getClass().getMethod("getWifiSsid").invoke(cfg);
            String s = ws == null ? "" : ws.toString(); if (s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1);
            return s;
        } catch (Throwable e) { return ""; }
    }
    public static void main(String[] a) throws Exception {
        if (a.length > 0 && a[0].equals("serve")) { serve(); return; }
        if (a.length > 0 && a[0].equals("ssid")) { System.out.println(ssid()); return; }
        boolean on = a.length > 0 && a[0].equals("on");
        IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "tethering");
        Object c = Class.forName("android.net.ITetheringConnector$Stub").getMethod("asInterface", IBinder.class).invoke(null, b);
        L l = new L(); Method pick = null;
        for (Method m : c.getClass().getMethods()) {
            Class<?>[] t = m.getParameterTypes();
            if (on && m.getName().equals("startTethering") && t.length > 0 && t[0].getName().endsWith("TetheringRequestParcel")) pick = m;
            if (!on && m.getName().equals("stopTethering") && t.length > 0 && t[0] == int.class) pick = m;
        }
        if (pick == null) { System.out.println("no method"); System.exit(3); }
        Class<?>[] t = pick.getParameterTypes(); Object[] args = new Object[t.length]; int strings = 0;
        for (int i = 0; i < t.length; i++) {
            if (i == 0 && on) { Object r = t[0].newInstance(); set(r, "tetheringType", 0); set(r, "exemptFromEntitlementCheck", true); set(r, "showProvisioningUi", false); set(r, "connectivityScope", 1); set(r, "uid", 2000); set(r, "packageName", "com.android.shell"); args[0] = r; }
            else if (i == 0) args[0] = 0;
            else if (t[i] == String.class) args[i] = strings++ == 0 ? "com.android.shell" : null;
            else if (t[i].isAssignableFrom(L.class)) args[i] = l;
            else if (t[i] == boolean.class) args[i] = false; else if (t[i] == int.class) args[i] = 0;
        }
        pick.invoke(c, args);
        Thread.sleep(6000); System.out.println("timeout"); System.exit(4);
    }
}

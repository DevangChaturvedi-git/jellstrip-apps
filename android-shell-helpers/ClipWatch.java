import android.content.ClipData;
import android.os.IBinder;
import android.util.Base64;
import java.lang.reflect.Method;

/** Runs on the phone as the shell user (which Android lets read the clipboard); prints each new copy, base64, one per line. */
public class ClipWatch {
    public static void main(String[] args) throws Exception {
        Class<?> sm = Class.forName("android.os.ServiceManager");
        IBinder b = (IBinder) sm.getMethod("getService", String.class).invoke(null, "clipboard");
        Object clip = Class.forName("android.content.IClipboard$Stub").getMethod("asInterface", IBinder.class).invoke(null, b);
        Method get = null;
        for (Method m : clip.getClass().getMethods()) if (m.getName().equals("getPrimaryClip")) get = m;
        if (args.length > 1 && args[0].equals("set")) {   // test helper: put text on the phone's clipboard as if copied
            for (Method m : clip.getClass().getMethods()) if (m.getName().equals("setPrimaryClip")) {
                Class<?>[] p = m.getParameterTypes(); Object[] a = new Object[p.length]; boolean s1 = true;
                for (int i = 0; i < p.length; i++) {
                    if (p[i] == ClipData.class) a[i] = ClipData.newPlainText("test", new String(Base64.decode(args[1], 0), "UTF-8"));
                    else if (p[i] == String.class) { a[i] = s1 ? "com.android.shell" : null; s1 = false; } else if (p[i] == int.class) a[i] = 0;
                }
                m.invoke(clip, a); System.out.println("SET"); return;
            }
        }
        String last = null; boolean debug = args.length > 0 && args[0].equals("debug");
        System.out.println("READY " + get.getParameterCount()); System.out.flush();
        while (true) {
            try {
                Class<?>[] p = get.getParameterTypes(); Object[] a = new Object[p.length]; int ints = 0;
                for (int i = 0; i < p.length; i++) {
                    if (p[i] == String.class) a[i] = i == 0 ? "com.android.shell" : null;
                    else if (p[i] == int.class) a[i] = 0;   // user 0, device 0 (the phone itself)
                }
                ClipData c = (ClipData) get.invoke(clip, a);
                if (args.length > 0 && args[0].equals("once")) {
                    StringBuilder sb = new StringBuilder("ONCE sig=");
                    for (Class<?> x : p) sb.append(x.getSimpleName()).append(',');
                    sb.append(" clip=").append(c == null ? "null" : c.getItemCount() + " items: " + c.getItemAt(0));
                    System.out.println(sb); return;
                }
                if (debug) { System.out.println("poll " + (c == null ? "null" : c.getItemCount() + " " + c.getItemAt(0).getText())); System.out.flush(); }
                String t = null;
                if (c != null && c.getItemCount() > 0) { CharSequence s = c.getItemAt(0).getText(); if (s == null) s = c.getItemAt(0).getHtmlText(); if (s != null) t = s.toString(); }
                if (t != null && !t.isEmpty() && !t.equals(last)) {
                    if (last != null) { System.out.println(Base64.encodeToString(t.getBytes("UTF-8"), Base64.NO_WRAP)); System.out.flush(); }
                    last = t;
                }
            } catch (Throwable e) { System.out.println("ERR " + e); System.out.flush(); Thread.sleep(3000); }
            Thread.sleep(500);
        }
    }
}

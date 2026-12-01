package in.adi.jellstrip;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/** Notification buttons. */
public class ActionReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if ("ctl".equals(i.getAction())) {
            String to = i.getStringExtra("to"), cmd = i.getStringExtra("cmd"); PendingResult pr = goAsync(); Hub.optimistic(to, cmd);
            new Thread(() -> { Hub.send(c, to, Hub.msg("type", "ctl", "cmd", cmd)); pr.finish(); }).start();
            return;
        }
        if ("drop".equals(i.getAction())) {
            String id = i.getStringExtra("id"); boolean yes = i.getBooleanExtra("accept", false); PendingResult pr = goAsync();
            new Thread(() -> {
                String err = Drop.act(c, id, yes);
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> Toast.makeText(c, err != null ? err : yes ? "Accepted — it’ll be in Downloads/JellsTrip" : "Declined", Toast.LENGTH_SHORT).show());
                pr.finish();
            }).start();
            return;
        }
        if ("stopring".equals(i.getAction())) { Remote.stopRing(); return; }
        if ("copy".equals(i.getAction())) {
            String t = i.getStringExtra("text"); Hub.lastRemoteClip = t;
            c.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("JellsTrip", t));
            Toast.makeText(c, "Copied", Toast.LENGTH_SHORT).show();
            c.getSystemService(NotificationManager.class).cancel(i.getIntExtra("nid", 0));
        }
    }
}

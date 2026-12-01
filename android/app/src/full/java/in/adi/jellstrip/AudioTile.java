package in.adi.jellstrip;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

import org.json.JSONObject;

/** Quick settings: play this phone's sound on your Mac's speakers (over Wi-Fi), tap again to stop. */
public class AudioTile extends TileService {
    static boolean on;
    @Override public void onStartListening() { show(); }
    void show() { Tile t = getQsTile(); if (t == null) return; t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE); t.setLabel("Audio to Mac"); t.setSubtitle(on ? "Playing on Mac" : null); t.updateTile(); }
    @Override public void onClick() {
        JSONObject mac = Widget.mac(this);
        if (mac == null || !mac.optBoolean("online")) { Toast.makeText(this, "Your Mac isn’t online", Toast.LENGTH_SHORT).show(); return; }
        on = !on; show();
        String id = mac.optString("id"), cmd = on ? "phoneaudioon" : "phoneaudiooff";
        new Thread(() -> Hub.send(this, id, Hub.msg("type", "ctl", "cmd", cmd))).start();
    }
}

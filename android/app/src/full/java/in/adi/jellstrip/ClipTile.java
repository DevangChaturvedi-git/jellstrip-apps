package in.adi.jellstrip;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick settings: one tap sends what's on the clipboard to your other devices. */
public class ClipTile extends TileService {
    @Override public void onStartListening() { Tile t = getQsTile(); if (t != null) { t.setState(Hub.online ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE); t.setLabel("Send clipboard"); t.updateTile(); } }
    @Override public void onClick() {
        Intent i = new Intent(this, ClipActivity.class).setAction("send").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 3, i, PendingIntent.FLAG_IMMUTABLE));
        else startActivityAndCollapse(i);
    }
}

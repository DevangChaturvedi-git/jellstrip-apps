package in.adi.jellstrip;

import android.app.PendingIntent;
import android.content.Intent;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick settings: open the Drop QR so someone nearby can send you files. */
public class DropTile extends TileService {
    @Override public void onStartListening() { Tile t = getQsTile(); if (t == null) return; t.setState(Tile.STATE_INACTIVE); t.setLabel("Drop"); t.setSubtitle("Receive files"); t.updateTile(); }
    @Override public void onClick() {
        Intent i = new Intent(this, DropActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (android.os.Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 7, i, PendingIntent.FLAG_IMMUTABLE));
        else startActivityAndCollapse(i);
    }
}

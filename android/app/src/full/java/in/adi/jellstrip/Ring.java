package in.adi.jellstrip;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;

/** A battery ring with the device's icon inside (like Apple's Batteries widget). */
public class Ring extends View {
    int level = -1; boolean charging; Drawable icon; final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), arc = new Paint(Paint.ANTI_ALIAS_FLAG); final RectF r = new RectF();
    public Ring(Context c, int iconRes, int level, boolean charging) {
        super(c); this.level = level; this.charging = charging; icon = c.getDrawable(iconRes).mutate(); icon.setTint(0xFFFFFFFF);
        float w = Ui.dp(c, 4); track.setStyle(Paint.Style.STROKE); track.setStrokeWidth(w); track.setColor(0x26FFFFFF);
        arc.setStyle(Paint.Style.STROKE); arc.setStrokeWidth(w); arc.setStrokeCap(Paint.Cap.ROUND);
        arc.setColor(level < 0 ? 0x00000000 : charging ? Ui.GREEN : level <= 20 ? 0xFFFF453A : level <= 35 ? 0xFFFF9F0A : Ui.GREEN);
    }
    @Override protected void onDraw(Canvas c) {
        float s = Math.min(getWidth(), getHeight()), p = track.getStrokeWidth() / 2 + 1;
        r.set(p, p, s - p, s - p); c.drawArc(r, 0, 360, false, track);
        if (level >= 0) c.drawArc(r, -90, 3.6f * level, false, arc);
        int is = (int) (s * 0.42), o = (int) ((s - is) / 2); icon.setBounds(o, o, o + is, o + is); icon.draw(c);
    }
}

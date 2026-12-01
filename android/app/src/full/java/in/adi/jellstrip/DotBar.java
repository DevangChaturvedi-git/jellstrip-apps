package in.adi.jellstrip;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Nothing-style level: a row of dots, lit up to the level (red when low). */
final class DotBar extends View {
    final int level, n; final Paint on = new Paint(Paint.ANTI_ALIAS_FLAG), off = new Paint(Paint.ANTI_ALIAS_FLAG);
    DotBar(Context c, int level, int n, boolean charging) {
        super(c); this.level = level; this.n = n;
        on.setColor(level >= 0 && level <= 20 && !charging ? Ui.RED : charging ? Ui.GREEN : 0xFFFFFFFF); off.setColor(0x24FFFFFF);
    }
    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), Ui.dp(getContext(), 8)); }
    @Override protected void onDraw(Canvas c) {
        float r = getHeight() / 2f, gap = (getWidth() - 2 * r) / Math.max(1, n - 1);
        int lit = level < 0 ? 0 : Math.round(level / 100f * n);
        for (int i = 0; i < n; i++) c.drawCircle(r + i * gap, r, r, i < lit ? on : off);
    }
}

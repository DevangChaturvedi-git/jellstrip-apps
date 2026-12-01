package in.adi.jellstrip;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;

/** A Control Center style slider: a thick rounded bar that fills with white, the icon inside it. Drag anywhere to set. */
final class PillSlider extends View {
    interface Change { void on(double v, boolean done); }
    float value; final Drawable icon; final Change cb; final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG), dots = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Path clip = new Path(); final RectF r = new RectF(); float downX, downV; long last;
    PillSlider(Context c, int iconRes, double v, Change cb) {
        super(c); value = (float) Math.max(0, Math.min(1, v)); this.cb = cb;
        icon = c.getDrawable(iconRes).mutate(); track.setColor(0x14FFFFFF); fill.setColor(0xFFFFFFFF); dots.setColor(0x26FFFFFF);
    }
    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), Ui.dp(getContext(), 46)); }
    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), rad = h / 2f; r.set(0, 0, w, h);
        clip.reset(); clip.addRoundRect(r, rad, rad, Path.Direction.CW); c.save(); c.clipPath(clip);
        c.drawRect(r, track);
        // the empty part is a field of dots (Nothing's dot matrix), the filled part solid white
        float step = Ui.dp(getContext(), 9), dr = Ui.dp(getContext(), 1.3f), fw = Math.max(h * 0.9f, w * value);
        for (float x = fw + step; x < w - step / 2; x += step) for (float y = step * 0.75f; y < h; y += step) c.drawCircle(x, y, dr, dots);
        c.drawRect(0, 0, fw, h, fill); c.restore();
        int is = Ui.dp(getContext(), 20), ix = (int) (h / 2 - is / 2f) + Ui.dp(getContext(), 4), iy = (int) (h - is) / 2;
        icon.setBounds(ix, iy, ix + is, iy + is); icon.setTint(0xFF000000); icon.draw(c);
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: downX = e.getX(); downV = value; MacPanel.touching = true; getParent().requestDisallowInterceptTouchEvent(true); return true;
            case MotionEvent.ACTION_MOVE:
                value = Math.max(0, Math.min(1, downV + (e.getX() - downX) / getWidth())); invalidate();
                if (System.currentTimeMillis() - last > 110) { last = System.currentTimeMillis(); cb.on(value, false); }
                return true;
            case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                if (Math.abs(e.getX() - downX) < 8) { value = Math.max(0, Math.min(1, e.getX() / getWidth())); invalidate(); }
                MacPanel.touching = false; cb.on(value, true); return true;
        }
        return super.onTouchEvent(e);
    }
}

package in.adi.jellstrip;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** Concentric rings made of dots, outermost first; each lit up to its level (Apple's battery rings in Nothing's dot language). */
final class DotRings extends View {
    final int[] level, color; final Paint on = new Paint(Paint.ANTI_ALIAS_FLAG), off = new Paint(Paint.ANTI_ALIAS_FLAG);
    float prog = 0f;
    DotRings(Context c, int[] level, int[] color) {
        super(c); this.level = level; this.color = color; off.setColor(0x2EFFFFFF);
        ValueAnimator an = ValueAnimator.ofFloat(0f, 1f); an.setDuration(900); an.setInterpolator(new DecelerateInterpolator(1.8f));
        an.addUpdateListener(v -> { prog = (float) v.getAnimatedValue(); invalidate(); }); an.start();
    }
    @Override protected void onMeasure(int w, int h) { int s = MeasureSpec.getSize(w); setMeasuredDimension(s, s); }
    @Override protected void onDraw(Canvas c) {
        float s = getWidth(), cx = s / 2, step = s * 0.1f, dotR = Math.max(Ui.dp(getContext(), 1.6f), s * 0.0125f), gap = Math.max(Ui.dp(getContext(), 6f), s * 0.042f);
        float r = s / 2 - dotR - 2;
        for (int k = 0; k < level.length; k++, r -= step) {
            int n = Math.max(12, Math.round((float) (2 * Math.PI * r / gap)));
            int lit = Math.round(Math.max(0, level[k]) / 100f * n * prog);
            on.setColor(color[k]);
            for (int i = 0; i < n; i++) {
                double ang = -Math.PI / 2 + 2 * Math.PI * i / n;
                float x = cx + (float) (Math.cos(ang) * r), y = cx + (float) (Math.sin(ang) * r);
                c.drawCircle(x, y, i < lit ? dotR * 1.15f : dotR * 0.85f, i < lit ? on : off);
            }
        }
    }
}

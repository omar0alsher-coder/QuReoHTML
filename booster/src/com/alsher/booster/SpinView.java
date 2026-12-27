package com.alsher.booster;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.view.View;
import android.view.animation.LinearInterpolator;

public class SpinView extends View {

    private float angle = 0f;
    private ValueAnimator anim;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint a1 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint a2 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint inner = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint centerBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final float d;
    private final float sd;

    public SpinView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        sd = c.getResources().getDisplayMetrics().scaledDensity;
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeWidth(dp(6));
        track.setColor(0xFF16233D);
        a1.setStyle(Paint.Style.STROKE);
        a1.setStrokeWidth(dp(8));
        a1.setStrokeCap(Paint.Cap.ROUND);
        a1.setColor(0xFF22D3EE);
        a2.setStyle(Paint.Style.STROKE);
        a2.setStrokeWidth(dp(8));
        a2.setStrokeCap(Paint.Cap.ROUND);
        a2.setColor(0xFFA3E635);
        inner.setStyle(Paint.Style.STROKE);
        inner.setStrokeWidth(dp(2));
        inner.setColor(0xFF1E3A5F);
        centerBg.setColor(0xFF0B1426);
        tp.setColor(0xFF8FA3C8);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTypeface(Typeface.DEFAULT_BOLD);
        tp.setTextSize(12 * sd);
    }

    private float dp(float v) {
        return v * d;
    }

    public void start() {
        if (anim != null && anim.isRunning()) return;
        anim = ValueAnimator.ofFloat(0f, 360f);
        anim.setDuration(1300);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator a) {
                angle = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        anim.start();
    }

    public void stop() {
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stop();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        float cx = w / 2f;
        float cy = h / 2f;
        float r = Math.min(w, h) / 2f - dp(14);
        if (r <= 0) return;
        oval.set(cx - r, cy - r, cx + r, cy + r);
        canvas.drawArc(oval, 0, 360, false, track);
        canvas.drawCircle(cx, cy, r - dp(18), centerBg);
        canvas.drawCircle(cx, cy, r - dp(26), inner);

        float r2 = r - dp(16);
        RectF o2 = new RectF(cx - r2, cy - r2, cx + r2, cy + r2);
        SweepGradient sg = new SweepGradient(cx, cy, new int[]{0x0022D3EE, 0xFF22D3EE}, null);
        a1.setShader(sg);
        canvas.save();
        canvas.rotate(angle, cx, cy);
        canvas.drawArc(o2, 0, 130, false, a1);
        canvas.restore();
        canvas.save();
        canvas.rotate(angle + 180, cx, cy);
        canvas.drawArc(o2, 0, 80, false, a2);
        canvas.restore();

        canvas.drawText("ALSHER", cx, cy + dp(4), tp);
    }
}

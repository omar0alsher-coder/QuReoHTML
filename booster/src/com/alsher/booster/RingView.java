package com.alsher.booster;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.view.View;

public class RingView extends View {

    private float percent = 0f;
    private String title = "";
    private String value = "";
    private String sub = "";
    private int c1 = 0xFF22D3EE;
    private int c2 = 0xFF6366F1;

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint vp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final float d;
    private final float sd;

    public RingView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        sd = c.getResources().getDisplayMetrics().scaledDensity;
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeWidth(dp(9));
        track.setColor(0xFF1B2942);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeWidth(dp(9));
        arc.setStrokeCap(Paint.Cap.ROUND);
        tp.setColor(0xFF8FA3C8);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTextSize(12 * sd);
        vp.setColor(0xFFFFFFFF);
        vp.setTextAlign(Paint.Align.CENTER);
        vp.setTypeface(Typeface.DEFAULT_BOLD);
        vp.setTextSize(21 * sd);
        sp.setColor(0xFF7C8FAE);
        sp.setTextAlign(Paint.Align.CENTER);
        sp.setTextSize(10.5f * sd);
    }

    private float dp(float v) {
        return v * d;
    }

    public void setData(float pct, String title, String value, String sub, int c1, int c2) {
        this.percent = pct;
        this.title = title == null ? "" : title;
        this.value = value == null ? "" : value;
        this.sub = sub == null ? "" : sub;
        this.c1 = c1;
        this.c2 = c2;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        float size = Math.min(w, h);
        float cx = w / 2f;
        float cy = h / 2f;
        float stroke = dp(9);
        float r = size / 2f - stroke * 1.7f;
        if (r <= 0) return;
        oval.set(cx - r, cy - r, cx + r, cy + r);
        canvas.drawArc(oval, -90, 360, false, track);
        float pct = Math.max(0f, Math.min(1f, percent));
        float sweep = 360f * pct;
        if (sweep > 0.5f) {
            SweepGradient sg = new SweepGradient(cx, cy, new int[]{c1, c2, c1}, new float[]{0f, 0.6f, 1f});
            Matrix m = new Matrix();
            m.setRotate(-90, cx, cy);
            sg.setLocalMatrix(m);
            arc.setShader(sg);
            canvas.drawArc(oval, -90, sweep, false, arc);
        }
        canvas.drawText(value, cx, cy - dp(1), vp);
        canvas.drawText(title, cx, cy + dp(17), tp);
        if (sub.length() > 0) canvas.drawText(sub, cx, cy + dp(32), sp);
    }
}

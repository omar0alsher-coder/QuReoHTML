package com.alsher.booster;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.view.View;

/**
 * دائرة نسبة (CPU / GPU) بتصميم XBOOST: قوس سميك متوهج وتدرج لوني حسب الوضع.
 */
public class GaugeView extends View {

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pct = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lbl = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private float value = -1f;
    private String label = "CPU";
    private int c1 = 0xFFFF8A1F, c2 = 0xFFFFC94A;

    public GaugeView(Context c) {
        super(c);
        track.setStyle(Paint.Style.STROKE);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeCap(Paint.Cap.ROUND);
        fill.setStyle(Paint.Style.FILL);
        pct.setTextAlign(Paint.Align.CENTER);
        pct.setTypeface(Typeface.DEFAULT_BOLD);
        lbl.setTextAlign(Paint.Align.CENTER);
        lbl.setTypeface(Typeface.DEFAULT_BOLD);
    }

    public void setLabel(String s) {
        label = s;
        invalidate();
    }

    public void setAccent(int a, int b) {
        c1 = a;
        c2 = b;
        invalidate();
    }

    public void setValue(float v) {
        if (v < 0) value = -1f;
        else value = Math.max(0f, Math.min(100f, v));
        invalidate();
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    @Override
    protected void onDraw(Canvas cv) {
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float r = Math.min(w, h) / 2f - dp(6);
        if (r <= dp(4)) return;
        float sw = Math.max(dp(8), r * 0.19f);

        // قرص داخلي غامق
        fill.setColor(0xFF0B111C);
        cv.drawCircle(cx, cy, r - sw * 0.55f, fill);
        fill.setColor(0x12FFFFFF);
        cv.drawCircle(cx, cy, r - sw * 0.55f - dp(1), fill);

        // حلقة الخلفية
        track.setStrokeWidth(sw);
        track.setColor(0x1FFFFFFF);
        cv.drawCircle(cx, cy, r, track);

        rect.set(cx - r, cy - r, cx + r, cy + r);
        float sweep = value > 0 ? 360f * value / 100f : 0f;

        if (sweep > 0.5f) {
            // هالة متوهجة تحت القوس (طبقتين)
            glow.setStrokeWidth(sw * 2.0f);
            glow.setColor(withAlpha(c1, 26));
            cv.drawArc(rect, -90f, sweep, false, glow);
            glow.setStrokeWidth(sw * 1.5f);
            glow.setColor(withAlpha(c2, 48));
            cv.drawArc(rect, -90f, sweep, false, glow);
        }

        // القوس الأساسي بتدرج لوني
        SweepGradient sg = new SweepGradient(cx, cy, new int[]{c1, c2, c1}, new float[]{0f, 0.5f, 1f});
        Matrix m = new Matrix();
        m.setRotate(-90f, cx, cy);
        sg.setLocalMatrix(m);
        arc.setStrokeWidth(sw);
        arc.setShader(sg);
        if (sweep > 0.5f) cv.drawArc(rect, -90f, sweep, false, arc);

        // حلقة داخلية رفيعة
        track.setStrokeWidth(dp(1.4f));
        track.setColor(withAlpha(c2, 70));
        cv.drawCircle(cx, cy, r - sw * 0.95f, track);

        // النص
        pct.setColor(value >= 0 ? 0xFFFFFFFF : 0xFF9AA7BD);
        pct.setTextSize(r * 0.46f);
        String t = value >= 0 ? (Math.round(value) + "%") : "--";
        cv.drawText(t, cx, cy + r * 0.02f, pct);

        lbl.setColor(0xFFB9C4D6);
        lbl.setTextSize(r * 0.19f);
        cv.drawText(label, cx, cy + r * 0.42f, lbl);
    }
}

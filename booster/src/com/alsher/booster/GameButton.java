package com.alsher.booster;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.view.View;

public class GameButton extends View {

    private Bitmap icon;
    private final Paint circle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF oval = new RectF();
    private final RectF dst = new RectF();
    private final Path clip = new Path();
    private final float d;
    private final float sd;

    public GameButton(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        sd = c.getResources().getDisplayMetrics().scaledDensity;
        try {
            icon = BitmapFactory.decodeStream(c.getAssets().open("pubg_icon.png"));
        } catch (Throwable t) {
            icon = null;
        }
        circle.setColor(0xFF1A2030);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(dp(5));
        glow.setColor(0xFFFB923C);
        glow.setShadowLayer(dp(18), 0, 0, 0x88FB923C);
        txt.setColor(0xFFFFFFFF);
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setTypeface(Typeface.DEFAULT_BOLD);
        txt.setTextSize(26 * sd);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        setClickable(true);
    }

    private float dp(float v) {
        return v * d;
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
        // glow circle
        circle.setColor(0xFF0E1729);
        circle.setShadowLayer(dp(18), 0, 0, 0x77F97316);
        canvas.drawCircle(cx, cy, r, circle);
        circle.clearShadowLayer();
        // gradient ring
        SweepGradient sg = new SweepGradient(cx, cy, new int[]{0xFFFBBF24, 0xFFF97316, 0xFFFBBF24}, null);
        Matrix m = new Matrix();
        m.setRotate(-90, cx, cy);
        sg.setLocalMatrix(m);
        ring.setShader(sg);
        oval.set(cx - r, cy - r, cx + r, cy + r);
        canvas.drawArc(oval, 0, 360, false, ring);
        float ir = r - dp(9);
        if (icon != null) {
            dst.set(cx - ir, cy - ir, cx + ir, cy + ir);
            clip.reset();
            clip.addCircle(cx, cy, ir, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);
            canvas.drawBitmap(icon, null, dst, bmpPaint);
            canvas.restore();
        } else {
            canvas.drawText("PUBG", cx, cy + dp(9), txt);
        }
    }
}

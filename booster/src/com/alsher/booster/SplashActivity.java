package com.alsher.booster;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;

/**
 * شاشة البداية (Splash): لوجو ALSHER BOOSTER مع حلقة متوهجة وبرق وشريط تحميل،
 * وبعد ثانيتين تفتح الواجهة الرئيسية.
 */
public class SplashActivity extends Activity {

    private static final long DURATION = 2000L;
    private SplashView view;
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean left = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                    | WindowManager.LayoutParams.FLAG_FULLSCREEN);
            getWindow().setStatusBarColor(0xFF05070D);
            getWindow().setNavigationBarColor(0xFF05070D);
        } catch (Throwable ignored) {}
        view = new SplashView(this);
        setContentView(view);
        h.postDelayed(new Runnable() {
            public void run() { go(); }
        }, DURATION);
    }

    private void go() {
        if (left || isFinishing()) return;
        left = true;
        try {
            startActivity(new Intent(SplashActivity.this, MainActivity.class));
        } catch (Throwable ignored) {}
        try { overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out); } catch (Throwable ignored) {}
        finish();
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (view != null) view.stop();
        super.onDestroy();
    }

    static class SplashView extends View {

        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint title = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sub = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint boltPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path bolt = new Path();
        private final Path clip = new Path();

        private long startAt;
        private boolean running = false;

        SplashView(Activity a) {
            super(a);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            fill.setStyle(Paint.Style.FILL);
            text.setStyle(Paint.Style.FILL);
            title.setTextAlign(Paint.Align.CENTER);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setLetterSpacing(0.14f);
            sub.setTextAlign(Paint.Align.CENTER);
            bar.setStyle(Paint.Style.FILL);
            boltPaint.setStyle(Paint.Style.FILL);
            try { setLayerType(View.LAYER_TYPE_SOFTWARE, null); } catch (Throwable ignored) {}
            startAt = SystemClock.uptimeMillis();
            running = true;
        }

        void stop() {
            running = false;
        }

        private float dp(float v) {
            return v * getResources().getDisplayMetrics().density;
        }

        private static int withAlpha(int color, int alpha) {
            return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
        }

        @Override
        protected void onDraw(Canvas cv) {
            long now = SystemClock.uptimeMillis();
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float t = Math.min(1f, (now - startAt) / (float) DURATION);
            float ease = 1f - (1f - t) * (1f - t);
            float cx = w / 2f;
            float cy = h * 0.40f;
            float R = Math.min(w, h) * 0.21f;

            // خلفية غامقة بتدرج
            fill.setShader(new LinearGradient(0, 0, 0, h,
                    new int[]{0xFF081A36, 0xFF050912, 0xFF020409}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, w, h, fill);

            // توهج أزرق في النص
            fill.setShader(new RadialGradient(cx, cy, R * 3.4f,
                    new int[]{0x662BC8FF, 0x333B82F6, 0x00000000}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(cx, cy, R * 3.4f, fill);
            fill.setShader(null);

            float scale = 0.86f + 0.14f * ease;
            float appear = Math.min(1f, t / 0.28f);

            // حلقة دوارة متوهجة
            int cyan = 0xFF2BC8FF, violet = 0xFF7C5CFF, ice = 0xFFB8F1FF;
            float ringR = R * scale;
            float rot = (now - startAt) * 0.22f;
            stroke.setStrokeWidth(dp(3.2f));
            SweepGradient sg = new SweepGradient(cx, cy, new int[]{withAlpha(cyan, 0), cyan, violet, withAlpha(violet, 0)}, null);
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.setRotate(rot, cx, cy);
            sg.setLocalMatrix(m);
            stroke.setShader(sg);
            android.graphics.RectF oval = new android.graphics.RectF(cx - ringR, cy - ringR, cx + ringR, cy + ringR);
            cv.drawArc(oval, -90f + rot, 300f, false, stroke);

            // هالة تحت الحلقة
            stroke.setShader(null);
            stroke.setStrokeWidth(dp(11f));
            stroke.setColor(withAlpha(cyan, (int) (40 * appear)));
            cv.drawCircle(cx, cy, ringR, stroke);

            // حلقة خلفية رفيعة
            stroke.setStrokeWidth(dp(1.4f));
            stroke.setColor(0x22FFFFFF);
            cv.drawCircle(cx, cy, ringR, stroke);

            // قرص داخلي
            fill.setColor(0xFF0A1526);
            cv.drawCircle(cx, cy, ringR - dp(7f), fill);
            fill.setColor(withAlpha(cyan, (int) (26 * appear)));
            cv.drawCircle(cx, cy, ringR - dp(7f), fill);
            fill.setColor(0xFF0A1526);
            cv.drawCircle(cx, cy, ringR - dp(9f), fill);

            // البرق في النص
            float bs = ringR * 0.52f * (0.9f + 0.1f * appear);
            bolt.reset();
            float[][] pts = {
                    {0.18f, -1.00f}, {-0.62f, 0.12f}, {-0.06f, 0.12f},
                    {-0.24f, 1.00f}, {0.62f, -0.14f}, {0.06f, -0.14f}
            };
            for (int i = 0; i < pts.length; i++) {
                float px = cx + pts[i][0] * bs;
                float py = cy + pts[i][1] * bs;
                if (i == 0) bolt.moveTo(px, py);
                else bolt.lineTo(px, py);
            }
            bolt.close();
            boltPaint.setShader(new LinearGradient(cx, cy - bs, cx, cy + bs,
                    new int[]{withAlpha(ice, (int) (255 * appear)), withAlpha(cyan, (int) (255 * appear)),
                            withAlpha(violet, (int) (255 * appear))},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            // توهج البرق
            boltPaint.setShadowLayer(dp(10f), 0, 0, withAlpha(cyan, (int) (140 * appear)));
            cv.drawPath(bolt, boltPaint);
            boltPaint.clearShadowLayer();
            boltPaint.setShader(null);

            // العنوان
            float ta = Math.min(1f, Math.max(0f, (t - 0.12f) / 0.28f));
            title.setColor(withAlpha(0xFFFFFFFF, (int) (255 * ta)));
            title.setTextSize(R * 0.40f);
            cv.drawText("ALSHER BOOSTER", cx + R * 0.40f * 0.07f, cy + R * 1.92f, title);

            // نقطة توهج حوالين العنوان
            sub.setTypeface(Typeface.DEFAULT_BOLD);
            sub.setColor(withAlpha(cyan, (int) (255 * ta)));
            sub.setTextSize(R * 0.26f);
            cv.drawText("ألعاب قوية جدًا 🔥", cx, cy + R * 2.34f, sub);

            text.setColor(withAlpha(0xFF8FA3C8, (int) (255 * ta)));
            text.setTextSize(R * 0.17f);
            cv.drawText("تسريع • منع تطبيقات • قياس حقيقي", cx, cy + R * 2.68f, text);

            // شريط التحميل
            float bw = Math.min(w * 0.62f, R * 3.6f);
            float bh = dp(4f);
            float by = h * 0.88f;
            bar.setColor(0x22FFFFFF);
            android.graphics.RectF track = new android.graphics.RectF(cx - bw / 2f, by, cx + bw / 2f, by + bh);
            cv.drawRoundRect(track, bh / 2f, bh / 2f, bar);
            bar.setColor(cyan);
            android.graphics.RectF fillR = new android.graphics.RectF(cx - bw / 2f, by, cx - bw / 2f + bw * ease, by + bh);
            if (fillR.width() > bh) cv.drawRoundRect(fillR, bh / 2f, bh / 2f, bar);

            text.setTextSize(dp(10f));
            text.setColor(0x99A7B8D0);
            cv.drawText("ALsher Booster 1.7", cx, by + bh + dp(18f), text);

            if (running && t < 1f) postInvalidateOnAnimation();
        }
    }
}

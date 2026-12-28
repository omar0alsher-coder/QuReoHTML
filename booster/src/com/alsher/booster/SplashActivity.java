package com.alsher.booster;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;

/**
 * شاشة بداية (Splash) متحركة مع صوت: خلفية متدرجة + توهج أزرق + حلقة دوارة +
 * برق + اسم التطبيق + شعار "ألعاب قوية جدًا" + شريط تحميل. المدة 2000ms.
 */
public class SplashActivity extends Activity {

    private static final long DURATION = 2000L;
    private MediaPlayer player;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // شيل الخط الأسود عند الكاميرا: خلي الـ Splash يمتد على كامل الشاشة (حتى مناطق cutout)
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window w = getWindow();
        w.setBackgroundDrawableResource(android.R.color.black);
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                w.setAttributes(lp);
            } catch (Throwable ignored) {}
        }
        if (Build.VERSION.SDK_INT >= 21) {
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
        }
        View decor = w.getDecorView();
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
        decor.setSystemUiVisibility(flags);

        setContentView(new SplashView(this));
        playSound();
        new Thread(new Runnable() {
            public void run() {
                try { Thread.sleep(DURATION); } catch (InterruptedException ignored) {}
                runOnUiThread(new Runnable() {
                    public void run() {
                        try {
                            Intent i = new Intent(SplashActivity.this, MainActivity.class);
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                    | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                            startActivity(i);
                            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
                            finish();
                        } catch (Throwable ignored) {}
                    }
                });
            }
        }).start();
    }

    private void playSound() {
        try {
            player = MediaPlayer.create(this, R.raw.splash);
            if (player != null) {
                player.setVolume(0.9f, 0.9f);
                player.start();
            }
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (player != null) {
            try { player.release(); } catch (Throwable ignored) {}
            player = null;
        }
    }

    /** View مخصص (Canvas) لرسم شاشة البداية. */
    private static class SplashView extends View {
        private final Paint pBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pHalo = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pRing = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pCore = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pBolt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pSub = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pBar = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pTrack = new Paint(Paint.ANTI_ALIAS_FLAG);

        private float t = 0f;
        private final long start = System.currentTimeMillis();
        private final float[] sparkX;
        private final float[] sparkY;
        private final float[] sparkA;

        SplashView(android.content.Context c) {
            super(c);
            pBg.setStyle(Paint.Style.FILL);
            pHalo.setStyle(Paint.Style.FILL);
            pRing.setStyle(Paint.Style.STROKE);
            pRing.setStrokeWidth(6f);
            pRing.setStrokeCap(Paint.Cap.ROUND);
            pCore.setStyle(Paint.Style.FILL);
            pBolt.setStyle(Paint.Style.FILL);
            pText.setColor(Color.WHITE);
            pText.setTextAlign(Paint.Align.CENTER);
            pText.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            pSub.setColor(0xFFB8C4E0);
            pSub.setTextAlign(Paint.Align.CENTER);
            pBar.setStyle(Paint.Style.FILL);
            pTrack.setStyle(Paint.Style.FILL);
            pTrack.setColor(0x33FFFFFF);
            java.util.Random r = new java.util.Random(42);
            sparkX = new float[28];
            sparkY = new float[28];
            sparkA = new float[28];
            for (int i = 0; i < 28; i++) {
                sparkX[i] = r.nextFloat();
                sparkY[i] = r.nextFloat();
                sparkA[i] = r.nextFloat() * 360f;
            }
            new Thread(new Runnable() {
                public void run() {
                    while (true) {
                        long now = System.currentTimeMillis();
                        t = (now - start) / (float) DURATION;
                        if (t > 1f) t = 1f;
                        postInvalidate();
                        if (t >= 1f) break;
                        try { Thread.sleep(16); } catch (InterruptedException ignored) {}
                    }
                }
            }).start();
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            // خلفية متدرجة (أزرق داكن -> أزرق)
            pBg.setShader(new LinearGradient(0, 0, w, h,
                    new int[]{0xFF05070D, 0xFF0A1230, 0xFF0F1B4A, 0xFF05070D},
                    new float[]{0f, 0.35f, 0.7f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, pBg);

            float cx = w / 2f, cy = h * 0.42f;
            float R = Math.min(w, h) * 0.26f;

            // توهج أزرق (radial)
            pHalo.setShader(new RadialGradient(cx, cy, R * 2.2f,
                    new int[]{0x663B82F6, 0x221D4ED8, 0x00000000},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, R * 2.2f, pHalo);

            // حلقة دوارة (SweepGradient)
            pRing.setShader(new SweepGradient(cx, cy,
                    new int[]{0x003B82F6, 0xFF3B82F6, 0xFF22C55E, 0xFF3B82F6, 0x003B82F6},
                    new float[]{0f, 0.25f, 0.5f, 0.75f, 1f}));
            c.save();
            c.rotate(t * 360f * 1.6f + 30f, cx, cy);
            c.drawCircle(cx, cy, R, pRing);
            c.restore();

            // قرص داخلي
            pCore.setShader(new RadialGradient(cx, cy, R * 0.72f,
                    new int[]{0xFF1E3A8A, 0xFF0B1020}, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, R * 0.72f, pCore);

            // برق متوهج
            pBolt.setColor(0xFFFFFFFF);
            pBolt.setAlpha((int) (180 + 60 * Math.sin(t * Math.PI * 6)));
            float s = R * 0.45f;
            android.graphics.Path bolt = new android.graphics.Path();
            bolt.moveTo(cx - s * 0.25f, cy - s * 1.1f);
            bolt.lineTo(cx + s * 0.15f, cy - s * 0.15f);
            bolt.lineTo(cx - s * 0.05f, cy - s * 0.15f);
            bolt.lineTo(cx + s * 0.3f, cy + s * 1.1f);
            bolt.lineTo(cx - s * 0.1f, cy + s * 0.2f);
            bolt.lineTo(cx + s * 0.05f, cy + s * 0.2f);
            bolt.close();
            c.drawPath(bolt, pBolt);

            // شرارات (توهجات صغيرة)
            for (int i = 0; i < sparkX.length; i++) {
                float x = sparkX[i] * w;
                float y = sparkY[i] * h;
                float a = sparkA[i] + t * 200f;
                float rr = 1.5f + (float) Math.sin((t * 4 + i) * 2) * 1.0f;
                pBolt.setAlpha((int) (60 + 80 * Math.sin((t * 3 + i) * 1.7)));
                c.drawCircle(x, y, rr, pBolt);
            }

            // عنوان
            pText.setTextSize(Math.min(w, h) * 0.072f);
            c.drawText("ALSHER BOOSTER", cx, cy + R * 1.35f + pText.getTextSize(), pText);

            pSub.setTextSize(Math.min(w, h) * 0.042f);
            pSub.setColor(0xFFFFB020);
            c.drawText("ألعاب قوية جدًا  🔥", cx, cy + R * 1.35f + pText.getTextSize() + pSub.getTextSize() + dp2(6), pSub);

            pSub.setColor(0xFFB8C4E0);
            pSub.setTextSize(Math.min(w, h) * 0.032f);
            c.drawText("تسريع • منع تطبيقات • قياس حقيقي", cx,
                    cy + R * 1.35f + pText.getTextSize() + pSub.getTextSize() * 2 + dp2(14), pSub);

            // شريط تحميل
            float barW = w * 0.55f;
            float barH = dp2(6);
            float barX = (w - barW) / 2f;
            float barY = h * 0.86f;
            pTrack.setShader(null);
            c.drawRoundRect(barX, barY, barX + barW, barY + barH, barH / 2, barH / 2, pTrack);
            pBar.setShader(new LinearGradient(barX, barY, barX + barW * Math.min(1f, t * 1.05f), barY,
                    new int[]{0xFF3B82F6, 0xFF22C55E}, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            c.drawRoundRect(barX, barY, barX + barW * Math.min(1f, t * 1.05f), barY + barH, barH / 2, barH / 2, pBar);

            // إصدار
            pSub.setTextSize(Math.min(w, h) * 0.026f);
            pSub.setColor(0xFF7C8FAE);
            c.drawText("ALsher Booster 1.10", cx, h - dp2(18), pSub);
        }

        private int dp2(int v) {
            return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
        }
    }
}

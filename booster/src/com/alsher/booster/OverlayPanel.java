package com.alsher.booster;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * الشريط الجانبي + اللوحة (تصميم زي XBOOST):
 * شريط صغير هادي في جنب الشاشة، تسحبه لأي مكان، وتضغط عليه تطلع اللوحة.
 */
public class OverlayPanel {

    public interface Callback {
        void onClean();
        void onScreenshot();
        void onRecord(boolean start);
        void onBrightness(int value);
        void onLaunchApp(String pkg);
        void onPickBlocked();
        void onStop();
        void onKillApps(String[] pkgs);
        void onSmartCool(boolean enable);
        void onColorInvert(boolean enable);
        void onGraphics(String mode);
        void onMagik();
    }

    private static final String PREFS = "booster";
    private static final String KEY_QUICK = "quick_apps";
    private static final String KEY_MODE = "panel_mode";
    private static final String KEY_BRIGHT = "panel_bright";
    private static final String KEY_BLOCKED = "blocked";
    private static final String KEY_HX = "handle_x";
    private static final String KEY_HY = "handle_y";
    private static final String KEY_KILL = "kill_apps";

    private static final String[] PREFILL = {
            "com.google.android.youtube", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
            "com.whatsapp", "com.instagram.android", "org.telegram.messenger",
            "com.facebook.katana", "com.android.chrome", "com.snapchat.android", "com.facebook.orca"
    };

    // ألوان الأوضاع: الأداء (برتقالي) / متوازن (أزرق) / توفير الطاقة (أخضر)
    private static final int[][] MODE_C = {
            {0xFFFF8A1F, 0xFFFFC94A},
            {0xFF2BC8FF, 0xFF7BE4FF},
            {0xFF38F06A, 0xFF9BFF6A}
    };
    private static final String[] MODE_NAME = {"الأداء", "متوازن", "توفير الطاقة"};
    private static final String[] RAIL_ICON = {"▦", "⏹", "✦", "⊘", "◈"};
    private static final String[] RAIL_NAME = {"الميزات\nالأساسية", "إيقاف\nالخلفية", "أدوات الوصول\nالسريع", "مكافحة\nالتدخل", "ألعاب\nإضافية"};

    private final Context ctx;
    private final Callback cb;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private int wtype, wflags;

    private View handle, panel;
    private WindowManager.LayoutParams handleLp, panelLp;
    private View handleDot;
    private View headView;
    private LinearLayout sideRail;
    private boolean sideHidden = false;
    private ToneGenerator toneGen;
    private boolean smartCoolOn = false;
    private boolean invertOn = false;

    private int mode = 0;
    private int page = 0;

    private TextView tvClock, tvFps, tvTemp, tvStatus;
    private GaugeView gaugeCpu, gaugeGpu;
    private final TextView[] modeTabs = new TextView[3];
    private final TextView[] railLabels = new TextView[5];
    private final LinearLayout[] railBoxes = new LinearLayout[5];
    private LinearLayout quickRow;
    private LinearLayout mainPage, killPage, appsPage, blockedPage, gamesPage;
    private LinearLayout pickedRow, gridBox, gamesBox, killGrid;
    private TextView killAllBtn, killGoBtn;
    private final Set<String> killSel = new HashSet<String>();
    private TextView blockedText, recIcon, recLabel;
    private View brightRow;
    private SeekBar brightSeek;
    private boolean recording = false;

    private boolean appsLoading = false, appsLoaded = false, gamesBuilt = false;
    private final List<String> allLabels = new ArrayList<String>();
    private final List<String> allPkgs = new ArrayList<String>();
    private Drawable[] allIcons = new Drawable[0];

    public OverlayPanel(Context ctx, Callback cb) {
        this.ctx = ctx;
        this.cb = cb;
        try {
            mode = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_MODE, 0);
            if (mode < 0 || mode > 2) mode = 0;
        } catch (Throwable ignored) {}
        loadKillSel();
    }

    // ---------------- helpers ----------------

    private int dp(float v) {
        return (int) (v * ctx.getResources().getDisplayMetrics().density);
    }

    private GradientDrawable round(int color, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) g.setStroke(Math.max(1, dp(strokeDp)), strokeColor);
        return g;
    }

    private GradientDrawable grad(int c1, int c2, int radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{c1, c2});
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    private int accent() {
        return MODE_C[mode][0];
    }

    private int accent2() {
        return MODE_C[mode][1];
    }

    private TextView tv(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    private LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    private View divider() {
        View v = new View(ctx);
        v.setBackgroundColor(0x14FFFFFF);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        l.topMargin = dp(8);
        l.bottomMargin = dp(8);
        v.setLayoutParams(l);
        return v;
    }

    // ---------------- show / hide ----------------

    private void initWindow() {
        if (wm != null) return;
        wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        wtype = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        wflags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
    }

    public void show() {
        if (handle != null) return;
        initWindow();
        try {
            final int sw = ctx.getResources().getDisplayMetrics().widthPixels;
            final int sh = ctx.getResources().getDisplayMetrics().heightPixels;
            final int hw = dp(22);

            // الشريط الهادي في جنب الشاشة (زي الصورة)
            LinearLayout h = new LinearLayout(ctx);
            h.setOrientation(LinearLayout.VERTICAL);
            h.setGravity(Gravity.CENTER_HORIZONTAL);
            h.setBackground(round(0xB8070B12, 16, 0x14FFFFFF, 1));
            h.setPadding(dp(2), dp(9), dp(2), dp(9));
            handleDot = new View(ctx);
            handleDot.setBackground(round(accent2(), 99, 0, 0));
            h.addView(handleDot, new LinearLayout.LayoutParams(dp(3), dp(26)));
            TextView arrow = tv("‹", 15, 0xFFE8EEF7, true);
            arrow.setGravity(Gravity.CENTER);
            arrow.setIncludeFontPadding(false);
            LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            aLp.topMargin = dp(3);
            h.addView(arrow, aLp);

            final int defX = 0;
            final int defY = Math.max(0, sh / 2 - dp(30));
            int sx = defX, sy = defY;
            try {
                SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                sx = sp.getInt(KEY_HX, defX);
                sy = sp.getInt(KEY_HY, defY);
            } catch (Throwable ignored) {}
            sx = Math.max(0, Math.min(sw - hw, sx));
            sy = Math.max(0, Math.min(sh - dp(60), sy));

            handleLp = new WindowManager.LayoutParams(
                    hw, ViewGroup.LayoutParams.WRAP_CONTENT, wtype, wflags, PixelFormat.TRANSLUCENT);
            handleLp.gravity = Gravity.TOP | Gravity.START;
            handleLp.x = sx;
            handleLp.y = sy;

            h.setOnTouchListener(new View.OnTouchListener() {
                float downX, downY;
                int startX, startY;
                boolean moved;
                public boolean onTouch(View v, MotionEvent e) {
                    switch (e.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            downX = e.getRawX();
                            downY = e.getRawY();
                            startX = handleLp.x;
                            startY = handleLp.y;
                            moved = false;
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            float dx = e.getRawX() - downX;
                            float dy = e.getRawY() - downY;
                            if (!moved && (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6))) moved = true;
                            if (moved) {
                                int maxX = sw - hw;
                                int maxY = Math.max(0, sh - v.getHeight());
                                handleLp.x = Math.max(0, Math.min(maxX, startX + (int) dx));
                                handleLp.y = Math.max(0, Math.min(maxY, startY + (int) dy));
                                try { wm.updateViewLayout(v, handleLp); } catch (Throwable ignored) {}
                            }
                            return true;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            if (moved) {
                                try {
                                    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                            .putInt(KEY_HX, handleLp.x)
                                            .putInt(KEY_HY, handleLp.y).apply();
                                } catch (Throwable ignored) {}
                            } else if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                                open();
                            }
                            return true;
                    }
                    return false;
                }
            });
            handle = h;
            wm.addView(handle, handleLp);

            panel = buildPanel();
            panelLp = new WindowManager.LayoutParams(
                    panelWidth(), panelHeight(), wtype, wflags, PixelFormat.TRANSLUCENT);
            panelLp.gravity = Gravity.TOP | Gravity.START;
            int px = dp(14), py = dp(14);
            try {
                SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                px = sp.getInt("panel_x", px);
                py = sp.getInt("panel_y", py);
            } catch (Throwable ignored) {}
            int sw2 = ctx.getResources().getDisplayMetrics().widthPixels;
            int sh2 = ctx.getResources().getDisplayMetrics().heightPixels;
            px = Math.max(0, Math.min(Math.max(0, sw2 - panelWidth()), px));
            py = Math.max(0, Math.min(Math.max(0, sh2 - panelHeight()), py));
            panelLp.x = px;
            panelLp.y = py;
            if (Build.VERSION.SDK_INT >= 28) {
                try {
                    panelLp.layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            handle = null;
            panel = null;
        }
    }

    private boolean landscape() {
        android.util.DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        return dm.widthPixels > dm.heightPixels;
    }

    private int panelWidth() {
        int sw = ctx.getResources().getDisplayMetrics().widthPixels;
        // في الوضع الأفقي (ببجي): أضيق زي XBOOST عشان ميغطيش أزرار تسجيل الدخول
        if (landscape()) return Math.min(dp(292), (int) (sw * 0.33));
        return Math.min(dp(308), (int) (sw * 0.86));
    }

    private int panelHeight() {
        // مربع مضغوط: قصير عشان لا يمتد للأسفل ويغطي أزرار اللعب
        int sh = ctx.getResources().getDisplayMetrics().heightPixels;
        if (landscape()) return Math.max(dp(220), Math.min(sh - dp(120), (int)(sh * 0.78)));
        int h = (int) (sh * 0.62);
        int cap = sh - dp(80);
        if (h > cap) h = cap;
        int min = Math.min(dp(300), sh - dp(80));
        if (h < min) h = min;
        return h;
    }

    public void open() {
        if (wm == null || panel == null) return;
        try {
            if (panel.getParent() == null) wm.addView(panel, panelLp);
            if (handle != null && handle.getParent() != null) wm.removeView(handle);
            refreshQuickRow();
            showPage(page);
            updateClock();
            playOpenSound();
            ui.removeCallbacks(clockTick);
            ui.postDelayed(clockTick, 20000);
        } catch (Throwable ignored) {}
    }

    public void close() {
        if (wm == null) return;
        try {
            if (panel != null && panel.getParent() != null) wm.removeView(panel);
        } catch (Throwable ignored) {}
        try {
            if (handle != null && handle.getParent() == null) wm.addView(handle, handleLp);
        } catch (Throwable ignored) {}
    }

    public void hide() {
        ui.removeCallbacks(clockTick);
        try {
            if (wm != null) {
                if (panel != null && panel.getParent() != null) wm.removeView(panel);
                if (handle != null && handle.getParent() != null) wm.removeView(handle);
            }
        } catch (Throwable ignored) {}
        panel = null;
        handle = null;
    }

    private final Runnable clockTick = new Runnable() {
        public void run() {
            updateClock();
            ui.postDelayed(this, 20000);
        }
    };

    private void playOpenSound() {
        try {
            if (toneGen == null) toneGen = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70);
            toneGen.startTone(ToneGenerator.TONE_PROP_BEEP, 120);
        } catch (Throwable ignored) {}
    }

    private void updateClock() {
        if (tvClock == null) return;
        try {
            Calendar c = Calendar.getInstance();
            int h24 = c.get(Calendar.HOUR_OF_DAY);
            int m = c.get(Calendar.MINUTE);
            boolean pm = h24 >= 12;
            int h = h24 % 12;
            if (h == 0) h = 12;
            tvClock.setText(h + ":" + (m < 10 ? "0" + m : String.valueOf(m)) + (pm ? " م" : " ص"));
        } catch (Throwable ignored) {}
    }

    // ---------------- panel build ----------------

    private View buildPanel() {
        final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
        final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF121A28, 0xFF070A11});
        bg.setCornerRadius(dp(24));
        bg.setStroke(Math.max(1, dp(1)), 0x26FFFFFF);
        root.setBackground(bg);
        root.setClipToOutline(true);

        // محتوى الصفحات (يمين اللوحة مع RTL، وبجانبه الشريط)
        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(10), dp(12), dp(12));
        root.addView(content, lp(0, MATCH, 1f));

        // الهيدر: اللوجو + الساعة + إغلاق
        LinearLayout head = new LinearLayout(ctx);
        headView = head;
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView logo = tv("ALSHER AI", 14, accent2(), true);
        logo.setTypeface(Typeface.create(Typeface.DEFAULT_BOLD, Typeface.ITALIC));
        logo.setLetterSpacing(0.08f);
        head.addView(logo, lp(WRAP, WRAP));
        View sp = new View(ctx);
        head.addView(sp, lp(0, dp(1), 1f));
        tvClock = tv("", 9.5f, 0xFF9AA7BD, false);
        head.addView(tvClock, lp(WRAP, WRAP));
        TextView close = tv("✕", 12, 0xFF8A94A6, true);
        close.setPadding(dp(8), 0, dp(4), 0);
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { close(); }
        });
        head.addView(close, lp(WRAP, WRAP));
        head.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int startX, startY;
            boolean moved;
            public boolean onTouch(View v, MotionEvent e) {
                if (panelLp == null || wm == null) return false;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        if (e.getX() >= close.getX() && e.getX() <= close.getX() + close.getWidth()
                                && e.getY() >= close.getY() && e.getY() <= close.getY() + close.getHeight()) return false;
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = panelLp.x;
                        startY = panelLp.y;
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downX;
                        float dy = e.getRawY() - downY;
                        if (!moved && (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6))) moved = true;
                        if (moved) {
                            int sw = ctx.getResources().getDisplayMetrics().widthPixels;
                            int sh = ctx.getResources().getDisplayMetrics().heightPixels;
                            int maxX = Math.max(0, sw - panel.getWidth());
                            int maxY = Math.max(0, sh - panel.getHeight());
                            panelLp.x = Math.max(0, Math.min(maxX, startX + (int) dx));
                            panelLp.y = Math.max(0, Math.min(maxY, startY + (int) dy));
                            try { wm.updateViewLayout(panel, panelLp); } catch (Throwable ignored) {}
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (moved) {
                            try {
                                ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                        .putInt("panel_x", panelLp.x)
                                        .putInt("panel_y", panelLp.y).apply();
                            } catch (Throwable ignored) {}
                        } else {
                            // click pass-through: let children handle
                            v.performClick();
                        }
                        return true;
                }
                return false;
            }
        });
        content.addView(head, lp(MATCH, WRAP));

        // سكرول لكل الصفحات
        ScrollView sc = new ScrollView(ctx);
        sc.setVerticalScrollBarEnabled(false);
        sc.setOverScrollMode(View.OVER_SCROLL_NEVER);
        FrameLayout host = new FrameLayout(ctx);
        mainPage = buildMainPage();
        killPage = buildKillPage();
        appsPage = buildAppsPage();
        blockedPage = buildBlockedPage();
        gamesPage = buildGamesPage();
        host.addView(mainPage);
        host.addView(killPage);
        host.addView(appsPage);
        host.addView(blockedPage);
        host.addView(gamesPage);
        killPage.setVisibility(View.GONE);
        appsPage.setVisibility(View.GONE);
        blockedPage.setVisibility(View.GONE);
        gamesPage.setVisibility(View.GONE);
        sc.addView(host);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(MATCH, 0, 1f);
        scLp.topMargin = dp(8);
        content.addView(sc, scLp);

        // الشريط الجانبي (على يمين اللوحة مع RTL)
        sideRail = new LinearLayout(ctx);
        sideRail.setOrientation(LinearLayout.VERTICAL);
        sideRail.setGravity(Gravity.CENTER_HORIZONTAL);
        sideRail.setPadding(dp(4), dp(14), dp(4), dp(10));
        sideRail.setBackground(round(0x0DFFFFFF, 20, 0, 0));
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(ctx);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(2), dp(5), dp(2), dp(5));
            TextView icon = tv(RAIL_ICON[i], 14, 0xFF9AA7BD, true);
            icon.setGravity(Gravity.CENTER);
            item.addView(icon, lp(WRAP, WRAP));
            TextView name = tv(RAIL_NAME[i], 8.5f, 0xFF9AA7BD, false);
            name.setGravity(Gravity.CENTER);
            name.setMaxLines(2);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(WRAP, WRAP);
            nlp.topMargin = dp(4);
            item.addView(name, nlp);
            item.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { showPage(idx); }
            });
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(MATCH, WRAP);
            ilp.topMargin = dp(2);
            ilp.bottomMargin = dp(2);
            sideRail.addView(item, ilp);
            railBoxes[i] = item;
            railLabels[i] = name;
        }
        View rsp = new View(ctx);
        sideRail.addView(rsp, lp(1, 0, 1f));
        TextView stop = tv("⏻", 17, 0xFF94A3B8, false);
        stop.setGravity(Gravity.CENTER);
        stop.setPadding(dp(8), dp(8), dp(8), dp(8));
        stop.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { cb.onStop(); }
        });
        sideRail.addView(stop, lp(dp(40), dp(40)));
        root.addView(sideRail, lp(dp(66), MATCH));

        applyMode();
        showPage(0);
        return root;
    }

    /** خانة أيقونة مربعة بحواف مدورة (زي XBOOST). */
    private FrameLayout iconTile(int sizeDp, float radiusDp) {
        FrameLayout tile = new FrameLayout(ctx);
        tile.setBackground(round(0x14FFFFFF, (int) radiusDp, 0x1FFFFFFF, 1));
        return tile;
    }

    private LinearLayout buildMainPage() {
        final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
        final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

        LinearLayout pg = new LinearLayout(ctx);
        pg.setOrientation(LinearLayout.VERTICAL);

        // صف التطبيقات + زر +
        HorizontalScrollView qs = new HorizontalScrollView(ctx);
        qs.setHorizontalScrollBarEnabled(false);
        qs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        quickRow = new LinearLayout(ctx);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        quickRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        quickRow.setGravity(Gravity.CENTER_VERTICAL);
        qs.addView(quickRow);
        pg.addView(qs, lp(MATCH, WRAP));

        pg.addView(divider());

        // FPS + الحرارة
        LinearLayout fpsRow = new LinearLayout(ctx);
        fpsRow.setOrientation(LinearLayout.HORIZONTAL);
        fpsRow.setGravity(Gravity.CENTER_VERTICAL);
        tvFps = tv("FPS --", 19, accent2(), true);
        fpsRow.addView(tvFps, lp(WRAP, WRAP));
        View fsp = new View(ctx);
        fpsRow.addView(fsp, lp(0, dp(1), 1f));
        tvTemp = tv("🌡 --", 11, 0xFFFBBF24, false);
        fpsRow.addView(tvTemp, lp(WRAP, WRAP));
        pg.addView(fpsRow, lp(MATCH, WRAP));

        tvStatus = tv("", 8, 0xFF6B7A90, false);
        tvStatus.setMaxLines(1);
        tvStatus.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        stLp.topMargin = dp(2);
        pg.addView(tvStatus, stLp);

        // ميزات سريعة (تبريد، عكس، رسوميات، إخفاء) — في الأعلى لسهولة الوصول أثناء اللعب
        HorizontalScrollView fsTop = new HorizontalScrollView(ctx);
        fsTop.setHorizontalScrollBarEnabled(false);
        fsTop.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout frowTop = new LinearLayout(ctx);
        frowTop.setOrientation(LinearLayout.HORIZONTAL);
        frowTop.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        fsTop.addView(frowTop);
        String[] ficonsTop = {"❄", "🎨", "📺", "🌈", "✨", "🎮", "👁"};
        String[] fnamesTop = {"تبريد ذكي", "عكس الألوان", "HD", "HDR", "تحسين", "MAGIK", "إخفاء"};
        for (int i = 0; i < ficonsTop.length; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(ctx);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(2), dp(2), dp(2), dp(2));
            FrameLayout tile = iconTile(40, 12);
            TextView ic = tv(ficonsTop[i], 15, 0xFFE5EDF8, false);
            ic.setGravity(Gravity.CENTER);
            tile.addView(ic, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER));
            item.addView(tile, lp(dp(40), dp(40)));
            TextView lb = tv(fnamesTop[i], 7f, 0xFFAAB4C5, false);
            lb.setGravity(Gravity.CENTER);
            lb.setMaxLines(1);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(WRAP, WRAP);
            blp.topMargin = dp(2);
            item.addView(lb, blp);
            item.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (idx == 0) {
                        smartCoolOn = !smartCoolOn;
                        cb.onSmartCool(smartCoolOn);
                        lb.setText(smartCoolOn ? "إيقاف" : "تبريد");
                    } else if (idx == 1) {
                        invertOn = !invertOn;
                        cb.onColorInvert(invertOn);
                    } else if (idx == 2) {
                        cb.onGraphics("hd");
                    } else if (idx == 3) {
                        cb.onGraphics("hdr");
                    } else if (idx == 4) {
                        cb.onGraphics("enhance");
                    } else if (idx == 5) {
                        cb.onMagik();
                    } else {
                        sideHidden = !sideHidden;
                        if (sideRail != null) sideRail.setVisibility(sideHidden ? View.GONE : View.VISIBLE);
                        lb.setText(sideHidden ? "إظهار" : "إخفاء");
                    }
                }
            });
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(56), WRAP);
            alp.leftMargin = dp(3);
            alp.rightMargin = dp(3);
            frowTop.addView(item, alp);
        }
        pg.addView(fsTop, lp(MATCH, WRAP));

        // دوائر CPU و GPU
        LinearLayout gauges = new LinearLayout(ctx);
        gauges.setOrientation(LinearLayout.HORIZONTAL);
        gauges.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        gauges.setGravity(Gravity.CENTER);
        gaugeCpu = new GaugeView(ctx);
        gaugeCpu.setLabel("CPU");
        gaugeGpu = new GaugeView(ctx);
        gaugeGpu.setLabel("GPU");
        LinearLayout.LayoutParams g1 = new LinearLayout.LayoutParams(0, dp(80), 1f);
        g1.leftMargin = dp(2);
        g1.rightMargin = dp(2);
        LinearLayout.LayoutParams g2 = new LinearLayout.LayoutParams(0, dp(80), 1f);
        g2.leftMargin = dp(2);
        g2.rightMargin = dp(2);
        gauges.addView(gaugeCpu, g1);
        gauges.addView(gaugeGpu, g2);
        LinearLayout.LayoutParams gaLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        gaLp.topMargin = dp(6);
        pg.addView(gauges, gaLp);

        // أزرار الأوضاع
        LinearLayout modes = new LinearLayout(ctx);
        modes.setOrientation(LinearLayout.HORIZONTAL);
        modes.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView tab = tv(MODE_NAME[i], 10, 0xFF9AA7BD, true);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(dp(2), dp(8), dp(2), dp(8));
            tab.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    mode = idx;
                    try {
                        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_MODE, mode).apply();
                    } catch (Throwable ignored) {}
                    applyMode();
                }
            });
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, WRAP, 1f);
            tlp.leftMargin = dp(2);
            tlp.rightMargin = dp(2);
            modes.addView(tab, tlp);
            modeTabs[i] = tab;
        }
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        mLp.topMargin = dp(8);
        pg.addView(modes, mLp);

        pg.addView(divider());

        // أزرار سريعة: تنظيف الذاكرة / لقطة شاشة / تسجيل شاشة / السطوع
        LinearLayout acts = new LinearLayout(ctx);
        acts.setOrientation(LinearLayout.HORIZONTAL);
        acts.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        String[] icons = {"🧹", "📷", "⏺", "☀"};
        String[] names = {"تنظيف الذاكرة", "لقطة شاشة", "تسجيل الشاشة", "السطوع"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(ctx);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(1), dp(2), dp(1), dp(2));
            FrameLayout tile = iconTile(46, 14);
            TextView ic = tv(icons[i], 19, 0xFFE5EDF8, false);
            ic.setGravity(Gravity.CENTER);
            tile.addView(ic, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER));
            item.addView(tile, lp(dp(46), dp(46)));
            TextView lb = tv(names[i], 8, 0xFFAAB4C5, false);
            lb.setGravity(Gravity.CENTER);
            lb.setMaxLines(1);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(WRAP, WRAP);
            blp.topMargin = dp(4);
            item.addView(lb, blp);
            item.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (idx == 0) cb.onClean();
                    else if (idx == 1) cb.onScreenshot();
                    else if (idx == 2) {
                        recording = !recording;
                        cb.onRecord(recording);
                        setRecording(recording);
                    } else {
                        if (brightRow != null) brightRow.setVisibility(brightRow.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                    }
                }
            });
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, WRAP, 1f);
            alp.leftMargin = dp(2);
            alp.rightMargin = dp(2);
            acts.addView(item, alp);
            if (i == 2) {
                recIcon = ic;
                recLabel = lb;
            }
        }
        pg.addView(acts, lp(MATCH, WRAP));

        // شريط السطوع
        LinearLayout br = new LinearLayout(ctx);
        br.setOrientation(LinearLayout.HORIZONTAL);
        br.setGravity(Gravity.CENTER_VERTICAL);
        TextView bl = tv("☀", 11, 0xFFFBBF24, false);
        br.addView(bl, lp(WRAP, WRAP));
        brightSeek = new SeekBar(ctx);
        brightSeek.setMax(255);
        try {
            int bv = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_BRIGHT, 128);
            brightSeek.setProgress(Math.max(0, Math.min(255, bv)));
        } catch (Throwable ignored) {}
        brightSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean fromUser) {}
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {
                try {
                    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_BRIGHT, s.getProgress()).apply();
                } catch (Throwable ignored) {}
                cb.onBrightness(s.getProgress());
            }
        });
        br.addView(brightSeek, lp(0, WRAP, 1f));
        brightRow = br;
        brightRow.setVisibility(View.GONE);
        pg.addView(br, lp(MATCH, WRAP));

        return pg;
    }

    private LinearLayout buildKillPage() {
        final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
        final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

        LinearLayout pg = new LinearLayout(ctx);
        pg.setOrientation(LinearLayout.VERTICAL);

        TextView title = tv("إيقاف التطبيقات في الخلفية", 12, 0xFFFFFFFF, true);
        title.setGravity(Gravity.END);
        pg.addView(title, lp(MATCH, WRAP));

        LinearLayout btns = new LinearLayout(ctx);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        TextView all = tv("تحديد الكل", 9.5f, 0xFFFFFFFF, true);
        all.setGravity(Gravity.CENTER);
        all.setPadding(dp(4), dp(8), dp(4), dp(8));
        all.setBackground(round(0x1FFFFFFF, 10, 0x33FFFFFF, 1));
        all.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { toggleKillAll(); }
        });
        killAllBtn = all;
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(0, WRAP, 1f);
        aLp.leftMargin = dp(2);
        aLp.rightMargin = dp(2);
        btns.addView(all, aLp);

        TextView go = tv("إيقاف المختار", 9.5f, 0xFFFFFFFF, true);
        go.setGravity(Gravity.CENTER);
        go.setPadding(dp(4), dp(8), dp(4), dp(8));
        go.setBackground(grad(0xFFEF4444, 0xFFF97316, 10));
        go.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                List<String> sel = new ArrayList<String>();
                for (String p : allPkgs) if (killSel.contains(p)) sel.add(p);
                if (sel.isEmpty()) {
                    try {
                        android.widget.Toast.makeText(ctx, "اختار تطبيقات الأول",
                                android.widget.Toast.LENGTH_SHORT).show();
                    } catch (Throwable ignored) {}
                    return;
                }
                cb.onKillApps(sel.toArray(new String[0]));
            }
        });
        killGoBtn = go;
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(0, WRAP, 1f);
        gLp.leftMargin = dp(2);
        gLp.rightMargin = dp(2);
        btns.addView(go, gLp);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        bLp.topMargin = dp(8);
        pg.addView(btns, bLp);

        TextView hint = tv("اختار التطبيقات اللي عايز توقفها وهي في الخلفية", 8.5f, 0xFF7C8FAE, false);
        hint.setGravity(Gravity.END);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        hLp.topMargin = dp(6);
        pg.addView(hint, hLp);

        pg.addView(divider());

        killGrid = new LinearLayout(ctx);
        killGrid.setOrientation(LinearLayout.VERTICAL);
        pg.addView(killGrid, lp(MATCH, WRAP));

        return pg;
    }

    private void loadKillSel() {
        killSel.clear();
        try {
            Set<String> s = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_KILL, null);
            if (s != null) killSel.addAll(s);
        } catch (Throwable ignored) {}
    }

    private void saveKillSel() {
        try {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putStringSet(KEY_KILL, new HashSet<String>(killSel)).apply();
        } catch (Throwable ignored) {}
    }

    private void toggleKillAll() {
        boolean all = !allPkgs.isEmpty();
        for (String p : allPkgs) {
            if (!killSel.contains(p)) { all = false; break; }
        }
        if (all) killSel.clear();
        else for (String p : allPkgs) killSel.add(p);
        saveKillSel();
        buildKillGrid();
    }

    private void updateKillBtn() {
        int n = 0;
        for (String p : allPkgs) if (killSel.contains(p)) n++;
        if (killGoBtn != null) {
            killGoBtn.setText(n > 0 ? ("إيقاف المختار (" + n + ")") : "إيقاف المختار");
        }
        if (killAllBtn != null) {
            boolean all = !allPkgs.isEmpty() && n >= allPkgs.size();
            killAllBtn.setText(all ? "إلغاء الكل" : "تحديد الكل");
        }
    }

    private void buildKillGrid() {
        if (killGrid == null) return;
        final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
        final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
        killGrid.removeAllViews();
        if (!appsLoaded) {
            killGrid.addView(tv("جاري تحميل التطبيقات...", 9, 0xFF7C8FAE, false));
            updateKillBtn();
            return;
        }
        final int cols = 4;
        LinearLayout row = null;
        for (int i = 0; i < allPkgs.size(); i++) {
            final String pkg = allPkgs.get(i);
            if (i % cols == 0) {
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(MATCH, WRAP);
                rlp.topMargin = dp(4);
                killGrid.addView(row, rlp);
            }
            FrameLayout cell = new FrameLayout(ctx);
            cell.setPadding(dp(2), dp(2), dp(2), dp(2));
            ImageView iv = new ImageView(ctx);
            iv.setImageDrawable(allIcons[i]);
            iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            iv.setPadding(dp(4), dp(4), dp(4), dp(4));
            cell.addView(iv, new FrameLayout.LayoutParams(dp(46), dp(46)));
            boolean on = killSel.contains(pkg);
            TextView mark = tv(on ? "✓" : "", 9, 0xFFFFFFFF, true);
            mark.setGravity(Gravity.CENTER);
            mark.setBackground(round(on ? accent() : 0x33000000, 99, on ? accent2() : 0x66FFFFFF, 1));
            FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(dp(17), dp(17));
            mlp.gravity = Gravity.BOTTOM | Gravity.END;
            cell.addView(mark, mlp);
            cell.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (!killSel.remove(pkg)) killSel.add(pkg);
                    saveKillSel();
                    buildKillGrid();
                }
            });
            row.addView(cell, new LinearLayout.LayoutParams(0, WRAP, 1f));
        }
        if (row != null) {
            int rem = allPkgs.size() % cols;
            if (rem != 0) {
                for (int k = 0; k < cols - rem; k++) {
                    View sp = new View(ctx);
                    row.addView(sp, new LinearLayout.LayoutParams(0, dp(1), 1f));
                }
            }
        }
        updateKillBtn();
    }

    private LinearLayout buildAppsPage() {
        final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
        final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

        LinearLayout pg = new LinearLayout(ctx);
        pg.setOrientation(LinearLayout.VERTICAL);

        TextView title = tv("التطبيقات", 12, 0xFFFFFFFF, true);
        title.setGravity(Gravity.END);
        pg.addView(title, lp(MATCH, WRAP));

        HorizontalScrollView ps = new HorizontalScrollView(ctx);
        ps.setHorizontalScrollBarEnabled(false);
        ps.setOverScrollMode(View.OVER_SCROLL_NEVER);
        pickedRow = new LinearLayout(ctx);
        pickedRow.setOrientation(LinearLayout.HORIZONTAL);
        pickedRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        pickedRow.setGravity(Gravity.CENTER_VERTICAL);
        pickedRow.setPadding(0, dp(6), 0, dp(6));
        ps.addView(pickedRow);
        pg.addView(ps, lp(WRAP, WRAP));

        pg.addView(divider());

        gridBox = new LinearLayout(ctx);
        gridBox.setOrientation(LinearLayout.VERTICAL);
        pg.addView(gridBox, lp(MATCH, WRAP));

        TextView hint = tv("اضغط على أيقونة التطبيق لإضافته", 8.5f, 0xFF7C8FAE, false);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(MATCH, WRAP);
        hlp.topMargin = dp(8);
        pg.addView(hint, hlp);

        TextView done = tv("تم", 11, 0xFFFFFFFF, true);
        done.setGravity(Gravity.CENTER);
        done.setBackground(grad(0xFF22C55E, 0xFF4ADE80, 14));
        done.setPadding(0, dp(8), 0, dp(8));
        done.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showPage(0); }
        });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(130), WRAP);
        dlp.topMargin = dp(8);
        dlp.gravity = Gravity.CENTER_HORIZONTAL;
        pg.addView(done, dlp);

        return pg;
    }

    private LinearLayout buildBlockedPage() {
        final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
        final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

        LinearLayout pg = new LinearLayout(ctx);
        pg.setOrientation(LinearLayout.VERTICAL);

        TextView title = tv("مكافحة التدخل", 12, 0xFFFFFFFF, true);
        title.setGravity(Gravity.END);
        pg.addView(title, lp(MATCH, WRAP));

        blockedText = tv("", 10, 0xFFD5DEEB, false);
        blockedText.setGravity(Gravity.END);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(MATCH, WRAP);
        blp.topMargin = dp(10);
        pg.addView(blockedText, blp);

        TextView pick = tv("اختيار التطبيقات الممنوعة من النت", 10, 0xFFFFFFFF, true);
        pick.setGravity(Gravity.CENTER);
        pick.setBackground(grad(0xFF2563EB, 0xFF06B6D4, 12));
        pick.setPadding(dp(8), dp(10), dp(8), dp(10));
        pick.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { cb.onPickBlocked(); }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(MATCH, WRAP);
        plp.topMargin = dp(12);
        pg.addView(pick, plp);

        TextView note = tv("التطبيقات اللي تختارها يتقطع عنها النت فعليًا وقت التحسين، وببجي بياخد نت عادي.", 8.5f, 0xFF7C8FAE, false);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(MATCH, WRAP);
        nlp.topMargin = dp(10);
        pg.addView(note, nlp);

        return pg;
    }

    private LinearLayout buildGamesPage() {
        final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
        final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

        LinearLayout pg = new LinearLayout(ctx);
        pg.setOrientation(LinearLayout.VERTICAL);

        TextView title = tv("ألعاب إضافية", 12, 0xFFFFFFFF, true);
        title.setGravity(Gravity.END);
        pg.addView(title, lp(MATCH, WRAP));

        gamesBox = new LinearLayout(ctx);
        gamesBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(MATCH, WRAP);
        glp.topMargin = dp(8);
        pg.addView(gamesBox, glp);

        TextView note = tv("اضغط على أي لعبة تفتح في إطار منبثق صغير.", 8.5f, 0xFF7C8FAE, false);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(MATCH, WRAP);
        nlp.topMargin = dp(10);
        pg.addView(note, nlp);

        return pg;
    }

    // ---------------- pages ----------------

    private void showPage(int i) {
        page = i;
        if (mainPage == null) return;
        mainPage.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
        killPage.setVisibility(i == 1 ? View.VISIBLE : View.GONE);
        appsPage.setVisibility(i == 2 ? View.VISIBLE : View.GONE);
        blockedPage.setVisibility(i == 3 ? View.VISIBLE : View.GONE);
        gamesPage.setVisibility(i == 4 ? View.VISIBLE : View.GONE);
        for (int k = 0; k < 5; k++) {
            boolean act = k == i;
            railLabels[k].setTextColor(act ? accent2() : 0xFF9AA7BD);
            railBoxes[k].setBackground(act ? round(withAlpha(accent(), 0x26), 14, withAlpha(accent(), 0x66), 1) : null);
        }
        if (i == 1) {
            ensureAppsLoaded();
            buildKillGrid();
        } else if (i == 2) {
            ensureAppsLoaded();
            refreshPickedRow();
        } else if (i == 3) {
            refreshBlockedPage();
        } else if (i == 4) {
            buildGames();
        }
    }

    private void applyMode() {
        int a = accent(), b = accent2();
        if (gaugeCpu != null) {
            gaugeCpu.setAccent(a, b);
            gaugeGpu.setAccent(a, b);
        }
        if (tvFps != null) tvFps.setTextColor(b);
        if (handleDot != null) handleDot.setBackground(round(b, 99, 0, 0));
        for (int i = 0; i < 3; i++) {
            if (modeTabs[i] == null) continue;
            boolean sel = i == mode;
            modeTabs[i].setTextColor(sel ? b : 0xFF9AA7BD);
            modeTabs[i].setBackground(sel
                    ? round(withAlpha(a, 0x30), 9, a, 1)
                    : round(0x12FFFFFF, 9, 0x22FFFFFF, 1));
        }
    }

    private void refreshBlockedPage() {
        if (blockedText == null) return;
        int n = 0;
        try {
            Set<String> s = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getStringSet(KEY_BLOCKED, new HashSet<String>());
            n = s == null ? 0 : s.size();
        } catch (Throwable ignored) {}
        blockedText.setText(n == 0 ? "مفيش تطبيقات ممنوعة من النت حاليًا" : ("ممنوع من النت: " + n + " تطبيق"));
    }

    // ---------------- quick apps ----------------

    private List<String> quickApps() {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String s = sp.getString(KEY_QUICK, null);
        if (s == null) {
            List<String> pre = new ArrayList<String>();
            PackageManager pm = ctx.getPackageManager();
            for (String p : PREFILL) {
                try {
                    if (pm.getLaunchIntentForPackage(p) != null) pre.add(p);
                } catch (Throwable ignored) {}
                if (pre.size() >= 5) break;
            }
            saveQuick(pre);
            return pre;
        }
        List<String> out = new ArrayList<String>();
        if (!s.isEmpty()) {
            for (String p : s.split(",")) {
                if (!p.trim().isEmpty()) out.add(p.trim());
            }
        }
        return out;
    }

    private void saveQuick(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String p : list) {
            if (sb.length() > 0) sb.append(',');
            sb.append(p);
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_QUICK, sb.toString()).apply();
    }

    private void addQuick(String pkg) {
        List<String> list = quickApps();
        if (list.contains(pkg)) return;
        list.add(pkg);
        saveQuick(list);
        refreshQuickRow();
        refreshPickedRow();
    }

    private void removeQuick(String pkg) {
        List<String> list = quickApps();
        if (!list.remove(pkg)) return;
        saveQuick(list);
        refreshQuickRow();
        refreshPickedRow();
    }

    private void refreshQuickRow() {
        if (quickRow == null) return;
        final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
        quickRow.removeAllViews();
        FrameLayout plusTile = iconTile(50, 15);
        TextView plus = tv("+", 24, 0xFFCBD5E1, false);
        plus.setGravity(Gravity.CENTER);
        plusTile.addView(plus, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER));
        plusTile.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showPage(2); }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(50), dp(50));
        plp.leftMargin = dp(2);
        plp.rightMargin = dp(5);
        plp.topMargin = dp(2);
        plp.bottomMargin = dp(2);
        quickRow.addView(plusTile, plp);
        PackageManager pm = ctx.getPackageManager();
        for (final String pkg : quickApps()) {
            Drawable d = null;
            try { d = pm.getApplicationIcon(pkg); } catch (Throwable ignored) {}
            if (d == null) continue;
            FrameLayout tile = iconTile(50, 15);
            ImageView iv = new ImageView(ctx);
            iv.setImageDrawable(d);
            iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            iv.setPadding(dp(1), dp(1), dp(1), dp(1));
            tile.addView(iv, new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(50), dp(50));
            ilp.leftMargin = dp(3);
            ilp.rightMargin = dp(3);
            ilp.topMargin = dp(2);
            ilp.bottomMargin = dp(2);
            tile.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { cb.onLaunchApp(pkg); }
            });
            tile.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) { showPage(2); return true; }
            });
            quickRow.addView(tile, ilp);
        }
    }

    private void refreshPickedRow() {
        if (pickedRow == null) return;
        final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
        pickedRow.removeAllViews();
        List<String> list = quickApps();
        PackageManager pm = ctx.getPackageManager();
        if (list.isEmpty()) {
            TextView t = tv("اضغط على أيقونة تطبيق تحت لإضافته", 8.5f, 0xFF7C8FAE, false);
            pickedRow.addView(t);
            return;
        }
        for (final String pkg : list) {
            Drawable d = null;
            try { d = pm.getApplicationIcon(pkg); } catch (Throwable ignored) {}
            FrameLayout cell = new FrameLayout(ctx);
            ImageView iv = new ImageView(ctx);
            iv.setImageDrawable(d);
            iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(42), dp(42));
            ilp.gravity = Gravity.CENTER;
            cell.addView(iv, ilp);
            TextView minus = tv("−", 11, 0xFFFFFFFF, true);
            minus.setGravity(Gravity.CENTER);
            minus.setBackground(round(0xFFEF4444, 99, 0, 0));
            minus.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { removeQuick(pkg); }
            });
            FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(dp(17), dp(17));
            mlp.gravity = Gravity.TOP | Gravity.START;
            cell.addView(minus, mlp);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(46), dp(46));
            clp.leftMargin = dp(3);
            clp.rightMargin = dp(3);
            pickedRow.addView(cell, clp);
        }
    }

    private void ensureAppsLoaded() {
        if (appsLoaded || appsLoading) return;
        appsLoading = true;
        final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
        if (gridBox != null) {
            gridBox.removeAllViews();
            gridBox.addView(tv("جاري تحميل التطبيقات...", 9, 0xFF7C8FAE, false));
        }
        new Thread(new Runnable() {
            public void run() {
                final PackageManager pm = ctx.getPackageManager();
                List<String> sort = new ArrayList<String>();
                Set<String> seen = new HashSet<String>();
                try {
                    Intent main = new Intent(Intent.ACTION_MAIN, null);
                    main.addCategory(Intent.CATEGORY_LAUNCHER);
                    List<ResolveInfo> ris = pm.queryIntentActivities(main, 0);
                    for (ResolveInfo ri : ris) {
                        if (ri == null || ri.activityInfo == null) continue;
                        String p = ri.activityInfo.packageName;
                        if (p == null || p.equals(ctx.getPackageName())) continue;
                        if (seen.contains(p)) continue;
                        String l;
                        try {
                            CharSequence cs = ri.loadLabel(pm);
                            l = cs == null ? p : cs.toString();
                        } catch (Throwable t) { l = p; }
                        seen.add(p);
                        sort.add(l + "\u0000" + p);
                    }
                } catch (Throwable ignored) {}
                Collections.sort(sort, String.CASE_INSENSITIVE_ORDER);
                final List<String> labels = new ArrayList<String>();
                final List<String> pkgs = new ArrayList<String>();
                for (String s : sort) {
                    int idx = s.indexOf('\u0000');
                    labels.add(s.substring(0, idx));
                    pkgs.add(s.substring(idx + 1));
                }
                final Drawable[] icons = new Drawable[pkgs.size()];
                for (int i = 0; i < pkgs.size(); i++) {
                    try { icons[i] = pm.getApplicationIcon(pkgs.get(i)); } catch (Throwable ignored) {}
                }
                ui.post(new Runnable() {
                    public void run() {
                        allLabels.clear();
                        allLabels.addAll(labels);
                        allPkgs.clear();
                        allPkgs.addAll(pkgs);
                        allIcons = icons;
                        appsLoaded = true;
                        appsLoading = false;
                        buildAppsGrid();
                        if (page == 1) buildKillGrid();
                        else updateKillBtn();
                    }
                });
            }
        }).start();
    }

    private void buildAppsGrid() {
        if (gridBox == null) return;
        final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
        final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
        gridBox.removeAllViews();
        final int cols = 4;
        LinearLayout row = null;
        for (int i = 0; i < allPkgs.size(); i++) {
            final String pkg = allPkgs.get(i);
            if (i % cols == 0) {
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(MATCH, WRAP);
                rlp.topMargin = dp(3);
                gridBox.addView(row, rlp);
            }
            LinearLayout cell = new LinearLayout(ctx);
            cell.setGravity(Gravity.CENTER);
            ImageView iv = new ImageView(ctx);
            iv.setImageDrawable(allIcons[i]);
            iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            iv.setPadding(dp(3), dp(3), dp(3), dp(3));
            iv.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { addQuick(pkg); }
            });
            cell.addView(iv, new LinearLayout.LayoutParams(dp(46), dp(46)));
            row.addView(cell, new LinearLayout.LayoutParams(0, WRAP, 1f));
        }
        if (row != null) {
            int rem = allPkgs.size() % cols;
            if (rem != 0) {
                for (int k = 0; k < cols - rem; k++) {
                    View sp = new View(ctx);
                    row.addView(sp, new LinearLayout.LayoutParams(0, dp(1), 1f));
                }
            }
        }
    }

    // ---------------- extra games ----------------

    private void buildGames() {
        if (gamesBox == null || gamesBuilt) return;
        gamesBuilt = true;
        final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
        final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
        gamesBox.removeAllViews();
        PackageManager pm = ctx.getPackageManager();
        final List<String> gp = new ArrayList<String>();
        final List<String> gl = new ArrayList<String>();
        Set<String> seen = new HashSet<String>();
        try {
            Intent main = new Intent(Intent.ACTION_MAIN, null);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> ris = pm.queryIntentActivities(main, 0);
            for (ResolveInfo ri : ris) {
                if (ri == null || ri.activityInfo == null) continue;
                String p = ri.activityInfo.packageName;
                if (p == null || seen.contains(p) || !GuardService.isGame(p)) continue;
                seen.add(p);
                gp.add(p);
                try { gl.add(ri.loadLabel(pm).toString()); } catch (Throwable t) { gl.add(p); }
            }
        } catch (Throwable ignored) {}
        if (gp.isEmpty()) {
            gamesBox.addView(tv("مفيش ألعاب تانية مثبتة على الجهاز", 9, 0xFF7C8FAE, false));
            return;
        }
        for (int i = 0; i < gp.size(); i++) {
            final String pkg = gp.get(i);
            LinearLayout r = new LinearLayout(ctx);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(dp(6), dp(6), dp(6), dp(6));
            Drawable d = null;
            try { d = pm.getApplicationIcon(pkg); } catch (Throwable ignored) {}
            ImageView iv = new ImageView(ctx);
            iv.setImageDrawable(d);
            r.addView(iv, new LinearLayout.LayoutParams(dp(34), dp(34)));
            TextView name = tv(gl.get(i), 10, 0xFFE5EDF8, false);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, WRAP, 1f);
            nlp.leftMargin = dp(8);
            nlp.rightMargin = dp(8);
            r.addView(name, nlp);
            TextView go = tv("فتح", 9, 0xFFFFFFFF, true);
            go.setPadding(dp(10), dp(4), dp(10), dp(4));
            go.setBackground(round(0x332BC8FF, 8, 0x802BC8FF, 1));
            r.addView(go, new LinearLayout.LayoutParams(WRAP, WRAP));
            r.setBackground(round(0x12FFFFFF, 10, 0, 0));
            r.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { cb.onLaunchApp(pkg); }
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(MATCH, WRAP);
            rlp.topMargin = dp(5);
            gamesBox.addView(r, rlp);
        }
    }

    // ---------------- metrics ----------------

    public void setRecording(boolean rec) {
        recording = rec;
        if (recIcon != null) recIcon.setTextColor(rec ? 0xFFFF4D4D : 0xFFE5EDF8);
        if (recLabel != null) recLabel.setText(rec ? "إيقاف التسجيل" : "تسجيل الشاشة");
    }

    public void update(final int fps, final int temp, final int cpu, final int gpu, final String status) {
        ui.post(new Runnable() {
            public void run() {
                if (panel == null) return;
                if (tvFps != null) tvFps.setText(fps > 0 ? ("FPS " + fps) : "FPS --");
                if (tvTemp != null) tvTemp.setText(temp > 0 ? ("🌡 " + temp + "°") : "🌡 --");
                if (gaugeCpu != null) gaugeCpu.setValue(cpu);
                if (gaugeGpu != null) gaugeGpu.setValue(gpu);
                if (tvStatus != null) tvStatus.setText(status == null ? "" : status);
            }
        });
    }
}

package com.alsher.booster;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.VpnService;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.StatFs;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * خدمة واحدة بتعمل:
 * 1) VPN محلي يمنع التطبيقات المختارة من الإنترنت (كل باكت بيتشال).
 * 2) قائمة عائمة على جنب الشاشة فيها FPS والحرارة والبنج والرامات والمساحة (قيم حقيقية من الجهاز).
 *    FPS يشتغل مع أي تطبيق مفتوح في المقدمة.
 */
public class GuardService extends VpnService {

    public static final String ACTION_START = "com.alsher.booster.START";
    public static final String ACTION_STOP = "com.alsher.booster.STOP";
    public static final String EXTRA_BLOCKED = "blocked";
    public static final String EXTRA_OVERLAY = "overlay";

    private static final String CH = "boost";
    private static final int NOTIF_ID = 7;
    private static final String PREFS = "booster";
    private static final String KEY_BLOCKED = "blocked";

    public static volatile boolean running = false;
    public static volatile boolean vpnActive = false;

    private ParcelFileDescriptor tun;
    private Thread tunThread;
    private Thread metricThread;
    private volatile boolean metricRun = false;
    private WindowManager wm;
    private LinearLayout handleView;
    private LinearLayout panelView;
    private WindowManager.LayoutParams handleLp, panelLp;
    private TextView hFps, hTemp, hPing;
    private TextView pFps, pTemp, pPing, pRam, pStore, pBlocked, pStatus;
    private volatile String fpsStatus = "جاري الفحص...";
    private final Handler ui = new Handler(Looper.getMainLooper());
    private String fpsLayer;
    private String fpsLayerPkg;
    private volatile String fgPkg;
    private int fpsFail = 0;
    private boolean tsEnabled = false;
    private boolean tsEnabledTried = false;
    private int lastFps = -1, lastTemp = -1, lastPing = -1;

    @Override
    public IBinder onBind(Intent intent) {
        return super.onBind(intent);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        if (ACTION_STOP.equals(intent.getAction())) {
            shutdown();
            return START_NOT_STICKY;
        }
        String[] blocked = intent.getStringArrayExtra(EXTRA_BLOCKED);
        boolean overlay = intent.getBooleanExtra(EXTRA_OVERLAY, true);
        running = true;
        try { startForeground(NOTIF_ID, buildNotif()); } catch (Throwable ignored) {}
        if (overlay) showOverlay(); else hideOverlay();
        startMetrics();
        if (blocked != null && blocked.length > 0) startVpn(blocked);
        else stopVpn();
        return START_STICKY;
    }

    // ---------------- VPN blocking ----------------

    private ParcelFileDescriptor buildTun(Set<String> blk, boolean v6) {
        try {
            Builder b = new Builder();
            b.setSession("ALsher Booster");
            b.addAddress("10.77.0.1", 32);
            b.addRoute("0.0.0.0", 0);
            if (v6) {
                b.addAddress("fd00:77::1", 64);
                b.addRoute("::", 0);
            }
            b.addDnsServer("10.77.0.53");
            b.setBlocking(false);
            // التطبيقات المختارة فقط هي اللي تدخل جوه الـ VPN.
            // كل باقي التطبيقات (ببجي، تيك توك، أي حاجة) بتعدي مباشرة من غير VPN.
            int n = 0;
            for (String pkg : blk) {
                if (pkg == null || pkg.equals(getPackageName()) || isGame(pkg)) continue;
                try {
                    b.addAllowedApplication(pkg);
                    n++;
                } catch (Throwable ignored) {}
            }
            if (n == 0) return null;
            return b.establish();
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean isGame(String pkg) {
        return pkg.equals("com.tencent.ig") || pkg.startsWith("com.tencent.ig")
                || pkg.equals("com.pubg.krmobile") || pkg.equals("com.reveny.native")
                || pkg.equals("com.tencent.tmgp.pubgmhd") || pkg.startsWith("com.tencent.tmgp.pubg")
                || pkg.startsWith("com.pubg.");
    }

    private void startVpn(String[] blocked) {
        stopVpn();
        try {
            Set<String> blk = new HashSet<String>(Arrays.asList(blocked));
            ParcelFileDescriptor fd = buildTun(blk, true);
            if (fd == null) fd = buildTun(blk, false);
            if (fd == null) {
                vpnActive = false;
                return;
            }
            tun = fd;
            vpnActive = true;
            final FileInputStream in;
            try {
                in = new FileInputStream(fd.getFileDescriptor());
            } catch (Throwable t) {
                stopVpn();
                return;
            }
            tunThread = new Thread(new Runnable() {
                public void run() {
                    try {
                        byte[] buf = new byte[32767];
                        while (true) {
                            int n = in.read(buf);
                            if (n < 0) break;
                            // نتجاهل كل الباكتات: التطبيقات الممنوعة مش هتوصل لأي حاجة
                        }
                    } catch (Throwable ignored) {}
                    try { in.close(); } catch (Throwable ignored) {}
                }
            });
            tunThread.setDaemon(true);
            tunThread.start();
        } catch (Throwable t) {
            vpnActive = false;
        }
    }

    private void stopVpn() {
        vpnActive = false;
        ParcelFileDescriptor fd = tun;
        tun = null;
        if (fd != null) try { fd.close(); } catch (Throwable ignored) {}
        Thread t = tunThread;
        tunThread = null;
        if (t != null) try { t.interrupt(); } catch (Throwable ignored) {}
    }

    // ---------------- overlay (side panel) ----------------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable roundBg(int color, int radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) g.setStroke(dp(1), strokeColor);
        return g;
    }

    private GradientDrawable grad(int c1, int c2, int radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{c1, c2});
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private TextView chip(String text, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(color);
        t.setTextSize(14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(8), dp(2), dp(8), dp(2));
        return t;
    }

    private View sep() {
        View v = new View(this);
        v.setBackgroundColor(0x3338BDF8);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(1), dp(14));
        lp.leftMargin = dp(8);
        lp.rightMargin = dp(8);
        v.setLayoutParams(lp);
        return v;
    }

    private void attachDrag(final View view, final WindowManager.LayoutParams lp, final Runnable onTap) {
        view.setOnTouchListener(new View.OnTouchListener() {
            float dx, dy, sx, sy;
            int x0, y0;
            boolean moved;
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        dx = e.getRawX();
                        dy = e.getRawY();
                        sx = dx;
                        sy = dy;
                        x0 = lp.x;
                        y0 = lp.y;
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (Math.abs(e.getRawX() - sx) > dp(8) || Math.abs(e.getRawY() - sy) > dp(8)) moved = true;
                        if (moved) {
                            // gravity END: الزيادة في x بتتحرك ناحية اليمين فبنعكس الاتجاه
                            lp.x = x0 - (int) (e.getRawX() - dx);
                            lp.y = y0 + (int) (e.getRawY() - dy);
                            try { if (wm != null && view.getParent() != null) wm.updateViewLayout(view, lp); } catch (Throwable ignored) {}
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved && onTap != null) onTap.run();
                        return true;
                }
                return false;
            }
        });
    }

    private void showOverlay() {
        if (handleView != null) return;
        if (!Settings.canDrawOverlays(this)) return;
        try {
            wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            int type = Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;

            // المقبض الصغير: FPS | الحرارة | البنج
            LinearLayout h = new LinearLayout(this);
            h.setOrientation(LinearLayout.HORIZONTAL);
            h.setGravity(Gravity.CENTER_VERTICAL);
            h.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            h.setBackground(roundBg(0xF00A1122, 24, 0x9934D399));
            h.setPadding(dp(10), dp(7), dp(10), dp(7));
            hFps = chip("FPS --", 0xFF38BDF8);
            hTemp = chip("--°C", 0xFFFBBF24);
            hPing = chip("-- ms", 0xFF34D399);
            TextView menu = chip("☰", 0xFFFFFFFF);
            menu.setPadding(dp(10), dp(2), dp(10), dp(2));
            menu.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { openPanel(); }
            });
            h.addView(hFps);
            h.addView(sep());
            h.addView(hTemp);
            h.addView(sep());
            h.addView(hPing);
            h.addView(sep());
            h.addView(menu);

            handleLp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    type, flags, PixelFormat.TRANSLUCENT);
            handleLp.gravity = Gravity.TOP | Gravity.END;
            handleLp.x = dp(6);
            handleLp.y = dp(120);
            attachDrag(h, handleLp, new Runnable() {
                public void run() { openPanel(); }
            });
            handleView = h;
            wm.addView(handleView, handleLp);

            // القائمة الجانبية
            panelView = buildPanel(type, flags);
        } catch (Throwable t) {
            handleView = null;
            panelView = null;
        }
    }

    private LinearLayout buildPanel(int type, int flags) {
        int wc = ViewGroup.LayoutParams.WRAP_CONTENT;
        int sw = ViewGroup.LayoutParams.MATCH_PARENT;

        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        p.setBackground(roundBg(0xF2070C1A, 20, 0x8038BDF8));
        p.setPadding(dp(14), dp(12), dp(14), dp(14));

        // Header: title (drag) + minimize
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("ALSHER BOOSTER");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(13);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(0.08f);
        head.addView(title, new LinearLayout.LayoutParams(0, wc, 1f));
        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(0xFF94A3B8);
        close.setTextSize(15);
        close.setTypeface(Typeface.DEFAULT_BOLD);
        close.setPadding(dp(8), dp(2), dp(8), dp(2));
        close.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { closePanel(); }
        });
        head.addView(close, new LinearLayout.LayoutParams(wc, wc));
        p.addView(head, new LinearLayout.LayoutParams(sw, wc));

        // FPS big
        pFps = new TextView(this);
        pFps.setText("--");
        pFps.setTextColor(0xFF38BDF8);
        pFps.setTextSize(30);
        pFps.setTypeface(Typeface.DEFAULT_BOLD);
        pFps.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(sw, wc);
        fLp.topMargin = dp(4);
        p.addView(pFps, fLp);
        TextView fpsLabel = new TextView(this);
        fpsLabel.setText("FPS");
        fpsLabel.setTextColor(0xFF7C8FAE);
        fpsLabel.setTextSize(11.5f);
        fpsLabel.setGravity(Gravity.CENTER);
        p.addView(fpsLabel, new LinearLayout.LayoutParams(sw, wc));
        pStatus = new TextView(this);
        pStatus.setText("");
        pStatus.setTextColor(0xFF64748B);
        pStatus.setTextSize(10.5f);
        pStatus.setGravity(Gravity.CENTER);
        pStatus.setPadding(dp(2), dp(2), dp(2), dp(2));
        p.addView(pStatus, new LinearLayout.LayoutParams(sw, wc));

        pTemp = addRow(p, "الحرارة", "--");
        pPing = addRow(p, "البنج", "--");
        pRam = addRow(p, "الرامات", "--");
        pStore = addRow(p, "المساحة", "--");
        pBlocked = addRow(p, "ممنوع من النت", "--");

        TextView stop = new TextView(this);
        stop.setText("إيقاف التحسين");
        stop.setTextColor(0xFFFFFFFF);
        stop.setTextSize(13.5f);
        stop.setTypeface(Typeface.DEFAULT_BOLD);
        stop.setGravity(Gravity.CENTER);
        stop.setBackground(grad(0xFFDC2626, 0xFF9F1239, 12));
        stop.setPadding(dp(10), dp(9), dp(10), dp(9));
        stop.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { shutdown(); }
        });
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(sw, wc);
        sLp.topMargin = dp(10);
        p.addView(stop, sLp);

        panelLp = new WindowManager.LayoutParams(
                dp(215), WindowManager.LayoutParams.WRAP_CONTENT,
                type, flags, PixelFormat.TRANSLUCENT);
        panelLp.gravity = Gravity.TOP | Gravity.END;
        panelLp.x = dp(6);
        panelLp.y = dp(120);
        attachDrag(title, panelLp, null);
        attachDrag(fpsLabel, panelLp, null);
        return p;
    }

    private TextView addRow(LinearLayout parent, String name, String value) {
        int wc = ViewGroup.LayoutParams.WRAP_CONTENT;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = new TextView(this);
        n.setText(name);
        n.setTextColor(0xFF94A3B8);
        n.setTextSize(12.5f);
        row.addView(n, new LinearLayout.LayoutParams(0, wc, 1f));
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(0xFFE5F0FF);
        v.setTextSize(13f);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(v, new LinearLayout.LayoutParams(wc, wc));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, wc);
        lp.topMargin = dp(8);
        parent.addView(row, lp);
        return v;
    }

    private void openPanel() {
        if (wm == null || panelView == null) return;
        try {
            if (panelView.getParent() == null) wm.addView(panelView, panelLp);
            if (handleView != null && handleView.getParent() != null) wm.removeView(handleView);
        } catch (Throwable ignored) {}
    }

    private void closePanel() {
        if (wm == null) return;
        try {
            if (panelView != null && panelView.getParent() != null) wm.removeView(panelView);
        } catch (Throwable ignored) {}
        try {
            if (handleView != null && handleView.getParent() == null) wm.addView(handleView, handleLp);
        } catch (Throwable ignored) {}
    }

    private void hideOverlay() {
        try {
            if (wm != null) {
                if (handleView != null && handleView.getParent() != null) wm.removeView(handleView);
                if (panelView != null && panelView.getParent() != null) wm.removeView(panelView);
            }
        } catch (Throwable ignored) {}
        handleView = null;
        panelView = null;
        hFps = hTemp = hPing = null;
        pFps = pTemp = pPing = pRam = pStore = pBlocked = pStatus = null;
    }

    private int fpsColor(int fps) {
        if (fps <= 0) return 0xFF38BDF8;
        return fps >= 50 ? 0xFF34D399 : (fps >= 30 ? 0xFFFBBF24 : 0xFFF87171);
    }

    private int tempColor(int temp) {
        if (temp <= 0) return 0xFFFBBF24;
        return temp >= 43 ? 0xFFF87171 : (temp >= 39 ? 0xFFFBBF24 : 0xFF34D399);
    }

    private int pingColor(int ping) {
        if (ping <= 0) return 0xFF34D399;
        return ping >= 120 ? 0xFFF87171 : (ping >= 60 ? 0xFFFBBF24 : 0xFF34D399);
    }

    private void updateBar(final int fps, final int temp, final int ping,
                           final float[] mem, final float[] st, final int blocked) {
        if (hFps != null) {
            hFps.setText(fps > 0 ? ("FPS " + fps) : "FPS --");
            hFps.setTextColor(fpsColor(fps));
        }
        if (hTemp != null) {
            hTemp.setText(temp > 0 ? (temp + "°C") : "--°C");
            hTemp.setTextColor(tempColor(temp));
        }
        if (hPing != null) {
            hPing.setText(ping > 0 ? (ping + " ms") : "-- ms");
            hPing.setTextColor(pingColor(ping));
        }
        if (pFps != null) {
            pFps.setText(fps > 0 ? String.valueOf(fps) : "--");
            pFps.setTextColor(fpsColor(fps));
        }
        if (pTemp != null) {
            pTemp.setText(temp > 0 ? (temp + "°C") : "--");
            pTemp.setTextColor(tempColor(temp));
        }
        if (pPing != null) {
            pPing.setText(ping > 0 ? (ping + " ms") : "--");
            pPing.setTextColor(pingColor(ping));
        }
        if (pRam != null) {
            pRam.setText(mem[0] > 0
                    ? Math.round(mem[0] * 100) + "% • " + String.format(Locale.US, "%.1f / %.0f جيجا", mem[1], mem[2])
                    : "--");
        }
        if (pStore != null) {
            pStore.setText(st[0] > 0
                    ? Math.round(st[0] * 100) + "% • " + String.format(Locale.US, "%.1f / %.0f جيجا", st[1], st[2])
                    : "--");
        }
        if (pBlocked != null) {
            pBlocked.setText(blocked > 0 ? (blocked + " تطبيق") : "مفيش");
        }
        if (pStatus != null) {
            pStatus.setText(fpsStatus);
        }
    }

    // ---------------- metrics ----------------

    private void startMetrics() {
        if (metricRun) return;
        metricRun = true;
        metricThread = new Thread(new Runnable() {
            public void run() {
                while (metricRun) {
                    long t0 = System.currentTimeMillis();
                    int p = Ping.measure(GuardService.this);
                    int temp = temperature();
                    int fps = readFps();
                    float[] mem = memInfo();
                    float[] st = storeInfo();
                    int blocked = blockedCount();
                    lastPing = p;
                    lastTemp = temp;
                    lastFps = fps;
                    if (handleView != null || panelView != null) {
                        ui.post(new Runnable() {
                            public void run() { updateBar(lastFps, lastTemp, lastPing, mem, st, blocked); }
                        });
                    }
                    long spent = System.currentTimeMillis() - t0;
                    long wait = Math.max(200, 1000 - spent);
                    try { Thread.sleep(wait); } catch (InterruptedException e) { break; }
                }
            }
        });
        metricThread.setDaemon(true);
        metricThread.start();
    }

    private float[] memInfo() {
        try {
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            long total = mi.totalMem;
            long used = total - mi.availMem;
            if (total <= 0) return new float[]{0f, 0f, 0f};
            return new float[]{(float) used / total, used / 1073741824f, total / 1073741824f};
        } catch (Throwable t) {
            return new float[]{0f, 0f, 0f};
        }
    }

    private float[] storeInfo() {
        try {
            StatFs sf = new StatFs(Environment.getDataDirectory().getPath());
            long total = sf.getTotalBytes();
            long avail = sf.getAvailableBytes();
            long used = total - avail;
            if (total <= 0) return new float[]{0f, 0f, 0f};
            return new float[]{(float) used / total, used / 1073741824f, total / 1073741824f};
        } catch (Throwable t) {
            return new float[]{0f, 0f, 0f};
        }
    }

    private int blockedCount() {
        try {
            return getSharedPreferences(PREFS, MODE_PRIVATE)
                    .getStringSet(KEY_BLOCKED, new HashSet<String>()).size();
        } catch (Throwable t) {
            return 0;
        }
    }

    private int temperature() {
        int temp = -1;
        try {
            Intent i = registerReceiver(null, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (i != null) {
                int t = i.getIntExtra("temperature", Integer.MIN_VALUE);
                if (t != Integer.MIN_VALUE && t > 0) temp = t / 10;
            }
        } catch (Throwable ignored) {}
        try {
            File dir = new File("/sys/class/thermal");
            String[] names = dir.list();
            if (names != null) {
                for (String n : names) {
                    if (!n.startsWith("thermal_zone")) continue;
                    int v = readThermal(new File(dir, n + "/temp"));
                    if (v >= 15 && v <= 110 && v > temp) temp = v;
                }
            }
        } catch (Throwable ignored) {}
        return temp;
    }

    private int readThermal(File f) {
        BufferedReader br = null;
        try {
            if (!f.exists() || !f.canRead()) return -1;
            br = new BufferedReader(new FileReader(f));
            String line = br.readLine();
            if (line == null) return -1;
            line = line.trim();
            if (line.isEmpty()) return -1;
            long v = Long.parseLong(line);
            if (v > 1000) v = v / 1000;
            return (int) v;
        } catch (Throwable t) {
            return -1;
        } finally {
            if (br != null) try { br.close(); } catch (Throwable ignored) {}
        }
    }

    private static String shQuote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private static String parsePkg(String out) {
        if (out == null) return null;
        String[] tok = out.split("\\s+");
        for (String t : tok) {
            int i = t.indexOf('/');
            if (i <= 0) continue;
            String p = t.substring(0, i).trim();
            if (p.matches("[A-Za-z0-9_.]+")) return p;
        }
        return null;
    }

    /** يجيب اسم الحزمة للتطبيق اللي في المقدمة دلوقتي (أي تطبيق مش ببجي بس). */
    private String foregroundPkg() {
        try {
            String out = Shell.exec("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp' | head -4", 4000);
            String p = parsePkg(out);
            if (p == null) {
                out = Shell.exec("dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' | head -4", 4000);
                p = parsePkg(out);
            }
            return p;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String shortPkg(String pkg) {
        if (pkg == null) return "";
        String[] parts = pkg.split("\\.");
        return parts.length > 0 ? parts[parts.length - 1] : pkg;
    }

    private int readFps() {
        if (!Shell.available()) {
            fpsStatus = "FPS محتاج روت أو شيزوكو شغال" + (Shell.lastError.isEmpty() ? "" : " (" + Shell.lastError + ")");
            return -1;
        }
        try {
            String fg = foregroundPkg();
            if (fg != null && !fg.equals(getPackageName())) fgPkg = fg;
            fg = fgPkg;
            if (fg == null || fg.equals(getPackageName())) { fpsStatus = "افتح أي تطبيق يظهر الفريم"; return -1; }
            int v = readFpsTimeStats(fg);
            if (v == -2) v = readFpsLatency(fg);
            return v >= 0 ? v : -1;
        } catch (Throwable t) {
            fpsStatus = "خطأ في قياس الفريمات";
            return -1;
        }
    }

    private static class LayerStat {
        String name;
        long frames = 0;
        double avgWeighted = 0;
        long avgWeight = 0;
        double avg() { return avgWeight > 0 ? avgWeighted / avgWeight : -1; }
    }

    private static long parseLongSafe(String s) {
        try { return Long.parseLong(s.trim()); } catch (Throwable t) { return -1; }
    }

    private static double parseDoubleSafe(String s) {
        try { return Double.parseDouble(s.trim()); } catch (Throwable t) { return -1; }
    }

    private static boolean isSystemLayer(String n) {
        if (n == null) return true;
        String l = n.toLowerCase(Locale.US);
        return l.startsWith("background") || l.contains("statusbar") || l.contains("status bar")
                || l.contains("navigationbar") || l.contains("navbar") || l.contains("toast")
                || l.contains("wallpaper") || l.contains("inputmethod") || l.contains("launcher")
                || l.contains("systemui") || l.contains("notification") || l.contains("dim layer");
    }

    private Map<String, LayerStat> parseTimeStats(String out) {
        Map<String, LayerStat> map = new LinkedHashMap<String, LayerStat>();
        LayerStat cur = null;
        for (String raw : out.split("\n")) {
            String line = raw.trim();
            if (line.startsWith("layerName")) {
                int eq = line.indexOf('=');
                if (eq < 0) { cur = null; continue; }
                String name = line.substring(eq + 1).trim();
                cur = map.get(name);
                if (cur == null) {
                    cur = new LayerStat();
                    cur.name = name;
                    map.put(name, cur);
                }
            } else if (cur != null) {
                if (line.startsWith("totalFrames")) {
                    int eq = line.indexOf('=');
                    if (eq > 0) {
                        long f = parseLongSafe(line.substring(eq + 1));
                        if (f > 0) cur.frames += f;
                    }
                } else if (line.startsWith("averageFPS")) {
                    int eq = line.indexOf('=');
                    if (eq > 0) {
                        double a = parseDoubleSafe(line.substring(eq + 1));
                        if (a > 0) {
                            cur.avgWeighted += a * Math.max(1, cur.frames);
                            cur.avgWeight += Math.max(1, cur.frames);
                        }
                    }
                }
            }
        }
        return map;
    }

    /**
     * الطريقة الأساسية: SurfaceFlinger TimeStats. شغالة على أندرويد 12 وفوق عن طريق شل/شيزوكو
     * (dumpsys SurfaceFlinger --timestats). بترجع -2 لو الطريقة نفسها مش مدعومة عندنا.
     */
    private int readFpsTimeStats(String fg) {
        if (!tsEnabledTried) {
            tsEnabledTried = true;
            String en = Shell.exec("dumpsys SurfaceFlinger --timestats -enable -clear -maxlayers 64", 5000);
            tsEnabled = en != null;
        }
        String out = Shell.exec("dumpsys SurfaceFlinger --timestats -dump -maxlayers 64; dumpsys SurfaceFlinger --timestats -clear -enable -maxlayers 64", 6000);
        if (out == null || out.trim().isEmpty()) {
            fpsStatus = "شيزوكو مقدرش يشغل أمر الفريمات" + (Shell.lastError.isEmpty() ? "" : " (" + Shell.lastError + ")");
            return -2;
        }
        Map<String, LayerStat> all = parseTimeStats(out);
        if (all.isEmpty()) {
            // بعض الأجهزة القديمة مش بتدعم timestats — نجرب الطريقة القديمة
            return -2;
        }
        LayerStat best = null;
        int bestScore = Integer.MIN_VALUE;
        for (LayerStat s : all.values()) {
            if (s.name == null || isSystemLayer(s.name)) continue;
            if (s.name.contains(getPackageName())) continue;
            if (!s.name.contains(fg)) continue;
            int score = 0;
            if (s.name.contains("SurfaceView")) score += 2;
            if (s.name.contains("BLAST")) score += 1;
            if (best == null || score > bestScore
                    || (score == bestScore && s.frames > best.frames)) {
                best = s;
                bestScore = score;
            }
        }
        if (best == null) {
            // أحيانًا اسم الطبقة مش بيحتوي على اسم الحزمة (مثل بعض الألعاب)
            for (LayerStat s : all.values()) {
                if (s.name == null || isSystemLayer(s.name)) continue;
                if (s.name.contains(getPackageName())) continue;
                if (!s.name.contains("SurfaceView") && !s.name.contains("BLAST")) continue;
                if (best == null || s.frames > best.frames) best = s;
            }
        }
        if (best == null) {
            fpsStatus = "مفيش طبقة فريمات لـ " + shortPkg(fg);
            return -1;
        }
        double avg = best.avg();
        if (avg <= 0 && best.frames > 0) {
            // لو فيه فريمات بس المتوسط مش موجود، نجرب الطريقة القديمة
            return -2;
        }
        if (avg <= 0 && best.frames == 0) {
            fpsStatus = shortPkg(fg) + " • مفيش فريمات جديدة";
            return -1;
        }
        int v = (int) Math.round(avg);
        if (v > 240) v = 240;
        if (v < 0) v = 0;
        fpsStatus = shortPkg(fg) + " • " + v + " FPS (timestats)";
        return v > 0 ? v : -1;
    }

    /** احتياطي للأجهزة القديمة: SurfaceFlinger --latency. */
    private int readFpsLatency(String fg) {
        try {
            if (fpsLayer == null || !fg.equals(fpsLayerPkg)) {
                String list = Shell.exec("dumpsys SurfaceFlinger --list", 4000);
                if (list == null) { fpsStatus = "تعذر قراءة قائمة الطبقات"; return -1; }
                String best = null;
                int bestScore = Integer.MIN_VALUE;
                for (String line : list.split("\n")) {
                    String l = line.trim();
                    if (l.isEmpty() || !l.contains(fg)) continue;
                    int score = 0;
                    if (l.contains("SurfaceView")) score += 2;
                    else if (l.contains("BLAST")) score += 1;
                    if (l.contains("Background") || l.contains("NavigationBar") || l.contains("StatusBar")) score -= 3;
                    if (score >= bestScore) {
                        bestScore = score;
                        best = l;
                    }
                }
                if (best == null) { fpsStatus = "لا توجد طبقة عرض لـ " + shortPkg(fg); return -1; }
                fpsLayer = best;
                fpsLayerPkg = fg;
                fpsFail = 0;
            }
            String out = Shell.exec("dumpsys SurfaceFlinger --latency " + shQuote(fpsLayer), 4000);
            if (out == null) { fpsStatus = "تعذر قراءة الفريمات"; return -1; }
            String[] lines = out.split("\n");
            if (lines.length < 5) {
                fpsLayer = null;
                fpsStatus = "الطبقة مش بتدي فريمات";
                return -1;
            }
            long now = System.nanoTime();
            long lo = now - 1000000000L;
            int count = 0;
            for (int i = 1; i < lines.length; i++) {
                String[] p = lines[i].trim().split("\\s+");
                if (p.length != 3) continue;
                try {
                    long t = Long.parseLong(p[1]);
                    if (t <= 0 || t == Long.MAX_VALUE) continue;
                    if (t >= lo && t <= now + 50000000L) count++;
                } catch (Throwable ignored) {}
            }
            if (count <= 0) {
                fpsFail++;
                if (fpsFail >= 3) {
                    fpsLayer = null;
                    fpsFail = 0;
                }
                return -1;
            }
            fpsFail = 0;
            int v = Math.min(count, 144);
            fpsStatus = shortPkg(fg) + " • " + v + " FPS (latency)";
            return v;
        } catch (Throwable t) {
            return -1;
        }
    }

    // ---------------- lifecycle ----------------

    private Notification buildNotif() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                NotificationChannel ch = new NotificationChannel(CH, "ALsher Booster", NotificationManager.IMPORTANCE_LOW);
                if (nm != null) nm.createNotificationChannel(ch);
            }
        } catch (Throwable ignored) {}
        Intent stop = new Intent(this, GuardService.class).setAction(ACTION_STOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getService(this, 1, stop, flags);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH)
                : new Notification.Builder(this);
        b.setContentTitle("ALsher Booster شغال")
                .setContentText("القائمة الجانبية فيها البنج و FPS فوق أي تطبيق — اضغط إيقاف لإنهاء المنع")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setOngoing(true)
                .addAction(0, "إيقاف", pi);
        return b.build();
    }

    private void shutdown() {
        metricRun = false;
        Thread m = metricThread;
        metricThread = null;
        if (m != null) try { m.interrupt(); } catch (Throwable ignored) {}
        stopVpn();
        hideOverlay();
        running = false;
        try { stopForeground(true); } catch (Throwable ignored) {}
        stopSelf();
    }

    @Override
    public void onDestroy() {
        metricRun = false;
        stopVpn();
        hideOverlay();
        running = false;
        super.onDestroy();
    }

    @Override
    public void onRevoke() {
        // المستخدم قفل الـ VPN من إعدادات النظام
        stopVpn();
        super.onRevoke();
    }
}

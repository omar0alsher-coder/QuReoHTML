package com.alsher.booster;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.BufferedReader;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * خدمة واحدة بتعمل:
 * 1) VPN محلي يمنع التطبيقات المختارة من الإنترنت (كل باكت بيتشال).
 * 2) شريط عائم فوق اللعبة فيه FPS والحرارة والبنج (قيم حقيقية من الجهاز).
 */
public class GuardService extends VpnService {

    public static final String ACTION_START = "com.alsher.booster.START";
    public static final String ACTION_STOP = "com.alsher.booster.STOP";
    public static final String EXTRA_BLOCKED = "blocked";
    public static final String EXTRA_OVERLAY = "overlay";

    private static final String CH = "boost";
    private static final int NOTIF_ID = 7;
    private static final String GAME_PKG = "com.tencent.ig";

    public static volatile boolean running = false;
    public static volatile boolean vpnActive = false;

    private ParcelFileDescriptor tun;
    private Thread tunThread;
    private Thread metricThread;
    private volatile boolean metricRun = false;
    private WindowManager wm;
    private View bar;
    private TextView tvFps, tvTemp, tvPing;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private String fpsLayer;
    private int fpsFail = 0;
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
            String self = getPackageName();
            for (ApplicationInfo ai : getPackageManager().getInstalledApplications(0)) {
                String pkg = ai.packageName;
                if (pkg.equals(self)) continue; // التطبيق نفسه يستخدم شبكة غير الـ VPN للقياس
                if (blk.contains(pkg)) continue; // ده هيمشي جوه الـ VPN ونقطّعه
                if (isGame(pkg)) continue; // اللعبة مسموحة دائمًا
                try { b.addDisallowedApplication(pkg); } catch (Throwable ignored) {}
            }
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

    // ---------------- overlay ----------------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private TextView chip(String text, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(color);
        t.setTextSize(14);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setPadding(dp(8), dp(2), dp(8), dp(2));
        return t;
    }

    private void showOverlay() {
        if (bar != null) return;
        if (!Settings.canDrawOverlays(this)) return;
        try {
            wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            LinearLayout ll = new LinearLayout(this);
            ll.setOrientation(LinearLayout.HORIZONTAL);
            ll.setGravity(Gravity.CENTER_VERTICAL);
            ll.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xE60A1122);
            bg.setCornerRadius(dp(24));
            bg.setStroke(dp(1), 0x6634D399);
            ll.setBackground(bg);
            ll.setPadding(dp(14), dp(8), dp(14), dp(8));
            tvFps = chip("FPS --", 0xFF38BDF8);
            tvTemp = chip("--°C", 0xFFFBBF24);
            tvPing = chip("-- ms", 0xFF34D399);
            ll.addView(tvFps);
            ll.addView(sep());
            ll.addView(tvTemp);
            ll.addView(sep());
            ll.addView(tvPing);

            int type = Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.x = dp(12);
            lp.y = dp(96);
            ll.setOnTouchListener(new View.OnTouchListener() {
                float dx, dy;
                int x0, y0;
                public boolean onTouch(View v, MotionEvent e) {
                    switch (e.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            dx = e.getRawX();
                            dy = e.getRawY();
                            x0 = lp.x;
                            y0 = lp.y;
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            lp.x = x0 + (int) (e.getRawX() - dx);
                            lp.y = y0 + (int) (e.getRawY() - dy);
                            try { if (wm != null && bar != null) wm.updateViewLayout(bar, lp); } catch (Throwable ignored) {}
                            return true;
                        default:
                            return true;
                    }
                }
            });
            bar = ll;
            wm.addView(bar, lp);
        } catch (Throwable t) {
            bar = null;
        }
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

    private void hideOverlay() {
        final View b = bar;
        bar = null;
        tvFps = tvTemp = tvPing = null;
        if (b != null) {
            try { if (wm != null) wm.removeView(b); } catch (Throwable ignored) {}
        }
    }

    private void updateBar(final int fps, final int temp, final int ping) {
        if (bar == null) return;
        if (tvFps != null) {
            tvFps.setText(fps > 0 ? ("FPS " + fps) : "FPS --");
            int c = 0xFF38BDF8;
            if (fps > 0) c = fps >= 50 ? 0xFF34D399 : (fps >= 30 ? 0xFFFBBF24 : 0xFFF87171);
            tvFps.setTextColor(c);
        }
        if (tvTemp != null) {
            tvTemp.setText(temp > 0 ? (temp + "°C") : "--°C");
            int c = 0xFFFBBF24;
            if (temp > 0) c = temp >= 43 ? 0xFFF87171 : (temp >= 39 ? 0xFFFBBF24 : 0xFF34D399);
            tvTemp.setTextColor(c);
        }
        if (tvPing != null) {
            tvPing.setText(ping > 0 ? (ping + " ms") : "-- ms");
            int c = 0xFF34D399;
            if (ping > 0) c = ping >= 120 ? 0xFFF87171 : (ping >= 60 ? 0xFFFBBF24 : 0xFF34D399);
            tvPing.setTextColor(c);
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
                    lastPing = p;
                    lastTemp = temp;
                    lastFps = fps;
                    if (bar != null) {
                        ui.post(new Runnable() {
                            public void run() { updateBar(lastFps, lastTemp, lastPing); }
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

    private int readFps() {
        if (!Shell.available()) return -1;
        try {
            if (fpsLayer == null) {
                String list = Shell.exec("dumpsys SurfaceFlinger --list", 1800);
                if (list == null) return -1;
                String best = null;
                for (String line : list.split("\n")) {
                    if (!line.contains(GAME_PKG)) continue;
                    String l = line.trim();
                    if (l.isEmpty()) continue;
                    if (best == null) best = l;
                    if (l.contains("SurfaceView")) best = l;
                    else if (l.contains("BLAST") && !best.contains("SurfaceView")) best = l;
                }
                if (best == null) return -1;
                fpsLayer = best;
            }
            String out = Shell.exec("dumpsys SurfaceFlinger --latency " + shQuote(fpsLayer), 1800);
            if (out == null) return -1;
            String[] lines = out.split("\n");
            if (lines.length < 5) {
                fpsLayer = null;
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
            return Math.min(count, 144);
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
                .setContentText("شريط البنج و FPS فوق اللعبة — اضغط إيقاف لإنهاء المنع")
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

    private String unused() {
        return String.format(Locale.US, "%d %d %d %d", Color.BLACK, 0, 0, 0);
    }
}

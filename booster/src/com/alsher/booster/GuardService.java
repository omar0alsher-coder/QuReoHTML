package com.alsher.booster;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * خدمة واحدة بتعمل:
 * 1) VPN محلي يمنع التطبيقات المختارة من الإنترنت (كل باكت بيتشال).
 * 2) شريط جانبي + لوحة تحكم فوق أي تطبيق فيها FPS والحرارة و CPU و GPU
 *    وأزرار تنظيف الذاكرة ولقطة شاشة وتسجيل شاشة والسطوع وفتح التطبيقات في إطار منبثق.
 */
public class GuardService extends VpnService {

    public static final String ACTION_START = "com.alsher.booster.START";
    public static final String ACTION_STOP = "com.alsher.booster.STOP";
    public static final String ACTION_PANEL = "com.alsher.booster.PANEL";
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
    private Thread fpsThread;
    private volatile boolean metricRun = false;

    private OverlayPanel overlay;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private volatile String fpsStatus = "جاري الفحص...";
    private String fpsLayer;
    private String fpsLayerPkg;
    private volatile String fgPkg;
    private int fpsFail = 0;
    private boolean tsEnabled = false;
    private boolean tsEnabledTried = false;

    private volatile int lastFps = -1, lastTemp = -1, lastPing = -1;
    private volatile int cpuPct = -1, gpuPct = -1;
    private final Set<String> badLayers = new HashSet<String>();
    private long lastCpuTotal = -1, lastCpuIdle = -1;
    private volatile boolean recording = false;

    @Override
    public IBinder onBind(Intent intent) {
        return super.onBind(intent);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        String action = intent.getAction();
        if (ACTION_STOP.equals(action)) {
            shutdown();
            return START_NOT_STICKY;
        }
        running = true;
        try { startForeground(NOTIF_ID, buildNotif()); } catch (Throwable ignored) {}
        if (ACTION_PANEL.equals(action)) {
            showOverlay();
            startMetrics();
            if (overlay != null) overlay.open();
            return START_STICKY;
        }
        String[] blocked = intent.getStringArrayExtra(EXTRA_BLOCKED);
        boolean overlayWanted = intent.getBooleanExtra(EXTRA_OVERLAY, true);
        if (overlayWanted) showOverlay(); else hideOverlay();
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

    public static boolean isGame(String pkg) {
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

    // ---------------- overlay (side bar + panel) ----------------

    private void toastUi(final String s) {
        ui.post(new Runnable() {
            public void run() {
                try { Toast.makeText(getApplicationContext(), s, Toast.LENGTH_SHORT).show(); } catch (Throwable ignored) {}
            }
        });
    }

    private void showOverlay() {
        if (overlay != null) return;
        if (!Settings.canDrawOverlays(this)) return;
        try {
            overlay = new OverlayPanel(this, new OverlayPanel.Callback() {
                public void onClean() { doClean(); }
                public void onScreenshot() { doScreenshot(); }
                public void onRecord(boolean start) { doRecord(start); }
                public void onBrightness(int value) { doBrightness(value); }
                public void onLaunchApp(String pkg) { launchPopup(pkg); }
                public void onPickBlocked() {
                    if (overlay != null) overlay.close();
                    try {
                        Intent i = new Intent(GuardService.this, AppPickerActivity.class);
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(i);
                    } catch (Throwable ignored) {}
                }
                public void onStop() { shutdown(); }
            });
            overlay.show();
        } catch (Throwable t) {
            overlay = null;
        }
    }

    private void hideOverlay() {
        if (overlay != null) {
            try { overlay.hide(); } catch (Throwable ignored) {}
            overlay = null;
        }
    }

    // ---------------- actions ----------------

    private void doClean() {
        new Thread(new Runnable() {
            public void run() {
                String out = Shell.available() ? Shell.exec("am kill-all", 3500) : null;
                boolean ok = false;
                if (out != null) {
                    String low = out.toLowerCase(Locale.US);
                    ok = !low.contains("exception") && !low.contains("error") && !low.contains("denied");
                }
                int n = 0;
                try {
                    ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
                    List<ApplicationInfo> apps = getPackageManager().getInstalledApplications(0);
                    for (ApplicationInfo ai : apps) {
                        if (ai == null || ai.packageName == null) continue;
                        if (ai.packageName.equals(getPackageName()) || isGame(ai.packageName)) continue;
                        try { am.killBackgroundProcesses(ai.packageName); n++; } catch (Throwable ignored) {}
                    }
                } catch (Throwable ignored) {}
                toastUi(ok ? "تم تنظيف الذاكرة" : "تم تفريغ الذاكرة (" + n + " تطبيق)");
            }
        }).start();
    }

    private void doScreenshot() {
        new Thread(new Runnable() {
            public void run() {
                if (!Shell.available()) { toastUi("لقطة الشاشة محتاجة روت أو شيزوكو"); return; }
                String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
                String path = "/sdcard/Pictures/ALsher_" + ts + ".png";
                String out = Shell.exec("mkdir -p /sdcard/Pictures; screencap -p " + path + "; ls -l " + path, 6000);
                boolean ok = out != null && out.contains(".png");
                if (ok) {
                    try {
                        sendBroadcast(new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE,
                                android.net.Uri.fromFile(new File(path))));
                    } catch (Throwable ignored) {}
                    toastUi("تم أخذ لقطة شاشة — " + path);
                } else {
                    toastUi("تعذر أخذ لقطة الشاشة");
                }
            }
        }).start();
    }

    private void doRecord(final boolean start) {
        new Thread(new Runnable() {
            public void run() {
                if (!Shell.available()) { toastUi("تسجيل الشاشة محتاج روت أو شيزوكو"); return; }
                if (start) {
                    String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
                    String path = "/sdcard/Movies/ALsher_" + ts + ".mp4";
                    String out = Shell.exec("mkdir -p /sdcard/Movies; (screenrecord --time-limit 180 " + path
                            + " >/dev/null 2>&1 &); echo ok", 3000);
                    if (out != null && out.contains("ok")) {
                        toastUi("بدأ تسجيل الشاشة (180 ثانية كحد أقصى)");
                    } else {
                        recording = false;
                        if (overlay != null) overlay.setRecording(false);
                        toastUi("تعذر بدء تسجيل الشاشة");
                    }
                } else {
                    Shell.exec("pkill -INT screenrecord; echo ok", 2500);
                    toastUi("تم إيقاف التسجيل — الملف في /sdcard/Movies");
                }
            }
        }).start();
    }

    private void doBrightness(final int value) {
        new Thread(new Runnable() {
            public void run() {
                if (!Shell.available()) { toastUi("السطوع محتاج روت أو شيزوكو"); return; }
                int v = Math.max(0, Math.min(255, value));
                Shell.exec("settings put system screen_brightness_mode 0; settings put system screen_brightness " + v, 2500);
            }
        }).start();
    }

    /** يفتح التطبيق في إطار منبثق (وضع النوافذ الصغيرة freeform) عن طريق شيزوكو/روت. */
    private void launchPopup(final String pkg) {
        new Thread(new Runnable() {
            public void run() {
                try {
                    String comp = null;
                    Intent li = getPackageManager().getLaunchIntentForPackage(pkg);
                    if (li != null && li.getComponent() != null) {
                        comp = li.getComponent().getPackageName() + "/" + li.getComponent().getClassName();
                    }
                    if (comp == null) {
                        Intent main = getPackageManager().getLaunchIntentForPackage(pkg);
                        if (main == null) { toastUi("التطبيق مش متاح"); return; }
                        main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(main);
                        return;
                    }
                    boolean ok = false;
                    if (Shell.available()) {
                        String out = Shell.exec("settings put global enable_freeform_support 1; "
                                + "settings put global force_resizable_activities 1; "
                                + "am start --windowingMode 5 -a android.intent.action.MAIN "
                                + "-c android.intent.category.LAUNCHER -n " + comp, 5000);
                        if (out != null) {
                            String low = out.toLowerCase(Locale.US);
                            ok = !low.contains("error") && !low.contains("exception")
                                    && !low.contains("unknown option") && !low.contains("does not exist");
                        }
                    }
                    if (!ok) {
                        // احتياطي: نفتح التطبيق عادي لو الجهاز مش بيدعم النوافذ الصغيرة
                        try {
                            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
                            if (i != null) {
                                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                startActivity(i);
                            }
                        } catch (Throwable ignored) {}
                    }
                } catch (Throwable ignored) {}
            }
        }).start();
    }

    // ---------------- metrics ----------------

    private void startMetrics() {
        if (metricRun) return;
        metricRun = true;
        // خيط مستقل للـ CPU/GPU/الحرارة/البنج
        metricThread = new Thread(new Runnable() {
            public void run() {
                long lastPingAt = 0;
                while (metricRun) {
                    long t0 = System.currentTimeMillis();
                    if (t0 - lastPingAt > 3000) {
                        lastPing = Ping.measure(GuardService.this);
                        lastPingAt = t0;
                    }
                    lastTemp = temperature();
                    int[] cg = cpuGpu();
                    cpuPct = cg[0];
                    gpuPct = cg[1];
                    OverlayPanel op = overlay;
                    if (op != null) op.update(lastFps, lastTemp, cpuPct, gpuPct, fpsStatus);
                    long spent = System.currentTimeMillis() - t0;
                    long wait = Math.max(150, 1000 - spent);
                    try { Thread.sleep(wait); } catch (InterruptedException e) { break; }
                }
            }
        });
        metricThread.setDaemon(true);
        metricThread.start();
        // خيط مستقل للـ FPS عشان الأوامر التقيلة متعطلش تحديث الـ CPU/GPU
        fpsThread = new Thread(new Runnable() {
            public void run() {
                while (metricRun) {
                    long t0 = System.currentTimeMillis();
                    lastFps = readFps();
                    OverlayPanel op = overlay;
                    if (op != null) op.update(lastFps, lastTemp, cpuPct, gpuPct, fpsStatus);
                    long spent = System.currentTimeMillis() - t0;
                    long wait = Math.max(150, 1000 - spent);
                    try { Thread.sleep(wait); } catch (InterruptedException e) { break; }
                }
            }
        });
        fpsThread.setDaemon(true);
        fpsThread.start();
    }

    private static long firstNumber(String s) {
        if (s == null) return -1;
        int i = 0, n = s.length();
        while (i < n && !Character.isDigit(s.charAt(i))) i++;
        if (i >= n) return -1;
        long v = 0;
        while (i < n && Character.isDigit(s.charAt(i))) {
            v = v * 10 + (s.charAt(i) - '0');
            i++;
        }
        return v;
    }

    /** يفهم قيم الـ GPU من أشكال مختلفة: "45%" أو "123 456" أو "37". */
    private static int parseGpuLoad(String val) {
        if (val == null) return -1;
        String s = val.trim();
        if (s.isEmpty()) return -1;
        int pct = s.indexOf('%');
        if (pct > 0) {
            long v = firstNumber(s.substring(0, pct));
            if (v >= 0) return (int) Math.max(0, Math.min(100, v));
        }
        String[] p = s.split("\\s+");
        long a = firstNumber(p[0]);
        if (p.length >= 2) {
            long b = firstNumber(p[1]);
            if (a >= 0 && b > 0) {
                if (a <= 100 && b >= 1000) {
                    // gpubusy: busy total (أرقام كبيرة)
                    return (int) Math.max(0, Math.min(100, Math.round(100.0 * a / b)));
                }
                if (a > 100 && b > 0) {
                    return (int) Math.max(0, Math.min(100, Math.round(100.0 * a / b)));
                }
            }
        }
        if (a >= 0 && a <= 100) return (int) a;
        return -1;
    }

    /** نسبة استهلاك المعالج والـ GPU الحقيقية من الجهاز (عبر شيزوكو/روت). */
    private int[] cpuGpu() {
        int cpu = -1, gpu = -1;
        if (!Shell.available()) return new int[]{-1, -1};
        String cmd = "cat /proc/stat | head -1; echo @@G; "
                + "for f in /sys/class/kgsl/kgsl-3d0/gpubusy "
                + "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage "
                + "/sys/class/kgsl/kgsl-3d0/devfreq/gpu_load "
                + "/sys/class/kgsl/kgsl-3d0/utilization "
                + "/sys/kernel/gpu/gpu_busy /sys/kernel/gpu/gpu_busy_percentage "
                + "/sys/kernel/gpu/gpu_loading "
                + "/sys/kernel/ged/hal/gpu_utilization "
                + "/sys/kernel/debug/ged/hal/gpu_utilization "
                + "/sys/class/misc/mali0/device/utilisation "
                + "/sys/devices/platform/gpu.0/load "
                + "/sys/module/ged/parameters/gpu_loading; do "
                + "v=$(cat $f 2>/dev/null | tr '\\n' ' '); [ -n \"$v\" ] && echo \"L|$f|$v\"; done; echo @@F; "
                + "for f in /sys/class/kgsl/kgsl-3d0/gpuclk /sys/class/kgsl/kgsl-3d0/max_gpuclk "
                + "/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq /sys/class/kgsl/kgsl-3d0/devfreq/max_freq "
                + "/sys/class/devfreq/*gpu*/cur_freq /sys/class/devfreq/*gpu*/max_freq "
                + "/sys/kernel/gpu/gpu_freq /sys/kernel/gpu/gpu_max_clock "
                + "/sys/kernel/ged/hal/current_freq /sys/kernel/ged/hal/max_freq; do "
                + "v=$(cat $f 2>/dev/null | head -1); [ -n \"$v\" ] && echo \"F|$f|$v\"; done; echo @@E";
        String out = Shell.exec(cmd, 3500);
        if (out == null) return new int[]{-1, -1};
        int gIdx = out.indexOf("@@G");
        int fIdx = out.indexOf("@@F");
        String statPart = gIdx >= 0 ? out.substring(0, gIdx) : out;
        String loadPart = gIdx >= 0 ? out.substring(gIdx + 3, fIdx > gIdx ? fIdx : out.length()) : "";
        String freqPart = fIdx >= 0 ? out.substring(fIdx + 3) : "";
        for (String raw : statPart.split("\n")) {
            String line = raw.trim();
            if (!line.startsWith("cpu ")) continue;
            String[] p = line.split("\\s+");
            long total = 0, idle = 0;
            for (int i = 1; i < p.length && i <= 8; i++) {
                long v = parseLongSafe(p[i]);
                if (v < 0) v = 0;
                total += v;
                if (i == 4 || i == 5) idle += v;
            }
            if (lastCpuTotal > 0 && total > lastCpuTotal) {
                long dt = total - lastCpuTotal, di = idle - lastCpuIdle;
                if (dt > 0) cpu = (int) Math.max(0, Math.min(100, Math.round(100.0 * (dt - di) / dt)));
            }
            lastCpuTotal = total;
            lastCpuIdle = idle;
            break;
        }
        // 1) نسبة استخدام GPU مباشرة لو موجودة
        for (String raw : loadPart.split("\n")) {
            String line = raw.trim();
            if (!line.startsWith("L|")) continue;
            int a = line.indexOf('|'), b = line.indexOf('|', a + 1);
            if (a < 0 || b < 0) continue;
            int v = parseGpuLoad(line.substring(b + 1).trim());
            if (v >= 0) { gpu = v; break; }
        }
        // 2) احتياطي: نسبة تردد الـ GPU الحالي من الأقصى (بيتحرك مع اللعب فعليًا)
        if (gpu < 0) {
            Map<String, long[]> fam = new LinkedHashMap<String, long[]>();
            for (String raw : freqPart.split("\n")) {
                String line = raw.trim();
                if (!line.startsWith("F|")) continue;
                int a = line.indexOf('|'), b = line.indexOf('|', a + 1);
                if (a < 0 || b < 0) continue;
                String path = line.substring(a + 1, b);
                long v = firstNumber(line.substring(b + 1));
                if (v <= 0) continue;
                int sl = path.lastIndexOf('/');
                String dir = sl > 0 ? path.substring(0, sl) : path;
                long[] arr = fam.get(dir);
                if (arr == null) { arr = new long[]{-1, -1}; fam.put(dir, arr); }
                if (path.toLowerCase(Locale.US).contains("max")) {
                    if (arr[1] < 0) arr[1] = v;
                } else if (arr[0] < 0) {
                    arr[0] = v;
                }
            }
            for (long[] arr : fam.values()) {
                if (arr[0] > 0 && arr[1] > 0) {
                    gpu = (int) Math.max(0, Math.min(100, Math.round(100.0 * arr[0] / arr[1])));
                    break;
                }
            }
        }
        return new int[]{cpu, gpu};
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
            int v = readFpsTimeStats();
            if (v == -2) v = readFpsLatency();
            return v >= 0 ? v : -1;
        } catch (Throwable t) {
            fpsStatus = "خطأ في قياس الفريمات";
            return -1;
        }
    }

    /** يستخرج اسم الحزمة من اسم طبقة SurfaceFlinger لو موجود. */
    private static String pkgFromLayer(String name) {
        if (name == null) return null;
        int br = name.indexOf('[');
        String s = br >= 0 ? name.substring(br + 1) : name;
        int slash = s.indexOf('/');
        if (slash > 0) s = s.substring(0, slash);
        int sp = s.indexOf(' ');
        if (sp > 0) s = s.substring(0, sp);
        if (s.matches("[A-Za-z0-9_.]+")) return s;
        return null;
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
    private int readFpsTimeStats() {
        if (!tsEnabledTried) {
            tsEnabledTried = true;
            tsEnabled = Shell.exec("dumpsys SurfaceFlinger --timestats -enable", 6000) != null;
        }
        String out = Shell.exec("dumpsys SurfaceFlinger --timestats -dump -maxlayers 32; dumpsys SurfaceFlinger --timestats -clear -enable", 8000);
        if (out == null || out.trim().isEmpty()) {
            fpsStatus = "تعذر قراءة الفريمات" + (Shell.lastError.isEmpty() ? "" : " (" + Shell.lastError + ")");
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
            if (s.frames <= 0) continue;
            int score = 0;
            if (s.name.contains("SurfaceView")) score += 2;
            else if (s.name.contains("BLAST")) score += 1;
            if (best == null || score > bestScore || (score == bestScore && s.frames > best.frames)) {
                best = s;
                bestScore = score;
            }
        }
        if (best == null) {
            fpsStatus = "مفيش فريمات جديدة";
            return -1;
        }
        double avg = best.avg();
        if (avg <= 0) {
            // لو فيه فريمات بس المتوسط مش موجود، نجرب الطريقة القديمة
            return -2;
        }
        int v = (int) Math.round(avg);
        if (v > 240) v = 240;
        if (v <= 0) return -1;
        String pkg = pkgFromLayer(best.name);
        fpsStatus = (pkg != null ? shortPkg(pkg) : "الشاشة") + " • " + v + " FPS";
        return v;
    }

    private void markBadLayer() {
        if (fpsLayer != null) badLayers.add(fpsLayer);
        fpsLayer = null;
        fpsLayerPkg = null;
        fpsFail = 0;
    }

    /** احتياطي للأجهزة القديمة: SurfaceFlinger --latency. */
    private int readFpsLatency() {
        try {
            if (fpsLayer == null) {
                String list = Shell.exec("dumpsys SurfaceFlinger --list", 4000);
                if (list == null) { fpsStatus = "تعذر قراءة قائمة الطبقات"; return -1; }
                String best = null;
                int bestScore = Integer.MIN_VALUE;
                for (String line : list.split("\n")) {
                    String l = line.trim();
                    if (l.length() < 4) continue;
                    if (isSystemLayer(l)) continue;
                    if (l.contains(getPackageName())) continue;
                    if (badLayers.contains(l)) continue;
                    int score = 0;
                    if (l.contains("SurfaceView")) score += 2;
                    else if (l.contains("BLAST")) score += 1;
                    if (score > bestScore) { bestScore = score; best = l; }
                }
                if (best == null && !badLayers.isEmpty()) {
                    badLayers.clear();
                    return readFpsLatency();
                }
                if (best == null) { fpsStatus = "مفيش طبقة فريمات"; return -1; }
                fpsLayer = best;
                fpsLayerPkg = pkgFromLayer(best);
                fpsFail = 0;
            }
            String out = Shell.exec("dumpsys SurfaceFlinger --latency " + shQuote(fpsLayer), 4000);
            if (out == null) { fpsStatus = "تعذر قراءة الفريمات"; return -1; }
            String[] lines = out.split("\n");
            if (lines.length < 5) {
                markBadLayer();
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
                if (fpsFail >= 3) markBadLayer();
                return -1;
            }
            fpsFail = 0;
            int v = Math.min(count, 144);
            fpsStatus = (fpsLayerPkg != null ? shortPkg(fpsLayerPkg) : "الشاشة") + " • " + v + " FPS";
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
                .setContentText("اللوحة الجانبية فيها FPS والحرارة و CPU و GPU — اضغط إيقاف لإنهاء المنع")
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
        Thread f = fpsThread;
        fpsThread = null;
        if (f != null) try { f.interrupt(); } catch (Throwable ignored) {}
        recording = false;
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

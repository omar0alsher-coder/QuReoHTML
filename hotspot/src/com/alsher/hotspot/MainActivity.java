package com.alsher.hotspot;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private EditText etSpeed;
    private EditText etCap;
    private Spinner spSpeedUnit;
    private Spinner spCapUnit;
    private TextView tvStatus;

    private final Handler handler = new Handler(Looper.getMainLooper());

    // state
    private Boolean rootCache = null;
    private boolean rooted = false;
    private String iface = null;
    private boolean armed = false;
    private boolean limitApplied = false;
    private double limitKbps = 0;      // KB/s
    private boolean wantLimit = false;
    private long capBytes = 0;
    private long usedBytes = 0;
    private long totalLast = -1;
    private String hotState = "غير معروف";
    private String limitNote = "";
    private boolean cutDone = false;
    private boolean busy = false;

    private static final String TAG = "ALsherHotspot";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(Color.WHITE);
        int pad = dp(20);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("ALsher Hotspot");
        title.setTextSize(24);
        title.setTextColor(Color.parseColor("#111827"));
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(6));
        root.addView(title);

        TextView desc = new TextView(this);
        desc.setText("تحدد سرعة الإنترنت اللي تخرج من نقطة الاتصال بالكيلوبايت أو الميجابايت في الثانية، وتحدد حد للبيانات (مثلاً 1000 ميجا). لما توصل للحد التطبيق يقفل نقطة الاتصال.");
        desc.setTextSize(15);
        desc.setTextColor(Color.parseColor("#374151"));
        desc.setPadding(0, 0, 0, dp(14));
        root.addView(desc);

        // Speed row
        TextView lSpeed = label("السرعة القصوى:");
        root.addView(lSpeed);
        LinearLayout rowSpeed = new LinearLayout(this);
        rowSpeed.setOrientation(LinearLayout.HORIZONTAL);
        rowSpeed.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        etSpeed = input("200", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        rowSpeed.addView(etSpeed, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        spSpeedUnit = spinner(new String[]{"كيلوبايت/ث", "ميجابايت/ث"});
        rowSpeed.addView(spSpeedUnit, new LinearLayout.LayoutParams(dp(140), ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(rowSpeed);

        // Cap row
        TextView lCap = label("حد البيانات:");
        lCap.setPadding(0, dp(10), 0, 0);
        root.addView(lCap);
        LinearLayout rowCap = new LinearLayout(this);
        rowCap.setOrientation(LinearLayout.HORIZONTAL);
        rowCap.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        etCap = input("1000", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        rowCap.addView(etCap, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        spCapUnit = spinner(new String[]{"ميجابايت", "جيجابايت"});
        rowCap.addView(spCapUnit, new LinearLayout.LayoutParams(dp(140), ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(rowCap);

        // Buttons
        Button btnHot = button("تشغيل / إعدادات نقطة الاتصال");
        root.addView(btnHot, btnLp(14));

        Button btnApply = button("تطبيق الحدود وتشغيل المراقبة");
        root.addView(btnApply, btnLp(8));

        Button btnStop = button("إيقاف حد السرعة");
        root.addView(btnStop, btnLp(8));

        Button btnReset = button("تصفير العداد");
        root.addView(btnReset, btnLp(8));

        tvStatus = new TextView(this);
        tvStatus.setTextSize(15);
        tvStatus.setTextColor(Color.parseColor("#111827"));
        tvStatus.setBackgroundColor(Color.parseColor("#F3F4F6"));
        tvStatus.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(14);
        root.addView(tvStatus, stLp);

        TextView note = new TextView(this);
        note.setText("ملاحظة: تحديد السرعة وقفل نقطة الاتصال التلقائي يحتاج صلاحية روت (su). على الأجهزة بدون روت تقدر تفتح نقطة الاتصال من الزر الأول، والتطبيق يحسب الاستهلاك ويبلغك لما يوصل الحد.");
        note.setTextSize(13);
        note.setTextColor(Color.parseColor("#6B7280"));
        note.setPadding(0, dp(12), 0, dp(6));
        root.addView(note);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.WHITE);
        sv.addView(root);
        setContentView(sv);

        btnHot.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openHotspotSettings(); }
        });
        btnApply.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { onApply(); }
        });
        btnStop.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { onStopLimit(); }
        });
        btnReset.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                usedBytes = 0;
                totalLast = -1;
                cutDone = false;
                if (armed && iface != null) resetBaseline();
                toast("تم تصفير العداد");
                refreshStatus();
            }
        });

        // detect root in background
        new Thread(new Runnable() {
            public void run() {
                final boolean r = checkRoot();
                runOnUiThread(new Runnable() {
                    public void run() {
                        rooted = r;
                        refreshStatus();
                        if (!r) {
                            // still start monitoring if sysfs readable
                        }
                        startMonitor();
                    }
                });
            }
        }).start();

        if (!rooted) startMonitor();
        refreshStatus();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        // remove tc if we applied it? keep limit active while app closed? remove to avoid stuck limit
    }

    // ---------- helpers ----------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private TextView label(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(16);
        t.setTextColor(Color.parseColor("#111827"));
        t.setPadding(0, 0, 0, dp(4));
        return t;
    }

    private EditText input(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setTextSize(18);
        e.setSingleLine(true);
        e.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        e.setGravity(Gravity.CENTER);
        return e;
    }

    private Spinner spinner(String[] items) {
        Spinner s = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(ad);
        return s;
    }

    private Button button(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(16);
        b.setAllCaps(false);
        return b;
    }

    private LinearLayout.LayoutParams btnLp(int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(top);
        return lp;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // ---------- root / shell ----------

    private static String run(String cmd) {
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append('\n');
            br.close();
            boolean done = p.waitFor(15, java.util.concurrent.TimeUnit.SECONDS);
            if (!done) {
                p.destroy();
                return null;
            }
            return sb.toString();
        } catch (Throwable t) {
            if (p != null) try { p.destroy(); } catch (Throwable ignored) {}
            return null;
        }
    }

    private boolean checkRoot() {
        try {
            if (new File("/system/bin/su").exists() || new File("/system/xbin/su").exists()
                    || new File("/sbin/su").exists() || new File("/system/bin/magisk").exists()
                    || new File("/debug_ramdisk/su").exists()) {
                String out = run("id");
                if (out != null && out.contains("uid=0")) return true;
                // check again because detection paths may be wrong
            }
            String out = run("id");
            return out != null && (out.contains("uid=0") || out.contains("uid=0(root)"));
        } catch (Throwable t) {
            return false;
        }
    }

    private static long parseLongSafe(String s) {
        if (s == null) return -1;
        s = s.trim();
        if (s.isEmpty()) return -1;
        try {
            for (String line : s.split("\n")) {
                line = line.trim();
                if (line.matches("\\d+")) return Long.parseLong(line);
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    private String readFile(String path) {
        try {
            File f = new File(path);
            if (!f.exists()) return null;
            BufferedReader br = new BufferedReader(new java.io.FileReader(f));
            String line = br.readLine();
            br.close();
            return line;
        } catch (Throwable t) {
            return null;
        }
    }

    private String findHotspotIface() {
        List<String> names = new ArrayList<String>();
        File dir = new File("/sys/class/net");
        String[] arr = dir.list();
        if ((arr == null || arr.length == 0) && rooted) {
            String out = run("ls /sys/class/net");
            if (out != null) arr = out.trim().split("\\s+");
        }
        if (arr == null) return null;
        for (String n : arr) {
            String s = n.toLowerCase(Locale.US);
            if (s.startsWith("ap") || s.startsWith("swlan") || s.startsWith("softap")
                    || s.startsWith("wigig") || s.equals("wlan1") || s.equals("wlan2")) {
                names.add(n);
            }
        }
        if (names.isEmpty()) return null;
        return names.get(0);
    }

    private long ifaceTotal(String name) {
        String base = "/sys/class/net/" + name + "/statistics/";
        long tx = parseLongSafe(readFile(base + "tx_bytes"));
        long rx = parseLongSafe(readFile(base + "rx_bytes"));
        if (tx < 0 || rx < 0) {
            if (!rooted) return -1;
            String out = run("cat " + base + "tx_bytes " + base + "rx_bytes");
            if (out == null) return -1;
            String[] parts = out.trim().split("\\s+");
            if (parts.length < 2) return -1;
            try {
                tx = Long.parseLong(parts[0].trim());
                rx = Long.parseLong(parts[1].trim());
            } catch (Throwable t) {
                return -1;
            }
        }
        return tx + rx;
    }

    // ---------- actions ----------

    private void openHotspotSettings() {
        Intent i = new Intent();
        i.setComponent(new ComponentName("com.android.settings", "com.android.settings.Settings$TetherSettingsActivity"));
        try {
            startActivity(i);
            toast("فعّل نقطة الاتصال من الإعدادات ثم ارجع للتطبيق");
            return;
        } catch (Throwable ignored) {}
        try {
            i = new Intent();
            i.setComponent(new ComponentName("com.android.settings", "com.android.settings.TetherSettings"));
            startActivity(i);
            toast("فعّل نقطة الاتصال من الإعدادات ثم ارجع للتطبيق");
            return;
        } catch (Throwable ignored) {}
        try {
            startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
            toast("فعّل نقطة الاتصال من الإعدادات ثم ارجع للتطبيق");
        } catch (Throwable t) {
            toast("لم أستطع فتح إعدادات نقطة الاتصال");
        }
    }

    private void onApply() {
        double speedVal = parseDouble(etSpeed.getText().toString());
        double capVal = parseDouble(etCap.getText().toString());

        wantLimit = speedVal > 0;
        if (wantLimit) {
            double mult = spSpeedUnit.getSelectedItemPosition() == 1 ? 1024.0 : 1.0; // KB/s vs MB/s
            limitKbps = speedVal * mult;
        } else {
            limitKbps = 0;
        }

        capBytes = 0;
        if (capVal > 0) {
            double mult = spCapUnit.getSelectedItemPosition() == 1 ? 1024.0 : 1.0; // MB vs GB
            capBytes = (long) (capVal * mult * 1024.0 * 1024.0);
        }
        cutDone = false;

        String note = "";
        if (wantLimit && !rooted) {
            note = "حد السرعة يحتاج روت.";
            wantLimit = false;
        }
        if (wantLimit && iface == null) {
            note = note + " شغّل نقطة الاتصال أولاً ثم اضغط تطبيق.";
        }
        limitNote = note;

        if (rooted && iface != null && wantLimit) {
            String err = applyTc(iface, limitKbps);
            if (err == null) {
                limitApplied = true;
                limitNote = "تم تطبيق حد السرعة: " + fmtSpeed(limitKbps);
            } else {
                limitApplied = false;
                limitNote = "فشل حد السرعة: " + err;
            }
        } else if (rooted && iface == null && wantLimit) {
            limitApplied = false;
        }

        if (capBytes > 0 && usedBytes >= capBytes) {
            cutOff();
        }
        if (!monitoring) startMonitor();
        toast("تم التطبيق");
        refreshStatus();
    }

    private void onStopLimit() {
        wantLimit = false;
        limitApplied = false;
        if (rooted && iface != null) run("tc qdisc del dev " + iface + " root");
        limitNote = "تم إيقاف حد السرعة";
        refreshStatus();
        toast("تم إيقاف حد السرعة");
    }

    private static double parseDouble(String s) {
        if (s == null) return 0;
        s = s.trim().replace(',', '.');
        if (s.isEmpty()) return 0;
        try {
            return Double.parseDouble(s);
        } catch (Throwable t) {
            return 0;
        }
    }

    private String applyTc(String dev, double kbps) {
        double rateKbit = kbps * 8.0;
        String rate;
        if (rateKbit >= 1000.0) {
            rate = String.format(Locale.US, "%.2fmbit", rateKbit / 1000.0);
        } else {
            rate = String.format(Locale.US, "%dkbit", Math.max(8, (long) rateKbit));
        }
        double bps = kbps * 1024.0;
        long burst = (long) (bps / 20.0);
        if (burst < 32 * 1024) burst = 32 * 1024;
        if (burst > 2 * 1024 * 1024) burst = 2 * 1024 * 1024;
        long limit = Math.max(burst * 4, 64 * 1024);
        String cmd = "tc qdisc replace dev " + dev + " root handle 1: tbf rate " + rate
                + " burst " + burst + "b latency 400ms limit " + limit;
        String out = run(cmd);
        if (out == null) return "الأمر لم ينفذ (تحقق من الراوت)";
        out = out.trim();
        String low = out.toLowerCase(Locale.US);
        if (out.isEmpty()) return null;
        if (low.contains("error") || low.contains("unknown") || low.contains("not found")
                || low.contains("invalid") || low.contains("operation not permitted")
                || low.contains("no such")) {
            if (out.length() > 120) out = out.substring(0, 120);
            return out;
        }
        return null;
    }

    private void resetBaseline() {
        long t = ifaceTotal(iface);
        totalLast = t >= 0 ? t : -1;
    }

    // ---------- monitor ----------

    private boolean monitoring = false;

    private void startMonitor() {
        if (monitoring) return;
        monitoring = true;
        handler.postDelayed(new Runnable() {
            public void run() {
                tick();
                handler.postDelayed(this, 1000);
            }
        }, 1000);
    }

    private void tick() {
        if (busy) return;
        busy = true;
        if (rootCache == null) rootCache = rooted;
        String cur = findHotspotIface();
        if (cur == null) {
            if (armed) {
                armed = false;
                totalLast = -1;
                if (wantLimit && rooted) run("tc qdisc del dev " + iface + " root");
            }
            if (!"مقفلة".equals(hotState)) hotState = "مقفلة";
            iface = null;
            busy = false;
            refreshStatus();
            return;
        }
        if (!cur.equals(iface) || !armed) {
            iface = cur;
            armed = true;
            resetBaseline();
            hotState = "مفتوحة";
            if (wantLimit && rooted && !limitApplied) {
                String err = applyTc(iface, limitKbps);
                if (err == null) {
                    limitApplied = true;
                    limitNote = "تم تطبيق حد السرعة: " + fmtSpeed(limitKbps);
                } else {
                    limitNote = "فشل حد السرعة: " + err;
                }
            }
        }
        // count
        if (!"مفتوحة".equals(hotState)) hotState = "مفتوحة";
        if (totalLast < 0) {
            resetBaseline();
        } else {
            long t = ifaceTotal(iface);
            if (t >= 0) {
                if (t >= totalLast) usedBytes += (t - totalLast);
                totalLast = t;
            }
        }
        // cap check
        if (capBytes > 0 && usedBytes >= capBytes && !cutDone) {
            cutOff();
        }
        busy = false;
        refreshStatus();
    }

    private void cutOff() {
        cutDone = true;
        stopLimitInternal();
        boolean stopped = stopHotspot();
        final String msg;
        if (stopped) {
            msg = "تم قفل نقطة الاتصال بعد الوصول لحد البيانات (" + fmtBytes(capBytes) + ").";
        } else {
            msg = "وصلت لحد البيانات (" + fmtBytes(capBytes) + "). اقفل نقطة الاتصال الآن من الإعدادات.";
            openHotspotSettings();
        }
        usedBytes = capBytes;
        runOnUiThread(new Runnable() {
            public void run() {
                toast(msg);
                try {
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("حد البيانات")
                            .setMessage(msg)
                            .setPositiveButton("حسناً", null)
                            .show();
                } catch (Throwable ignored) {}
            }
        });
    }

    private void stopLimitInternal() {
        wantLimit = false;
        limitApplied = false;
        if (rooted && iface != null) run("tc qdisc del dev " + iface + " root");
    }

    private boolean stopHotspot() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm != null) {
            try {
                java.lang.reflect.Method m = ConnectivityManager.class.getDeclaredMethod("stopTethering");
                m.setAccessible(true);
                m.invoke(cm);
                return true;
            } catch (Throwable ignored) {}
            try {
                java.lang.reflect.Method m = ConnectivityManager.class.getDeclaredMethod("stopTethering", int.class);
                m.setAccessible(true);
                m.invoke(cm, 1);
                return true;
            } catch (Throwable ignored) {}
        }
        if (rooted && iface != null) {
            // last resort with root: disable forwarding/interface
            run("ip link set dev " + iface + " down");
        }
        return false;
    }

    // ---------- status ----------

    private static String fmtSpeed(double kbps) {
        if (kbps >= 1024.0) return String.format(Locale.US, "%.2f ميجا/ث", kbps / 1024.0);
        return String.format(Locale.US, "%.0f كيلو/ث", kbps);
    }

    private static String fmtBytes(long b) {
        if (b >= 1024L * 1024L * 1024L) return String.format(Locale.US, "%.2f جيجا", b / (1024.0 * 1024.0 * 1024.0));
        if (b >= 1024L * 1024L) return String.format(Locale.US, "%.2f ميجا", b / (1024.0 * 1024.0));
        if (b >= 1024L) return String.format(Locale.US, "%.1f كيلو", b / 1024.0);
        return b + " بايت";
    }

    private void refreshStatus() {
        StringBuilder sb = new StringBuilder();
        sb.append("الروت: ").append(rooted ? "متوفر ✅" : "غير متوفر ❌").append('\n');
        sb.append("نقطة الاتصال: ").append(hotState);
        if (iface != null) sb.append(" (").append(iface).append(")");
        sb.append('\n');
        if (wantLimit && limitKbps > 0) {
            sb.append("حد السرعة: ").append(fmtSpeed(limitKbps)).append(limitApplied ? " (مفعّل)" : " (لسه)").append('\n');
        } else {
            sb.append("حد السرعة: غير محدد").append('\n');
        }
        if (capBytes > 0) {
            sb.append("حد البيانات: ").append(fmtBytes(capBytes)).append('\n');
        } else {
            sb.append("حد البيانات: غير محدد").append('\n');
        }
        sb.append("المستهلك: ").append(fmtBytes(usedBytes));
        if (capBytes > 0) {
            int pct = (int) Math.min(100, (usedBytes * 100) / capBytes);
            sb.append(" (").append(pct).append("%)");
        }
        if (limitNote != null && !limitNote.isEmpty()) {
            sb.append('\n').append(limitNote);
        }
        tvStatus.setText(sb.toString());
    }
}

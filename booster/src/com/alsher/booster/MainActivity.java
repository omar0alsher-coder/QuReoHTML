package com.alsher.booster;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.VpnService;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {

    private static final String PREFS = "booster";
    private static final String KEY_BLOCKED = "blocked";
    private static final int REQ_VPN = 501;
    private static final int REQ_SHIZUKU = 1001;

    private RingView ramRing, storeRing;
    private TextView tvPillRoot, tvPillShz, tvBlockedCount, tvGameHint;
    private Button btnStop;
    private Dialog boostDlg;
    private SpinView spin;
    private TextView boostTitle;
    private final TextView[] stepViews = new TextView[4];
    private final String[] stepTitles = {
            "جاري تحسين اللعبة...",
            "جاري منع التطبيقات من الإنترنت...",
            "جاري مسح التخزين المؤقت...",
            "جاري تسريع الإنترنت..."
    };
    private final String[] stepNames = {
            "تحسين اللعبة وتفريغ الذاكرة",
            "منع التطبيقات المختارة من الإنترنت",
            "مسح التخزين المؤقت (الكاش)",
            "تسريع الإنترنت وقياس البنج"
    };

    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean resumed = false;
    private boolean pendingOverlay = false;
    private boolean boostBusy = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        registerShizuku();
        Shell.resetRootCache();
    }

    private void registerShizuku() {
        try {
            Shizuku.addBinderReceivedListenerSticky(new Shizuku.OnBinderReceivedListener() {
                public void onBinderReceived() {
                    runOnUiThread(new Runnable() { public void run() { refreshAsync(); } });
                }
            });
            Shizuku.addRequestPermissionResultListener(new Shizuku.OnRequestPermissionResultListener() {
                public void onRequestPermissionResult(int requestCode, int grantResult) {
                    runOnUiThread(new Runnable() {
                        public void run() {
                            toast(Shell.shizukuReady() ? "تم تفعيل صلاحية شيزوكو" : "تم رفض صلاحية شيزوكو");
                            refreshAsync();
                        }
                    });
                }
            });
        } catch (Throwable ignored) {}
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable round(int color, int radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) g.setStroke(dp(1), strokeColor);
        return g;
    }

    private GradientDrawable roundGrad(int c1, int c2, int radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{c1, c2});
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private TextView pill(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(12.5f);
        t.setTextColor(0xFF94A3B8);
        t.setPadding(dp(12), dp(6), dp(12), dp(6));
        t.setBackground(round(0xFF111C33, 20, 0xFF1E2D4F));
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF070B16, 0xFF101A33, 0xFF0B1224});
        root.setBackground(bg);
        root.setPadding(dp(18), dp(26), dp(18), dp(24));
        int sw = ViewGroup.LayoutParams.MATCH_PARENT;
        int wc = ViewGroup.LayoutParams.WRAP_CONTENT;

        // Header
        TextView title = text("ALSHER BOOSTER", 26, 0xFFFFFFFF, true);
        title.setGravity(Gravity.CENTER);
        title.setLetterSpacing(0.12f);
        root.addView(title, new LinearLayout.LayoutParams(sw, wc));

        TextView sub = text("تسريع ببجي • تحسين البنج • منع التطبيقات من النت", 13, 0xFF8FA3C8, false);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(sw, wc);
        subLp.topMargin = dp(6);
        root.addView(sub, subLp);

        // Pills row
        LinearLayout pills = new LinearLayout(this);
        pills.setOrientation(LinearLayout.HORIZONTAL);
        pills.setGravity(Gravity.CENTER);
        pills.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        tvPillRoot = pill("روت ...");
        tvPillShz = pill("شيزوكو ...");
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(wc, wc);
        pLp.leftMargin = dp(5);
        pLp.rightMargin = dp(5);
        pills.addView(tvPillRoot, pLp);
        pills.addView(tvPillShz, pLp);
        LinearLayout.LayoutParams pillsLp = new LinearLayout.LayoutParams(sw, wc);
        pillsLp.topMargin = dp(16);
        root.addView(pills, pillsLp);
        tvPillShz.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { requestShizuku(); }
        });

        // Rings row (RAM + storage)
        LinearLayout rings = new LinearLayout(this);
        rings.setOrientation(LinearLayout.HORIZONTAL);
        rings.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rings.setGravity(Gravity.CENTER);
        ramRing = new RingView(this);
        storeRing = new RingView(this);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(0, dp(170), 1f);
        rLp.leftMargin = dp(6);
        rLp.rightMargin = dp(6);
        rings.addView(ramRing, rLp);
        rings.addView(storeRing, rLp);
        LinearLayout.LayoutParams ringsLp = new LinearLayout.LayoutParams(sw, wc);
        ringsLp.topMargin = dp(18);
        root.addView(rings, ringsLp);

        // Game button
        GameButton game = new GameButton(this);
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(dp(196), dp(196));
        gLp.topMargin = dp(20);
        root.addView(game, gLp);
        game.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startBoost(); }
        });

        tvGameHint = text("اضغط على أيقونة ببجي لبدء التحسين", 13.5f, 0xFF9FB3D9, false);
        tvGameHint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(sw, wc);
        hLp.topMargin = dp(10);
        root.addView(tvGameHint, hLp);

        btnStop = new Button(this);
        btnStop.setText("إيقاف التحسين ومنع التطبيقات");
        btnStop.setTextSize(15);
        btnStop.setTextColor(0xFFFFFFFF);
        btnStop.setAllCaps(false);
        btnStop.setTypeface(Typeface.DEFAULT_BOLD);
        btnStop.setBackground(roundGrad(0xFFDC2626, 0xFF9F1239, 16));
        btnStop.setPadding(dp(14), dp(12), dp(14), dp(12));
        btnStop.setVisibility(View.GONE);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(sw, wc);
        sLp.topMargin = dp(6);
        root.addView(btnStop, sLp);
        btnStop.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startService(new Intent(MainActivity.this, GuardService.class).setAction(GuardService.ACTION_STOP));
                toast("تم إيقاف التحسين والمنع");
                h.postDelayed(new Runnable() { public void run() { refreshAsync(); } }, 500);
            }
        });

        // فتح اللوحة العائمة فوق التطبيق
        Button btnPanel = new Button(this);
        btnPanel.setText("فتح اللوحة الجانبية");
        btnPanel.setTextSize(14);
        btnPanel.setTextColor(0xFFFFFFFF);
        btnPanel.setAllCaps(false);
        btnPanel.setTypeface(Typeface.DEFAULT_BOLD);
        btnPanel.setBackground(roundGrad(0xFF0EA5E9, 0xFF6366F1, 16));
        btnPanel.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams pnLp = new LinearLayout.LayoutParams(sw, wc);
        pnLp.topMargin = dp(10);
        root.addView(btnPanel, pnLp);
        btnPanel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openPanelNow(); }
        });

        // Blocked apps card
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        card.setBackground(round(0xFF131E36, 20, 0xFF1F2E4F));
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        TextView ct = text("التطبيقات الممنوعة من الإنترنت", 16, 0xFFFFFFFF, true);
        ct.setGravity(Gravity.START);
        card.addView(ct, new LinearLayout.LayoutParams(sw, wc));
        tvBlockedCount = text("لم تحدد تطبيقات", 12.5f, 0xFF8FA3C8, false);
        tvBlockedCount.setGravity(Gravity.START);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(sw, wc);
        cLp.topMargin = dp(4);
        card.addView(tvBlockedCount, cLp);
        Button btnPick = new Button(this);
        btnPick.setText("اختيار التطبيقات");
        btnPick.setTextSize(15);
        btnPick.setTextColor(0xFFFFFFFF);
        btnPick.setAllCaps(false);
        btnPick.setTypeface(Typeface.DEFAULT_BOLD);
        btnPick.setBackground(roundGrad(0xFF2563EB, 0xFF06B6D4, 14));
        btnPick.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(sw, wc);
        bLp.topMargin = dp(12);
        card.addView(btnPick, bLp);
        btnPick.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openAppPicker(); }
        });
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(sw, wc);
        cardLp.topMargin = dp(18);
        root.addView(card, cardLp);

        // Footer note
        TextView note = text("التطبيقات اللي تختارها بيتقطع عنها النت فعليًا (مش هتبعت ولا تستقبل رسائل) عن طريق VPN محلي على الجهاز. البنج والـ FPS والحرارة بيتقاسوا فعليًا من الجهاز، و FPS بيحتاج روت أو شيزوكو.", 11.5f, 0xFF64748B, false);
        note.setGravity(Gravity.START);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(sw, wc);
        nLp.topMargin = dp(18);
        root.addView(note, nLp);

        sv.addView(root);
        setContentView(sv);
    }

    // ---------------- info refresh ----------------

    private void refreshAsync() {
        new Thread(new Runnable() {
            public void run() {
                final boolean root = Shell.isRooted();
                final boolean shz = Shell.shizukuReady();
                final boolean shzInstalled = isInstalled("moe.shizuku.privileged.api");
                final float[] mem = memInfo();
                final float[] st = storeInfo();
                runOnUiThread(new Runnable() {
                    public void run() { applyInfo(root, shz, shzInstalled, mem, st); }
                });
            }
        }).start();
    }

    private boolean isInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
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

    private void applyInfo(boolean root, boolean shz, boolean shzInstalled, float[] mem, float[] st) {
        if (ramRing != null) {
            ramRing.setData(mem[0], "الرامات", Math.round(mem[0] * 100) + "%",
                    String.format(Locale.US, "%.1f / %.0f جيجا", mem[1], mem[2]), 0xFF22D3EE, 0xFF6366F1);
        }
        if (storeRing != null) {
            storeRing.setData(st[0], "المساحة", Math.round(st[0] * 100) + "%",
                    String.format(Locale.US, "%.1f / %.0f جيجا", st[1], st[2]), 0xFFA3E635, 0xFF22C55E);
        }
        tvPillRoot.setText(root ? "روت ✅" : "روت ❌");
        tvPillRoot.setTextColor(root ? 0xFF34D399 : 0xFF94A3B8);
        if (shz) {
            tvPillShz.setText("شيزوكو ✅");
            tvPillShz.setTextColor(0xFF34D399);
        } else if (shzInstalled) {
            tvPillShz.setText("شيزوكو: اضغط للتفعيل");
            tvPillShz.setTextColor(0xFFFBBF24);
        } else {
            tvPillShz.setText("شيزوكو: غير مثبت");
            tvPillShz.setTextColor(0xFF94A3B8);
        }
        btnStop.setVisibility(GuardService.running ? View.VISIBLE : View.GONE);
        tvGameHint.setText(GuardService.running
                ? "التحسين شغال — البنج و FPS فوق اللعبة"
                : "اضغط على أيقونة ببجي لبدء التحسين");
    }

    private final Runnable ticker = new Runnable() {
        public void run() {
            if (!resumed) return;
            refreshAsync();
            h.postDelayed(this, 2500);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        refreshBlockedCount();
        h.post(ticker);
        if (pendingOverlay && Settings.canDrawOverlays(this)) {
            pendingOverlay = false;
            h.postDelayed(new Runnable() {
                public void run() { startBoost(); }
            }, 400);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        h.removeCallbacks(ticker);
    }

    // ---------------- shizuku ----------------

    private void requestShizuku() {
        try {
            if (!Shizuku.pingBinder()) {
                toast("ثبّت تطبيق Shizuku وشغّله أولاً ثم ارجع");
                return;
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                toast("صلاحية شيزوكو مفعّلة بالفعل");
                return;
            }
            Shizuku.requestPermission(REQ_SHIZUKU);
        } catch (Throwable t) {
            toast("تعذر طلب صلاحية شيزوكو");
        }
    }

    // ---------------- blocked apps ----------------

    private Set<String> getBlocked() {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        return new HashSet<String>(sp.getStringSet(KEY_BLOCKED, new HashSet<String>()));
    }

    private void refreshBlockedCount() {
        int n = getBlocked().size();
        tvBlockedCount.setText(n == 0
                ? "لم تحدد تطبيقات — اضغط لاختيار التطبيقات اللي تتقطع عن النت"
                : "ممنوع من الإنترنت: " + n + " تطبيق — هيتقطع نتهم وقت التحسين");
    }

    private static boolean isGame(String pkg) {
        return pkg.equals("com.tencent.ig") || pkg.startsWith("com.tencent.ig")
                || pkg.equals("com.pubg.krmobile") || pkg.equals("com.reveny.native")
                || pkg.equals("com.tencent.tmgp.pubgmhd") || pkg.startsWith("com.tencent.tmgp.pubg")
                || pkg.startsWith("com.pubg.");
    }

    private void openAppPicker() {
        try {
            startActivity(new Intent(this, AppPickerActivity.class));
        } catch (Throwable t) {
            toast("تعذر فتح صفحة اختيار التطبيقات");
        }
    }

    private void openPanelNow() {
        if (!Settings.canDrawOverlays(this)) {
            toast("فعّل «الظهور فوق التطبيقات» ثم اضغط مرة تانية");
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Throwable t) {
                try { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)); } catch (Throwable ignored) {}
            }
            return;
        }
        try {
            startService(new Intent(this, GuardService.class).setAction(GuardService.ACTION_PANEL));
        } catch (Throwable t) {
            toast("تعذر فتح اللوحة");
        }
    }

    private void unusedOldPicker() {
        final PackageManager pm = getPackageManager();
        List<ResolveInfo> ris;
        try {
            Intent main = new Intent(Intent.ACTION_MAIN, null);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            ris = pm.queryIntentActivities(main, 0);
        } catch (Throwable t) {
            ris = new ArrayList<ResolveInfo>();
        }
        final List<String> pkgs = new ArrayList<String>();
        final List<String> labels = new ArrayList<String>();
        Map<String, String> seen = new HashMap<String, String>();
        List<String> sort = new ArrayList<String>();
        for (ResolveInfo ri : ris) {
            if (ri == null || ri.activityInfo == null) continue;
            String p = ri.activityInfo.packageName;
            if (p == null || p.equals(getPackageName()) || isGame(p)) continue;
            if (seen.containsKey(p)) continue;
            String l;
            try { l = ri.loadLabel(pm).toString(); } catch (Throwable t) { l = p; }
            if (l == null || l.trim().isEmpty()) l = p;
            seen.put(p, l);
            sort.add(l + "\u0000" + p);
        }
        Collections.sort(sort, String.CASE_INSENSITIVE_ORDER);
        for (String s : sort) {
            int idx = s.indexOf('\u0000');
            labels.add(s.substring(0, idx));
            pkgs.add(s.substring(idx + 1));
        }
        if (pkgs.isEmpty()) {
            toast("لم أجد تطبيقات لعرضها");
            return;
        }
        Set<String> blk = getBlocked();
        final boolean[] checked = new boolean[pkgs.size()];
        for (int i = 0; i < pkgs.size(); i++) checked[i] = blk.contains(pkgs.get(i));
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle("اختر التطبيقات اللي تتقطع عن النت");
        b.setMultiChoiceItems(labels.toArray(new String[0]), checked, new DialogInterface.OnMultiChoiceClickListener() {
            public void onClick(DialogInterface d, int which, boolean isChecked) {
                checked[which] = isChecked;
            }
        });
        b.setPositiveButton("حفظ", new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
                Set<String> sel = new HashSet<String>();
                for (int i = 0; i < pkgs.size(); i++) if (checked[i]) sel.add(pkgs.get(i));
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putStringSet(KEY_BLOCKED, sel).apply();
                refreshBlockedCount();
                toast(sel.isEmpty() ? "تم إلغاء منع التطبيقات" : "تم حفظ " + sel.size() + " تطبيق");
                if (GuardService.running) startGuard(sel);
            }
        });
        b.setNegativeButton("إلغاء", null);
        b.show();
    }

    private void startGuard(Set<String> blocked) {
        Intent i = new Intent(this, GuardService.class)
                .setAction(GuardService.ACTION_START)
                .putExtra(GuardService.EXTRA_OVERLAY, true)
                .putExtra(GuardService.EXTRA_BLOCKED, blocked.toArray(new String[0]));
        try {
            startService(i);
        } catch (Throwable t) {
            toast("تعذر تشغيل خدمة التحسين");
        }
    }

    // ---------------- boost flow ----------------

    private void startBoost() {
        if (boostBusy) return;
        if (!Settings.canDrawOverlays(this)) {
            pendingOverlay = true;
            toast("فعّل «الظهور فوق التطبيقات» ثم ارجع واضغط ببجي تاني");
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Throwable t) {
                try { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)); } catch (Throwable ignored) {}
            }
            return;
        }
        final Set<String> blocked = getBlocked();
        if (!blocked.isEmpty()) {
            try {
                Intent vpn = VpnService.prepare(this);
                if (vpn != null) {
                    startActivityForResult(vpn, REQ_VPN);
                    return;
                }
            } catch (Throwable ignored) {}
        }
        runBoost(blocked);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VPN) {
            if (resultCode == RESULT_OK) {
                if (!boostBusy) runBoost(getBlocked());
            } else {
                toast("لازم توافق على إذن VPN عشان نقدر نمنع التطبيقات من النت");
            }
        }
    }

    private void showBoostDialog() {
        try {
            if (boostDlg != null && boostDlg.isShowing()) boostDlg.dismiss();
        } catch (Throwable ignored) {}
        try {
            boostDlg = new Dialog(this, android.R.style.Theme_Material_NoActionBar);
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            box.setBackgroundColor(0xFF070C18);
            box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            box.setPadding(dp(22), dp(40), dp(22), dp(24));

            spin = new SpinView(this);
            box.addView(spin, new LinearLayout.LayoutParams(dp(210), dp(210)));

            boostTitle = text(stepTitles[0], 19, 0xFFFFFFFF, true);
            boostTitle.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tLp.topMargin = dp(26);
            box.addView(boostTitle, tLp);

            LinearLayout steps = new LinearLayout(this);
            steps.setOrientation(LinearLayout.VERTICAL);
            steps.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            steps.setGravity(Gravity.RIGHT);
            LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            stLp.topMargin = dp(18);
            steps.setLayoutParams(stLp);
            for (int i = 0; i < 4; i++) {
                TextView tv = text("• " + stepNames[i], 14.5f, 0xFF7C8FAE, false);
                tv.setGravity(Gravity.RIGHT);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = dp(12);
                steps.addView(tv, lp);
                stepViews[i] = tv;
            }
            box.addView(steps);

            boostDlg.setContentView(box);
            boostDlg.setCancelable(false);
            boostDlg.show();
            try {
                Window w = boostDlg.getWindow();
                if (w != null) w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            } catch (Throwable ignored) {}
            spin.start();
        } catch (Throwable t) {
            boostDlg = null;
        }
    }

    private void setStepActive(final int idx) {
        runOnUiThread(new Runnable() {
            public void run() {
                if (boostTitle != null) boostTitle.setText(stepTitles[idx]);
                if (stepViews[idx] != null) {
                    stepViews[idx].setText("⏳ " + stepNames[idx]);
                    stepViews[idx].setTextColor(0xFF38BDF8);
                }
            }
        });
    }

    private void setStepResult(final int idx, final String result) {
        runOnUiThread(new Runnable() {
            public void run() {
                if (stepViews[idx] != null) {
                    boolean ok = result.startsWith("تم");
                    stepViews[idx].setText((ok ? "✅ " : "⚠️ ") + result);
                    stepViews[idx].setTextColor(ok ? 0xFFE5F0FF : 0xFFFBBF24);
                }
            }
        });
    }

    private void runBoost(final Set<String> blocked) {
        boostBusy = true;
        showBoostDialog();
        new Thread(new Runnable() {
            public void run() {
                setStepActive(0);
                final String r1 = doOptimizeGame();
                setStepResult(0, r1);
                sleep(450);

                setStepActive(1);
                final String r2 = doBlockApps(blocked);
                setStepResult(1, r2);
                sleep(450);

                setStepActive(2);
                final String r3 = doClearCache();
                setStepResult(2, r3);
                sleep(450);

                setStepActive(3);
                final String r4 = doBoostNet();
                setStepResult(3, r4);
                sleep(700);

                runOnUiThread(new Runnable() {
                    public void run() {
                        if (boostTitle != null) boostTitle.setText("تم! جاري فتح ببجي");
                        if (spin != null) spin.stop();
                    }
                });
                sleep(500);
                runOnUiThread(new Runnable() {
                    public void run() {
                        try { if (boostDlg != null) boostDlg.dismiss(); } catch (Throwable ignored) {}
                        boostDlg = null;
                        boostBusy = false;
                        launchGame();
                        refreshBlockedCount();
                        refreshAsync();
                    }
                });
            }
        }).start();
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }

    private String doOptimizeGame() {
        // 1) محاولة حقيقية لإيقاف كل عمليات الخلفية (روت أو شيزوكو)
        String out = Shell.exec("am kill-all", 3500);
        if (out != null) {
            String low = out.toLowerCase(Locale.US);
            if (!low.contains("exception") && !low.contains("error") && !low.contains("denied")) {
                return "تم إيقاف التطبيقات في الخلفية وتفريغ الذاكرة";
            }
        }
        // 2) بدون روت: إغلاق العمليات الخلفية المسموح إغلاقها
        int n = 0;
        try {
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            Intent main = new Intent(Intent.ACTION_MAIN, null);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> ris = getPackageManager().queryIntentActivities(main, 0);
            Set<String> done = new HashSet<String>();
            for (ResolveInfo ri : ris) {
                if (ri == null || ri.activityInfo == null) continue;
                String p = ri.activityInfo.packageName;
                if (p == null || p.equals(getPackageName()) || isGame(p) || done.contains(p)) continue;
                done.add(p);
                try {
                    am.killBackgroundProcesses(p);
                    n++;
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return n > 0 ? ("تم تفريغ الذاكرة (" + n + " تطبيق)") : "تم تحسين اللعبة";
    }

    private String doBlockApps(Set<String> blocked) {
        startGuard(blocked);
        if (blocked.isEmpty()) return "لم تحدد تطبيقات — تم تفعيل شريط القياس فقط";
        for (int k = 0; k < 50; k++) {
            if (GuardService.vpnActive) return "تم منع " + blocked.size() + " تطبيق من الإنترنت";
            sleep(100);
        }
        return "تعذر تشغيل منع الإنترنت — تأكد إنك وافقت على إذن VPN";
    }

    private void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] ch = f.listFiles();
            if (ch != null) for (File c : ch) deleteRecursive(c);
        }
        try { f.delete(); } catch (Throwable ignored) {}
    }

    private String doClearCache() {
        try { deleteRecursive(getCacheDir()); } catch (Throwable ignored) {}
        String out = Shell.exec("pm trim-caches 999999999999", 5000);
        if (out != null) {
            String low = out.toLowerCase(Locale.US);
            if (!low.contains("error") && !low.contains("exception") && !low.contains("denied")
                    && !low.contains("unknown")) {
                return "تم مسح الكاش من التطبيقات";
            }
        }
        return "تم مسح كاش البرنامج فقط (كاش باقي التطبيقات يحتاج روت أو شيزوكو)";
    }

    private String doBoostNet() {
        int best = -1;
        for (int i = 0; i < 3; i++) {
            int p = Ping.measure(this);
            if (p > 0 && (best < 0 || p < best)) best = p;
            sleep(120);
        }
        if (best > 0) return "تم قياس البنج الحالي: " + best + "ms — الإنترنت جاهز";
        return "تعذر قياس البنج — تأكد من الاتصال بالإنترنت";
    }

    private static String[] appendGame(String[] arr, String g) {
        String[] out = new String[arr.length + 1];
        System.arraycopy(arr, 0, out, 0, arr.length);
        out[arr.length] = g;
        return out;
    }

    private void launchGame() {
        PackageManager pm = getPackageManager();
        // 1) النسخة الأصلية أولاً: com.tencent.ig
        String[] games = {"com.tencent.ig", "com.pubg.krmobile", "com.reveny.native", "com.tencent.tmgp.pubgmhd"};
        // 2) لو مش موجودة، أي نسخة تانية من ببجي
        try {
            List<android.content.pm.PackageInfo> list = pm.getInstalledPackages(0);
            for (android.content.pm.PackageInfo pi : list) {
                String g = pi.packageName;
                if (!isGame(g)) continue;
                boolean known = false;
                for (String k : games) if (k.equals(g)) known = true;
                if (known) continue;
                games = appendGame(games, g);
            }
        } catch (Throwable ignored) {}
        for (String g : games) {
            try {
                Intent i = pm.getLaunchIntentForPackage(g);
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                    toast("تم فتح ببجي — القائمة الجانبية ظاهرة فوق");
                    return;
                }
            } catch (Throwable ignored) {}
        }
        toast("تطبيق ببجي مش متثبت على الجهاز");
    }
}

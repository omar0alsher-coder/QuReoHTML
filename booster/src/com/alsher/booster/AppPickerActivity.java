package com.alsher.booster;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * صفحة اختيار التطبيقات اللي تتقطع عن الإنترنت:
 * تعرض كل التطبيقات المثبتة على الجهاز بالاسم والأيقونة.
 */
public class AppPickerActivity extends Activity {

    private static final String PREFS = "booster";
    private static final String KEY_BLOCKED = "blocked";

    private final List<String> pkgs = new ArrayList<String>();
    private final List<String> labels = new ArrayList<String>();
    private Drawable[] icons = new Drawable[0];
    private final List<Boolean> sel = new ArrayList<Boolean>();
    private BaseAdapter adapter;
    private TextView tvCount;
    private Button btnSave;

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private static boolean isGame(String pkg) {
        return pkg.equals("com.tencent.ig") || pkg.startsWith("com.tencent.ig")
                || pkg.equals("com.pubg.krmobile") || pkg.equals("com.reveny.native")
                || pkg.equals("com.tencent.tmgp.pubgmhd") || pkg.startsWith("com.tencent.tmgp.pubg")
                || pkg.startsWith("com.pubg.");
    }

    private int countSelected() {
        int n = 0;
        for (Boolean b : sel) if (b) n++;
        return n;
    }

    private void updateCount() {
        int n = countSelected();
        if (tvCount != null) tvCount.setText(n == 0 ? "لم تختر تطبيقات" : "اخترت " + n + " تطبيق");
        if (btnSave != null) btnSave.setText(n == 0 ? "حفظ (بدون منع)" : "حفظ (" + n + " تطبيق)");
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        loadApps();
        buildUi();
    }

    private void loadApps() {
        PackageManager pm = getPackageManager();
        Set<String> blocked = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getStringSet(KEY_BLOCKED, new HashSet<String>());
        List<String> sort = new ArrayList<String>();
        java.util.Set<String> seen = new HashSet<String>();
        try {
            // تطبيقات الشاشة الرئيسية فقط (اللي ليها أيقونة ويمكن فتحها)
            android.content.Intent main = new android.content.Intent(android.content.Intent.ACTION_MAIN, null);
            main.addCategory(android.content.Intent.CATEGORY_LAUNCHER);
            List<android.content.pm.ResolveInfo> ris = pm.queryIntentActivities(main, 0);
            for (android.content.pm.ResolveInfo ri : ris) {
                if (ri == null || ri.activityInfo == null) continue;
                String p = ri.activityInfo.packageName;
                if (p == null || p.equals(getPackageName()) || isGame(p)) continue;
                if (seen.contains(p)) continue;
                String l;
                try {
                    CharSequence cs = ri.loadLabel(pm);
                    l = cs == null ? p : cs.toString();
                } catch (Throwable t) { l = p; }
                if (l == null || l.trim().isEmpty()) l = p;
                seen.add(p);
                sort.add(l + "\u0000" + p);
            }
        } catch (Throwable ignored) {}
        Collections.sort(sort, String.CASE_INSENSITIVE_ORDER);
        for (String s : sort) {
            int idx = s.indexOf('\u0000');
            labels.add(s.substring(0, idx));
            String p = s.substring(idx + 1);
            pkgs.add(p);
            sel.add(blocked.contains(p));
        }
        icons = new Drawable[pkgs.size()];
    }

    private void loadIconsAsync() {
        final PackageManager pm = getPackageManager();
        new Thread(new Runnable() {
            public void run() {
                for (int i = 0; i < pkgs.size(); i++) {
                    try {
                        icons[i] = pm.getApplicationIcon(pkgs.get(i));
                    } catch (Throwable ignored) {}
                }
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (adapter != null) adapter.notifyDataSetChanged();
                    }
                });
            }
        }).start();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(0xFF070B16);
        int sw = ViewGroup.LayoutParams.MATCH_PARENT;
        int wc = ViewGroup.LayoutParams.WRAP_CONTENT;

        // Header
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        head.setPadding(dp(16), dp(18), dp(16), dp(10));
        TextView title = new TextView(this);
        title.setText("اختر التطبيقات اللي تتقطع عن النت");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.START);
        head.addView(title, new LinearLayout.LayoutParams(sw, wc));
        tvCount = new TextView(this);
        tvCount.setTextColor(0xFF8FA3C8);
        tvCount.setTextSize(13);
        tvCount.setGravity(Gravity.START);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(sw, wc);
        cLp.topMargin = dp(4);
        head.addView(tvCount, cLp);
        root.addView(head, new LinearLayout.LayoutParams(sw, wc));

        // List
        ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setDividerHeight(0);
        lv.setBackgroundColor(0xFF070B16);
        lv.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        final int rtl = View.LAYOUT_DIRECTION_RTL;
        adapter = new BaseAdapter() {
            public int getCount() { return pkgs.size(); }
            public Object getItem(int pos) { return pkgs.get(pos); }
            public long getItemId(int pos) { return pos; }
            public View getView(final int pos, View convertView, ViewGroup parent) {
                LinearLayout row;
                CheckBox cb;
                ImageView iv;
                TextView tv;
                if (convertView instanceof LinearLayout) {
                    row = (LinearLayout) convertView;
                    cb = (CheckBox) row.getChildAt(0);
                    iv = (ImageView) row.getChildAt(1);
                    tv = (TextView) row.getChildAt(2);
                } else {
                    row = new LinearLayout(AppPickerActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setLayoutDirection(rtl);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(16), dp(10), dp(16), dp(10));
                    cb = new CheckBox(AppPickerActivity.this);
                    cb.setClickable(false);
                    cb.setFocusable(false);
                    row.addView(cb, new LinearLayout.LayoutParams(wc, wc));
                    iv = new ImageView(AppPickerActivity.this);
                    LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(dp(44), dp(44));
                    iLp.leftMargin = dp(10);
                    iLp.rightMargin = dp(10);
                    row.addView(iv, iLp);
                    tv = new TextView(AppPickerActivity.this);
                    tv.setTextColor(0xFFFFFFFF);
                    tv.setTextSize(15);
                    row.addView(tv, new LinearLayout.LayoutParams(0, wc, 1f));
                }
                cb.setChecked(pos < sel.size() && sel.get(pos));
                Drawable d = pos < icons.length ? icons[pos] : null;
                if (d != null) iv.setImageDrawable(d);
                else iv.setImageResource(android.R.drawable.sym_def_app_icon);
                tv.setText(labels.get(pos));
                row.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        if (pos < sel.size()) {
                            sel.set(pos, !sel.get(pos));
                            notifyDataSetChanged();
                            updateCount();
                        }
                    }
                });
                return row;
            }
        };
        lv.setAdapter(adapter);
        LinearLayout.LayoutParams lvLp = new LinearLayout.LayoutParams(sw, 0, 1f);
        root.addView(lv, lvLp);

        // Bottom bar
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        bottom.setPadding(dp(16), dp(10), dp(16), dp(18));
        bottom.setBackgroundColor(0xFF0B1224);
        btnSave = new Button(this);
        btnSave.setAllCaps(false);
        btnSave.setTextSize(15);
        btnSave.setTextColor(0xFFFFFFFF);
        btnSave.setTypeface(Typeface.DEFAULT_BOLD);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF2563EB, 0xFF06B6D4});
        g.setCornerRadius(dp(14));
        btnSave.setBackground(g);
        btnSave.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { saveSelection(); }
        });
        bottom.addView(btnSave, new LinearLayout.LayoutParams(0, wc, 1f));
        Button btnCancel = new Button(this);
        btnCancel.setText("إلغاء");
        btnCancel.setAllCaps(false);
        btnCancel.setTextSize(15);
        btnCancel.setTextColor(0xFFCBD5E1);
        btnCancel.setBackgroundColor(0x00000000);
        btnCancel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { finish(); }
        });
        LinearLayout.LayoutParams cnLp = new LinearLayout.LayoutParams(wc, wc);
        cnLp.rightMargin = dp(10);
        bottom.addView(btnCancel, cnLp);
        root.addView(bottom, new LinearLayout.LayoutParams(sw, wc));

        setContentView(root);
        updateCount();
        loadIconsAsync();
    }

    private void saveSelection() {
        Set<String> out = new HashSet<String>();
        for (int i = 0; i < pkgs.size(); i++) if (i < sel.size() && sel.get(i)) out.add(pkgs.get(i));
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (out.isEmpty()) sp.edit().remove(KEY_BLOCKED).apply();
        else sp.edit().putStringSet(KEY_BLOCKED, out).apply();
        Toast.makeText(this, out.isEmpty() ? "تم إلغاء منع التطبيقات" : "تم حفظ " + out.size() + " تطبيق", Toast.LENGTH_SHORT).show();
        if (GuardService.running) {
            Intent i = new Intent(this, GuardService.class)
                    .setAction(GuardService.ACTION_START)
                    .putExtra(GuardService.EXTRA_OVERLAY, true)
                    .putExtra(GuardService.EXTRA_BLOCKED, out.toArray(new String[0]));
            try { startService(i); } catch (Throwable ignored) {}
        }
        finish();
    }
}

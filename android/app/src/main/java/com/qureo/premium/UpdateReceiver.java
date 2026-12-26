package com.qureo.premium;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Background check (every ~15 min, also when the app is closed, using AlarmManager):
 *  - new notifications / replies from the admin  -> system notification
 *  - new APK version                             -> "update available" notification
 * No extra libraries needed.
 */
public class UpdateReceiver extends BroadcastReceiver {
    private static final long INTERVAL_MS = 5 * 60 * 1000L;

    public static void schedule(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            PendingIntent pi = pending(ctx);
            long trigger = System.currentTimeMillis() + INTERVAL_MS;
            if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi);
            else am.set(AlarmManager.RTC_WAKEUP, trigger, pi);
        } catch (Exception e) {}
    }

    private static PendingIntent pending(Context ctx) {
        Intent i = new Intent(ctx, UpdateReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(ctx, 9001, i, flags);
    }

    @Override
    public void onReceive(final Context context, Intent intent) {
        final Context ctx = context.getApplicationContext();
        if (intent != null && Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            schedule(ctx);
            return;
        }
        final PendingResult pr = goAsync();
        new Thread(() -> {
            try { check(ctx); } catch (Exception e) {}
            try { schedule(ctx); } catch (Exception e) {}
            try { pr.finish(); } catch (Exception e) {}
        }).start();
    }

    private static void check(Context ctx) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences("alsher", Context.MODE_PRIVATE);
            String base = BuildConfig.SERVER_URL;
            String deviceId = sp.getString("device_id", "");

            long since = sp.getLong("last_notif_id", 0);
            String resp = Net.get(base + "/api/notifications?since=" + since + "&deviceId=" + Uri.encode(deviceId), 15000);
            if (resp != null) {
                JSONObject j = new JSONObject(resp);
                JSONArray arr = j.optJSONArray("notifications");
                long maxId = since;
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject n = arr.getJSONObject(i);
                        long id = n.optLong("id", 0);
                        if (id > maxId) maxId = id;
                        if (id <= since || since == 0) continue;
                        String kind = n.optString("kind", "general");
                        String action = "reply".equals(kind) ? "report" : "notifications";
                        Notifier.show(ctx, n.optString("title", "ALSHER X"), n.optString("body", ""), action,
                                n.optString("reportId", null), (int) (1000 + (id % 100000)));
                    }
                }
                long lastId = j.optLong("lastId", maxId);
                if (lastId > maxId) maxId = lastId;
                if (maxId > since || since == 0) sp.edit().putLong("last_notif_id", maxId).apply();
            }

            int vc = BuildConfig.VERSION_CODE;
            String upd = Net.get(base + "/api/update?vc=" + vc, 15000);
            if (upd != null) {
                JSONObject u = new JSONObject(upd);
                if (u.optBoolean("hasUpdate", false)) {
                    JSONObject latest = u.optJSONObject("latest");
                    int newVc = latest != null ? latest.optInt("versionCode", 0) : 0;
                    String newVn = latest != null ? latest.optString("versionName", "") : "";
                    boolean nameDiffers = !newVn.isEmpty() && !newVn.equals(BuildConfig.VERSION_NAME);
                    int notified = sp.getInt("notified_update_vc", 0);
                    if ((nameDiffers || (newVc > vc && newVn.isEmpty())) && newVc > notified) {
                        String vn = latest.optString("versionName", "");
                        Notifier.show(ctx, "تحديث جديد للتطبيق",
                                "الإصدار " + vn + " متاح الآن. اضغط لتحميل التحديث.",
                                "update", null, 2001);
                        sp.edit().putInt("notified_update_vc", newVc).apply();
                    }
                }
            }
        } catch (Exception e) {
            // retry on next alarm
        }
    }
}

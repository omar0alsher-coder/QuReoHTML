package com.qureo.premium;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

/** System notifications (updates, admin notifications, replies to reports). */
public final class Notifier {
    public static final String CHANNEL_ID = "alsher_updates";
    private Notifier() {}

    public static void ensureChannel(Context ctx) {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm == null) return;
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "إشعارات وتحديثات ALSHER X", NotificationManager.IMPORTANCE_HIGH);
                    ch.setDescription("إشعارات التحديثات والردود على البلاغات");
                    ch.enableLights(true);
                    ch.setLightColor(0xFF00F2FE);
                    ch.enableVibration(true);
                    ch.setVibrationPattern(new long[]{0, 300, 200, 300});
                    ch.setShowBadge(true);
                    ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
                    Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                    ch.setSound(sound, null);
                    nm.createNotificationChannel(ch);
                }
            } catch (Exception e) {}
        }
    }

    public static void show(Context ctx, String title, String body, String openAction, String reportId, int notifId) {
        try {
            ensureChannel(ctx);
            if (Build.VERSION.SDK_INT >= 33) {
                if (ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
            }
            Intent i = new Intent(ctx, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            if (openAction != null) i.putExtra("open_action", openAction);
            if (reportId != null && !reportId.isEmpty()) i.putExtra("report_id", reportId);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getActivity(ctx, notifId, i, flags);

            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(ctx, CHANNEL_ID);
            else b = new Notification.Builder(ctx);
            b.setSmallIcon(R.drawable.icon)
             .setContentTitle(title == null || title.isEmpty() ? "ALSHER X" : title)
             .setContentText(body == null ? "" : body)
             .setStyle(new Notification.BigTextStyle().bigText(body == null ? "" : body))
             .setAutoCancel(true)
             .setPriority(Notification.PRIORITY_HIGH)
             .setCategory(Notification.CATEGORY_MESSAGE)
             .setDefaults(Notification.DEFAULT_ALL)
             .setVibrate(new long[]{0, 300, 200, 300})
             .setLights(0xFF00F2FE, 500, 500)
             .setNumber(1)
             .setContentIntent(pi);
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(notifId, b.build());
        } catch (Exception e) {}
    }
}

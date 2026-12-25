package com.qureo.premium;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

public class AlsherFirebaseMessagingService extends FirebaseMessagingService {
    @Override
    public void onNewToken(String token) {
        super.onNewToken(token);
        try {
            SharedPreferences sp = getSharedPreferences("alsher", MODE_PRIVATE);
            sp.edit().putString("fcm_token", token).apply();
            sendTokenToServer(getApplicationContext(), token);
        } catch (Exception e) {
            Log.e("FCM", "token save error: " + e.getMessage());
        }
    }

    @Override
    public void onMessageReceived(RemoteMessage message) {
        super.onMessageReceived(message);
        try {
            String title = "ALSHER X";
            String body = "";
            if (message.getNotification() != null) {
                if (message.getNotification().getTitle() != null) title = message.getNotification().getTitle();
                if (message.getNotification().getBody() != null) body = message.getNotification().getBody();
            }
            java.util.Map<String, String> data = message.getData();
            if (data != null) {
                if (data.containsKey("title") && data.get("title") != null && !data.get("title").isEmpty()) title = data.get("title");
                if (data.containsKey("body") && data.get("body") != null && !data.get("body").isEmpty()) body = data.get("body");
            }
            String kind = (data != null && data.containsKey("kind")) ? data.get("kind") : "general";
            String reportId = (data != null && data.containsKey("reportId")) ? data.get("reportId") : null;
            String action = "reply".equals(kind) ? "report" : ("update".equals(kind) ? "update" : "notifications");
            int nid = 3000 + (int)(System.currentTimeMillis() % 100000);
            Notifier.show(getApplicationContext(), title, body, action, (reportId == null || reportId.isEmpty()) ? null : reportId, nid);
        } catch (Exception e) {
            Log.e("FCM", "show error: " + e.getMessage());
        }
    }

    public static void sendTokenToServer(Context ctx, String token) {
        if (token == null || token.isEmpty()) return;
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                SharedPreferences sp = ctx.getSharedPreferences("alsher", Context.MODE_PRIVATE);
                String deviceId = sp.getString("device_id", "");
                if (deviceId.isEmpty()) return;
                String base = BuildConfig.SERVER_URL;
                URL url = new URL(base + "/api/fcm-token");
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(15000);
                conn.setRequestProperty("Content-Type", "application/json");
                JSONObject o = new JSONObject();
                o.put("deviceId", deviceId);
                o.put("token", token);
                OutputStream os = conn.getOutputStream();
                os.write(o.toString().getBytes("UTF-8"));
                os.flush();
                os.close();
                conn.getResponseCode();
            } catch (Exception e) {
                Log.e("FCM", "send token error: " + e.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }
}
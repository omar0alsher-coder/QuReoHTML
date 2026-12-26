package com.qureo.premium;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.appopen.AppOpenAd;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class MainActivity extends Activity {
    private WebView webView;
    private AdView bannerAd;
    private InterstitialAd interstitialAd;
    private RewardedAd rewardedAd;
    private AppOpenAd appOpenAd = null;
    private boolean loadingInt = false, loadingRew = false, loadingAppOpen = false;
    private boolean wantInterstitial = false;
    private boolean appOpenWanted = false;
    private boolean appOpenShown = false;
    private boolean downloading = false;
    private boolean pendingInstall = false;
    private String launchActionJson = "{}";
    private ConnectivityManager.NetworkCallback netCallback;

    private final Map<String, String> cookies = new LinkedHashMap<>();
    private final String BANNER_ID = "ca-app-pub-4776915813805093/2834244871";
    private final String INTERSTITIAL_ID = "ca-app-pub-4776915813805093/2257987818";
    private final String REWARDED_ID = "ca-app-pub-4776915813805093/9806847330";
    private final String APP_OPEN_ID = "ca-app-pub-4776915813805093/2598498621";
    private final Handler retryHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams params = getWindow().getAttributes();
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(params);
        }
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        applyImmersive();
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            getWindow().setStatusBarContrastEnforced(false);
            getWindow().setNavigationBarContrastEnforced(false);
        }

        Notifier.ensureChannel(this);
        ensureDeviceId();
        requestNotificationPermission();
        try {
            com.google.firebase.messaging.FirebaseMessaging.getInstance().getToken().addOnCompleteListener(task -> {
                try {
                    if (task.isSuccessful() && task.getResult() != null) {
                        String t = task.getResult();
                        getSharedPreferences("alsher", MODE_PRIVATE).edit().putString("fcm_token", t).apply();
                        AlsherFirebaseMessagingService.sendTokenToServer(getApplicationContext(), t);
                    }
                } catch (Exception e) {}
            });
        } catch (Exception e) {}

        // ---- Tamper protection: refuse to start if the APK was modified / re-signed ----
        if (!Integrity.verify(this)) {
            showTamperScreen();
            return;
        }

        handleLaunchIntent(getIntent());
        scheduleBackgroundWorker();
        registerNetworkCallback();

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(Color.parseColor("#020617"));

        webView = new WebView(this);
        webView.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f));
        webView.setBackgroundColor(Color.parseColor("#020617"));
        layout.addView(webView);

        try {
            bannerAd = new AdView(this);
            bannerAd.setAdUnitId(BANNER_ID);
            bannerAd.setAdSize(AdSize.BANNER);
            layout.addView(bannerAd, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            bannerAd.loadAd(new AdRequest.Builder().build());
        } catch (Exception e) {}

        setContentView(layout);

        try {
            WebView.setWebContentsDebuggingEnabled(false);
            WebSettings s = webView.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setAllowFileAccess(false);
            s.setAllowContentAccess(false);
            s.setAllowFileAccessFromFileURLs(true);
            s.setAllowUniversalAccessFromFileURLs(false);
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            s.setCacheMode(WebSettings.LOAD_DEFAULT);
            s.setLoadsImagesAutomatically(true);
            s.setMediaPlaybackRequiresUserGesture(false);
            s.setGeolocationEnabled(false);
            s.setSupportMultipleWindows(false);

            webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
            webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            webView.addJavascriptInterface(new Bridge(), "AndroidBridge");
            webView.setWebViewClient(new WebViewClient() {
                @Override
                public boolean shouldOverrideUrlLoading(WebView view, String url) {
                    if (url != null && !url.startsWith("file://") && !url.startsWith("about:")) {
                        if (url.contains("t.me/") || url.contains("telegram")) {
                            openTelegram(url);
                        } else {
                            openUrl(url);
                        }
                        return true;
                    }
                    return false;
                }
            });
            webView.setWebChromeClient(new WebChromeClient());
            webView.loadUrl("file:///android_asset/index.html");
        } catch (Exception e) {}

        try {
            MobileAds.initialize(this, status -> {
                loadInterstitial();
                loadRewarded();
                loadAppOpen();
            });
        } catch (Exception e) {}
    }

    private void showTamperScreen() {
        try {
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            box.setBackgroundColor(Color.parseColor("#020617"));
            box.setPadding(64, 64, 64, 64);
            TextView t1 = new TextView(this);
            t1.setText("تعذر الفتح");
            t1.setTextColor(Color.parseColor("#f87171"));
            t1.setTextSize(30);
            t1.setTypeface(null, Typeface.BOLD);
            t1.setGravity(Gravity.CENTER);
            TextView t2 = new TextView(this);
            t2.setText("تم التلاعب بالتطبيق\n\nيرجى تحميل النسخة الأصلية من قناة التطبيق الرسمية");
            t2.setTextColor(Color.parseColor("#e2e8f0"));
            t2.setTextSize(17);
            t2.setGravity(Gravity.CENTER);
            t2.setPadding(0, 28, 0, 0);
            box.addView(t1);
            box.addView(t2);
            setContentView(box);
        } catch (Exception e) {}
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try { finishAndRemoveTask(); } catch (Exception e) { finish(); }
        }, 3500);
    }

    private void requestNotificationPermission() {
        try {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 101);
            }
        } catch (Exception e) {}
    }

    private void scheduleBackgroundWorker() {
        try {
            UpdateReceiver.schedule(this);
        } catch (Exception e) {}
    }

    private String ensureDeviceId() {
        SharedPreferences sp = getSharedPreferences("alsher", MODE_PRIVATE);
        String id = sp.getString("device_id", "");
        if (id == null || id.isEmpty()) {
            try { id = Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID); } catch (Exception e) {}
            if (id == null || id.isEmpty() || id.equals("9774d56d682e549c")) {
                id = "dev_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            }
            sp.edit().putString("device_id", id).apply();
        }
        return id;
    }

    private void handleLaunchIntent(Intent intent) {
        if (intent == null) return;
        try {
            String action = intent.getStringExtra("open_action");
            String reportId = intent.getStringExtra("report_id");
            if (action == null || action.isEmpty()) return;
            JSONObject o = new JSONObject();
            o.put("type", action);
            if (reportId != null) o.put("reportId", reportId);
            launchActionJson = o.toString();
        } catch (Exception e) {}
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleLaunchIntent(intent);
        js("window.onLaunchAction && onLaunchAction()");
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyImmersive();
        if (pendingInstall && Build.VERSION.SDK_INT >= 26 && getPackageManager().canRequestPackageInstalls()) {
            pendingInstall = false;
            File f = new File(getCacheDir(), "update.apk");
            if (f.exists() && doInstall(f)) js("window.onInstallStarted && onInstallStarted()");
        }
        js("window.onAppResume && onAppResume()");
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Load an app open ad while the app is in the background (AdMob guidance).
        if (!appOpenShown) loadAppOpen();
    }

    @Override
    protected void onDestroy() {
        try {
            if (netCallback != null) {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null) cm.unregisterNetworkCallback(netCallback);
            }
        } catch (Exception e) {}
        try { if (bannerAd != null) bannerAd.destroy(); } catch (Exception e) {}
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyImmersive();
    }

    private void js(final String code) {
        runOnUiThread(() -> {
            try { if (webView != null) webView.evaluateJavascript(code, null); } catch (Exception e) {}
        });
    }

    private void registerNetworkCallback() {
        if (Build.VERSION.SDK_INT < 24) return;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            netCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    js("window.onNetworkChanged && onNetworkChanged(true)");
                }
                @Override
                public void onLost(Network network) {
                    js("window.onNetworkChanged && onNetworkChanged(" + (isOnline() ? "true" : "false") + ")");
                }
            };
            cm.registerDefaultNetworkCallback(netCallback);
        } catch (Exception e) {}
    }

    private boolean isOnline() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network n = cm.getActiveNetwork();
                if (n == null) return false;
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
            } else {
                NetworkInfo ni = cm.getActiveNetworkInfo();
                return ni != null && ni.isConnected();
            }
        } catch (Exception e) {
            return false;
        }
    }

    // Check if a VPN network is active on the device
    private boolean isVpnActive() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network[] nets = cm.getAllNetworks();
                if (nets != null) {
                    for (Network n : nets) {
                        NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                        if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return true;
                    }
                }
            } else {
                NetworkInfo ni = cm.getNetworkInfo(ConnectivityManager.TYPE_VPN);
                if (ni != null && ni.isConnected()) return true;
            }
        } catch (Exception e) {}
        return false;
    }

    private JSONObject getJwtPayload() {
        try {
            String idToken = cookies.get("egy_student_id_token");
            if (idToken == null || idToken.isEmpty()) return null;
            String[] parts = idToken.split("\\.");
            if (parts == null || parts.length < 2) return null;
            String payload = parts[1];
            int padLen = (4 - payload.length() % 4) % 4;
            StringBuilder padded = new StringBuilder(payload);
            for (int i = 0; i < padLen; i++) padded.append("=");
            byte[] decoded;
            try {
                decoded = android.util.Base64.decode(padded.toString(), android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP);
            } catch (Exception e) {
                decoded = android.util.Base64.decode(padded.toString(), android.util.Base64.URL_SAFE | android.util.Base64.NO_PADDING);
            }
            return new JSONObject(new String(decoded, "UTF-8"));
        } catch (Exception e) {
            Log.e("JWT", "Err: " + e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    private void applyImmersive() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        );
    }

    // Open the Telegram app if it is installed, otherwise open the link in a browser
    private void openTelegram(String url) {
        if (url == null) return;
        String[] pkgs = { "org.telegram.messenger", "org.telegram.messenger.web", "org.telegram.plus", "org.thunderdog.challegram" };
        for (String pkg : pkgs) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                i.setPackage(pkg);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return;
            } catch (Exception e) {}
        }
        openUrl(url);
    }

    private void openUrl(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {}
    }

    // ---------------- Ads ----------------
    private void loadInterstitial() {
        if (loadingInt || interstitialAd != null) return;
        loadingInt = true;
        try {
            InterstitialAd.load(this, INTERSTITIAL_ID, new AdRequest.Builder().build(), new InterstitialAdLoadCallback() {
                @Override public void onAdLoaded(InterstitialAd ad) {
                    interstitialAd = ad;
                    loadingInt = false;
                    if (wantInterstitial && !isFinishing()) {
                        wantInterstitial = false;
                        showInterstitialNow();
                    }
                }
                @Override public void onAdFailedToLoad(LoadAdError e) {
                    loadingInt = false;
                    wantInterstitial = false;
                    retryHandler.postDelayed(() -> loadInterstitial(), 15000);
                }
            });
        } catch (Exception e) { loadingInt = false; }
    }

    private void showInterstitialNow() {
        try {
            if (interstitialAd == null || isFinishing()) return;
            final InterstitialAd ad = interstitialAd;
            interstitialAd = null;
            ad.setFullScreenContentCallback(new FullScreenContentCallback() {
                @Override public void onAdDismissedFullScreenContent() { loadInterstitial(); }
                @Override public void onAdFailedToShowFullScreenContent(AdError e) { loadInterstitial(); }
            });
            ad.show(this);
        } catch (Exception e) { loadInterstitial(); }
    }

    private void loadRewarded() {
        if (loadingRew || rewardedAd != null) return;
        loadingRew = true;
        try {
            RewardedAd.load(this, REWARDED_ID, new AdRequest.Builder().build(), new RewardedAdLoadCallback() {
                @Override public void onAdLoaded(RewardedAd ad) { rewardedAd = ad; loadingRew = false; }
                @Override public void onAdFailedToLoad(LoadAdError e) {
                    loadingRew = false;
                    retryHandler.postDelayed(() -> loadRewarded(), 15000);
                }
            });
        } catch (Exception e) { loadingRew = false; }
    }

    private void loadAppOpen() {
        if (loadingAppOpen || appOpenAd != null) return;
        loadingAppOpen = true;
        try {
            AppOpenAd.load(this, APP_OPEN_ID, new AdRequest.Builder().build(), new AppOpenAd.AppOpenAdLoadCallback() {
                @Override public void onAdLoaded(AppOpenAd ad) {
                    appOpenAd = ad;
                    loadingAppOpen = false;
                    if (appOpenWanted && !appOpenShown && !isFinishing()) {
                        appOpenWanted = false;
                        showAppOpenNow();
                    }
                }
                @Override public void onAdFailedToLoad(LoadAdError e) {
                    loadingAppOpen = false;
                    retryHandler.postDelayed(() -> loadAppOpen(), 10000);
                }
            });
        } catch (Exception e) { loadingAppOpen = false; }
    }

    private void showAppOpenNow() {
        try {
            if (appOpenAd == null || appOpenShown || isFinishing()) return;
            final AppOpenAd ad = appOpenAd;
            appOpenAd = null;
            appOpenShown = true;
            ad.setFullScreenContentCallback(new FullScreenContentCallback() {
                @Override public void onAdDismissedFullScreenContent() {
                    appOpenAd = null;
                    loadAppOpen();
                }
                @Override public void onAdFailedToShowFullScreenContent(AdError e) {
                    appOpenAd = null;
                    loadAppOpen();
                }
            });
            ad.show(this);
        } catch (Exception e) { loadAppOpen(); }
    }

    // ---------------- Update install ----------------
    private boolean doInstall(File f) {
        try {
            Uri apkUri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(apkUri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public class Bridge {
        @JavascriptInterface
        public void setCookie(String name, String value) {
            if (name != null && !name.isEmpty()) cookies.put(name, value == null ? "" : value);
        }

        @JavascriptInterface
        public void clearCookies() { cookies.clear(); }

        @JavascriptInterface
        public String getLastCookies() { return serializeCookies(); }

        @JavascriptInterface
        public boolean isVpnActive() {
            return MainActivity.this.isVpnActive();
        }

        @JavascriptInterface
        public String getServerUrl() { return BuildConfig.SERVER_URL; }

        @JavascriptInterface
        public int getVersionCode() { return BuildConfig.VERSION_CODE; }

        @JavascriptInterface
        public String getVersionName() { return BuildConfig.VERSION_NAME; }

        @JavascriptInterface
        public String getDeviceId() { return ensureDeviceId(); }

        @JavascriptInterface
        public boolean isOnline() { return MainActivity.this.isOnline(); }

        @JavascriptInterface
        public long getLastNotifId() {
            return getSharedPreferences("alsher", MODE_PRIVATE).getLong("last_notif_id", 0);
        }

        @JavascriptInterface
        public void setLastNotifId(long id) {
            getSharedPreferences("alsher", MODE_PRIVATE).edit().putLong("last_notif_id", id).apply();
        }

        @JavascriptInterface
        public void showSystemNotification(String title, String body, String openAction, String reportId) {
            int nid = (int) (5000 + (System.currentTimeMillis() % 200000));
            String action = (openAction == null || openAction.isEmpty()) ? "notifications" : openAction;
            Notifier.show(getApplicationContext(), title, body, action, reportId, nid);
        }

        @JavascriptInterface
        public void toast(final String msg) {
            runOnUiThread(() -> {
                try { Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show(); } catch (Exception e) {}
            });
        }

        @JavascriptInterface
        public String consumeLaunchAction() {
            String s = launchActionJson;
            launchActionJson = "{}";
            return s;
        }

        @JavascriptInterface
        public void downloadUpdate(final String url, final long expectedSize) {
            if (downloading) return;
            downloading = true;
            new Thread(() -> {
                HttpURLConnection conn = null;
                FileOutputStream fos = null;
                try {
                    File out = new File(getCacheDir(), "update.apk");
                    if (out.exists()) out.delete();
                    URL u = new URL(url);
                    conn = (HttpURLConnection) u.openConnection();
                    conn.setInstanceFollowRedirects(true);
                    conn.setConnectTimeout(20000);
                    conn.setReadTimeout(60000);
                    conn.setUseCaches(false);
                    conn.setRequestProperty("Connection", "keep-alive");
                    conn.setRequestProperty("Accept-Encoding", "identity");
                    int code = conn.getResponseCode();
                    if (code != 200) throw new Exception("HTTP " + code);
                    long total = conn.getContentLength();
                    if (total <= 0) total = expectedSize;
                    InputStream is = conn.getInputStream();
                    fos = new FileOutputStream(out);
                    byte[] buf = new byte[262144];
                    int n;
                    long done = 0;
                    long lastSent = 0;
                    while ((n = is.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                        done += n;
                        long now = System.currentTimeMillis();
                        if (now - lastSent > 120 || (total > 0 && done >= total)) {
                            lastSent = now;
                            final long d = done, t = total;
                            js("window.onUpdateProgress && onUpdateProgress(" + d + "," + t + ")");
                        }
                    }
                    fos.flush();
                    fos.close();
                    fos = null;
                    is.close();
                    if (total > 0 && done != total) throw new Exception("incomplete");
                    final String path = out.getAbsolutePath();
                    js("window.onUpdateDone && onUpdateDone(" + JSONObject.quote(path) + ")");
                } catch (Exception e) {
                    final String msg = e.getMessage() != null ? e.getMessage() : "download_failed";
                    js("window.onUpdateError && onUpdateError(" + JSONObject.quote(msg) + ")");
                } finally {
                    try { if (fos != null) fos.close(); } catch (Exception e) {}
                    if (conn != null) conn.disconnect();
                    downloading = false;
                }
            }).start();
        }

        @JavascriptInterface
        public String installUpdate() {
            File f = new File(getCacheDir(), "update.apk");
            if (!f.exists() || f.length() < 1024) return "no_file";
            if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
                pendingInstall = true;
                runOnUiThread(() -> {
                    try {
                        Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()));
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(i);
                    } catch (Exception e) {
                        try {
                            startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        } catch (Exception e2) {}
                    }
                });
                return "need_permission";
            }
            return doInstall(f) ? "installing" : "failed";
        }

        @JavascriptInterface
        public String getAvailableCourses() {
            org.json.JSONArray out = new org.json.JSONArray();
            try {
                JSONObject json = getJwtPayload();
                if (json == null) return out.toString();
                java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
                JSONObject sel = json.optJSONObject("selected_course");
                if (sel != null) {
                    String cid = sel.optString("content_id", "");
                    if (!cid.isEmpty()) ids.add(cid);
                }
                org.json.JSONArray avail = json.optJSONArray("available_courses");
                if (avail != null) {
                    for (int i = 0; i < avail.length(); i++) {
                        JSONObject c = avail.optJSONObject(i);
                        if (c == null) continue;
                        String cid = c.optString("content_id", "");
                        if (!cid.isEmpty() && !cid.contains("trial")) ids.add(cid);
                    }
                }
                String perms = json.optString("permissions", "");
                if (perms.contains("python_short")) ids.add("python_short_ar");
                if (perms.contains("python") && !perms.contains("python_short")) ids.add("python_ar");
                if (perms.contains("javascript")) ids.add("javascript_ar");
                for (String s : ids) out.put(s);
            } catch (Exception e) {}
            return out.toString();
        }

        @JavascriptInterface
        public String getCurrentCourseId() {
            try {
                JSONObject json = getJwtPayload();
                if (json != null) {
                    JSONObject sel = json.optJSONObject("selected_course");
                    if (sel != null) {
                        String cid = sel.optString("content_id", "");
                        if (!cid.isEmpty()) return cid;
                    }
                }

                String selected = cookies.get("student_selected_content_id");
                if (selected != null && !selected.isEmpty()) return selected;

                if (json == null) return "";

                String perms = json.optString("permissions", "");
                if (perms.contains("python_short")) return "python_short_ar";
                if (perms.contains("python")) return "python_ar";
                if (perms.contains("javascript")) return "javascript_ar";

                org.json.JSONArray avail = json.optJSONArray("available_courses");
                if (avail != null && avail.length() > 0) {
                    for (int i = 0; i < avail.length(); i++) {
                        JSONObject c = avail.getJSONObject(i);
                        String cid = c.optString("content_id", "");
                        if (!cid.isEmpty() && !cid.contains("trial")) return cid;
                    }
                    return avail.getJSONObject(0).optString("content_id", "");
                }
            } catch (Exception e) {
                Log.e("CourseId", "Err: " + e.getMessage());
            }
            return "";
        }

        @JavascriptInterface
        public void openTelegram(String url) {
            runOnUiThread(() -> MainActivity.this.openTelegram(url));
        }

        @JavascriptInterface
        public void showAppOpenAd() {
            runOnUiThread(() -> {
                try {
                    appOpenWanted = true;
                    if (appOpenAd != null) {
                        appOpenWanted = false;
                        showAppOpenNow();
                    } else {
                        loadAppOpen();
                    }
                } catch (Exception e) {}
            });
        }

        @JavascriptInterface
        public void showInterstitial() {
            runOnUiThread(() -> {
                try {
                    if (interstitialAd != null) {
                        showInterstitialNow();
                    } else {
                        wantInterstitial = true;
                        loadInterstitial();
                    }
                } catch (Exception e) {}
            });
        }

        @JavascriptInterface
        public void showRewarded() {
            runOnUiThread(() -> {
                try {
                    if (rewardedAd != null) {
                        rewardedAd.show(MainActivity.this, r -> webView.evaluateJavascript("onRewardEarned()", null));
                        rewardedAd = null;
                        loadRewarded();
                    } else {
                        webView.evaluateJavascript("onRewardEarned()", null);
                    }
                } catch (Exception e) {
                    try { webView.evaluateJavascript("onRewardEarned()", null); } catch (Exception e2) {}
                }
            });
        }

        @JavascriptInterface
        public String request(String method, String urlStr, String body) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(urlStr);
                int redirects = 0;
                int maxRedirects = 10;
                int code = 0;
                String finalMethod = method;
                String finalBody = body;
                StringBuilder responseBody = new StringBuilder();
                StringBuilder debugInfo = new StringBuilder();
                String finalXCache = null;

                while (redirects <= maxRedirects) {
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod(finalMethod);
                    conn.setInstanceFollowRedirects(false);
                    conn.setUseCaches(false);
                    conn.setConnectTimeout(20000);
                    conn.setReadTimeout(20000);
                    conn.setRequestProperty("Content-Type", "application/json");
                    conn.setRequestProperty("Accept", "*/*");
                    conn.setRequestProperty("Origin", "https://" + url.getHost());
                    conn.setRequestProperty("Referer", "https://" + url.getHost() + "/");
                    conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
                    conn.setRequestProperty("X-Requested-With", "mark.via.gp");

                    String cookieStr = serializeCookies();
                    boolean hasCookies = !cookieStr.isEmpty();
                    if (hasCookies) conn.setRequestProperty("Cookie", cookieStr);

                    boolean hasBody = finalBody != null && !finalBody.isEmpty();
                    boolean canSendBody = finalMethod.equals("POST") || finalMethod.equals("PUT") || finalMethod.equals("DELETE");
                    if (hasBody && canSendBody) {
                        conn.setDoOutput(true);
                        OutputStream os = conn.getOutputStream();
                        os.write(finalBody.getBytes("UTF-8"));
                        os.flush();
                        os.close();
                    }

                    code = conn.getResponseCode();
                    finalXCache = conn.getHeaderField("x-cache");

                    Map<String, List<String>> headers = conn.getHeaderFields();
                    for (Map.Entry<String, List<String>> e : headers.entrySet()) {
                        if (e.getKey() != null && e.getKey().equalsIgnoreCase("set-cookie")) {
                            for (String c : e.getValue()) mergeCookie(c);
                        }
                    }

                    responseBody = new StringBuilder();
                    try {
                        InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
                        if (is != null) {
                            BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
                            String line;
                            while ((line = br.readLine()) != null) responseBody.append(line);
                            br.close();
                        }
                    } catch (Exception e) {}

                    boolean isRedirect = code >= 300 && code < 400;
                    String location = isRedirect ? conn.getHeaderField("Location") : null;
                    boolean hasLocation = location != null && !location.isEmpty();

                    if (isRedirect && hasLocation) {
                        debugInfo.append("R").append(redirects).append("[").append(code).append("]");

                        URL newUrl;
                        if (location.startsWith("http://") || location.startsWith("https://")) {
                            newUrl = new URL(location);
                        } else if (location.startsWith("/")) {
                            String portStr = url.getPort() != -1 ? ":" + url.getPort() : "";
                            newUrl = new URL(url.getProtocol() + "://" + url.getHost() + portStr + location);
                        } else {
                            newUrl = new URL(url, location);
                        }
                        url = newUrl;

                        if (code == 301 || code == 302 || code == 303) {
                            finalMethod = "GET";
                            finalBody = null;
                        }

                        redirects++;
                        conn.disconnect();
                        continue;
                    }

                    break;
                }

                String respStr = responseBody.toString();
                String respLower = respStr.toLowerCase();
                String cacheLower = finalXCache == null ? "" : finalXCache.toLowerCase();
                boolean countryBlock = code == 403 && (cacheLower.contains("error from cloudfront")
                    || respLower.contains("block access from your country")
                    || respLower.contains("cloudfront distribution is configured"));
                return "{\"status\":" + code + ",\"body\":" + JSONObject.quote(respStr) + ",\"debug\":" + JSONObject.quote(debugInfo.toString()) + ",\"countryBlock\":" + countryBlock + "}";
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                return "{\"status\":0,\"body\":" + JSONObject.quote("{\"error\":\"" + msg + "\"}") + ",\"debug\":\"\",\"countryBlock\":false}";
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
    }

    private void mergeCookie(String setCookie) {
        if (setCookie == null) return;
        String[] parts = setCookie.split(";");
        String pair = parts[0].trim();
        int eq = pair.indexOf('=');
        if (eq <= 0) return;
        String name = pair.substring(0, eq).trim();
        String value = pair.substring(eq + 1).trim();
        if (name.isEmpty()) return;

        boolean isDelete = false;
        for (int i = 1; i < parts.length; i++) {
            String attr = parts[i].trim().toLowerCase();
            if (attr.equals("max-age=0") || attr.startsWith("max-age=-")) {
                isDelete = true;
                break;
            }
        }

        if (isDelete) {
            cookies.remove(name);
        } else {
            cookies.put(name, value);
        }
    }

    private String serializeCookies() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : cookies.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append("=").append(e.getValue());
        }
        return sb.toString();
    }
}

package com.qureo.premium;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import com.google.android.gms.ads.*;
import com.google.android.gms.ads.appopen.AppOpenAd;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends Activity {
    private WebView webView;
    private AdView bannerAd;
    private InterstitialAd interstitialAd;
    private RewardedAd rewardedAd;
    private AppOpenAd appOpenAd = null;
    private boolean isLoadingAppOpen = false;
    private boolean appOpenShown = false;
    
    private final Map<String, String> cookies = new LinkedHashMap<>();
    private final String BANNER_ID = "ca-app-pub-4776915813805093/2834244871";
    private final String INTERSTITIAL_ID = "ca-app-pub-4776915813805093/2257987818";
    private final String REWARDED_ID = "ca-app-pub-4776915813805093/9806847330";
    private final String APP_OPEN_ID = "ca-app-pub-4776915813805093/3524189218";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);

        try {
            bannerAd = new AdView(this);
            bannerAd.setAdUnitId(BANNER_ID);
            bannerAd.setAdSize(AdSize.BANNER);
            layout.addView(bannerAd, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            bannerAd.loadAd(new AdRequest.Builder().build());
        } catch (Exception e) {}

        webView = new WebView(this);
        webView.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f));
        layout.addView(webView);
        setContentView(layout);

        try {
            WebSettings s = webView.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setAllowFileAccessFromFileURLs(true);
            s.setAllowUniversalAccessFromFileURLs(true);
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
            s.setMediaPlaybackRequiresUserGesture(false);

            webView.addJavascriptInterface(new Bridge(), "AndroidBridge");
            webView.setWebViewClient(new WebViewClient());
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

    private void loadInterstitial() {
        try {
            InterstitialAd.load(this, INTERSTITIAL_ID, new AdRequest.Builder().build(), new InterstitialAdLoadCallback() {
                @Override public void onAdLoaded(InterstitialAd ad) { interstitialAd = ad; }
                @Override public void onAdFailedToLoad(LoadAdError error) { }
            });
        } catch (Exception e) {}
    }

    private void loadRewarded() {
        try {
            RewardedAd.load(this, REWARDED_ID, new AdRequest.Builder().build(), new RewardedAdLoadCallback() {
                @Override public void onAdLoaded(RewardedAd ad) { rewardedAd = ad; }
                @Override public void onAdFailedToLoad(LoadAdError error) { }
            });
        } catch (Exception e) {}
    }

    private void loadAppOpen() {
        if (isLoadingAppOpen || appOpenAd != null) return;
        isLoadingAppOpen = true;
        try {
            AppOpenAd.load(this, APP_OPEN_ID, new AdRequest.Builder().build(), new AppOpenAd.AppOpenAdLoadCallback() {
                @Override public void onAdLoaded(AppOpenAd ad) { appOpenAd = ad; isLoadingAppOpen = false; }
                @Override public void onAdFailedToLoad(LoadAdError error) { isLoadingAppOpen = false; }
            });
        } catch (Exception e) { isLoadingAppOpen = false; }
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
        public void showAppOpenAd() {
            runOnUiThread(() -> {
                try {
                    if (appOpenAd != null && !appOpenShown) {
                        appOpenShown = true;
                        appOpenAd.show(MainActivity.this);
                        appOpenAd = null;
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
                        interstitialAd.show(MainActivity.this);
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
                        rewardedAd.show(MainActivity.this, rewardItem -> 
                            webView.evaluateJavascript("onRewardEarned()", null)
                        );
                        loadRewarded();
                    } else {
                        webView.evaluateJavascript("onRewardEarned()", null);
                    }
                } catch (Exception e) {
                    webView.evaluateJavascript("onRewardEarned()", null);
                }
            });
        }

        @JavascriptInterface
        public String request(String method, String urlStr, String body) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(urlStr);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod(method);
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(15000);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setRequestProperty("Accept", "*/*");
                conn.setRequestProperty("Origin", "https://" + url.getHost());
                conn.setRequestProperty("Referer", "https://" + url.getHost() + "/");
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
                conn.setRequestProperty("X-Requested-With", "mark.via.gp");

                String cookieStr = serializeCookies();
                if (!cookieStr.isEmpty()) conn.setRequestProperty("Cookie", cookieStr);

                if (body != null && !body.isEmpty() && (method.equals("POST") || method.equals("PUT"))) {
                    conn.setDoOutput(true);
                    OutputStream os = conn.getOutputStream();
                    os.write(body.getBytes("UTF-8"));
                    os.flush();
                    os.close();
                }

                int code = conn.getResponseCode();
                Map<String, List<String>> headers = conn.getHeaderFields();
                List<String> setCookies = headers.get("Set-Cookie");
                if (setCookies == null) setCookies = headers.get("set-cookie");
                if (setCookies != null) for (String c : setCookies) mergeCookie(c);

                InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
                StringBuilder sb = new StringBuilder();
                if (is != null) {
                    BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                    br.close();
                }
                return "{\"status\":" + code + ",\"body\":" + JSONObject.quote(sb.toString()) + "}";
            } catch (Exception e) {
                return "{\"status\":0,\"body\":" + JSONObject.quote("{\"error\":\"" + e.getMessage() + "\"}") + "}";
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
        cookies.put(name, value);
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

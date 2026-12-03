package com.ahmed.ultimate;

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
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;

public class MainActivity extends Activity {
    private WebView webView;
    private AdView bannerAd;
    private InterstitialAd interstitialAd;
    private RewardedAd rewardedAd;
    
    private final String BANNER_ID = "ca-app-pub-4776915813805093/2834244871";
    private final String INTERSTITIAL_ID = "ca-app-pub-4776915813805093/2257987818";
    private final String REWARDED_ID = "ca-app-pub-4776915813805093/9806847330";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);

        // إعلان البانر
        try {
            bannerAd = new AdView(this);
            bannerAd.setAdUnitId(BANNER_ID);
            bannerAd.setAdSize(AdSize.BANNER);
            layout.addView(bannerAd, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            bannerAd.loadAd(new AdRequest.Builder().build());
        } catch (Exception e) {}

        // الـ WebView (محمي من الكراش)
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

            webView.addJavascriptInterface(new WebBridge(), "AndroidBridge");
            webView.setWebViewClient(new WebViewClient());
            webView.setWebChromeClient(new WebChromeClient());
            webView.loadUrl("file:///android_asset/index.html");
        } catch (Exception e) {}

        // إعلانات تانية
        try {
            MobileAds.initialize(this, status -> {
                InterstitialAd.load(this, INTERSTITIAL_ID, new AdRequest.Builder().build(), new InterstitialAdLoadCallback() {
                    @Override public void onAdLoaded(InterstitialAd ad) { interstitialAd = ad; }
                    @Override public void onAdFailedToLoad(LoadAdError error) {}
                });
                RewardedAd.load(this, REWARDED_ID, new AdRequest.Builder().build(), new RewardedAdLoadCallback() {
                    @Override public void onAdLoaded(RewardedAd ad) { rewardedAd = ad; }
                    @Override public void onAdFailedToLoad(LoadAdError error) {}
                });
            });
        } catch (Exception e) {}
    }

    public class WebBridge {
        @JavascriptInterface
        public void showInterstitial() {
            runOnUiThread(() -> {
                try {
                    if (interstitialAd != null) {
                        interstitialAd.show(MainActivity.this);
                        InterstitialAd.load(MainActivity.this, INTERSTITIAL_ID, new AdRequest.Builder().build(), new InterstitialAdLoadCallback() {
                            @Override public void onAdLoaded(InterstitialAd ad) { interstitialAd = ad; }
                            @Override public void onAdFailedToLoad(LoadAdError error) {}
                        });
                    }
                } catch (Exception e) {}
            });
        }

        @JavascriptInterface
        public void showRewarded() {
            runOnUiThread(() -> {
                try {
                    if (rewardedAd != null) {
                        rewardedAd.show(MainActivity.this, rewardItem -> {
                            webView.evaluateJavascript("onRewardEarned()", null);
                        });
                        RewardedAd.load(MainActivity.this, REWARDED_ID, new AdRequest.Builder().build(), new RewardedAdLoadCallback() {
                            @Override public void onAdLoaded(RewardedAd ad) { rewardedAd = ad; }
                            @Override public void onAdFailedToLoad(LoadAdError error) {}
                        });
                    } else {
                        webView.evaluateJavascript("onRewardEarned()", null);
                    }
                } catch (Exception e) {}
            });
        }
        
        @JavascriptInterface
        public void downloadApp(String url) {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                startActivity(intent);
            } catch (Exception e) {}
        }
    }
}

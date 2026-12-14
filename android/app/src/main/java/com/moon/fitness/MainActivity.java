package com.moon.fitness;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

public class MainActivity extends Activity {

    private WebView mWebView;
    private Vibrator mVibrator;

    private static final String APP_URL = "file:///android_asset/index.html";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Immersive Pitch-Black Status Bar & Navigation
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LOW_PROFILE);

        mWebView = new WebView(this);
        setContentView(mWebView);

        mVibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);

        WebSettings settings = mWebView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccessFromFileURLs(true);
        settings.setAllowUniversalAccessFromFileURLs(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setUserAgentString("Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36 MoonFitnessOS/1.0");

        mWebView.addJavascriptInterface(new MoonNativeBridge(), "MoonNative");

        mWebView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return false;
            }
        });

        mWebView.setWebChromeClient(new WebChromeClient());

        // Resume background monitor service if Instagram Blocker was enabled
        if (InstagramBlockerManager.isBlockerEnabled(this)) {
            InstagramBlockerManager.setBlockerEnabled(this, true);
        }

        // Strictly load the authentic bundled Moon Fitness OS assets
        mWebView.loadUrl(APP_URL);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        InstagramBlockOverlayManager.dismissOverlay();
        if (intent != null && intent.getBooleanExtra("from_instagram_blocker", false)) {
            Toast.makeText(this, "🛡️ Instagram blocked by Project Moon Focus Shield", Toast.LENGTH_SHORT).show();
        }
        notifyWebViewBlockerStatusChanged();
    }

    @Override
    protected void onResume() {
        super.onResume();
        InstagramBlockOverlayManager.dismissOverlay();
        notifyWebViewBlockerStatusChanged();
    }

    private void notifyWebViewBlockerStatusChanged() {
        if (mWebView != null) {
            mWebView.post(() -> {
                try {
                    mWebView.evaluateJavascript(
                            "window.dispatchEvent(new CustomEvent('moon-native-blocker-updated'));" +
                            "if (typeof window.refreshNativeInstagramBlockerUI === 'function') window.refreshNativeInstagramBlockerUI();",
                            null
                    );
                } catch (Exception ignored) {
                }
            });
        }
    }

    public class MoonNativeBridge {
        @JavascriptInterface
        public void vibrate(long milliseconds) {
            if (mVibrator != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    mVibrator.vibrate(VibrationEffect.createOneShot(milliseconds, VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    mVibrator.vibrate(milliseconds);
                }
            }
        }

        @JavascriptInterface
        public void showNativeToast(String message) {
            runOnUiThread(() -> Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show());
        }

        @JavascriptInterface
        public boolean isNativeAndroid() {
            return true;
        }

        // --- Native Instagram Blocker Bridge Methods ---

        @JavascriptInterface
        public String getInstagramBlockerStatus() {
            return InstagramBlockerManager.getStatusJson(MainActivity.this);
        }

        @JavascriptInterface
        public boolean isInstagramBlockerEnabled() {
            return InstagramBlockerManager.isBlockerEnabled(MainActivity.this);
        }

        @JavascriptInterface
        public String setInstagramBlockerEnabled(boolean enabled) {
            InstagramBlockerManager.setBlockerEnabled(MainActivity.this, enabled);
            notifyWebViewBlockerStatusChanged();
            return InstagramBlockerManager.getStatusJson(MainActivity.this);
        }

        @JavascriptInterface
        public String setInstagramBlockMode(String mode) {
            InstagramBlockerManager.setBlockMode(MainActivity.this, mode);
            notifyWebViewBlockerStatusChanged();
            return InstagramBlockerManager.getStatusJson(MainActivity.this);
        }

        @JavascriptInterface
        public void requestUsageStatsPermission() {
            InstagramBlockerManager.openUsageStatsSettings(MainActivity.this);
        }

        @JavascriptInterface
        public void requestOverlayPermission() {
            InstagramBlockerManager.openOverlaySettings(MainActivity.this);
        }

        @JavascriptInterface
        public void requestAccessibilityPermission() {
            InstagramBlockerManager.openAccessibilitySettings(MainActivity.this);
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && mWebView.canGoBack()) {
            mWebView.goBack();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}

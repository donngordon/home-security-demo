package com.donn.homesecurity;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.speech.tts.TextToSpeech;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;

import java.util.Locale;

/** Shows the Home Security app full screen, with speech and vibration bridges. */
public class MainActivity extends Activity {

    private WebView web;
    private TextToSpeech tts;
    private ValueCallback<Uri[]> pickCallback;
    private static final int PICK_PHOTO = 41;
    // The app loads the live site, so every change on GitHub reaches the phone the next time the app opens.
    // If there's no internet, it falls back to the copy built into the app.
    private static final String LIVE_URL = "https://donngordon.github.io/home-security-demo/";
    private static final String LIVE_HOST = "donngordon.github.io";
    private static final String LIVE_PATH = "/home-security-demo/";
    private static final String OFFLINE_URL = "file:///android_asset/index.html";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) tts.setLanguage(Locale.US);
        });

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);                 // OWASP M8: the built-in copy loads from android_asset, which still works
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);   // OWASP M5: HTTPS only
        web.setWebViewClient(new WebViewClient() {
            // OWASP M5/M8: only our own site opens inside the app; any other link opens in the phone's browser.
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (isOurs(u)) return false;
                if ("tel".equals(u.getScheme()) || "https".equals(u.getScheme()) || "mailto".equals(u.getScheme())) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (ActivityNotFoundException ignored) { }
                }
                return true;
            }

            // No internet (or the site is down): show the copy built into the app instead.
            @Override
            public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame() && !OFFLINE_URL.equals(view.getUrl())) view.loadUrl(OFFLINE_URL);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            // Lets "Change photo" open the phone's photo picker. Only images, one at a time.
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (pickCallback != null) pickCallback.onReceiveValue(null);
                pickCallback = callback;
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("image/*");
                try {
                    startActivityForResult(Intent.createChooser(pick, "Choose a photo"), PICK_PHOTO);
                } catch (ActivityNotFoundException e) {
                    pickCallback = null;
                    return false;
                }
                return true;
            }
        });
        web.setBackgroundColor(0xFF0D1322);
        // Don't let Android's long-press (text selection, menus) interrupt "hold to unlock".
        web.setLongClickable(false);
        web.setOnLongClickListener(v -> true);
        web.setHapticFeedbackEnabled(false);
        web.addJavascriptInterface(new Bridge(), "AndroidBridge");
        setContentView(web);

        if (savedInstanceState != null) web.restoreState(savedInstanceState);
        else web.loadUrl(LIVE_URL);
    }

    private static boolean isOurs(Uri u) {
        if (u == null) return false;
        if ("file".equals(u.getScheme())) return OFFLINE_URL.equals(u.toString().split("[?#]")[0]);
        String path = u.getPath() == null ? "/" : u.getPath();
        return "https".equals(u.getScheme()) && LIVE_HOST.equalsIgnoreCase(u.getHost()) && (path + "/").startsWith(LIVE_PATH);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == PICK_PHOTO) {
            if (pickCallback != null) {
                Uri[] result = null;
                if (resultCode == RESULT_OK && data != null && data.getData() != null) result = new Uri[] { data.getData() };
                pickCallback.onReceiveValue(result);
                pickCallback = null;
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        web.saveState(outState);
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (tts != null) { tts.stop(); tts.shutdown(); }
        super.onDestroy();
    }

    /** Called from JavaScript as window.AndroidBridge. */
    private class Bridge {
        @JavascriptInterface
        public void speak(String text) {
            if (tts != null) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "briefing");
        }

        @JavascriptInterface
        public void stop() {
            if (tts != null) tts.stop();
        }

        @JavascriptInterface
        public boolean isSpeaking() {
            return tts != null && tts.isSpeaking();
        }

        @JavascriptInterface
        public void vibrate(String patternJson) {
            try {
                JSONArray arr = new JSONArray(patternJson);
                long[] pattern = new long[arr.length() + 1];
                pattern[0] = 0;
                for (int i = 0; i < arr.length(); i++) pattern[i + 1] = arr.getLong(i);
                Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
                if (v == null) return;
                if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(pattern, -1));
                else v.vibrate(pattern, -1);
            } catch (Exception ignored) { }
        }
    }
}

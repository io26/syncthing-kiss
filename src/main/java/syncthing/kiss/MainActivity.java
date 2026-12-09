package syncthing.kiss;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.HttpAuthHandler;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.util.Collections;

/** Shows syncthing's own web GUI full screen. */
public class MainActivity extends Activity {
    private WebView web;
    private volatile boolean waiting;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        web = new WebView(this);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if ("127.0.0.1".equals(uri.getHost())) return false;
                // Docs, forum, GitHub, ... open in the browser.
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (ActivityNotFoundException ignored) {
                }
                return true;
            }

            @Override
            public void onReceivedHttpAuthRequest(WebView view, HttpAuthHandler handler, String host, String realm) {
                // Only reached if "sendBasicAuthPrompt" is enabled in syncthing's advanced GUI settings.
                handler.proceed(SyncthingService.GUI_USER, SyncthingService.guiPassword(MainActivity.this));
            }
        });

        // Targeting Android 15+ draws edge to edge; keep the GUI clear of the system bars.
        FrameLayout root = new FrameLayout(this);
        root.addView(web);
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets i = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout()
                        | android.view.WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return android.view.WindowInsets.CONSUMED;
            });
        }
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!SyncthingService.running) {
            SyncthingService.start(this);
            loadWhenReady();
        } else if (web.getUrl() == null) {
            loadWhenReady();
        }
        askNextPermission();
    }

    /** Waits for the GUI port to open, then loads the GUI, logging in with basic auth. */
    private void loadWhenReady() {
        if (waiting) return;
        waiting = true;
        web.loadData("<p style='font-family:sans-serif;text-align:center;margin-top:40vh'>"
                + getString(R.string.starting) + "</p>", "text/html", "utf-8");
        new Thread(() -> {
            try {
                URL url = new URL(SyncthingService.GUI_URL);
                while (!isDestroyed()) {
                    try (Socket s = new Socket()) {
                        s.connect(new InetSocketAddress(url.getHost(), url.getPort()), 500);
                        break;
                    } catch (Exception e) {
                        Thread.sleep(500);
                    }
                }
            } catch (Exception ignored) {
            }
            runOnUiThread(() -> {
                waiting = false;
                if (isDestroyed()) return;
                String credentials = SyncthingService.GUI_USER + ":" + SyncthingService.guiPassword(this);
                String auth = "Basic " + Base64.encodeToString(credentials.getBytes(), Base64.NO_WRAP);
                // Syncthing answers with a session cookie; later requests use that.
                web.loadUrl(SyncthingService.GUI_URL, Collections.singletonMap("Authorization", auth));
            });
        }).start();
    }

    /**
     * Asks for one missing permission at a time, each only once; returning from
     * the dialog or settings screen calls onResume, which asks for the next one.
     */
    private void askNextPermission() {
        SharedPreferences asked = getSharedPreferences("asked", MODE_PRIVATE);

        if (Build.VERSION.SDK_INT >= 30) {
            if (!Environment.isExternalStorageManager() && once(asked, "storage")) {
                startSettings(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                return;
            }
        } else if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                && once(asked, "storage")) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 0);
            return;
        }

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && once(asked, "notifications")) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 0);
            return;
        }

        if (!getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())
                && once(asked, "battery")) {
            startSettings(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
        }
    }

    private static boolean once(SharedPreferences asked, String key) {
        if (asked.getBoolean(key, false)) return false;
        asked.edit().putBoolean(key, true).apply();
        return true;
    }

    private void startSettings(String action) {
        try {
            startActivity(new Intent(action, Uri.parse("package:" + getPackageName())));
        } catch (ActivityNotFoundException ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        web.destroy();
        super.onDestroy();
    }
}

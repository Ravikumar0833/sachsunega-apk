package com.sachsunega.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.GeolocationPermissions;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

public class MainActivity extends AppCompatActivity {
    private WebView webView;
    private SwipeRefreshLayout swipeRefresh;
    private ProgressBar progressBar;
    private TextView txtCurrentUrl;
    private LinearLayout offlineView;
    private LinearLayout browserToolbar;
    private FrameLayout fullscreenContainer;
    private ImageButton btnBack;
    private ImageButton btnForward;
    private ValueCallback<Uri[]> filePathCallback;
    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private long lastBackPressTime = 0L;

    private final ActivityResultLauncher<Intent> fileChooserLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (filePathCallback == null) return;
                Uri[] results = null;
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Intent data = result.getData();
                    if (data.getClipData() != null) {
                        int count = data.getClipData().getItemCount();
                        results = new Uri[count];
                        for (int i = 0; i < count; i++) {
                            results[i] = data.getClipData().getItemAt(i).getUri();
                        }
                    } else if (data.getData() != null) {
                        results = new Uri[]{data.getData()};
                    }
                }
                filePathCallback.onReceiveValue(results);
                filePathCallback = null;
            });

    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) scheduleNotifications();
            });

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        webView = findViewById(R.id.webView);
        swipeRefresh = findViewById(R.id.swipeRefresh);
        progressBar = findViewById(R.id.progressBar);
        txtCurrentUrl = findViewById(R.id.txtCurrentUrl);
        offlineView = findViewById(R.id.offlineView);
        browserToolbar = findViewById(R.id.browserToolbar);
        fullscreenContainer = findViewById(R.id.fullscreenContainer);
        btnBack = findViewById(R.id.btnBack);
        btnForward = findViewById(R.id.btnForward);
        ImageButton btnHome = findViewById(R.id.btnHome);
        ImageButton btnReload = findViewById(R.id.btnReload);
        ImageButton btnShare = findViewById(R.id.btnShare);
        ImageButton btnClearCache = findViewById(R.id.btnClearCache);
        Button btnRetry = findViewById(R.id.btnRetry);

        browserToolbar.setVisibility(AppConfig.SHOW_TOOLBAR ? View.VISIBLE : View.GONE);
        swipeRefresh.setEnabled(AppConfig.ENABLE_PULL_REFRESH);
        swipeRefresh.setOnRefreshListener(() -> webView.reload());

        btnBack.setOnClickListener(v -> { if (webView.canGoBack()) webView.goBack(); });
        btnForward.setOnClickListener(v -> { if (webView.canGoForward()) webView.goForward(); });
        btnHome.setOnClickListener(v -> loadTargetUrl(AppConfig.WEBSITE_URL));
        btnReload.setOnClickListener(v -> webView.reload());
        btnClearCache.setOnClickListener(v -> {
            webView.clearCache(true);
            webView.clearFormData();
            CookieManager.getInstance().flush();
            Toast.makeText(this, "Cache cleared", Toast.LENGTH_SHORT).show();
            webView.reload();
        });
        btnShare.setOnClickListener(v -> {
            String currentUrl = webView.getUrl() != null ? webView.getUrl() : AppConfig.WEBSITE_URL;
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/plain");
            share.putExtra(Intent.EXTRA_SUBJECT, webView.getTitle());
            share.putExtra(Intent.EXTRA_TEXT, currentUrl);
            startActivity(Intent.createChooser(share, "Share Link"));
        });
        btnRetry.setOnClickListener(v -> {
            if (isOnline()) {
                offlineView.setVisibility(View.GONE);
                webView.reload();
            } else {
                Toast.makeText(this, "Still offline", Toast.LENGTH_SHORT).show();
            }
        });

        setupWebView();

        String initialUrl = getIntent() != null ? getIntent().getStringExtra(AppConfig.EXTRA_TARGET_URL) : null;
        trackNotifClickIfPresent(getIntent());
        loadTargetUrl(isAllowedDomain(initialUrl) ? initialUrl : AppConfig.WEBSITE_URL);

        if (AppConfig.ENABLE_NOTIFICATIONS) {
            initPushNotifications();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null) {
            trackNotifClickIfPresent(intent);
            String targetUrl = intent.getStringExtra(AppConfig.EXTRA_TARGET_URL);
            if (isAllowedDomain(targetUrl)) {
                loadTargetUrl(targetUrl);
            }
        }
    }

    private boolean isAllowedDomain(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        try {
            Uri uri = Uri.parse(url);
            String host = uri.getHost();
            if (host == null) return false;
            host = host.toLowerCase();
            return host.equals("sachsunega.com") || host.endsWith(".sachsunega.com");
        } catch (Exception e) {
            return false;
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(false);
        settings.setSupportZoom(AppConfig.ENABLE_ZOOM);
        settings.setBuiltInZoomControls(AppConfig.ENABLE_ZOOM);
        settings.setDisplayZoomControls(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);

        String defaultUa = settings.getUserAgentString();
        if (defaultUa != null) {
            settings.setUserAgentString(defaultUa.replace("; wv", "") + " SachSunegaAPK/1.0");
        }

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, true);

        webView.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            if (AppConfig.ENABLE_PULL_REFRESH) swipeRefresh.setEnabled(scrollY == 0);
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if ((url.startsWith("http://") || url.startsWith("https://")) && isAllowedDomain(url)) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (ActivityNotFoundException e) {
                    Toast.makeText(MainActivity.this, "No app found to open link", Toast.LENGTH_SHORT).show();
                }
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                progressBar.setVisibility(View.VISIBLE);
                offlineView.setVisibility(View.GONE);
                if (url != null) txtCurrentUrl.setText(url);
                updateNavButtons();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progressBar.setVisibility(View.GONE);
                swipeRefresh.setRefreshing(false);
                if (url != null) txtCurrentUrl.setText(url);
                updateNavButtons();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    swipeRefresh.setRefreshing(false);
                    progressBar.setVisibility(View.GONE);
                    offlineView.setVisibility(View.VISIBLE);
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progressBar.setProgress(newProgress);
                if (newProgress >= 100) progressBar.setVisibility(View.GONE);
            }

            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = callback;
                try {
                    fileChooserLauncher.launch(params.createIntent());
                    return true;
                } catch (ActivityNotFoundException e) {
                    filePathCallback = null;
                    Toast.makeText(MainActivity.this, "File picker unavailable", Toast.LENGTH_SHORT).show();
                    return false;
                }
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) {
                    callback.onCustomViewHidden();
                    return;
                }
                customView = view;
                customViewCallback = callback;
                fullscreenContainer.addView(view);
                fullscreenContainer.setVisibility(View.VISIBLE);
            }

            @Override
            public void onHideCustomView() {
                if (customView == null) return;
                fullscreenContainer.removeView(customView);
                fullscreenContainer.setVisibility(View.GONE);
                if (customViewCallback != null) customViewCallback.onCustomViewHidden();
                customView = null;
                customViewCallback = null;
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                callback.invoke(origin, true, false);
            }
        });

        webView.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) -> {
            try {
                DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
                request.setMimeType(mimetype);
                request.addRequestHeader("cookie", CookieManager.getInstance().getCookie(url));
                request.addRequestHeader("User-Agent", userAgent);
                String fileName = URLUtil.guessFileName(url, contentDisposition, mimetype);
                request.setTitle(fileName);
                request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
                DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                if (dm != null) {
                    dm.enqueue(request);
                    Toast.makeText(MainActivity.this, "Downloading " + fileName, Toast.LENGTH_SHORT).show();
                }
            } catch (Exception e) {
                Toast.makeText(MainActivity.this, "Download failed", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void loadTargetUrl(String url) {
        if (!isOnline()) {
            offlineView.setVisibility(View.VISIBLE);
            return;
        }
        offlineView.setVisibility(View.GONE);
        txtCurrentUrl.setText(url);
        webView.loadUrl(url);
    }

    private void updateNavButtons() {
        btnBack.setAlpha(webView.canGoBack() ? 1.0f : 0.35f);
        btnForward.setAlpha(webView.canGoForward() ? 1.0f : 0.35f);
    }

    private boolean isOnline() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        NetworkInfo info = cm.getActiveNetworkInfo();
        return info != null && info.isConnected();
    }

    private void initPushNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            } else {
                scheduleNotifications();
            }
        } else {
            scheduleNotifications();
        }
        registerDeviceAsync();
    }

    private void scheduleNotifications() {
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();
        int interval = Math.max(15, AppConfig.POLL_INTERVAL_MINUTES);
        PeriodicWorkRequest periodic = new PeriodicWorkRequest.Builder(
                NotificationWorker.class, interval, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build();
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                "sachsunega_push_poll",
                ExistingPeriodicWorkPolicy.KEEP,
                periodic
        );
        WorkManager.getInstance(this).enqueue(
                new OneTimeWorkRequest.Builder(NotificationWorker.class).setConstraints(constraints).build()
        );
    }

    @SuppressLint("HardwareIds")
    private String getAndroidDeviceUid() {
        String id = Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID);
        return id != null ? id : "apk_unknown";
    }

    private void trackNotifClickIfPresent(Intent intent) {
        if (intent == null) return;
        String nid = intent.getStringExtra(AppConfig.EXTRA_NOTIF_ID);
        if (nid == null || nid.isEmpty()) return;
        intent.removeExtra(AppConfig.EXTRA_NOTIF_ID);
        String deviceId = getAndroidDeviceUid();
        new Thread(() -> {
            try {
                String ep = AppConfig.API_BASE_URL + "/track-click?nid=" + Uri.encode(nid) + "&channel=apk&subId=" + Uri.encode(deviceId);
                HttpURLConnection c = (HttpURLConnection) new URL(ep).openConnection();
                c.setConnectTimeout(6000);
                c.setReadTimeout(6000);
                c.getResponseCode();
                c.disconnect();
            } catch (Exception ignored) {
            }
        }).start();
    }

    private void registerDeviceAsync() {
        new Thread(() -> {
            try {
                SharedPreferences prefs = getSharedPreferences("sachsunega_prefs", MODE_PRIVATE);
                String deviceId = getAndroidDeviceUid();
                String endpoint = AppConfig.API_BASE_URL + "/register-apk";
                HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                String payload = "{\"deviceId\":\"" + deviceId + "\",\"model\":\"" + Build.MODEL.replace("\"", "") + "\",\"sdk\":" + Build.VERSION.SDK_INT + "}";
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload.getBytes(StandardCharsets.UTF_8));
                }
                if (conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
                    prefs.edit().putBoolean("device_registered", true).apply();
                }
                conn.disconnect();
            } catch (Exception ignored) {
            }
        }).start();
    }

    @Override
    public void onBackPressed() {
        if (customView != null) {
            if (customViewCallback != null) customViewCallback.onCustomViewHidden();
            fullscreenContainer.removeView(customView);
            fullscreenContainer.setVisibility(View.GONE);
            customView = null;
            return;
        }
        if (webView.canGoBack()) {
            webView.goBack();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastBackPressTime < 2000) {
            super.onBackPressed();
        } else {
            lastBackPressTime = now;
            Toast.makeText(this, "Press back again to exit", Toast.LENGTH_SHORT).show();
        }
    }
}

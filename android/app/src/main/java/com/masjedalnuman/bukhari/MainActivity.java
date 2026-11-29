package com.masjedalnuman.bukhari;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * غلاف WebView لموقع «مجلس رواية صحيح البخاري».
 *
 * لا يوجد أي backend جديد: الصفحة الحية هي نفسها، وكل البيانات تبقى في
 * Google Sheet / Drive عبر نفس Google Apps Script.
 */
public class MainActivity extends AppCompatActivity {

    /** الموقع الحي. */
    private static final String SITE_URL =
            "https://masjed-alnuman.github.io/saheh-albukhari/";

    /** النطاق الوحيد المسموح بالتنقل داخله ومنحه الكاميرا. */
    private static final String SITE_HOST = "masjed-alnuman.github.io";

    private static final String APP_UA_SUFFIX = " BukhariAndroid/1.0";

    private static final int REQ_FILE_CHOOSER = 1001;
    private static final int REQ_CAMERA_PERMISSION = 1002;

    private static final String STATE_WEBVIEW = "bukhari_webview_state";

    private WebView webView;
    private SwipeRefreshLayout swipeRefresh;
    private View errorView;

    @Nullable
    private ValueCallback<Uri[]> filePathCallback;

    @Nullable
    private PermissionRequest pendingPermissionRequest;

    /** هل الصفحة الحالية من نطاق الموقع الموثوق؟ يقرأها جسر التنزيل. */
    private volatile boolean trustedPage = false;

    private boolean pageFailed = false;

    @Nullable
    private Bundle webViewState;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        // إزالة شاشة البداية (SplashTheme) قبل تركيب الواجهة.
        setTheme(R.style.Theme_Bukhari);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        if (savedInstanceState != null) {
            webViewState = savedInstanceState.getBundle(STATE_WEBVIEW);
        }

        webView = findViewById(R.id.webView);
        swipeRefresh = findViewById(R.id.swipeRefresh);
        errorView = findViewById(R.id.errorView);

        configureWindow();
        configureWebView();
        configureSwipeRefresh();

        findViewById(R.id.btnRetry).setOnClickListener(v -> retry());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (webView != null && webView.canGoBack()) {
                    webView.goBack();
                } else {
                    finish();
                }
            }
        });

        if (webViewState != null && webView.restoreState(webViewState) != null) {
            // تمت استعادة الجلسة السابقة.
            String restoredUrl = webView.getUrl();
            trustedPage = isInternal(Uri.parse(restoredUrl == null ? "" : restoredUrl));
        } else {
            webView.loadUrl(SITE_URL);
        }

        swipeRefresh.post(() -> swipeRefresh.setRefreshing(true));
    }

    /** ألوان النظام + احترام شريط الحالة وشريط التنقل ولوحة المفاتيح. */
    private void configureWindow() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(Color.parseColor("#0c0c0c"));
        getWindow().setNavigationBarColor(Color.parseColor("#0c0c0c"));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            getWindow().setStatusBarContrastEnforced(false);
            getWindow().setNavigationBarContrastEnforced(false);
        }

        final View root = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars()
                            | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(
                    bars.left,
                    bars.top,
                    bars.right,
                    Math.max(bars.bottom, ime.bottom));
            return insets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true); // لازمة لقراءة الملفات المختارة من منتقي النظام.
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setUserAgentString(settings.getUserAgentString() + APP_UA_SUFFIX);

        // الموقع داكن أصلاً (color-scheme: dark)؛ لا نريد Force Dark يشوّه الألوان.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            settings.setForceDark(WebSettings.FORCE_DARK_OFF);
        }

        webView.setBackgroundColor(Color.parseColor("#0c0c0c"));
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, true);

        webView.addJavascriptInterface(new DownloadBridge(this), "AndroidDownload");
        webView.setWebViewClient(new AppWebViewClient());
        webView.setWebChromeClient(new AppWebChromeClient());
    }

    private void configureSwipeRefresh() {
        swipeRefresh.setColorSchemeColors(Color.parseColor("#34d399"));
        swipeRefresh.setProgressBackgroundColorSchemeColor(Color.parseColor("#1a1a1a"));
        swipeRefresh.setOnChildScrollUpCallback(
                (parent, child) -> webView.canScrollVertically(-1));
        swipeRefresh.setOnRefreshListener(this::retry);
    }

    /** إعادة تحميل الصفحة الحالية أو الموقع إن لم توجد صفحة. */
    private void retry() {
        pageFailed = false;
        errorView.setVisibility(View.GONE);
        swipeRefresh.setRefreshing(true);

        String current = webView.getUrl();
        if (current == null || current.isEmpty() || current.startsWith("about:")) {
            webView.loadUrl(SITE_URL);
        } else {
            webView.reload();
        }
    }

    boolean isTrustedPage() {
        return trustedPage;
    }

    private static boolean isInternal(@Nullable Uri uri) {
        if (uri == null) {
            return false;
        }
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (!"https".equalsIgnoreCase(scheme) || host == null) {
            return false;
        }
        return SITE_HOST.equalsIgnoreCase(host)
                || ("www." + SITE_HOST).equalsIgnoreCase(host);
    }

    private void openExternal(@Nullable Uri uri) {
        if (uri == null) {
            return;
        }
        String scheme = uri.getScheme();
        scheme = scheme == null ? "" : scheme.toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")
                && !scheme.equals("mailto") && !scheme.equals("tel")) {
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            if (scheme.equals("http") || scheme.equals("https")) {
                intent.addCategory(Intent.CATEGORY_BROWSABLE);
            }
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show();
        }
    }

    private void injectDownloadHook(WebView view) {
        String url = view.getUrl();
        if (url == null || !isInternal(Uri.parse(url))) {
            return;
        }
        view.evaluateJavascript(DownloadBridge.HOOK_JS, null);
    }

    private final class AppWebViewClient extends WebViewClient {

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            if (!request.isForMainFrame()) {
                // تنقّل الإطارات الفرعية (مثل إطارات تسجيل الدخول) لا يُخرج المستخدم
                // من التطبيق؛ حظره قد يكسر تدفقات المصادقة والتضمين داخل الموقع.
                return false;
            }
            if (isInternal(uri)) {
                return false; // نفس النطاق: يبقى داخل التطبيق.
            }
            openExternal(uri); // نطاق خارجي: المتصفح.
            return true;
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            super.onPageStarted(view, url, favicon);
            trustedPage = isInternal(Uri.parse(url == null ? "" : url));
            swipeRefresh.setRefreshing(true);
        }

        @Override
        public void onPageCommitVisible(WebView view, String url) {
            super.onPageCommitVisible(view, url);
            if (isInternal(Uri.parse(url == null ? "" : url))) {
                trustedPage = true;
                // حقن مبكر: قبل أن يبدأ المستخدم أي تنزيل.
                injectDownloadHook(view);
            }
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            super.onPageFinished(view, url);
            swipeRefresh.setRefreshing(false);

            boolean internal = isInternal(Uri.parse(url == null ? "" : url));
            trustedPage = internal;

            if (!pageFailed) {
                errorView.setVisibility(View.GONE);
            }
            if (internal) {
                injectDownloadHook(view);
            }
        }

        @Override
        public void onReceivedError(WebView view,
                                    WebResourceRequest request,
                                    WebResourceError error) {
            if (request.isForMainFrame()) {
                pageFailed = true;
                trustedPage = false;
                swipeRefresh.setRefreshing(false);
                errorView.setVisibility(View.VISIBLE);
            }
        }

        @Override
        public void onReceivedSslError(WebView view,
                                       SslErrorHandler handler,
                                       SslError error) {
            // لا نتجاوز أخطاء الشهادة أبداً.
            handler.cancel();
            Toast.makeText(MainActivity.this, R.string.ssl_error, Toast.LENGTH_LONG).show();
        }
    }

    private final class AppWebChromeClient extends WebChromeClient {

        @Override
        public void onPermissionRequest(final PermissionRequest request) {
            runOnUiThread(() -> handlePermissionRequest(request));
        }

        @Override
        public boolean onShowFileChooser(WebView view,
                                         ValueCallback<Uri[]> callback,
                                         FileChooserParams params) {
            if (filePathCallback != null) {
                filePathCallback.onReceiveValue(null);
            }
            filePathCallback = callback;

            Intent intent = buildFileChooserIntent(params);
            try {
                startActivityForResult(intent, REQ_FILE_CHOOSER);
                return true;
            } catch (ActivityNotFoundException e) {
                filePathCallback = null;
                Toast.makeText(MainActivity.this, R.string.no_file_picker,
                        Toast.LENGTH_SHORT).show();
                return false;
            }
        }
    }

    /**
     * الكاميرا تُمنح فقط لصفحة الموقع نفسها، ولطلب الفيديو فقط
     * (مسح QR). أي نطاق آخر يُرفض.
     */
    private void handlePermissionRequest(PermissionRequest request) {
        if (request == null) {
            return;
        }
        if (!isInternal(request.getOrigin())) {
            safeDeny(request);
            return;
        }

        List<String> wanted = new ArrayList<>();
        for (String resource : request.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) {
                wanted.add(resource);
            }
        }
        if (wanted.isEmpty()) {
            safeDeny(request);
            return;
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            safeGrant(request, wanted.toArray(new String[0]));
        } else {
            // لا نترك طلباً قديماً بانتظار نتيجة لن تصل بعد الآن.
            if (pendingPermissionRequest != null) {
                safeDeny(pendingPermissionRequest);
            }
            pendingPermissionRequest = request;
            requestPermissions(new String[]{Manifest.permission.CAMERA},
                    REQ_CAMERA_PERMISSION);
        }
    }

    private void safeGrant(PermissionRequest request, String[] resources) {
        try {
            request.grant(resources);
        } catch (IllegalStateException e) {
            safeDeny(request);
        }
    }

    private void safeDeny(PermissionRequest request) {
        try {
            request.deny();
        } catch (IllegalStateException ignored) {
            // انتهت صلاحية الطلب (غادر المستخدم الصفحة مثلاً).
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode != REQ_CAMERA_PERMISSION) {
            return;
        }

        PermissionRequest request = pendingPermissionRequest;
        pendingPermissionRequest = null;
        if (request == null) {
            return;
        }

        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;

        if (granted && isInternal(request.getOrigin())) {
            safeGrant(request, new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
        } else {
            safeDeny(request);
            Toast.makeText(this, R.string.camera_denied, Toast.LENGTH_LONG).show();
        }
    }

    private Intent buildFileChooserIntent(WebChromeClient.FileChooserParams params) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);

        List<String> mimes = new ArrayList<>();
        String[] acceptTypes = params != null ? params.getAcceptTypes() : null;
        if (acceptTypes != null) {
            for (String raw : acceptTypes) {
                if (raw == null || raw.trim().isEmpty()) {
                    continue;
                }
                String value = raw.trim().toLowerCase(Locale.ROOT);
                if (value.contains("/")) {
                    if (!mimes.contains(value)) {
                        mimes.add(value);
                    }
                } else {
                    String mime = mimeForExtension(value);
                    if (mime != null && !mimes.contains(mime)) {
                        mimes.add(mime);
                    }
                }
            }
        }

        // بعض مديري الملفات يسمون CSV/JSON بأسماء MIME بديلة.
        addMimeAlias(mimes, "text/csv", "text/comma-separated-values");
        addMimeAlias(mimes, "text/csv", "application/csv");
        addMimeAlias(mimes, "application/json", "text/json");
        addMimeAlias(mimes,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/vnd.ms-excel");

        if (mimes.isEmpty() || mimes.contains("*/*")) {
            intent.setType("*/*");
        } else if (mimes.size() == 1) {
            intent.setType(mimes.get(0));
        } else {
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, mimes.toArray(new String[0]));
        }

        if (params != null
                && params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }

        return Intent.createChooser(intent, getString(R.string.choose_file));
    }

    private static void addMimeAlias(List<String> mimes, String existing, String alias) {
        if (mimes.contains(existing) && !mimes.contains(alias)) {
            mimes.add(alias);
        }
    }

    @Nullable
    private static String mimeForExtension(String extension) {
        switch (extension) {
            case ".xlsx":
                return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case ".xls":
                return "application/vnd.ms-excel";
            case ".csv":
                return "text/csv";
            case ".json":
                return "application/json";
            case ".pdf":
                return "application/pdf";
            case ".png":
                return "image/png";
            case ".jpg":
            case ".jpeg":
                return "image/jpeg";
            case ".txt":
                return "text/plain";
            case ".zip":
                return "application/zip";
            default:
                return null;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        if (requestCode == REQ_FILE_CHOOSER) {
            if (filePathCallback == null) {
                return;
            }
            Uri[] results = null;
            if (resultCode == Activity.RESULT_OK) {
                results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) {
            Bundle state = new Bundle();
            webView.saveState(state);
            outState.putBundle(STATE_WEBVIEW, state);
        }
    }

    @Override
    protected void onPause() {
        if (webView != null) {
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
        }
    }

    @Override
    protected void onDestroy() {
        if (pendingPermissionRequest != null) {
            safeDeny(pendingPermissionRequest);
            pendingPermissionRequest = null;
        }
        if (filePathCallback != null) {
            filePathCallback.onReceiveValue(null);
            filePathCallback = null;
        }
        if (webView != null) {
            webView.removeJavascriptInterface("AndroidDownload");
            webView.setWebChromeClient(null);
            webView.setWebViewClient(null);
            // افصل WebView عن الشجرة قبل إتلافه لتجنّب تسريب المرجع وأخطاء النافذة.
            if (webView.getParent() instanceof ViewGroup) {
                ((ViewGroup) webView.getParent()).removeView(webView);
            }
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}

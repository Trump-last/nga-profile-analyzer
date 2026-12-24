package com.example.ngaprofileanalyzer;

import android.annotation.SuppressLint;
import android.webkit.CookieManager;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONTokener;

import java.util.HashMap;
import java.util.Map;

final class NgaWebViewTransport implements NgaPageTransport {
    private static final long PAGE_TIMEOUT_MILLIS = 30_000;
    private static final long PAGE_INTERVAL_MILLIS = 500;
    private static final String EXTRACT_TEXT = "(function(){try{return document.body ? (document.body.innerText || document.body.textContent) : document.documentElement.textContent;}catch(e){return '';}})()";

    private final WebView webView;
    private Callback callback;
    private String currentUrl;
    private NgaError.Stage stage;
    private int page;
    private boolean active;
    private boolean extracting;
    private boolean destroyed;
    private Runnable timeoutTask;
    private Runnable nextTask;

    @SuppressLint("SetJavaScriptEnabled")
    NgaWebViewTransport(WebView webView) {
        this.webView = webView;
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        CookieManager.getInstance().setAcceptCookie(true);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                if (active && !destroyed && !extracting && url.equals(currentUrl)) {
                    extractPage();
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (active && !destroyed && request.isForMainFrame()) {
                    fail(new NgaError(NgaError.Kind.NETWORK, stage, page,
                            "NGA 页面网络请求失败，请检查网络后重试"));
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                            WebResourceResponse response) {
                if (active && !destroyed && request.isForMainFrame()) {
                    Integer retryAfter = NgaClient.retryAfterSeconds(header(response, "Retry-After"));
                    fail(NgaError.fromHttp(stage, page, response.getStatusCode(), retryAfter));
                }
            }
        });
    }

    @Override
    public void load(String url, NgaError.Stage nextStage, int nextPage, Callback nextCallback) {
        if (destroyed || active || extracting || nextTask != null || nextCallback == null) {
            throw new IllegalStateException("NGA 页面传输当前不可用");
        }
        stage = nextStage;
        page = nextPage;
        currentUrl = url;
        callback = nextCallback;
        active = true;
        extracting = false;
        timeoutTask = () -> fail(new NgaError(NgaError.Kind.NETWORK, stage, page,
                "NGA 页面加载超时，请稍后重试"));
        webView.postDelayed(timeoutTask, PAGE_TIMEOUT_MILLIS);
        Map<String, String> headers = new HashMap<>();
        headers.put("X-User-Agent", "Nga_Official");
        CookieManager.getInstance().flush();
        webView.loadUrl(url, headers);
    }

    @Override
    public void schedule(Runnable action) {
        scheduleAfter(action, PAGE_INTERVAL_MILLIS);
    }

    @Override
    public void scheduleAfter(Runnable action, long delayMillis) {
        if (destroyed || active || extracting || nextTask != null) {
            throw new IllegalStateException("NGA 请求调度当前不可用");
        }
        if (delayMillis < 0 || delayMillis > 30_000) {
            throw new IllegalArgumentException("NGA 请求延迟无效");
        }
        nextTask = () -> {
            nextTask = null;
            if (!destroyed) {
                action.run();
            }
        };
        webView.postDelayed(nextTask, delayMillis);
    }

    @Override
    public boolean sessionReady() {
        Map<String, String> values = sessionCookies();
        return values.containsKey("ngacn0comUserInfo") && !values.get("ngacn0comUserInfo").isEmpty()
                && values.containsKey("ngacn0comUserInfoCheck") && !values.get("ngacn0comUserInfoCheck").isEmpty();
    }

    @Override
    public void cancel() {
        destroyed = true;
        active = false;
        extracting = false;
        callback = null;
        currentUrl = null;
        clearTasks();
        webView.stopLoading();
    }

    private void extractPage() {
        extracting = true;
        webView.evaluateJavascript(EXTRACT_TEXT, value -> {
            if (!active || destroyed || !extracting) {
                return;
            }
            try {
                Object decoded = value == null ? "" : new JSONTokener(value).nextValue();
                String raw = decoded instanceof String ? (String) decoded : value;
                complete(raw);
            } catch (Exception error) {
                fail(new NgaError(NgaError.Kind.INVALID_RESPONSE, stage, page,
                        "无法读取 NGA 页面内容", error));
            }
        });
    }

    private void complete(String raw) {
        Callback completed = callback;
        resetRequest();
        completed.onSuccess(raw);
    }

    private void fail(NgaError error) {
        Callback failed = callback;
        resetRequest();
        webView.stopLoading();
        if (failed != null) {
            failed.onError(error);
        }
    }

    private void resetRequest() {
        active = false;
        extracting = false;
        callback = null;
        currentUrl = null;
        clearTimeout();
    }

    private void clearTimeout() {
        if (timeoutTask != null) {
            webView.removeCallbacks(timeoutTask);
            timeoutTask = null;
        }
    }

    private void clearTasks() {
        clearTimeout();
        if (nextTask != null) {
            webView.removeCallbacks(nextTask);
            nextTask = null;
        }
    }

    private Map<String, String> sessionCookies() {
        String raw = CookieManager.getInstance().getCookie(BASE_URL);
        Map<String, String> values = new HashMap<>();
        if (raw != null) {
            for (String item : raw.split(";")) {
                int separator = item.indexOf('=');
                if (separator > 0) {
                    values.put(item.substring(0, separator).trim(), item.substring(separator + 1).trim());
                }
            }
        }
        return values;
    }

    private static String header(WebResourceResponse response, String name) {
        Map<String, String> headers = response.getResponseHeaders();
        if (headers == null) {
            return null;
        }
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return null;
    }
}

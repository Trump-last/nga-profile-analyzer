package com.example.ngaprofileanalyzer;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Bundle;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JsResult;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

@SuppressLint("SetTextI18n")
public final class LoginActivity extends Activity {
    static final String EXTRA_ACCOUNT_MODE = "account_mode";
    static final int RESULT_LOGGED_OUT = 20;

    private static final String LOGIN_URL = "https://ngabbs.com/nuke.php?__lib=login&__act=account&login";
    private static final String[] COOKIE_ORIGINS = {
            "https://ngabbs.com/", "https://bbs.nga.cn/", "https://nga.178.com/",
            "https://bbs.ngacn.cc/", "https://www.nga.cn/", "https://nga.cn/"
    };

    private SecureStore store;
    private WebView webView;
    private TextView status;
    private Button prepareButton;
    private Button completedButton;
    private boolean accountMode;
    private boolean awaitingNewLogin;
    private String initialCookieKey = "";
    private Runnable finalizeTask;
    private int completionAttempts;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new SecureStore(this);
        accountMode = getIntent().getBooleanExtra(EXTRA_ACCOUNT_MODE, store.hasNgaSession());
        awaitingNewLogin = !accountMode;
        NgaSession initialSession = findSession(LOGIN_URL);
        initialCookieKey = initialSession == null ? "" : key(initialSession);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(12), dp(12), 0);

        TextView title = new TextView(this);
        title.setText(accountMode ? "NGA 账号管理" : "登录 NGA");
        title.setTextSize(24);
        title.setTextColor(Color.rgb(21, 101, 192));
        content.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        status = new TextView(this);
        status.setText(accountMode
                ? "当前已有保存会话。重新登录或切换账号完成后才替换原会话，直接返回不受影响。"
                : "请在下方官方页面完成登录。应用不会保存账号密码。");
        status.setTextSize(14);
        status.setPadding(0, dp(8), 0, dp(8));
        content.addView(status);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        prepareButton = new Button(this);
        prepareButton.setText(accountMode ? "重新登录 / 切换账号" : "重置登录页面");
        prepareButton.setOnClickListener(view -> prepareLogin());
        completedButton = new Button(this);
        completedButton.setText("我已完成登录");
        completedButton.setOnClickListener(view -> checkLogin(false, webView.getUrl()));
        actions.addView(prepareButton, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams completedParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        completedParams.leftMargin = dp(8);
        actions.addView(completedButton, completedParams);
        content.addView(actions);

        if (accountMode) {
            Button logout = new Button(this);
            logout.setText("退出登录");
            logout.setOnClickListener(view -> confirmLogout());
            content.addView(logout, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        webView = new WebView(this);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.getSettings().setUseWideViewPort(true);
        webView.getSettings().setLoadWithOverviewMode(true);
        CookieManager.getInstance().setAcceptCookie(true);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                checkLogin(true, url);
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
                if (message != null && message.contains("登录成功")) {
                    scheduleCompletion();
                    result.confirm();
                    return true;
                }
                return super.onJsConfirm(view, url, message, result);
            }
        });
        content.addView(webView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(content);
        webView.loadUrl(LOGIN_URL);
    }

    private void prepareLogin() {
        cancelCompletion();
        awaitingNewLogin = false;
        prepareButton.setEnabled(false);
        completedButton.setEnabled(false);
        status.setText("正在准备新的登录页面…");
        CookieManager manager = CookieManager.getInstance();
        manager.removeAllCookies(value -> {
            manager.flush();
            initialCookieKey = "";
            awaitingNewLogin = true;
            prepareButton.setEnabled(true);
            completedButton.setEnabled(true);
            status.setText("请在官方页面完成登录。未完成前原会话仍保留。直接返回可取消操作。");
            webView.loadUrl(LOGIN_URL);
        });
    }

    private boolean checkLogin(boolean automatic, String completedUrl) {
        NgaSession session = findSession(completedUrl);
        if (session == null) {
            if (!automatic) {
                status.setText("尚未检测到完整登录会话，原会话未被替换");
            }
            return false;
        }
        if (automatic) {
            if (!awaitingNewLogin && key(session).equals(initialCookieKey)) {
                return false;
            }
            scheduleCompletion();
            return false;
        }
        if (!hasSessionInitializationCookies(completedUrl)) {
            if (completionAttempts >= 40) {
                completionAttempts = 0;
            }
            scheduleCompletion();
            return false;
        }
        try {
            store.saveNgaSession(session.uid, session.cid, session.userName);
            awaitingNewLogin = false;
            setResult(RESULT_OK);
            finish();
            return true;
        } catch (Exception error) {
            status.setText("登录信息不完整或保存失败，原会话未被替换");
            return false;
        }
    }

    private void scheduleCompletion() {
        if (finalizeTask != null) {
            return;
        }
        if (completionAttempts == 0) {
            status.setText("登录成功，正在完成 NGA 会话初始化…");
        }
        if (completionAttempts >= 40) {
            status.setText("登录已建立，但会话初始化尚未完成。请稍后点击“我已完成登录”重试，或重新登录。");
            return;
        }
        finalizeTask = () -> {
            finalizeTask = null;
            NgaSession session = findSession(webView.getUrl());
            if (session != null && hasSessionInitializationCookies(webView.getUrl())) {
                completionAttempts = 0;
                checkLogin(false, webView.getUrl());
                return;
            }
            completionAttempts++;
            scheduleCompletion();
        };
        webView.postDelayed(finalizeTask, 500);
    }

    private boolean hasSessionInitializationCookies(String completedUrl) {
        String origin = completedUrl == null || completedUrl.isEmpty() ? LOGIN_URL : completedUrl;
        String cookies = CookieManager.getInstance().getCookie(origin);
        if (cookies == null) {
            return false;
        }
        Set<String> names = new LinkedHashSet<>();
        for (String item : cookies.split(";")) {
            int separator = item.indexOf('=');
            if (separator > 0) {
                names.add(item.substring(0, separator).trim());
            }
        }
        return names.contains("ngacn0comUserInfo") && names.contains("ngacn0comUserInfoCheck");
    }

    private NgaSession findSession(String completedUrl) {
        Set<String> origins = new LinkedHashSet<>();
        if (completedUrl != null && !completedUrl.isEmpty()) {
            origins.add(completedUrl);
        }
        for (String origin : COOKIE_ORIGINS) {
            origins.add(origin);
        }
        CookieManager manager = CookieManager.getInstance();
        manager.flush();
        for (String origin : origins) {
            Map<String, String> values = cookiesForOrigin(manager, origin);
            String uid = values.get("ngaPassportUid");
            String cid = values.get("ngaPassportCid");
            if (uid == null || uid.isEmpty() || cid == null || cid.isEmpty()) {
                continue;
            }
            try {
                return new NgaSession(uid, cid, values.get("ngaPassportUrlencodedUname"));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return null;
    }

    private static String key(NgaSession session) {
        return session.uid + '\u0000' + session.cid;
    }

    private static Map<String, String> cookiesForOrigin(CookieManager manager, String origin) {
        Map<String, String> values = new HashMap<>();
        String cookies = manager.getCookie(origin);
        if (cookies == null) {
            return values;
        }
        for (String item : cookies.split(";")) {
            int separator = item.indexOf('=');
            if (separator <= 0) {
                continue;
            }
            String name = item.substring(0, separator).trim();
            if (name.equals("ngaPassportUid") || name.equals("ngaPassportCid")
                    || name.equals("ngaPassportUrlencodedUname")) {
                values.put(name, item.substring(separator + 1).trim());
            }
        }
        return values;
    }

    private void cancelCompletion() {
        if (finalizeTask != null) {
            webView.removeCallbacks(finalizeTask);
            finalizeTask = null;
        }
        completionAttempts = 0;
    }

    private void confirmLogout() {
        new AlertDialog.Builder(this)
                .setTitle("退出 NGA 登录")
                .setMessage("将清除本 App 保存的会话和内嵌页面登录状态。")
                .setNegativeButton("取消", null)
                .setPositiveButton("退出登录", (dialog, which) -> logout())
                .show();
    }

    private void logout() {
        cancelCompletion();
        store.clearNgaSession();
        awaitingNewLogin = false;
        CookieManager manager = CookieManager.getInstance();
        manager.removeAllCookies(value -> {
            manager.flush();
            setResult(RESULT_LOGGED_OUT);
            finish();
        });
    }

    @Override
    protected void onDestroy() {
        cancelCompletion();
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

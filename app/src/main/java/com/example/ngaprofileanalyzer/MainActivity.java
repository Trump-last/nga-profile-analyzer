package com.example.ngaprofileanalyzer;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@SuppressLint("SetTextI18n")
public final class MainActivity extends Activity {
    private static final int REQUEST_LOGIN = 1;
    private static final int REQUEST_SETTINGS = 2;
    static final String EXTRA_TARGET_UID = "com.example.ngaprofileanalyzer.extra.QUICK_TARGET_UID";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final OpenAiClient openAiClient = new OpenAiClient();
    private SecureStore store;
    private EditText targetInput;
    private Button analyzeButton;
    private Button copyResultButton;
    private Button quickCaptureButton;
    private Button resumeButton;
    private ProgressBar progressBar;
    private TextView progressText;
    private TextView statusText;
    private TextView resultText;
    private TextView ngaStatus;
    private TextView llmStatus;
    private String pendingTarget;
    private boolean running;
    private boolean paused;
    private boolean ngaSessionInvalid;
    private WebView collectionWebView;
    private WebViewNgaClient activeCollector;
    private NgaPageTransport activeTransport;
    private ParticipationCollector activeParticipation;
    private UserProfile currentProfile;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new SecureStore(this);
        setContentView(buildContent());
        String quickTarget = getIntent().getStringExtra(EXTRA_TARGET_UID);
        if (quickTarget != null) {
            targetInput.setText(quickTarget);
        }
        if (savedInstanceState == null) {
            if (quickTarget != null) {
                prepareAnalysis();
            } else if (!store.hasNgaSession()) {
                openLogin();
            } else if (!store.hasValidLlmConfig()) {
                startActivityForResult(new Intent(this, SettingsActivity.class), REQUEST_SETTINGS);
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String target = intent.getStringExtra(EXTRA_TARGET_UID);
        if (target == null) {
            return;
        }
        if (running) {
            showStatus("已有分析任务正在进行，请等待完成后再识别其他用户");
            return;
        }
        targetInput.setText(target);
        prepareAnalysis();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateConfigStatus();
        updateQuickCaptureStatus();
    }

    private View buildContent() {
        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(20);
        content.setPadding(padding, padding, padding, padding);
        scrollView.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = text("NGA 用户行为分析", 26);
        title.setTextColor(Color.rgb(21, 101, 192));
        content.addView(title);

        TextView subtitle = text("输入用户 UID 或用户名，采集近期公开主题与回复并调用你的 LLM。", 15);
        subtitle.setPadding(0, dp(8), 0, dp(16));
        content.addView(subtitle);

        ngaStatus = text("", 14);
        llmStatus = text("", 14);
        llmStatus.setPadding(0, dp(4), 0, dp(12));
        content.addView(ngaStatus);
        content.addView(llmStatus);

        LinearLayout configButtons = new LinearLayout(this);
        configButtons.setOrientation(LinearLayout.HORIZONTAL);
        Button loginButton = button("NGA 登录 / 切换");
        Button settingsButton = button("LLM 设置");
        loginButton.setOnClickListener(view -> openLogin());
        settingsButton.setOnClickListener(view -> startActivityForResult(
                new Intent(this, SettingsActivity.class), REQUEST_SETTINGS));
        configButtons.addView(loginButton, weightedParams());
        LinearLayout.LayoutParams settingsParams = weightedParams();
        settingsParams.leftMargin = dp(8);
        configButtons.addView(settingsButton, settingsParams);
        content.addView(configButtons, matchWidth());

        quickCaptureButton = button("");
        quickCaptureButton.setOnClickListener(view -> toggleQuickCapture());
        content.addView(quickCaptureButton, matchWidth());

        TextView uidLabel = text("NGA 用户 UID 或用户名", 16);
        uidLabel.setPadding(0, dp(24), 0, dp(8));
        content.addView(uidLabel);

        targetInput = new EditText(this);
        targetInput.setHint("例如：12345678 或完整用户名");
        targetInput.setSingleLine(true);
        targetInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        targetInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        targetInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(100)});
        targetInput.setPadding(dp(12), dp(12), dp(12), dp(12));
        content.addView(targetInput, matchWidth());

        analyzeButton = button("开始分析");
        analyzeButton.setOnClickListener(view -> prepareAnalysis());
        LinearLayout.LayoutParams analyzeParams = matchWidth();
        analyzeParams.topMargin = dp(12);
        content.addView(analyzeButton, analyzeParams);

        resumeButton = button("从失败页继续");
        resumeButton.setVisibility(View.GONE);
        resumeButton.setOnClickListener(view -> resumeCollection());
        LinearLayout.LayoutParams resumeParams = matchWidth();
        resumeParams.topMargin = dp(8);
        content.addView(resumeButton, resumeParams);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setIndeterminate(true);
        progressBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams progressParams = matchWidth();
        progressParams.topMargin = dp(16);
        content.addView(progressBar, progressParams);

        progressText = text("", 14);
        progressText.setGravity(Gravity.CENTER);
        progressText.setVisibility(View.GONE);
        content.addView(progressText, matchWidth());

        statusText = text("", 14);
        statusText.setTextColor(Color.rgb(183, 28, 28));
        statusText.setPadding(0, dp(12), 0, 0);
        statusText.setVisibility(View.GONE);
        content.addView(statusText, matchWidth());

        copyResultButton = button("复制结果");
        copyResultButton.setEnabled(false);
        copyResultButton.setOnClickListener(view -> copyResult());
        LinearLayout.LayoutParams copyParams = matchWidth();
        copyParams.topMargin = dp(16);
        content.addView(copyResultButton, copyParams);

        resultText = text("分析结果将在这里显示。", 16);
        resultText.setTextIsSelectable(true);
        resultText.setLineSpacing(0, 1.25f);
        resultText.setPadding(0, dp(12), 0, dp(24));
        content.addView(resultText, matchWidth());

        collectionWebView = new WebView(this);
        collectionWebView.setVisibility(View.INVISIBLE);
        content.addView(collectionWebView, new LinearLayout.LayoutParams(1, 1));
        return scrollView;
    }

    private void prepareAnalysis() {
        if (running) {
            return;
        }
        hideStatus();
        String target = targetInput.getText().toString().trim();
        try {
            NgaTargetResolver.Target.parse(target);
        } catch (NgaError error) {
            showStatus(error.displayMessage());
            return;
        }
        pendingTarget = target;
        if (!store.hasNgaSession()) {
            openLogin();
            return;
        }
        if (!store.hasValidLlmConfig()) {
            startActivityForResult(new Intent(this, SettingsActivity.class), REQUEST_SETTINGS);
            return;
        }
        startAnalysis(target);
    }

    private void startAnalysis(String target) {
        discardActiveCollection();
        paused = false;
        resumeButton.setVisibility(View.GONE);
        pendingTarget = null;
        running = true;
        currentProfile = null;
        analyzeButton.setEnabled(false);
        targetInput.setEnabled(false);
        progressBar.setVisibility(View.VISIBLE);
        progressText.setVisibility(View.VISIBLE);
        progressText.setText("正在核验 NGA 用户资料");
        resultText.setText("");
        copyResultButton.setEnabled(false);
        hideStatus();
        String endpoint = store.getEndpoint();
        String apiKey = store.getApiKey();
        String model = store.getModel();
        try {
            activeTransport = new NgaWebViewTransport(collectionWebView);
            new NgaTargetResolver(activeTransport).resolve(target, new NgaTargetResolver.Callback() {
                @Override
                public void onSuccess(UserProfile profile) {
                    if (isDestroyed()) {
                        return;
                    }
                    currentProfile = profile;
                    resultText.setText("用户名：" + profile.username + "\nUID：" + profile.uid);
                    activeTransport.schedule(() -> collectHistory(profile.uid, endpoint, apiKey, model));
                }

                @Override
                public void onError(NgaError error) {
                    handleCollectionError(error);
                }
            });
        } catch (Exception error) {
            showError("采集启动失败：" + safeMessage(error));
            finishAnalysis();
        }
    }

    private void collectHistory(String uid, String endpoint, String apiKey, String model) {
        activeCollector = new WebViewNgaClient(activeTransport);
        activeCollector.fetchHistory(uid, this::showProgress, new WebViewNgaClient.Callback() {
            @Override
            public void onSuccess(NgaClient.History history) {
                activeCollector = null;
                activeTransport.schedule(() -> inspectParticipation(uid, history, endpoint, apiKey, model));
            }

            @Override
            public void onError(NgaError error) {
                if (error.kind != NgaError.Kind.SERVER_BUSY) {
                    activeCollector = null;
                }
                handleCollectionError(error);
            }
        });
    }

    private void inspectParticipation(String uid, NgaClient.History history, String endpoint,
                                      String apiKey, String model) {
        activeParticipation = new ParticipationCollector(activeTransport, uid, history,
                this::showProgress, new ParticipationCollector.Callback() {
            @Override
            public void onComplete(ParticipationSummary summary) {
                activeParticipation = null;
                analyzeWithLlm(uid, history, summary, endpoint, apiKey, model);
            }

            @Override
            public void onError(NgaError error) {
                if (error.kind != NgaError.Kind.SERVER_BUSY) {
                    activeParticipation = null;
                }
                handleCollectionError(error);
            }
        });
        activeParticipation.start();
    }

    private void analyzeWithLlm(String uid, NgaClient.History history, ParticipationSummary participation,
                                String endpoint, String apiKey, String model) {
        final AnalysisInputBuilder.Payload input;
        try {
            input = AnalysisInputBuilder.build(currentProfile, history, participation,
                    System.currentTimeMillis());
        } catch (Exception error) {
            showError("分析输入生成失败：" + safeMessage(error));
            finishAnalysis();
            return;
        }
        showProgress("已获取 " + input.collectedCount() + " 条样本，实际送模 " + input.modelCount()
                + " 条，正在调用模型 " + model);
        executor.execute(() -> {
            try {
                OpenAiClient.AnalysisResult result = openAiClient.analyze(
                        endpoint, apiKey, model, input);
                runOnUiThread(() -> {
                    if (!isDestroyed()) {
                        ngaSessionInvalid = false;
                        updateConfigStatus();
                        String username = currentProfile != null && uid.equals(currentProfile.uid)
                                ? currentProfile.username : "";
                        String report = (username.isEmpty() ? "" : "用户名：" + username + "\n")
                                + "UID：" + uid + "\n" + metricsSummary(input, participation)
                                + "\n\n" + result.toDisplayText();
                        resultText.setText(report);
                        copyResultButton.setEnabled(true);
                    }
                });
            } catch (Exception error) {
                showError("分析失败：" + safeMessage(error));
            } finally {
                runOnUiThread(this::finishAnalysis);
            }
        });
    }

    private String metricsSummary(AnalysisInputBuilder.Payload input,
                                  ParticipationSummary participation) {
        JSONObject account = input.json.optJSONObject("account_metrics");
        String posts = currentProfile == null ? "未提供" : value(currentProfile.postCount);
        String likes = currentProfile == null ? "未提供" : value(currentProfile.likeCount);
        return "累计发帖：" + posts + " | 累计获赞：" + likes
                + "\n账号年龄：" + accountAgeSummary(account)
                + " | 近7日主题高峰：" + recentTopicPeakSummary(account)
                + "\n近7日回复日均：" + recentSevenDayReplySummary(account)
                + "\n累计赞帖比（获赞/资料总帖数）：" + metric(account, "likes_per_post")
                + "\n采样主题/回复：" + input.collectedTopicCount + "/" + input.collectedReplyCount
                + " | 实际送模：" + input.modelCount()
                + "\n" + participation.toDisplayText();
    }

    private static String metric(JSONObject parent, String name) {
        JSONObject metric = parent == null ? null : parent.optJSONObject(name);
        if (metric == null || !"available".equals(metric.optString("status"))) {
            return metric != null && "unavailable".equals(metric.optString("status")) ? "不可计算" : "未提供";
        }
        Object value = metric.opt("value");
        return value == null ? "未提供" : String.valueOf(value);
    }

    private static String accountAgeSummary(JSONObject account) {
        String value = metric(account, "account_age_days");
        JSONObject metric = account == null ? null : account.optJSONObject("account_age_days");
        return metric != null && "available".equals(metric.optString("status")) ? value + " 天" : value;
    }

    private static String recentTopicPeakSummary(JSONObject account) {
        int count = account == null ? 0 : account.optInt("recent_7d_topic_peak_count");
        if (count == 0) {
            return "0 条/日";
        }
        return count + " 条/日（" + metric(account, "recent_7d_topic_peak_date") + "）";
    }

    private static String recentSevenDayReplySummary(JSONObject account) {
        String name = "recent_7d_replies_per_day";
        String value = metric(account, name);
        JSONObject metric = account == null ? null : account.optJSONObject(name);
        if (metric == null || !"available".equals(metric.optString("status"))) {
            return value;
        }
        return value + "（" + account.optInt("recent_7d_reply_count") + "条/"
                + account.optInt("recent_7d_denominator_days") + "天）";
    }

    private static String value(Long value) {
        return value == null ? "未提供" : String.valueOf(value);
    }

    private void copyResult() {
        if (!copyResultButton.isEnabled()) {
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("NGA 用户行为分析结果", resultText.getText()));
        Toast.makeText(this, "已复制完整分析结果", Toast.LENGTH_SHORT).show();
    }

    private void handleCollectionError(NgaError error) {
        if (isDestroyed()) {
            return;
        }
        if (error.kind == NgaError.Kind.SERVER_BUSY
                && (activeCollector != null || activeParticipation != null)) {
            pauseCollection(error);
            return;
        }
        if (error.kind == NgaError.Kind.AUTHENTICATION) {
            ngaSessionInvalid = true;
            updateConfigStatus();
        }
        showStatus("采集失败\n" + error.displayMessage());
        finishAnalysis();
    }

    private void pauseCollection(NgaError error) {
        paused = true;
        running = false;
        analyzeButton.setEnabled(true);
        targetInput.setEnabled(true);
        progressBar.setVisibility(View.GONE);
        progressText.setVisibility(View.GONE);
        copyResultButton.setEnabled(false);
        resumeButton.setVisibility(View.VISIBLE);
        showStatus("采集已暂停\n" + error.displayMessage() + "\n已完成内容已保留，可从失败页继续。");
    }

    private void resumeCollection() {
        if (!paused) {
            return;
        }
        paused = false;
        running = true;
        analyzeButton.setEnabled(false);
        targetInput.setEnabled(false);
        resumeButton.setVisibility(View.GONE);
        progressBar.setVisibility(View.VISIBLE);
        progressText.setVisibility(View.VISIBLE);
        hideStatus();
        boolean resumed = activeCollector != null ? activeCollector.resume()
                : activeParticipation != null && activeParticipation.resume();
        if (!resumed) {
            showStatus("续采状态已失效，请重新开始分析");
            finishAnalysis();
        }
    }

    private static String safeMessage(Exception error) {
        String message = error.getMessage();
        return message == null || message.isEmpty() ? error.getClass().getSimpleName() : message;
    }

    private void finishAnalysis() {
        if (isDestroyed()) {
            return;
        }
        running = false;
        paused = false;
        resumeButton.setVisibility(View.GONE);
        analyzeButton.setEnabled(true);
        targetInput.setEnabled(true);
        progressBar.setVisibility(View.GONE);
        progressText.setVisibility(View.GONE);
        discardActiveCollection();
    }

    private void discardActiveCollection() {
        if (activeCollector != null) {
            activeCollector.cancel();
            activeCollector = null;
        }
        if (activeParticipation != null) {
            activeParticipation.cancel();
            activeParticipation = null;
        }
        if (activeTransport != null) {
            activeTransport.cancel();
            activeTransport = null;
        }
    }

    private void showProgress(String message) {
        runOnUiThread(() -> {
            if (!isDestroyed()) {
                progressText.setText(message);
            }
        });
    }

    private void showError(String message) {
        runOnUiThread(() -> {
            if (!isDestroyed()) {
                showStatus(message);
            }
        });
    }

    private void showStatus(String message) {
        statusText.setText(message);
        statusText.setVisibility(View.VISIBLE);
    }

    private void hideStatus() {
        statusText.setVisibility(View.GONE);
    }

    private void toggleQuickCapture() {
        if (!QuickCaptureService.isRunning()) {
            QuickCaptureService.setEnabled(this, true);
            startActivity(QuickCaptureService.authorizationIntent(this));
        } else {
            QuickCaptureService.setEnabled(this, !QuickCaptureService.isEnabled(this));
        }
        updateQuickCaptureStatus();
    }

    private void updateQuickCaptureStatus() {
        if (quickCaptureButton == null) {
            return;
        }
        if (!QuickCaptureService.isRunning()) {
            quickCaptureButton.setText("悬浮识别：无障碍服务未启用");
        } else {
            quickCaptureButton.setText(QuickCaptureService.isEnabled(this)
                    ? "悬浮识别：已开启" : "悬浮识别：已关闭");
        }
    }

    private void openLogin() {
        Intent intent = new Intent(this, LoginActivity.class);
        intent.putExtra(LoginActivity.EXTRA_ACCOUNT_MODE, store.hasNgaSession());
        startActivityForResult(intent, REQUEST_LOGIN);
    }

    private void updateConfigStatus() {
        if (ngaStatus == null) {
            return;
        }
        boolean hasSession = store.hasNgaSession();
        ngaStatus.setText(ngaSessionInvalid ? "NGA：登录已失效，请点击上方按钮重新登录"
                : hasSession ? "NGA：已保存登录会话" : "NGA：未登录");
        llmStatus.setText(store.hasValidLlmConfig()
                ? "LLM：" + store.getModel() + "（已验证）" : "LLM：尚未完成配置");
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_LOGIN && resultCode == LoginActivity.RESULT_LOGGED_OUT) {
            pendingTarget = null;
            ngaSessionInvalid = false;
            updateConfigStatus();
            return;
        }
        if (resultCode != RESULT_OK) {
            if (requestCode == REQUEST_LOGIN) {
                pendingTarget = null;
            }
            return;
        }
        if (requestCode == REQUEST_LOGIN) {
            ngaSessionInvalid = false;
            hideStatus();
        }
        updateConfigStatus();
        if (requestCode == REQUEST_LOGIN && !store.hasValidLlmConfig()) {
            startActivityForResult(new Intent(this, SettingsActivity.class), REQUEST_SETTINGS);
            return;
        }
        if (pendingTarget != null) {
            prepareAnalysis();
        }
    }

    @Override
    protected void onDestroy() {
        discardActiveCollection();
        if (collectionWebView != null) {
            collectionWebView.destroy();
        }
        executor.shutdownNow();
        super.onDestroy();
    }

    private TextView text(String value, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(Color.rgb(35, 35, 35));
        return view;
    }

    private Button button(String value) {
        Button button = new Button(this);
        button.setText(value);
        button.setAllCaps(false);
        return button;
    }

    private LinearLayout.LayoutParams matchWidth() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams weightedParams() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

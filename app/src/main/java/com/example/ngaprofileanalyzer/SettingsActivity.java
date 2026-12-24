package com.example.ngaprofileanalyzer;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SettingsActivity extends Activity {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final OpenAiClient client = new OpenAiClient();
    private SecureStore store;
    private EditText endpointInput;
    private EditText keyInput;
    private Spinner modelSpinner;
    private Button fetchButton;
    private Button saveButton;
    private ProgressBar progressBar;
    private TextView status;
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new SecureStore(this);
        setContentView(buildContent());
        endpointInput.setText(store.getEndpoint());
        keyInput.setText(store.getApiKey());
        if (savedInstanceState == null && !store.getEndpoint().isEmpty() && !store.getApiKey().isEmpty()) {
            loadModels();
        }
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

        TextView title = text("OpenAI 兼容后端", 25);
        title.setTextColor(Color.rgb(21, 101, 192));
        content.addView(title);
        TextView description = text("填写 API 地址和 Key 后自动获取模型。保存前会调用所选模型验证连接。", 14);
        description.setPadding(0, dp(8), 0, dp(20));
        content.addView(description);

        content.addView(text("API 地址", 15));
        endpointInput = input("例如：https://api.deepseek.com/v1", InputType.TYPE_TEXT_VARIATION_URI);
        LinearLayout.LayoutParams endpointParams = matchWidth();
        endpointParams.bottomMargin = dp(16);
        content.addView(endpointInput, endpointParams);

        content.addView(text("API Key", 15));
        keyInput = input("输入 API Key", InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout.LayoutParams keyParams = matchWidth();
        keyParams.bottomMargin = dp(16);
        content.addView(keyInput, keyParams);

        fetchButton = new Button(this);
        fetchButton.setText("获取 / 刷新模型列表");
        fetchButton.setAllCaps(false);
        fetchButton.setOnClickListener(view -> loadModels());
        content.addView(fetchButton, matchWidth());

        TextView modelLabel = text("可用模型", 15);
        modelLabel.setPadding(0, dp(20), 0, dp(8));
        content.addView(modelLabel);
        modelSpinner = new Spinner(this);
        content.addView(modelSpinner, matchWidth());

        saveButton = new Button(this);
        saveButton.setText("测试并保存配置");
        saveButton.setAllCaps(false);
        saveButton.setOnClickListener(view -> testAndSave());
        LinearLayout.LayoutParams saveParams = matchWidth();
        saveParams.topMargin = dp(16);
        content.addView(saveButton, saveParams);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setIndeterminate(true);
        progressBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams progressParams = matchWidth();
        progressParams.topMargin = dp(16);
        content.addView(progressBar, progressParams);

        status = text("", 14);
        status.setPadding(0, dp(12), 0, 0);
        content.addView(status, matchWidth());
        return scrollView;
    }

    private void loadModels() {
        if (busy) {
            return;
        }
        String endpoint = endpointInput.getText().toString().trim();
        String apiKey = keyInput.getText().toString().trim();
        setBusy(true, "正在获取模型列表…");
        executor.execute(() -> {
            try {
                List<String> models = client.listModels(endpoint, apiKey);
                runOnUiThread(() -> {
                    if (isDestroyed()) {
                        return;
                    }
                    ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                            android.R.layout.simple_spinner_item, models);
                    adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                    modelSpinner.setAdapter(adapter);
                    String selected = store.getModel();
                    if (models.contains(selected)) {
                        modelSpinner.setSelection(models.indexOf(selected));
                    }
                    setBusy(false, "已获取 " + models.size() + " 个模型，请选择后测试并保存");
                });
            } catch (Exception error) {
                showError("获取模型失败：" + safeMessage(error));
            }
        });
    }

    private void testAndSave() {
        if (busy) {
            return;
        }
        Object selected = modelSpinner.getSelectedItem();
        if (selected == null || selected.toString().trim().isEmpty()) {
            status.setText("请先获取并选择模型");
            return;
        }
        String endpoint = endpointInput.getText().toString().trim();
        String apiKey = keyInput.getText().toString().trim();
        String model = selected.toString();
        setBusy(true, "正在验证模型 " + model + "…");
        executor.execute(() -> {
            try {
                client.testConnection(endpoint, apiKey, model);
                store.saveLlmConfig(OpenAiClient.normalizeBaseUrl(endpoint), apiKey, model);
                runOnUiThread(() -> {
                    if (isDestroyed()) {
                        return;
                    }
                    Toast.makeText(this, "配置验证成功", Toast.LENGTH_SHORT).show();
                    setResult(RESULT_OK);
                    finish();
                });
            } catch (Exception error) {
                showError("验证失败：" + safeMessage(error));
            }
        });
    }

    private void setBusy(boolean value, String message) {
        busy = value;
        fetchButton.setEnabled(!value);
        saveButton.setEnabled(!value);
        endpointInput.setEnabled(!value);
        keyInput.setEnabled(!value);
        modelSpinner.setEnabled(!value);
        progressBar.setVisibility(value ? View.VISIBLE : View.GONE);
        status.setTextColor(Color.rgb(35, 35, 35));
        status.setText(message);
    }

    private void showError(String message) {
        runOnUiThread(() -> {
            if (!isDestroyed()) {
                setBusy(false, message);
                status.setTextColor(Color.rgb(183, 28, 28));
            }
        });
    }

    private static String safeMessage(Exception error) {
        String message = error.getMessage();
        return message == null || message.isEmpty() ? error.getClass().getSimpleName() : message;
    }

    private EditText input(String hint, int variation) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | variation);
        input.setPadding(dp(12), dp(12), dp(12), dp(12));
        return input;
    }

    private TextView text(String value, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(Color.rgb(35, 35, 35));
        return view;
    }

    private LinearLayout.LayoutParams matchWidth() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}

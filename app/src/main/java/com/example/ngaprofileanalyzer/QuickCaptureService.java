package com.example.ngaprofileanalyzer;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Toast;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

public final class QuickCaptureService extends AccessibilityService {
    static final String OFFICIAL_PACKAGE = "gov.pianzong.androidnga";
    private static final String OFFICIAL_PROFILE_CLASS = "com.donews.nga.user.activitys.UserDetailActivity";
    private static final String PREFERENCES = "quick_capture";
    private static final String ENABLED = "enabled";
    private static final String PROFILE_CLASS = "profile_class";
    @SuppressLint("StaticFieldLeak")
    private static QuickCaptureService instance;

    private WindowManager windowManager;
    private FloatingOverlayController overlay;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String foregroundClass = "";
    private boolean recognitionActive;
    private boolean destroyed;

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENCES, MODE_PRIVATE);
    }

    static boolean isEnabled(Context context) {
        return preferences(context).getBoolean(ENABLED, false);
    }

    static void setEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(ENABLED, enabled).apply();
        QuickCaptureService service = instance;
        if (service != null) {
            service.updateOverlay();
        }
    }

    static boolean isRunning() {
        return instance != null;
    }

    static Intent authorizationIntent(Context context) {
        return new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        destroyed = false;
        windowManager = getSystemService(WindowManager.class);
        AccessibilityServiceInfo info = getServiceInfo();
        info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        setServiceInfo(info);
        updateOverlay();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        String eventPackage = event.getPackageName() == null ? "" : event.getPackageName().toString();
        if (getPackageName().equals(eventPackage)) {
            return;
        }
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (OFFICIAL_PACKAGE.equals(eventPackage)) {
                foregroundClass = event.getClassName() == null ? "" : event.getClassName().toString();
            }
            updateOverlay();
        }
    }

    @Override
    public void onInterrupt() {
    }

    private void updateOverlay() {
        if (!isEnabled(this)) {
            hideOverlay();
            return;
        }
        if (overlay == null) {
            try {
                overlay = new FloatingOverlayController(this, windowManager, this::startRecognition);
            } catch (RuntimeException error) {
                overlay = null;
                return;
            }
        }
        overlay.setVisible(findOfficialWindow() != null);
    }

    private void startRecognition() {
        if (recognitionActive) {
            Toast.makeText(this, "正在识别，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        AccessibilityWindowInfo window = findOfficialWindow();
        if (window == null) {
            Toast.makeText(this, "请在官方 NGA 中打开目标用户个人主页", Toast.LENGTH_SHORT).show();
            return;
        }
        recognitionActive = true;
        List<String> texts = visibleTexts(window.getRoot());
        UidExtractor.Result direct = UidExtractor.fromTexts(texts);
        if (!direct.candidates.isEmpty()) {
            handleResult(direct);
            return;
        }
        if (!hasProfileMarker(texts) && !isKnownProfileWindow()) {
            recognitionActive = false;
            Toast.makeText(this, "当前页面不是可识别的个人主页", Toast.LENGTH_SHORT).show();
            return;
        }
        hideButtonForScreenshot();
        handler.postDelayed(() -> {
            if (!destroyed && recognitionActive) {
                AccessibilityWindowInfo current = findOfficialWindow();
                if (current == null || current.getId() != window.getId()) {
                    completeRecognition();
                    Toast.makeText(this, "页面已变化，请重新打开个人主页", Toast.LENGTH_SHORT).show();
                    return;
                }
                ProfileOcr.recognize(this, current, new ProfileOcr.Callback() {
                    @Override
                    public void onResult(UidExtractor.Result result) {
                        handleResult(result);
                    }

                    @Override
                    public void onError(String message) {
                        completeRecognition();
                        Toast.makeText(QuickCaptureService.this, message, Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }, 100);
    }

    private void handleResult(UidExtractor.Result result) {
        if (!recognitionActive || destroyed) {
            return;
        }
        String uid = result.uniqueUid();
        if (uid != null) {
            if (!foregroundClass.isEmpty()) {
                preferences(this).edit().putString(PROFILE_CLASS, foregroundClass).apply();
            }
            completeRecognition();
            openMain(uid);
            return;
        }
        completeRecognition();
        if (result.isConflict()) {
            Toast.makeText(this, "识别到多个 UID，请手动输入", Toast.LENGTH_SHORT).show();
            openMain(null);
        } else {
            Toast.makeText(this, "未识别到 UID，请让个人资料位于屏幕上方后重试", Toast.LENGTH_SHORT).show();
        }
    }

    private void hideButtonForScreenshot() {
        if (overlay != null) {
            overlay.setVisible(false);
        }
    }

    private void completeRecognition() {
        recognitionActive = false;
        if (!destroyed && overlay != null && isEnabled(this)
                && findOfficialWindow() != null) {
            overlay.setVisible(true);
        }
    }

    private void openMain(String uid) {
        Intent intent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (uid != null) {
            intent.putExtra(MainActivity.EXTRA_TARGET_UID, uid);
        }
        try {
            PendingIntent.getActivity(this, 0, intent,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT).send();
        } catch (PendingIntent.CanceledException error) {
            Toast.makeText(this, "无法打开分析界面，请从应用图标进入", Toast.LENGTH_SHORT).show();
        }
    }

    private boolean isKnownProfileWindow() {
        return OFFICIAL_PROFILE_CLASS.equals(foregroundClass)
                || (!foregroundClass.isEmpty()
                && foregroundClass.equals(preferences(this).getString(PROFILE_CLASS, "")));
    }

    private static boolean hasProfileMarker(List<String> texts) {
        for (String text : texts) {
            if (text.contains("IP属地")) {
                return true;
            }
        }
        return false;
    }

    private static List<String> visibleTexts(AccessibilityNodeInfo root) {
        List<String> texts = new ArrayList<>();
        if (root == null) {
            return texts;
        }
        ArrayDeque<AccessibilityNodeInfo> pending = new ArrayDeque<>();
        pending.add(root);
        int visited = 0;
        while (!pending.isEmpty() && visited < 512) {
            AccessibilityNodeInfo node = pending.removeFirst();
            visited++;
            if (node.isVisibleToUser()) {
                addText(texts, node.getText());
                addText(texts, node.getContentDescription());
            }
            for (int index = 0; index < node.getChildCount(); index++) {
                AccessibilityNodeInfo child = node.getChild(index);
                if (child != null) {
                    pending.addLast(child);
                }
            }
        }
        return texts;
    }

    private static void addText(List<String> target, CharSequence value) {
        if (value != null && !value.toString().trim().isEmpty()) {
            target.add(value.toString());
        }
    }

    private AccessibilityWindowInfo findOfficialWindow() {
        AccessibilityWindowInfo selected = null;
        long selectedScore = -1;
        for (AccessibilityWindowInfo window : getWindows()) {
            AccessibilityNodeInfo root = window.getRoot();
            CharSequence packageName = root == null ? null : root.getPackageName();
            if (packageName == null || !OFFICIAL_PACKAGE.equals(packageName.toString())
                    || !root.isVisibleToUser() || !window.isActive()) {
                continue;
            }
            Rect bounds = new Rect();
            window.getBoundsInScreen(bounds);
            long score = (long) bounds.width() * bounds.height() + (window.isActive() ? 1_000_000_000L : 0);
            if (score > selectedScore) {
                selected = window;
                selectedScore = score;
            }
        }
        return selected;
    }

    private void hideOverlay() {
        recognitionActive = false;
        if (overlay != null) {
            overlay.destroy();
            overlay = null;
        }
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        hideOverlay();
        instance = null;
        super.onDestroy();
    }
}

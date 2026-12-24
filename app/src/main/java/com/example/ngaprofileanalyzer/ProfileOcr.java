package com.example.ngaprofileanalyzer;

import android.accessibilityservice.AccessibilityService;
import android.annotation.TargetApi;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.accessibility.AccessibilityWindowInfo;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

final class ProfileOcr {
    interface Callback {
        void onResult(UidExtractor.Result result);
        void onError(String message);
    }

    private ProfileOcr() {
    }

    @TargetApi(30)
    static void recognize(AccessibilityService service, AccessibilityWindowInfo window, Callback callback) {
        if (Build.VERSION.SDK_INT < 30) {
            callback.onError("当前系统不支持截图识别，请手动输入 UID");
            return;
        }
        Executor executor = new Handler(Looper.getMainLooper())::post;
        try {
            AccessibilityService.TakeScreenshotCallback screenshotCallback = new AccessibilityService.TakeScreenshotCallback() {
                @Override
                public void onSuccess(AccessibilityService.ScreenshotResult screenshot) {
                    Rect bounds = new Rect();
                    window.getBoundsInScreen(bounds);
                    process(screenshot, bounds, Build.VERSION.SDK_INT >= 34, callback);
                }

                @Override
                public void onFailure(int errorCode) {
                    callback.onError(screenshotError(errorCode));
                }
            };
            if (Build.VERSION.SDK_INT >= 34) {
                captureWindow(service, window.getId(), executor, screenshotCallback);
            } else {
                captureDisplay(service, executor, screenshotCallback);
            }
        } catch (RuntimeException error) {
            callback.onError("截图不可用，请手动输入 UID");
        }
    }

    @TargetApi(30)
    private static void captureDisplay(AccessibilityService service, Executor executor,
                                       AccessibilityService.TakeScreenshotCallback callback) {
        service.takeScreenshot(Display.DEFAULT_DISPLAY, executor, callback);
    }

    @TargetApi(34)
    private static void captureWindow(AccessibilityService service, int windowId, Executor executor,
                                      AccessibilityService.TakeScreenshotCallback callback) {
        service.takeScreenshotOfWindow(windowId, executor, callback);
    }

    @TargetApi(30)
    private static void process(AccessibilityService.ScreenshotResult screenshot, Rect windowBounds,
                                boolean windowOnly, Callback callback) {
        HardwareBuffer buffer = null;
        Bitmap hardware = null;
        Bitmap source = null;
        Bitmap crop = null;
        TextRecognizer recognizer = null;
        try {
            buffer = screenshot.getHardwareBuffer();
            hardware = Bitmap.wrapHardwareBuffer(buffer, screenshot.getColorSpace());
            if (hardware == null) {
                throw new IllegalStateException();
            }
            source = hardware.copy(Bitmap.Config.ARGB_8888, false);
            if (source == null) {
                throw new IllegalStateException();
            }
            Rect area = cropArea(source, windowBounds, windowOnly);
            crop = Bitmap.createBitmap(source, area.left, area.top, area.width(), area.height());
            Bitmap input = crop;
            recognizer = TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
            TextRecognizer activeRecognizer = recognizer;
            activeRecognizer.process(InputImage.fromBitmap(input, 0))
                    .addOnSuccessListener(text -> {
                        callback.onResult(extract(text));
                        input.recycle();
                        activeRecognizer.close();
                    })
                    .addOnFailureListener(error -> {
                        callback.onError("本地 OCR 识别失败，请手动输入 UID");
                        input.recycle();
                        activeRecognizer.close();
                    });
        } catch (RuntimeException error) {
            if (recognizer != null) {
                recognizer.close();
            }
            if (crop != null && !crop.isRecycled()) {
                crop.recycle();
            }
            callback.onError("无法处理截图，请手动输入 UID");
        } finally {
            if (buffer != null) {
                buffer.close();
            }
            if (source != null && source != crop && !source.isRecycled()) {
                source.recycle();
            }
            if (hardware != null && hardware != source && !hardware.isRecycled()) {
                hardware.recycle();
            }
        }
    }

    private static Rect cropArea(Bitmap source, Rect bounds, boolean windowOnly) {
        int left = windowOnly ? 0 : Math.max(0, bounds.left);
        int top = windowOnly ? 0 : Math.max(0, bounds.top);
        int right = windowOnly ? source.getWidth() : Math.min(source.getWidth(), bounds.right);
        int bottom = windowOnly ? source.getHeight() : Math.min(source.getHeight(), bounds.bottom);
        int height = Math.max(1, (bottom - top) / 3);
        if (right <= left || bottom <= top) {
            throw new IllegalArgumentException();
        }
        return new Rect(left, top, right, Math.min(bottom, top + height));
    }

    private static UidExtractor.Result extract(Text text) {
        List<String> lines = new ArrayList<>();
        for (Text.TextBlock block : text.getTextBlocks()) {
            for (Text.Line line : block.getLines()) {
                lines.add(line.getText());
            }
        }
        return UidExtractor.fromTexts(lines);
    }

    private static String screenshotError(int errorCode) {
        if (errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) {
            return "当前页面禁止截图，请手动输入 UID";
        }
        if (errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
            return "操作过于频繁，请稍后重试";
        }
        return "截图不可用，请手动输入 UID";
    }
}

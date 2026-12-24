package com.example.ngaprofileanalyzer;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.ImageView;

final class FloatingOverlayController {
    private static final int EXPANDED_SIZE_DP = 40;
    private static final int COLLAPSED_WIDTH_DP = 16;
    private static final long IDLE_COLLAPSE_MILLIS = 3000;
    private static final float EXPANDED_ALPHA = 0.58f;
    private static final float COLLAPSED_ALPHA = 0.20f;
    private static final float DRAG_ALPHA = 0.85f;

    interface Callback {
        void onActivate();
    }

    private final WindowManager windowManager;
    private final ImageView view;
    private final WindowManager.LayoutParams params;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final int touchSlop;
    private final Runnable collapseTask = new Runnable() {
        @Override
        public void run() {
            collapse();
        }
    };
    private boolean collapsed;
    private boolean destroyed;
    private boolean touchStartedCollapsed;
    private boolean moved;
    private float downRawX;
    private float downRawY;
    private int startX;
    private int startY;

    FloatingOverlayController(Context context, WindowManager windowManager, Callback callback) {
        this.windowManager = windowManager;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        view = new ImageView(context);
        view.setImageResource(R.drawable.ic_app);
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setContentDescription("分析当前用户");
        view.setAlpha(EXPANDED_ALPHA);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.argb(230, 21, 101, 192));
        view.setBackground(circle);
        view.setClipToOutline(true);
        view.setElevation(dp(4));
        view.setOnClickListener(item -> callback.onActivate());
        view.setOnTouchListener(this::onTouch);
        params = new WindowManager.LayoutParams(dp(EXPANDED_SIZE_DP), dp(EXPANDED_SIZE_DP),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = screenWidth() - dp(EXPANDED_SIZE_DP);
        params.y = screenHeight() / 3;
        windowManager.addView(view, params);
        postIdleCollapse();
    }

    void setVisible(boolean visible) {
        if (destroyed) {
            return;
        }
        view.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (visible) {
            postIdleCollapse();
        } else {
            handler.removeCallbacks(collapseTask);
        }
    }

    void destroy() {
        if (destroyed) {
            return;
        }
        destroyed = true;
        handler.removeCallbacks(collapseTask);
        windowManager.removeView(view);
    }

    private boolean onTouch(View target, MotionEvent event) {
        if (destroyed) {
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                handler.removeCallbacks(collapseTask);
                touchStartedCollapsed = collapsed;
                if (collapsed) {
                    expand();
                }
                moved = false;
                downRawX = event.getRawX();
                downRawY = event.getRawY();
                startX = params.x;
                startY = params.y;
                view.setAlpha(DRAG_ALPHA);
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = event.getRawX() - downRawX;
                float dy = event.getRawY() - downRawY;
                if (!moved && Math.max(Math.abs(dx), Math.abs(dy)) < touchSlop) {
                    return true;
                }
                moved = true;
                params.x = clamp(startX + Math.round(dx), 0, screenWidth() - params.width);
                params.y = clamp(startY + Math.round(dy), 0, screenHeight() - params.height);
                updateLayout();
                return true;
            case MotionEvent.ACTION_UP:
                if (moved) {
                    snapToEdge();
                }
                view.setAlpha(collapsed ? COLLAPSED_ALPHA : EXPANDED_ALPHA);
                if (!moved && !touchStartedCollapsed) {
                    view.performClick();
                }
                postIdleCollapse();
                return true;
            case MotionEvent.ACTION_CANCEL:
                view.setAlpha(collapsed ? COLLAPSED_ALPHA : EXPANDED_ALPHA);
                postIdleCollapse();
                return true;
            default:
                return false;
        }
    }

    private void snapToEdge() {
        boolean right = isRight();
        params.x = right ? screenWidth() - params.width : 0;
        updateLayout();
    }

    private void expand() {
        collapsed = false;
        boolean right = isRight();
        params.width = dp(EXPANDED_SIZE_DP);
        params.height = dp(EXPANDED_SIZE_DP);
        params.x = right ? screenWidth() - params.width : 0;
        view.setAlpha(EXPANDED_ALPHA);
        updateLayout();
    }

    private void collapse() {
        if (destroyed || collapsed || view.getVisibility() != View.VISIBLE) {
            return;
        }
        collapsed = true;
        boolean right = isRight();
        params.width = dp(COLLAPSED_WIDTH_DP);
        params.height = dp(EXPANDED_SIZE_DP);
        params.x = right ? screenWidth() - params.width : 0;
        view.setAlpha(COLLAPSED_ALPHA);
        updateLayout();
    }

    private void postIdleCollapse() {
        handler.removeCallbacks(collapseTask);
        if (destroyed || collapsed || view.getVisibility() != View.VISIBLE || !isNearEdge()) {
            return;
        }
        handler.postDelayed(collapseTask, IDLE_COLLAPSE_MILLIS);
    }

    private boolean isNearEdge() {
        return params.x <= dp(8) || params.x + params.width >= screenWidth() - dp(8);
    }

    private boolean isRight() {
        return params.x + params.width / 2 >= screenWidth() / 2;
    }

    private void updateLayout() {
        if (!destroyed) {
            try {
                windowManager.updateViewLayout(view, params);
            } catch (RuntimeException ignored) {
            }
        }
    }

    private int dp(int value) {
        return Math.round(value * view.getResources().getDisplayMetrics().density);
    }

    private int screenWidth() {
        return view.getResources().getDisplayMetrics().widthPixels;
    }

    private int screenHeight() {
        return view.getResources().getDisplayMetrics().heightPixels;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}

package com.mahou.textbox;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Right-edge pill shown after leaving 魔裁 for a text keyboard so the user can always return. */
final class ImeReturnChip {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static LinearLayout chip;
    private static WindowManager windows;

    private ImeReturnChip() {}

    static boolean show(Context context) {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(context)) return false;
        Context app = context.getApplicationContext();
        if (Looper.myLooper() == Looper.getMainLooper()) return showOnMain(app);
        MAIN.post(() -> showOnMain(app));
        return true;
    }

    static void hide(Context context) {
        if (Looper.myLooper() == Looper.getMainLooper()) hideOnMain();
        else MAIN.post(ImeReturnChip::hideOnMain);
    }

    private static boolean showOnMain(Context app) {
        if (chip != null) return true;
        WindowManager manager = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
        if (manager == null) return false;
        float density = app.getResources().getDisplayMetrics().density;

        LinearLayout container = new LinearLayout(app);
        container.setOrientation(LinearLayout.HORIZONTAL);
        container.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xF51A2420);
        background.setCornerRadius(22 * density);
        background.setStroke(Math.max(1, Math.round(1.5f * density)), 0xFF51BD8C);
        container.setBackground(background);

        TextView action = new TextView(app);
        action.setText("回魔裁");
        action.setTextColor(0xFF69CFA1);
        action.setTextSize(15);
        action.setGravity(Gravity.CENTER);
        int vPad = Math.round(10 * density);
        action.setPadding(Math.round(14 * density), vPad, Math.round(8 * density), vPad);
        action.setContentDescription("回到魔裁图片输入法");
        action.setOnClickListener(clicked -> {
            if (InputMethodSupport.selectThisIme(app)) {
                hideOnMain();
                return;
            }
            app.startActivity(ImeReturnActivity.pickerIntent(app));
        });

        TextView close = new TextView(app);
        close.setText("×");
        close.setTextColor(Color.WHITE);
        close.setTextSize(16);
        close.setGravity(Gravity.CENTER);
        close.setPadding(Math.round(8 * density), vPad, Math.round(12 * density), vPad);
        close.setContentDescription("关闭回魔裁按钮");
        close.setOnClickListener(clicked -> hideOnMain());

        container.addView(action);
        container.addView(close);

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.CENTER_VERTICAL | Gravity.END;
        params.x = Math.round(10 * density);
        params.y = Math.round(-30 * density);
        try {
            manager.addView(container, params);
            chip = container;
            windows = manager;
            return true;
        } catch (RuntimeException ignored) {
            chip = null;
            windows = null;
            return false;
        }
    }

    private static void hideOnMain() {
        if (chip == null || windows == null) return;
        try { windows.removeView(chip); } catch (RuntimeException ignored) {}
        chip = null;
        windows = null;
    }
}

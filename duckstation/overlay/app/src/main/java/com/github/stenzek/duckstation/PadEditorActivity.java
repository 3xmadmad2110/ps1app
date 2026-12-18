package com.github.stenzek.duckstation;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

/**
 * PS1App: standalone touchscreen-controller layout editor, reachable from the
 * "edit layout" entry in DuckStation's controller settings (port 1). Renders
 * the currently selected touchscreen layout over a dark background with
 * DuckStation's own layout editor active (drag to move; the on-screen edit
 * button gives opacity, add/remove buttons, scale, reset). Everything is
 * stored under the standard view-type-keyed preferences, so it applies to
 * offline and online play alike.
 */
public class PadEditorActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF07080C);

        TouchscreenControllerView pad = new TouchscreenControllerView(this);
        root.addView(pad, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);

        enableImmersive(root);
        root.setOnSystemUiVisibilityChangeListener(visibility -> enableImmersive(root));

        final SharedPreferences sp = PreferenceManager.getDefaultSharedPreferences(this);
        final String controllerType = sp.getString("Controller1/Type", "DigitalController");
        final String viewType = sp.getString("Controller1/TouchscreenControllerView", "digital");
        if ("none".equals(viewType)) {
            Toast.makeText(this,
                    "اول «نوع نمای دسته تاچ» را در همین تنظیمات انتخاب کن، بعد ویرایش چیدمان",
                    Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        pad.init(0, controllerType, viewType, false, true);
        pad.startLayoutEditing(TouchscreenControllerView.EditMode.POSITION);

        Toast.makeText(this,
                "دکمه‌ها را بکشید؛ دکمه ویرایش (بالا) شفافیت، اندازه و حذف/افزودن دکمه‌ها را می‌دهد. "
                        + "با «خروج از ویرایشگر» یا دکمه بازگشت، تنظیمات ذخیره می‌شود",
                Toast.LENGTH_LONG).show();
    }

    private void enableImmersive(View decor) {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            enableImmersive(getWindow().getDecorView());
        }
    }
}

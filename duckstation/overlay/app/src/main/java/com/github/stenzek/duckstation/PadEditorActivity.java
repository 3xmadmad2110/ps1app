package com.github.stenzek.duckstation;

import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

/**
 * PS1App: standalone touch-pad editor, launched from the main-screen touch-pad
 * button (pencil next to a pad model). Renders the selected pad model over a
 * dark background with DuckStation's layout editor active (drag to move, the
 * on-screen edit button for opacity / add-remove / scale / reset). Everything
 * is saved per model in the shared preferences, so it applies to offline and
 * online play alike.
 */
public class PadEditorActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        final int styleIndex = getIntent().getIntExtra("style", 0);
        final String style = PadStyles.IDS[styleIndex % PadStyles.IDS.length];

        // select the model (writes its view type) so init() renders it
        PadStyles.setActive(this, style);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF07080C);

        TouchscreenControllerView pad = new TouchscreenControllerView(this);
        root.addView(pad, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);

        enableImmersive(root);
        root.setOnSystemUiVisibilityChangeListener(visibility -> enableImmersive(root));

        final String controllerType = androidx.preference.PreferenceManager
                .getDefaultSharedPreferences(this)
                .getString("Controller1/Type", "DigitalController");
        pad.init(0, controllerType, PadStyles.viewTypeFor(style), false, true);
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

    @Override
    public void onBackPressed() {
        super.onBackPressed();
    }
}

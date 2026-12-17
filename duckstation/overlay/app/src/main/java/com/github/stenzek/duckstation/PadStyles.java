package com.github.stenzek.duckstation;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.preference.PreferenceManager;

/**
 * PS1App: several touch-pad models. Every style owns its own settings namespace
 * (positions, scale, visibility, opacity), so editing one model never changes another.
 */
public final class PadStyles {
    public static final String PREF_STYLE = "farsipsx_pad_style";

    public static final String[] IDS = {"classic", "analog", "dual", "minimal", "sport", "glass"};
    public static final String[] NAMES = {
            "کلاسیک PS1",
            "تک‌آنالوگ",
            "دو آنالوگ",
            "مینیمال",
            "ورزشی (فوتبال)",
            "شفاف بزرگ",
    };
    public static final String[] VIEW_TYPES = {
            "digital", "analog_stick", "analog_sticks", "digital", "digital", "digital",
    };

    private static final String[] ORIENTATIONS = {"Landscape", "Portrait"};
    private static final String[] ACTION_BUTTONS = {"TriangleButton", "CircleButton", "CrossButton", "SquareButton"};
    private static final String[] ALL_VIEWS = {"DPad", "L1Button", "L2Button", "SelectButton", "StartButton",
            "TriangleButton", "CircleButton", "CrossButton", "SquareButton", "R1Button", "R2Button"};

    private PadStyles() {
    }

    public static int indexOf(String id) {
        for (int i = 0; i < IDS.length; i++) {
            if (IDS[i].equals(id))
                return i;
        }
        return 0;
    }

    public static String viewTypeFor(String id) {
        return VIEW_TYPES[indexOf(id)];
    }

    /** Namespace used by TouchscreenControllerView for the given style. */
    public static String keyPrefix(String id) {
        return "TouchscreenController/" + IDS[indexOf(id)];
    }

    public static String getActiveId(Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String id = prefs.getString(PREF_STYLE, IDS[0]);
        boolean valid = false;
        for (String candidate : IDS)
            if (candidate.equals(id))
                valid = true;
        if (!valid)
            id = IDS[0];
        ensureDefaults(prefs, id);
        return id;
    }

    /** Selects a style and switches the touch controller to its view type. */
    public static void setActive(Context context, String id) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        ensureDefaults(prefs, id);
        prefs.edit()
                .putString(PREF_STYLE, id)
                .putString("Controller1/TouchscreenControllerView", viewTypeFor(id))
                .apply();
    }

    /** Writes the factory layout of a style once; later user edits are never overwritten. */
    private static void ensureDefaults(SharedPreferences prefs, String id) {
        final String flag = "farsipsx_pad_init_" + id;
        if (prefs.getBoolean(flag, false))
            return;

        int index = indexOf(id);
        String prefix = keyPrefix(id);
        SharedPreferences.Editor editor = prefs.edit();
        editor.putInt(prefix + "/Opacity", opacityFor(index));

        for (String orientation : ORIENTATIONS) {
            for (int i = 0; i < ALL_VIEWS.length; i++) {
                String name = ALL_VIEWS[i];
                boolean isAction = i >= 5 && i <= 8;
                float scale = 1.0f;
                switch (index) {
                    case 4:     // sport: bigger action pad and D-pad
                        scale = isAction ? 1.2f : (name.equals("DPad") ? 1.15f : 1.0f);
                        break;
                    case 5:     // glass: everything bigger
                        scale = 1.25f;
                        break;
                    default:
                        break;
                }
                if (scale != 1.0f)
                    editor.putFloat(prefix + "/" + name + orientation + "Scale", scale);

                // minimal and sport drop the rarely used shoulder triggers
                if ((index == 3 || index == 4) && (name.equals("L2Button") || name.equals("R2Button")))
                    editor.putBoolean(prefix + "/" + name + orientation + "Visible", false);
            }
        }

        editor.putBoolean(flag, true);
        editor.apply();
    }

    private static int opacityFor(int index) {
        switch (index) {
            case 3:
                return 55;
            case 4:
                return 85;
            case 5:
                return 40;
            default:
                return 100;
        }
    }
}

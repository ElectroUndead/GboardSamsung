package dev.jason.gboardpatches.extension.hidelongpressaccents;

import android.content.Context;
import android.content.SharedPreferences;

/** Preferences for hiding diacritic/accent long-press popup variants on letter keys. */
public final class GboardHideLongPressAccentsSettings {
    private static final String PREFS_NAME = "gboard_patches_hide_long_press_accents";
    private static final String KEY_ENABLED = "enabled";

    private static volatile boolean cachedEnabled = true;
    private static volatile boolean initialized;

    private GboardHideLongPressAccentsSettings() {
    }

    public static boolean isEnabled(Context context) {
        if (!initialized && context != null) {
            synchronized (GboardHideLongPressAccentsSettings.class) {
                if (!initialized) {
                    SharedPreferences prefs = prefs(context);
                    cachedEnabled = prefs.getBoolean(KEY_ENABLED, true);
                    initialized = true;
                }
            }
        }
        return cachedEnabled;
    }

    public static void writeEnabled(Context context, boolean enabled) {
        cachedEnabled = enabled;
        initialized = true;
        if (context != null) {
            prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }
}

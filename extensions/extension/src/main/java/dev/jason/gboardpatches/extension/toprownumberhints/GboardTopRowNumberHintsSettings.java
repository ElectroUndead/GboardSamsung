package dev.jason.gboardpatches.extension.toprownumberhints;

import android.content.Context;
import android.content.SharedPreferences;

/** Preferences for showing digit corner hints on top-row letter keys. */
public final class GboardTopRowNumberHintsSettings {
    private static final String PREFS_NAME = "gboard_patches_top_row_number_hints";
    private static final String KEY_ENABLED = "enabled";

    private static volatile boolean cachedEnabled = true;
    private static volatile boolean initialized;

    private GboardTopRowNumberHintsSettings() {
    }

    public static boolean isEnabled(Context context) {
        if (!initialized && context != null) {
            synchronized (GboardTopRowNumberHintsSettings.class) {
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

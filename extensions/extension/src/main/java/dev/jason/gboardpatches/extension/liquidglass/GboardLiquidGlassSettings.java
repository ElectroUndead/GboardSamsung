package dev.jason.gboardpatches.extension.liquidglass;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.concurrent.atomic.AtomicInteger;

import dev.jason.gboardpatches.extension.keyeffects.GboardKeyEffectsSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

/** Persistent settings for Liquid Glass keycaps. */
public final class GboardLiquidGlassSettings {
    public static final String PREF_KEY_ENABLED = "pref_liquid_glass_enabled";
    public static final String PREF_KEY_EDGE_INTENSITY = "pref_liquid_glass_edge_intensity";
    public static final String PREF_KEY_TINT_INTENSITY = "pref_liquid_glass_tint_intensity";
    public static final String PREF_KEY_DISPERSION = "pref_liquid_glass_dispersion";
    public static final String PREF_KEY_LENS_ENABLED = "pref_liquid_glass_lens_enabled";
    public static final String PREF_KEY_JELLY_ENABLED = "pref_liquid_glass_jelly_enabled";
    public static final String PREF_KEY_TILT_LIGHT_ENABLED = "pref_liquid_glass_tilt_light_enabled";

    public static final boolean DEFAULT_ENABLED = false;
    public static final int DEFAULT_EDGE_INTENSITY = 100;
    public static final int DEFAULT_TINT_INTENSITY = 100;
    public static final int DEFAULT_DISPERSION = 100;
    public static final boolean DEFAULT_LENS_ENABLED = true;
    public static final boolean DEFAULT_JELLY_ENABLED = true;
    public static final boolean DEFAULT_TILT_LIGHT_ENABLED = false;

    public static final int MIN_EDGE_INTENSITY = 20;
    public static final int MAX_EDGE_INTENSITY = 200;
    public static final int MIN_TINT_INTENSITY = 20;
    public static final int MAX_TINT_INTENSITY = 200;
    public static final int MIN_DISPERSION = 0;
    public static final int MAX_DISPERSION = 200;

    private static final AtomicInteger CONFIG_VERSION = new AtomicInteger(1);

    private GboardLiquidGlassSettings() {
    }

    public static int getConfigVersion() {
        return CONFIG_VERSION.get();
    }

    public static boolean isEnabled(Context context) {
        return GboardPatchesSettings.readRuntimeSetting(
                context,
                prefs -> readBoolean(prefs, PREF_KEY_ENABLED, DEFAULT_ENABLED),
                DEFAULT_ENABLED);
    }

    public static boolean readEnabled(SharedPreferences preferences) {
        return readBoolean(preferences, PREF_KEY_ENABLED, DEFAULT_ENABLED);
    }

    public static boolean writeEnabled(Context context, boolean enabled) {
        if (context == null) return false;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        if (prefs == null) return false;
        boolean ok = prefs.edit().putBoolean(PREF_KEY_ENABLED, enabled).commit();
        if (ok) {
            CONFIG_VERSION.incrementAndGet();
            if (enabled) {
                // Mutually exclusive with visual Key Press Effects to avoid scale/background conflicts.
                // Custom Key Sounds remain untouched and keep working.
                if (GboardKeyEffectsSettings.isEffectsMasterEnabled(context)) {
                    GboardKeyEffectsSettings.writeEffectsMasterEnabled(context, false);
                }
            }
        }
        return ok;
    }

    public static boolean writeEnabledInternal(Context context, boolean enabled) {
        if (context == null) return false;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        boolean ok = prefs != null && prefs.edit().putBoolean(PREF_KEY_ENABLED, enabled).commit();
        if (ok) {
            CONFIG_VERSION.incrementAndGet();
        }
        return ok;
    }

    public static int readEdgeIntensity(SharedPreferences preferences) {
        return clamp(readInt(preferences, PREF_KEY_EDGE_INTENSITY, DEFAULT_EDGE_INTENSITY),
                MIN_EDGE_INTENSITY, MAX_EDGE_INTENSITY);
    }

    public static boolean writeEdgeIntensity(Context context, int value) {
        return writeInt(context, PREF_KEY_EDGE_INTENSITY,
                clamp(value, MIN_EDGE_INTENSITY, MAX_EDGE_INTENSITY));
    }

    public static int readTintIntensity(SharedPreferences preferences) {
        return clamp(readInt(preferences, PREF_KEY_TINT_INTENSITY, DEFAULT_TINT_INTENSITY),
                MIN_TINT_INTENSITY, MAX_TINT_INTENSITY);
    }

    public static boolean writeTintIntensity(Context context, int value) {
        return writeInt(context, PREF_KEY_TINT_INTENSITY,
                clamp(value, MIN_TINT_INTENSITY, MAX_TINT_INTENSITY));
    }

    public static int readDispersion(SharedPreferences preferences) {
        return clamp(readInt(preferences, PREF_KEY_DISPERSION, DEFAULT_DISPERSION),
                MIN_DISPERSION, MAX_DISPERSION);
    }

    public static boolean writeDispersion(Context context, int value) {
        return writeInt(context, PREF_KEY_DISPERSION,
                clamp(value, MIN_DISPERSION, MAX_DISPERSION));
    }

    public static boolean readLensEnabled(SharedPreferences preferences) {
        return readBoolean(preferences, PREF_KEY_LENS_ENABLED, DEFAULT_LENS_ENABLED);
    }

    public static boolean writeLensEnabled(Context context, boolean enabled) {
        return writeBoolean(context, PREF_KEY_LENS_ENABLED, enabled);
    }

    public static boolean readJellyEnabled(SharedPreferences preferences) {
        return readBoolean(preferences, PREF_KEY_JELLY_ENABLED, DEFAULT_JELLY_ENABLED);
    }

    public static boolean writeJellyEnabled(Context context, boolean enabled) {
        return writeBoolean(context, PREF_KEY_JELLY_ENABLED, enabled);
    }

    public static boolean readTiltLightEnabled(SharedPreferences preferences) {
        return readBoolean(preferences, PREF_KEY_TILT_LIGHT_ENABLED, DEFAULT_TILT_LIGHT_ENABLED);
    }

    public static boolean writeTiltLightEnabled(Context context, boolean enabled) {
        return writeBoolean(context, PREF_KEY_TILT_LIGHT_ENABLED, enabled);
    }

    public static void ensureDefaults(SharedPreferences preferences) {
        if (preferences == null) return;
        SharedPreferences.Editor editor = preferences.edit();
        boolean changed = false;
        if (!preferences.contains(PREF_KEY_ENABLED)) {
            editor.putBoolean(PREF_KEY_ENABLED, DEFAULT_ENABLED);
            changed = true;
        }
        if (!preferences.contains(PREF_KEY_EDGE_INTENSITY)) {
            editor.putInt(PREF_KEY_EDGE_INTENSITY, DEFAULT_EDGE_INTENSITY);
            changed = true;
        }
        if (!preferences.contains(PREF_KEY_TINT_INTENSITY)) {
            editor.putInt(PREF_KEY_TINT_INTENSITY, DEFAULT_TINT_INTENSITY);
            changed = true;
        }
        if (!preferences.contains(PREF_KEY_DISPERSION)) {
            editor.putInt(PREF_KEY_DISPERSION, DEFAULT_DISPERSION);
            changed = true;
        }
        if (!preferences.contains(PREF_KEY_LENS_ENABLED)) {
            editor.putBoolean(PREF_KEY_LENS_ENABLED, DEFAULT_LENS_ENABLED);
            changed = true;
        }
        if (!preferences.contains(PREF_KEY_JELLY_ENABLED)) {
            editor.putBoolean(PREF_KEY_JELLY_ENABLED, DEFAULT_JELLY_ENABLED);
            changed = true;
        }
        if (!preferences.contains(PREF_KEY_TILT_LIGHT_ENABLED)) {
            editor.putBoolean(PREF_KEY_TILT_LIGHT_ENABLED, DEFAULT_TILT_LIGHT_ENABLED);
            changed = true;
        }
        if (changed) {
            editor.apply();
        }
    }

    private static boolean readBoolean(SharedPreferences preferences, String key, boolean fallback) {
        if (preferences == null) return fallback;
        Object raw = preferences.getAll().get(key);
        if (raw instanceof Boolean value) return value;
        if (raw instanceof String text) {
            if ("true".equalsIgnoreCase(text)) return true;
            if ("false".equalsIgnoreCase(text)) return false;
        }
        return fallback;
    }

    private static boolean writeBoolean(Context context, String key, boolean value) {
        if (context == null) return false;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        boolean ok = prefs != null && prefs.edit().putBoolean(key, value).commit();
        if (ok) {
            CONFIG_VERSION.incrementAndGet();
        }
        return ok;
    }

    private static int readInt(SharedPreferences preferences, String key, int fallback) {
        if (preferences == null) return fallback;
        Object raw = preferences.getAll().get(key);
        if (raw instanceof Number number) return number.intValue();
        try {
            return Integer.parseInt(String.valueOf(raw));
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static boolean writeInt(Context context, String key, int value) {
        if (context == null) return false;
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        boolean ok = prefs != null && prefs.edit().putInt(key, value).commit();
        if (ok) {
            CONFIG_VERSION.incrementAndGet();
        }
        return ok;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}

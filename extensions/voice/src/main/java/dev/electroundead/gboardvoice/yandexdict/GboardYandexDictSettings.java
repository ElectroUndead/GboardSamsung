package dev.electroundead.gboardvoice.yandexdict;

import android.content.Context;
import android.content.SharedPreferences;
import dev.electroundead.gboardvoice.VoiceSettings;
import java.io.File;

/** Persistent settings for the custom Yandex Max / YDIC suggestion engine. */
public final class GboardYandexDictSettings {
    public static final String KEY_ENABLED = "yandex_dict_enabled";
    public static final String KEY_FILE_PATH = "yandex_dict_file_path";
    public static final String DEFAULT_FILE_NAME = "yandex_max_ru.ydic";
    public static final String DICT_SUBDIR = "yandex_dict";

    private GboardYandexDictSettings() {
    }

    public static boolean isEnabled(Context context) {
        if (context == null) return false;
        SharedPreferences prefs = VoiceSettings.prefs(context);
        return prefs.getBoolean(KEY_ENABLED, false);
    }

    public static void setEnabled(Context context, boolean enabled) {
        if (context == null) return;
        SharedPreferences prefs = VoiceSettings.prefs(context);
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply();
        GboardYandexDictRuntime.onSettingChanged(context, enabled);
    }

    public static File getPrivateDictFile(Context context) {
        File dir = new File(context.getFilesDir(), DICT_SUBDIR);
        return new File(dir, DEFAULT_FILE_NAME);
    }

    public static File resolveActiveDictFile(Context context) {
        if (context == null) return null;
        SharedPreferences prefs = VoiceSettings.prefs(context);
        String customPath = prefs.getString(KEY_FILE_PATH, null);
        if (customPath != null && !customPath.isEmpty()) {
            File f = new File(customPath);
            if (f.isFile() && f.length() > 32) {
                return f;
            }
        }
        File priv = getPrivateDictFile(context);
        if (priv.isFile() && priv.length() > 32) {
            return priv;
        }
        File download = new File("/sdcard/Download/" + DEFAULT_FILE_NAME);
        if (download.isFile() && download.length() > 32) {
            return download;
        }
        return null;
    }

    public static void setCustomFilePath(Context context, String path) {
        if (context == null) return;
        SharedPreferences prefs = VoiceSettings.prefs(context);
        prefs.edit().putString(KEY_FILE_PATH, path).apply();
        GboardYandexDictRuntime.reloadAsync(context);
    }
}

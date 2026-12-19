package dev.electroundead.gboardvoice;

import android.content.Context;
import android.content.SharedPreferences;

public final class VoiceSettings {
    public static final String PREFS_NAME = "gboard_voice_prefs";

    public static final String PROVIDER_GIGAAM_DEV = "gigaam_dev";
    public static final String PROVIDER_ELEVENLABS = "elevenlabs";
    public static final String PROVIDER_DEEPGRAM = "deepgram";
    public static final String PROVIDER_GROQ = "groq";
    public static final String PROVIDER_STOCK = "stock";

    public static final String VARIANT_DEFAULT = "default";
    public static final String VARIANT_10K = "10k";

    public static final String KEY_PROVIDER = "provider";
    public static final String KEY_MODEL_VARIANT = "model_variant";
    public static final String KEY_SHARED_FOLDER = "use_shared_folder";
    public static final String KEY_LANGUAGE = "language";
    public static final String KEY_THREADS = "threads";
    public static final String KEY_ELEVENLABS_KEY = "elevenlabs_api_key";
    public static final String KEY_DEEPGRAM_KEY = "deepgram_api_key";
    public static final String KEY_GROQ_KEY = "groq_api_key";
    public static final String KEY_SPACEBAR_VOICE = "spacebar_voice_enabled";
    public static final String KEY_SPACEBAR_HOLD = "spacebar_voice_hold_mode";
    public static final String KEY_HIDE_HEADER_MIC = "hide_header_mic";

    private VoiceSettings() {}

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static String getProvider(Context ctx) {
        return prefs(ctx).getString(KEY_PROVIDER, PROVIDER_GIGAAM_DEV);
    }

    public static void setProvider(Context ctx, String provider) {
        prefs(ctx).edit().putString(KEY_PROVIDER, provider).apply();
    }

    public static String getModelVariant(Context ctx) {
        return prefs(ctx).getString(KEY_MODEL_VARIANT, VARIANT_DEFAULT);
    }

    public static void setModelVariant(Context ctx, String variant) {
        prefs(ctx).edit().putString(KEY_MODEL_VARIANT, variant).apply();
    }

    public static boolean isUseSharedFolder(Context ctx) {
        return prefs(ctx).getBoolean(KEY_SHARED_FOLDER, false);
    }

    public static void setUseSharedFolder(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_SHARED_FOLDER, enabled).apply();
    }

    public static String getLanguage(Context ctx) {
        return prefs(ctx).getString(KEY_LANGUAGE, "ru");
    }

    public static void setLanguage(Context ctx, String lang) {
        prefs(ctx).edit().putString(KEY_LANGUAGE, lang).apply();
    }

    public static int getThreads(Context ctx) {
        int def = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
        return prefs(ctx).getInt(KEY_THREADS, def);
    }

    public static void setThreads(Context ctx, int threads) {
        prefs(ctx).edit().putInt(KEY_THREADS, Math.max(1, Math.min(8, threads))).apply();
    }

    public static String getElevenLabsKey(Context ctx) {
        return prefs(ctx).getString(KEY_ELEVENLABS_KEY, "").trim();
    }

    public static void setElevenLabsKey(Context ctx, String key) {
        prefs(ctx).edit().putString(KEY_ELEVENLABS_KEY, key == null ? "" : key.trim()).apply();
    }

    public static String getDeepgramKey(Context ctx) {
        return prefs(ctx).getString(KEY_DEEPGRAM_KEY, "").trim();
    }

    public static void setDeepgramKey(Context ctx, String key) {
        prefs(ctx).edit().putString(KEY_DEEPGRAM_KEY, key == null ? "" : key.trim()).apply();
    }

    public static String getGroqKey(Context ctx) {
        return prefs(ctx).getString(KEY_GROQ_KEY, "").trim();
    }

    public static void setGroqKey(Context ctx, String key) {
        prefs(ctx).edit().putString(KEY_GROQ_KEY, key == null ? "" : key.trim()).apply();
    }

    public static boolean isSpacebarVoiceEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_SPACEBAR_VOICE, true);
    }

    public static void setSpacebarVoiceEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_SPACEBAR_VOICE, enabled).apply();
    }

    public static boolean isSpacebarHoldMode(Context ctx) {
        return prefs(ctx).getBoolean(KEY_SPACEBAR_HOLD, true);
    }

    public static void setSpacebarHoldMode(Context ctx, boolean hold) {
        prefs(ctx).edit().putBoolean(KEY_SPACEBAR_HOLD, hold).apply();
    }

    public static boolean isHideHeaderMic(Context ctx) {
        return prefs(ctx).getBoolean(KEY_HIDE_HEADER_MIC, false);
    }

    public static void setHideHeaderMic(Context ctx, boolean hide) {
        prefs(ctx).edit().putBoolean(KEY_HIDE_HEADER_MIC, hide).apply();
    }

    public static boolean isInterceptEnabled(Context ctx) {
        return !PROVIDER_STOCK.equals(getProvider(ctx));
    }
}
package dev.electroundead.gboardvoice;

import android.util.Log;
import java.io.File;

public final class TranscribeNative {
    private static final String TAG = "GboardVoice.Native";
    private static volatile boolean sLibLoaded = false;
    private static volatile Throwable sLibError = null;

    private static final Object LOCK = new Object();
    private static long sHandle = 0L;
    private static String sLoadedPath = null;
    private static int sLoadedThreads = 0;

    private TranscribeNative() {}

    public static synchronized boolean ensureLibraryLoaded() {
        if (sLibLoaded) return true;
        if (sLibError != null) return false;
        try {
            System.loadLibrary("gboard_transcribe");
            sLibLoaded = true;
            return true;
        } catch (Throwable t) {
            sLibError = t;
            Log.e(TAG, "Failed to load libgboard_transcribe.so", t);
            return false;
        }
    }

    public static String getLibraryError() {
        return sLibError == null ? null : sLibError.toString();
    }

    public static String transcribe(File modelFile, float[] pcm, String lang, int threads) {
        if (!ensureLibraryLoaded()) {
            throw new IllegalStateException("Нативная библиотека transcribe.cpp не загружена: " + getLibraryError());
        }
        if (modelFile == null || !modelFile.isFile()) {
            throw new IllegalStateException("Файл модели GigaAM-Dev не найден");
        }
        if (pcm == null || pcm.length == 0) return "";
        int effectiveThreads = Math.max(1, Math.min(8, threads));
        String absPath = modelFile.getAbsolutePath();

        synchronized (LOCK) {
            if (sHandle == 0L || !absPath.equals(sLoadedPath) || sLoadedThreads != effectiveThreads) {
                if (sHandle != 0L) {
                    nativeClose(sHandle);
                    sHandle = 0L;
                    sLoadedPath = null;
                }
                long h = nativeOpen(absPath, effectiveThreads);
                if (h == 0L) {
                    throw new IllegalStateException("Не удалось загрузить модель: " + modelFile.getName());
                }
                sHandle = h;
                sLoadedPath = absPath;
                sLoadedThreads = effectiveThreads;
            }
            String res = nativeTranscribe(sHandle, pcm, lang == null ? "ru" : lang);
            return res == null ? "" : res.trim();
        }
    }

    public static void unload() {
        synchronized (LOCK) {
            if (sHandle != 0L) {
                nativeClose(sHandle);
                sHandle = 0L;
                sLoadedPath = null;
                sLoadedThreads = 0;
            }
        }
    }

    private static native long nativeOpen(String modelPath, int threads);
    private static native String nativeTranscribe(long handle, float[] pcm, String lang);
    private static native void nativeClose(long handle);
}
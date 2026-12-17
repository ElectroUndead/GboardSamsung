package dev.jason.gboardpatches.extension.hidelongpressaccents;

import android.content.Context;
import android.util.Log;
import android.view.View;

import dev.jason.gboardpatches.extension.longpressquickactions.GboardLongPressQuickActionsReflectionHandles;
import dev.jason.gboardpatches.extension.longpressquickactions.GboardLongPressQuickActionsRuntime;

import java.lang.ref.WeakReference;
import java.text.Normalizer;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Strips diacritic/accent long-press popup variants on single-letter keys while preserving
 * digits, punctuation, system actions, and Cyrillic yo/short-i.
 */
public final class GboardHideLongPressAccentsRuntime {
    private static final String TAG = "GboardPatches";
    private static final String LOG_PREFIX = "[gboard-hide-long-press-accents] ";
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");

    private static final Map<Object, Object> PATCHED_METADATA_BY_ORIGINAL =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, WeakReference<Object>> ORIGINAL_METADATA_BY_PATCHED =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, Boolean> UNPATCHED_METADATA_MARKERS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, Boolean> PATCHED_METADATA_MARKERS =
            Collections.synchronizedMap(new WeakHashMap<>());

    private static final AtomicInteger ERROR_LOG_COUNT = new AtomicInteger();

    private GboardHideLongPressAccentsRuntime() {
    }

    public static Object maybePatchMetadata(Object metadata, View softKeyView) {
        if (metadata == null) {
            return null;
        }
        Context context = softKeyView == null ? null : softKeyView.getContext();
        boolean enabled = GboardHideLongPressAccentsSettings.isEnabled(context);
        if (!enabled) {
            return restoreOriginalIfPatched(metadata);
        }
        if (Boolean.TRUE.equals(PATCHED_METADATA_MARKERS.get(metadata))
                || Boolean.TRUE.equals(UNPATCHED_METADATA_MARKERS.get(metadata))) {
            return metadata;
        }
        try {
            synchronized (PATCHED_METADATA_BY_ORIGINAL) {
                Object cached = PATCHED_METADATA_BY_ORIGINAL.get(metadata);
                if (cached != null) {
                    return cached;
                }
                ClassLoader classLoader = metadata.getClass().getClassLoader();
                GboardLongPressQuickActionsReflectionHandles handles =
                        GboardLongPressQuickActionsRuntime.reflectionHandles(classLoader);
                String pressText = handles.extractPressText(metadata);
                if (!isSingleLetterKey(pressText)) {
                    UNPATCHED_METADATA_MARKERS.put(metadata, Boolean.TRUE);
                    return metadata;
                }
                Object longPressAction = handles.extractLongPressAction(metadata);
                if (longPressAction == null) {
                    UNPATCHED_METADATA_MARKERS.put(metadata, Boolean.TRUE);
                    return metadata;
                }
                Object[] entries = handles.extractLongPressEntries(longPressAction);
                if (entries.length == 0) {
                    UNPATCHED_METADATA_MARKERS.put(metadata, Boolean.TRUE);
                    return metadata;
                }
                String baseFolded = stripDiacritics(pressText).toLowerCase(Locale.ROOT);
                boolean[] keepMask = new boolean[entries.length];
                boolean droppedAny = false;
                for (int i = 0; i < entries.length; i++) {
                    Object entry = entries[i];
                    boolean keep = true;
                    if (entry != null) {
                        int keycode = handles.extractEntryCode(entry);
                        Object payload = handles.extractEntryPayload(entry);
                        if (shouldDropAccentEntry(pressText, baseFolded, keycode, payload)) {
                            keep = false;
                            droppedAny = true;
                        }
                    }
                    keepMask[i] = keep;
                }
                if (!droppedAny) {
                    UNPATCHED_METADATA_MARKERS.put(metadata, Boolean.TRUE);
                    return metadata;
                }
                Object patched = handles.filterLongPressAction(metadata, longPressAction, keepMask);
                if (patched == null) {
                    UNPATCHED_METADATA_MARKERS.put(metadata, Boolean.TRUE);
                    return metadata;
                }
                PATCHED_METADATA_BY_ORIGINAL.put(metadata, patched);
                ORIGINAL_METADATA_BY_PATCHED.put(patched, new WeakReference<>(metadata));
                PATCHED_METADATA_MARKERS.put(patched, Boolean.TRUE);
                return patched;
            }
        } catch (Throwable throwable) {
            UNPATCHED_METADATA_MARKERS.put(metadata, Boolean.TRUE);
            if (ERROR_LOG_COUNT.getAndIncrement() < 5) {
                Log.w(TAG, LOG_PREFIX + "metadata filter failed", throwable);
            }
            return metadata;
        }
    }

    private static Object restoreOriginalIfPatched(Object metadata) {
        WeakReference<Object> originalRef = ORIGINAL_METADATA_BY_PATCHED.get(metadata);
        if (originalRef == null) {
            return metadata;
        }
        Object original = originalRef.get();
        return original != null ? original : metadata;
    }

    static boolean isSingleLetterKey(String pressText) {
        if (pressText == null || pressText.isEmpty()) {
            return false;
        }
        int cp = pressText.codePointAt(0);
        return Character.charCount(cp) == pressText.length() && Character.isLetter(cp);
    }

    static boolean shouldDropAccentEntry(
            String baseText,
            String baseFolded,
            int keycode,
            Object payload) {
        // Gboard uses PLAIN_TEXT_KEY_CODE (-10009) for long-press text variants (à, á, æ, etc.).
        if ((keycode < 0 && keycode != -10009) || !(payload instanceof CharSequence cs)) {
            return false;
        }
        String candidate = cs.toString();
        if (candidate.isEmpty() || candidate.equalsIgnoreCase(baseText)) {
            return false;
        }
        // Only filter single grapheme letter variants (never digits, punctuation, or multi-char tokens).
        if (candidate.length() > 3) {
            return false;
        }
        int firstCp = candidate.codePointAt(0);
        if (!Character.isLetter(firstCp)) {
            return false;
        }
        // Always keep distinct Cyrillic letters yo/YO and short-i/SHORT-I.
        if (isProtectedCyrillicLetter(candidate)) {
            return false;
        }
        String candidateFolded = stripDiacritics(candidate).toLowerCase(Locale.ROOT);
        if (candidateFolded.equals(baseFolded)) {
            return true;
        }
        return isPrecomposedLatinVariant(baseFolded, candidateFolded);
    }

    private static boolean isProtectedCyrillicLetter(String value) {
        char c = value.charAt(0);
        return c == '\u0451' || c == '\u0401' // ё, Ё
                || c == '\u0439' || c == '\u0419'; // й, Й
    }

    private static boolean isPrecomposedLatinVariant(String baseFolded, String candidateFolded) {
        if (baseFolded.length() != 1) {
            return false;
        }
        char b = baseFolded.charAt(0);
        return switch (b) {
            case 'a' -> candidateFolded.equals("\u00e6"); // æ
            case 'o' -> candidateFolded.equals("\u00f8") || candidateFolded.equals("\u0153"); // ø, œ
            case 'l' -> candidateFolded.equals("\u0142"); // ł
            case 'd' -> candidateFolded.equals("\u0111") || candidateFolded.equals("\u00f0"); // đ, ð
            case 's' -> candidateFolded.equals("\u00df"); // ß
            case 't' -> candidateFolded.equals("\u00fe"); // þ
            case 'n' -> candidateFolded.equals("\u014b"); // ŋ
            default -> false;
        };
    }

    private static String stripDiacritics(String input) {
        String normalized = Normalizer.normalize(input, Normalizer.Form.NFD);
        return COMBINING_MARKS.matcher(normalized).replaceAll("");
    }
}

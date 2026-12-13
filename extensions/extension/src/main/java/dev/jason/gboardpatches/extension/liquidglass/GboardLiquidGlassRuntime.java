package dev.jason.gboardpatches.extension.liquidglass;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableContainer;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.TextView;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;
import dev.jason.gboardpatches.extension.toolbarroundchips.GboardToolbarRoundChipsSettings;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Applies Liquid Glass keycaps directly on SoftKeyView and reconciles Gboard skin refreshes
 * before draw via a lightweight per-root ViewTreeObserver without stacking Window.Callback wrappers.
 */
public final class GboardLiquidGlassRuntime {
    private static final String CANDIDATES_AREA_TAG = ".candidates-area";
    private static final String CANDIDATE_KEY_TAG = ".for-candidate-key";
    private static final String CLIPBOARD_ITEM_TAG = ".keyboard-clipboard-item";
    private static final String ACCESS_POINT_BAR_BG_TAG = ".access-point-bar-item-ripple-background";
    private static final String ACCESS_POINT_ITEM_BG_TAG = ".access-point-item-background";
    private static final String BACKGROUND_ICON_TAG = ".background-icon";
    private static final String ACTION_KEY_BG_TAG = ".background-icon.for-action-key";
    private static final String SPACE_BAR_TAG = ".space_bar";
    private static final String KEYTOP_TAG = ".keytop";
    private static final String MIC_BG_TAG = ".background-icon.for-mic";
    private static final String MENU_ICON_TAG = ".access-point-menu-icon";
    private static final String MENU_ENTRY_ICON_TAG = ".access-point-entry-menu-icon";
    private static final String SIDE_FRAME_TAG = ".side-frame-button";

    private static final long CONFIG_CACHE_TTL_MS = 400L;

    private static final Map<View, Drawable> SAVED_ORIGINAL_BACKGROUNDS = new WeakHashMap<>();
    private static final Map<View, Drawable> SAVED_ORIGINAL_FOREGROUNDS = new WeakHashMap<>();
    private static final Map<ImageView, Drawable> SAVED_ORIGINAL_IMAGE_DRAWABLES = new WeakHashMap<>();
    private static final Map<View, Boolean> TRACKED_SOFT_KEYS = new WeakHashMap<>();
    private static final Map<View, RootWatcher> WATCHED_ROOTS = new WeakHashMap<>();

    private GboardLiquidGlassRuntime() {
    }

    public static void afterSoftKeyBind(View softKeyView) {
        if (softKeyView == null) return;
        try {
            Context context = softKeyView.getContext();
            if (context == null) return;
            TRACKED_SOFT_KEYS.put(softKeyView, Boolean.TRUE);
            RootWatcher watcher = ensureRootWatcher(softKeyView);
            ConfigSnapshot cfg = watcher != null
                    ? watcher.getConfig(context)
                    : readConfigSnapshot(context);
            if (!cfg.enabled) {
                restoreSoftKey(softKeyView);
                return;
            }
            if (isExcludedContainer(softKeyView)) {
                restoreSoftKey(softKeyView);
                return;
            }
            reconcileSoftKey(softKeyView, context, cfg, isDarkTheme(context));
        } catch (Throwable ignored) {
            // Visual key styling must never disrupt typing or key binding.
        }
    }

    private static void reconcileSoftKey(
            View softKeyView,
            Context context,
            ConfigSnapshot cfg,
            boolean dark) {
        if (isExcludedContainer(softKeyView)) {
            restoreSoftKey(softKeyView);
            return;
        }
        Target target = resolveKeycapTarget(softKeyView, context);
        if (target == null) {
            return;
        }
        Drawable currentBg = softKeyView.getBackground();
        if (currentBg instanceof GboardLiquidGlassKeyDrawable existing
                && existing.matches(dark, target.actionKey, target.pillShape)
                && !hasPaintedForeground(softKeyView)
                && !hasPaintedInnerFills(softKeyView, context)) {
            existing.updateConfig(
                    cfg.edgePct, cfg.tintPct, cfg.dispPct, cfg.lensEnabled, cfg.jellyEnabled);
            GboardLiquidGlassShader.trackKey(softKeyView);
            return;
        }

        if (currentBg != null && !(currentBg instanceof GboardLiquidGlassKeyDrawable)) {
            SAVED_ORIGINAL_BACKGROUNDS.putIfAbsent(softKeyView, currentBg);
        } else if (currentBg == null && !SAVED_ORIGINAL_BACKGROUNDS.containsKey(softKeyView)) {
            SAVED_ORIGINAL_BACKGROUNDS.put(softKeyView, null);
        }

        stripKeyForeground(softKeyView);
        stripInnerFills(softKeyView, context);

        if (currentBg instanceof GboardLiquidGlassKeyDrawable existing
                && existing.matches(dark, target.actionKey, target.pillShape)) {
            existing.updateConfig(
                    cfg.edgePct, cfg.tintPct, cfg.dispPct, cfg.lensEnabled, cfg.jellyEnabled);
        } else {
            if (currentBg instanceof GboardLiquidGlassKeyDrawable oldGlass) {
                oldGlass.detach();
            }
            GboardLiquidGlassKeyDrawable drawable = new GboardLiquidGlassKeyDrawable(
                    softKeyView, softKeyView, dark, target.actionKey, target.pillShape,
                    cfg.edgePct, cfg.tintPct, cfg.dispPct, cfg.lensEnabled, cfg.jellyEnabled);
            softKeyView.setBackground(drawable);
        }
        GboardLiquidGlassShader.trackKey(softKeyView);
    }

    private static RootWatcher ensureRootWatcher(View softKeyView) {
        View root = softKeyView.getRootView();
        if (root == null) return null;
        RootWatcher existing = WATCHED_ROOTS.get(root);
        if (existing != null) {
            existing.attachIfNeeded();
            return existing;
        }
        RootWatcher created = new RootWatcher(root);
        WATCHED_ROOTS.put(root, created);
        created.install();
        return created;
    }

    private static void sweepSoftKeys(View view, List<View> out) {
        if (view == null || view.getVisibility() != View.VISIBLE) return;
        String cls = view.getClass().getName();
        if (cls.endsWith("SoftKeyView")) {
            out.add(view);
            return;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                sweepSoftKeys(group.getChildAt(i), out);
            }
        }
    }

    private static void restoreSoftKey(View view) {
        if (view == null) return;
        if (view.getBackground() instanceof GboardLiquidGlassKeyDrawable glass) {
            glass.detach();
            if (SAVED_ORIGINAL_BACKGROUNDS.containsKey(view)) {
                view.setBackground(SAVED_ORIGINAL_BACKGROUNDS.remove(view));
            } else {
                view.setBackground(null);
            }
        } else if (SAVED_ORIGINAL_BACKGROUNDS.containsKey(view)) {
            Drawable orig = SAVED_ORIGINAL_BACKGROUNDS.remove(view);
            if (orig != null) {
                view.setBackground(orig);
            }
        }
        if (SAVED_ORIGINAL_FOREGROUNDS.containsKey(view)) {
            view.setForeground(SAVED_ORIGINAL_FOREGROUNDS.remove(view));
        }
        if (view instanceof ImageView img && SAVED_ORIGINAL_IMAGE_DRAWABLES.containsKey(img)) {
            img.setImageDrawable(SAVED_ORIGINAL_IMAGE_DRAWABLES.remove(img));
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                restoreSoftKey(group.getChildAt(i));
            }
        }
    }

    private static void restoreAllInRoot(View root) {
        if (root == null) return;
        List<View> keys = new ArrayList<>(TRACKED_SOFT_KEYS.keySet());
        for (View key : keys) {
            if (key != null && key.getRootView() == root) {
                restoreSoftKey(key);
            }
        }
    }

    private static boolean isExcludedContainer(View softKeyView) {
        if (hasSemanticToken(softKeyView, CANDIDATE_KEY_TAG)
                || hasSemanticToken(softKeyView, CLIPBOARD_ITEM_TAG)) {
            return true;
        }
        ViewParent parent = softKeyView.getParent();
        int depth = 0;
        while (parent instanceof View view && depth < 8) {
            if (hasSemanticToken(view, CANDIDATES_AREA_TAG)) {
                return true;
            }
            parent = view.getParent();
            depth++;
        }
        return false;
    }

    private static Target resolveKeycapTarget(View softKeyView, Context context) {
        boolean isImeAction = isImeActionId(softKeyView) || isActionTag(softKeyView);
        View actionHost = findTaggedChild(softKeyView, ACTION_KEY_BG_TAG, 4);
        if (actionHost != null) {
            return new Target(actionHost, true, isInHeader(softKeyView));
        }
        View spaceHost = findTaggedChild(softKeyView, SPACE_BAR_TAG, 4);
        if (spaceHost != null) {
            return new Target(spaceHost, false, false);
        }
        View keytopHost = findTaggedChild(softKeyView, KEYTOP_TAG, 4);
        if (keytopHost != null) {
            return new Target(keytopHost, isImeAction, false);
        }
        View micHost = findTaggedChild(softKeyView, MIC_BG_TAG, 4);
        if (micHost != null) {
            return new Target(micHost, true, true);
        }
        View menuHost = findTaggedChild(softKeyView, MENU_ICON_TAG, 4);
        if (menuHost == null) {
            menuHost = findTaggedChild(softKeyView, MENU_ENTRY_ICON_TAG, 4);
        }
        if (menuHost != null) {
            if (GboardToolbarRoundChipsSettings.isMenuGridEnabled(context)) {
                return null;
            }
            return new Target(menuHost, false, true);
        }
        View sideHost = findTaggedChild(softKeyView, SIDE_FRAME_TAG, 4);
        if (sideHost != null) {
            return new Target(sideHost, false, false);
        }
        View apBarBg = findTaggedChild(softKeyView, ACCESS_POINT_BAR_BG_TAG, 4);
        if (apBarBg != null) {
            if (GboardToolbarRoundChipsSettings.isEnabled(context)) {
                return null;
            }
            return new Target(apBarBg, false, true);
        }
        View apBg = findTaggedChild(softKeyView, ACCESS_POINT_ITEM_BG_TAG, 4);
        if (apBg != null) {
            return new Target(apBg, false, false);
        }
        View innerBgChild = findVisibleBgChild(softKeyView);
        if (innerBgChild != null) {
            return new Target(innerBgChild, isImeAction, false);
        }
        if (softKeyView.getBackground() != null
                || softKeyView.getForeground() != null
                || (softKeyView.getWidth() > 0 && softKeyView.getHeight() > 0)) {
            return new Target(softKeyView, isImeAction, false);
        }
        return null;
    }

    private static boolean isInHeader(View softKeyView) {
        ViewParent parent = softKeyView.getParent();
        int depth = 0;
        while (parent instanceof View view && depth < 6) {
            Object tag = view.getTag();
            if (tag instanceof String s && s.contains("keyboard-header-area")) {
                return true;
            }
            parent = view.getParent();
            depth++;
        }
        return false;
    }

    private static boolean isImeActionId(View view) {
        int id = view.getId();
        if (id == View.NO_ID) return false;
        try {
            String name = view.getResources().getResourceEntryName(id);
            return name != null && name.endsWith("ime_action");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static View findVisibleBgChild(View root) {
        if (!(root instanceof ViewGroup group)) return null;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() == View.VISIBLE
                    && !(child instanceof TextView)
                    && !(child instanceof ImageView)
                    && child.getBackground() != null) {
                return child;
            }
        }
        return null;
    }

    private static boolean hasPaintedInnerFills(View view, Context context) {
        if (!(view instanceof ViewGroup group)) return false;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getClass().getName().endsWith("CardView")) continue;
            if (child.getBackground() != null && !(child.getBackground() instanceof GboardLiquidGlassKeyDrawable)) {
                if (!isToolbarChipProtected(child, context)) {
                    return true;
                }
            }
            if (child instanceof ImageView img && isBackgroundIconImage(child) && img.getDrawable() != null) {
                return true;
            }
            if (child instanceof ViewGroup && !(child instanceof TextView)) {
                if (hasPaintedInnerFills(child, context)) return true;
            }
        }
        return false;
    }

    private static void stripInnerFills(View view, Context context) {
        if (!(view instanceof ViewGroup group)) return;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getClass().getName().endsWith("CardView")) continue;
            Drawable bg = child.getBackground();
            if (bg != null && !(bg instanceof GboardLiquidGlassKeyDrawable)
                    && !isToolbarChipProtected(child, context)) {
                SAVED_ORIGINAL_BACKGROUNDS.putIfAbsent(child, bg);
                child.setBackground(null);
            }
            if (child instanceof ImageView img && isBackgroundIconImage(child)) {
                Drawable d = img.getDrawable();
                if (d != null) {
                    SAVED_ORIGINAL_IMAGE_DRAWABLES.putIfAbsent(img, d);
                    img.setImageDrawable(null);
                }
            }
            if (child instanceof ViewGroup && !(child instanceof TextView)) {
                stripInnerFills(child, context);
            }
        }
    }

    private static boolean isToolbarChipProtected(View child, Context context) {
        if (hasSemanticToken(child, ACCESS_POINT_BAR_BG_TAG)
                && GboardToolbarRoundChipsSettings.isEnabled(context)) {
            return true;
        }
        return (hasSemanticToken(child, MENU_ICON_TAG) || hasSemanticToken(child, MENU_ENTRY_ICON_TAG))
                && GboardToolbarRoundChipsSettings.isMenuGridEnabled(context);
    }

    private static boolean isBackgroundIconImage(View view) {
        return hasSemanticToken(view, BACKGROUND_ICON_TAG)
                || hasSemanticToken(view, ACTION_KEY_BG_TAG)
                || hasSemanticToken(view, MIC_BG_TAG);
    }

    private static boolean hasPaintedForeground(View softKeyView) {
        Drawable fg = softKeyView.getForeground();
        return fg != null && paintsShape(fg, 0);
    }

    private static void stripKeyForeground(View softKeyView) {
        Drawable fg = softKeyView.getForeground();
        if (fg == null || !paintsShape(fg, 0)) return;
        SAVED_ORIGINAL_FOREGROUNDS.putIfAbsent(softKeyView, fg);
        if (isShapeDrawable(fg)) {
            softKeyView.setForeground(null);
            return;
        }
        fg.mutate();
        hideShapeLayers(fg, 0);
        fg.invalidateSelf();
    }

    private static boolean isShapeDrawable(Drawable d) {
        return d instanceof GradientDrawable || d instanceof ShapeDrawable;
    }

    private static boolean paintsShape(Drawable d, int depth) {
        if (d == null || depth > 6) return false;
        if (d instanceof RippleDrawable || d.getClass().getName().endsWith("FocusRingDrawable")) {
            return false;
        }
        if (isShapeDrawable(d)) return d.getAlpha() > 0;
        if (d instanceof DrawableWrapper wrapper) {
            return paintsShape(wrapper.getDrawable(), depth + 1);
        }
        if (d instanceof LayerDrawable layer) {
            for (int i = 0; i < layer.getNumberOfLayers(); i++) {
                if (paintsShape(layer.getDrawable(i), depth + 1)) return true;
            }
            return false;
        }
        if (d instanceof DrawableContainer) {
            Drawable current = d.getCurrent();
            return current != d && paintsShape(current, depth + 1);
        }
        return false;
    }

    private static void hideShapeLayers(Drawable d, int depth) {
        if (d == null || depth > 6) return;
        if (d instanceof RippleDrawable || d.getClass().getName().endsWith("FocusRingDrawable")) {
            return;
        }
        if (isShapeDrawable(d)) {
            d.setAlpha(0);
            return;
        }
        if (d instanceof DrawableWrapper wrapper) {
            hideShapeLayers(wrapper.getDrawable(), depth + 1);
            return;
        }
        if (d instanceof LayerDrawable layer) {
            for (int i = 0; i < layer.getNumberOfLayers(); i++) {
                hideShapeLayers(layer.getDrawable(i), depth + 1);
            }
            return;
        }
        if (d instanceof DrawableContainer) {
            Drawable current = d.getCurrent();
            if (current != d) {
                hideShapeLayers(current, depth + 1);
            }
        }
    }

    private static View findTaggedChild(View view, String token, int maxDepth) {
        if (hasSemanticToken(view, token)) {
            return view;
        }
        if (maxDepth <= 0 || !(view instanceof ViewGroup group)) {
            return null;
        }
        for (int i = 0; i < group.getChildCount(); i++) {
            View match = findTaggedChild(group.getChildAt(i), token, maxDepth - 1);
            if (match != null) {
                return match;
            }
        }
        return null;
    }

    private static boolean hasSemanticToken(View view, String token) {
        if (view == null) return false;
        Object tag = view.getTag();
        if (!(tag instanceof String s)) return false;
        return s.equals(token) || s.contains(token + ".") || s.endsWith(token);
    }

    private static boolean isActionTag(View view) {
        Object tag = view.getTag();
        return tag instanceof String s && s.contains("action-key");
    }

    private static boolean isDarkTheme(Context context) {
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }

    private static ConfigSnapshot readConfigSnapshot(Context context) {
        return GboardPatchesSettings.readRuntimeSetting(
                context,
                prefs -> new ConfigSnapshot(
                        GboardLiquidGlassSettings.readEnabled(prefs),
                        GboardLiquidGlassSettings.readEdgeIntensity(prefs),
                        GboardLiquidGlassSettings.readTintIntensity(prefs),
                        GboardLiquidGlassSettings.readDispersion(prefs),
                        GboardLiquidGlassSettings.readLensEnabled(prefs),
                        GboardLiquidGlassSettings.readJellyEnabled(prefs),
                        GboardLiquidGlassSettings.readTiltLightEnabled(prefs)),
                ConfigSnapshot.DISABLED);
    }

    private static final class RootWatcher implements View.OnAttachStateChangeListener {
        private final WeakReference<View> rootRef;
        private ViewTreeObserver registeredObserver;
        private ConfigSnapshot cachedConfig;
        private long cachedAtMs = -1L;
        private int cachedVersion = -1;
        private boolean wasEnabled;
        private int lastTreeSig;

        private final ViewTreeObserver.OnPreDrawListener preDrawListener = new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                onBeforeDraw();
                return true;
            }
        };

        private final ViewTreeObserver.OnGlobalLayoutListener globalLayoutListener = new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                onLayoutPass();
            }
        };

        RootWatcher(View root) {
            this.rootRef = new WeakReference<>(root);
        }

        void install() {
            View root = rootRef.get();
            if (root == null) return;
            root.addOnAttachStateChangeListener(this);
            attachIfNeeded();
        }

        void attachIfNeeded() {
            View root = rootRef.get();
            if (root == null) return;
            ViewTreeObserver vto = root.getViewTreeObserver();
            if (vto != null && vto.isAlive() && vto != registeredObserver) {
                detachObservers();
                vto.addOnPreDrawListener(preDrawListener);
                vto.addOnGlobalLayoutListener(globalLayoutListener);
                registeredObserver = vto;
            }
            if (root.isAttachedToWindow()) {
                updateTiltSensor(root, getConfig(root.getContext()));
            }
        }

        @Override
        public void onViewAttachedToWindow(View v) {
            attachIfNeeded();
            updateTiltSensor(v, getConfig(v.getContext()));
        }

        @Override
        public void onViewDetachedFromWindow(View v) {
            detachObservers();
            GboardLiquidGlassShader.setTiltLightActive(v.getContext(), false);
        }

        private void detachObservers() {
            if (registeredObserver != null && registeredObserver.isAlive()) {
                registeredObserver.removeOnPreDrawListener(preDrawListener);
                registeredObserver.removeOnGlobalLayoutListener(globalLayoutListener);
            }
            registeredObserver = null;
        }

        ConfigSnapshot getConfig(Context context) {
            long now = SystemClock.uptimeMillis();
            int version = GboardLiquidGlassSettings.getConfigVersion();
            if (cachedConfig != null
                    && cachedVersion == version
                    && cachedAtMs >= 0L
                    && (now - cachedAtMs) < CONFIG_CACHE_TTL_MS) {
                return cachedConfig;
            }
            ConfigSnapshot next = readConfigSnapshot(context);
            cachedConfig = next;
            cachedVersion = version;
            cachedAtMs = now;
            return next;
        }

        private void onLayoutPass() {
            try {
                View root = rootRef.get();
                if (root == null || !root.isShown()) return;
                Context context = root.getContext();
                if (context == null) return;
                ConfigSnapshot cfg = getConfig(context);
                if (!cfg.enabled) return;
                int sig = computeTreeSig(root);
                if (sig != lastTreeSig) {
                    lastTreeSig = sig;
                    List<View> found = new ArrayList<>();
                    sweepSoftKeys(root, found);
                    boolean dark = isDarkTheme(context);
                    for (View key : found) {
                        TRACKED_SOFT_KEYS.put(key, Boolean.TRUE);
                        reconcileSoftKey(key, context, cfg, dark);
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        private void onBeforeDraw() {
            try {
                View root = rootRef.get();
                if (root == null || !root.isShown()) return;
                Context context = root.getContext();
                if (context == null) return;
                ConfigSnapshot cfg = getConfig(context);
                if (!cfg.enabled) {
                    if (wasEnabled) {
                        wasEnabled = false;
                        restoreAllInRoot(root);
                        GboardLiquidGlassShader.setTiltLightActive(context, false);
                    }
                    return;
                }
                wasEnabled = true;
                updateTiltSensor(root, cfg);
                boolean dark = isDarkTheme(context);
                List<View> keys = new ArrayList<>(TRACKED_SOFT_KEYS.keySet());
                for (View key : keys) {
                    if (key != null
                            && key.getRootView() == root
                            && key.isShown()
                            && key.getWidth() > 0
                            && key.getHeight() > 0) {
                        reconcileSoftKey(key, context, cfg, dark);
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        private static int computeTreeSig(View root) {
            int hash = root.getWidth() * 31 + root.getHeight();
            if (root instanceof ViewGroup group) {
                int count = group.getChildCount();
                hash = hash * 31 + count;
                for (int i = 0; i < count; i++) {
                    View child = group.getChildAt(i);
                    hash = hash * 31 + System.identityHashCode(child);
                }
            }
            return hash;
        }

        private static void updateTiltSensor(View root, ConfigSnapshot cfg) {
            if (root == null) return;
            Context ctx = root.getContext();
            if (ctx == null) return;
            boolean active = root.isAttachedToWindow() && cfg.enabled && cfg.tiltLightEnabled;
            GboardLiquidGlassShader.setTiltLightActive(ctx, active);
        }
    }

    private static final class ConfigSnapshot {
        static final ConfigSnapshot DISABLED = new ConfigSnapshot(
                false,
                GboardLiquidGlassSettings.DEFAULT_EDGE_INTENSITY,
                GboardLiquidGlassSettings.DEFAULT_TINT_INTENSITY,
                GboardLiquidGlassSettings.DEFAULT_DISPERSION,
                GboardLiquidGlassSettings.DEFAULT_LENS_ENABLED,
                GboardLiquidGlassSettings.DEFAULT_JELLY_ENABLED,
                GboardLiquidGlassSettings.DEFAULT_TILT_LIGHT_ENABLED);

        final boolean enabled;
        final int edgePct;
        final int tintPct;
        final int dispPct;
        final boolean lensEnabled;
        final boolean jellyEnabled;
        final boolean tiltLightEnabled;

        ConfigSnapshot(
                boolean enabled,
                int edgePct,
                int tintPct,
                int dispPct,
                boolean lensEnabled,
                boolean jellyEnabled,
                boolean tiltLightEnabled) {
            this.enabled = enabled;
            this.edgePct = edgePct;
            this.tintPct = tintPct;
            this.dispPct = dispPct;
            this.lensEnabled = lensEnabled;
            this.jellyEnabled = jellyEnabled;
            this.tiltLightEnabled = tiltLightEnabled;
        }
    }

    private static final class Target {
        final View host;
        final boolean actionKey;
        final boolean pillShape;

        Target(View host, boolean actionKey, boolean pillShape) {
            this.host = host;
            this.actionKey = actionKey;
            this.pillShape = pillShape;
        }
    }
}

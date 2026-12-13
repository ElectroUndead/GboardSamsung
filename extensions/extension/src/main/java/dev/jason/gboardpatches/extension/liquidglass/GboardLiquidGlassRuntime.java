package dev.jason.gboardpatches.extension.liquidglass;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;
import dev.jason.gboardpatches.extension.toolbarroundchips.GboardToolbarRoundChipsSettings;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Applies Liquid Glass keycap styling after SoftKeyView.setSoftKeyDef without stacking
 * Window.Callback wrappers or running per-frame OnPreDraw tree scans.
 */
public final class GboardLiquidGlassRuntime {
    private static final String CANDIDATES_AREA_TAG = ".candidates-area";
    private static final String CANDIDATE_KEY_TAG = ".for-candidate-key";
    private static final String CLIPBOARD_ITEM_TAG = ".keyboard-clipboard-item";
    private static final String ACCESS_POINT_BAR_BG_TAG = ".access-point-bar-item-ripple-background";
    private static final String ACCESS_POINT_ITEM_BG_TAG = ".access-point-item-background";
    private static final String ACTION_KEY_BG_TAG = ".background-icon.for-action-key";
    private static final String SPACE_BAR_TAG = ".space_bar";
    private static final String KEYTOP_TAG = ".keytop";
    private static final String MIC_BG_TAG = ".background-icon.for-mic";
    private static final String MENU_ICON_TAG = ".access-point-menu-icon";
    private static final String SIDE_FRAME_TAG = ".side-frame-button";

    private static final Map<View, Drawable> SAVED_ORIGINAL_BACKGROUNDS = new WeakHashMap<>();
    private static final Map<View, View.OnLayoutChangeListener> REAPPLY_LISTENERS = new WeakHashMap<>();
    private static final Map<View, Boolean> WATCHED_ROOTS = new WeakHashMap<>();

    private GboardLiquidGlassRuntime() {
    }

    public static void afterSoftKeyBind(View softKeyView) {
        if (softKeyView == null) return;
        try {
            Context context = softKeyView.getContext();
            if (context == null) return;
            ensureRootTiltWatcher(softKeyView);
            if (!GboardLiquidGlassSettings.isEnabled(context)) {
                restoreIfAttached(softKeyView);
                return;
            }
            if (isExcludedContainer(softKeyView)) {
                restoreIfAttached(softKeyView);
                return;
            }
            Target target = resolveKeycapTarget(softKeyView, context);
            if (target == null || target.host == null) {
                return;
            }
            applyGlassToTarget(softKeyView, target.host, context, target.actionKey, target.pillShape);
        } catch (Throwable ignored) {
            // Visual key styling must never disrupt typing or key binding.
        }
    }

    private static void applyGlassToTarget(
            View softKeyView,
            View host,
            Context context,
            boolean actionKey,
            boolean pillShape) {
        boolean dark = isDarkTheme(context);
        int[] cfg = GboardPatchesSettings.readRuntimeSetting(
                context,
                prefs -> new int[]{
                        GboardLiquidGlassSettings.readEdgeIntensity(prefs),
                        GboardLiquidGlassSettings.readTintIntensity(prefs),
                        GboardLiquidGlassSettings.readDispersion(prefs),
                        GboardLiquidGlassSettings.readLensEnabled(prefs) ? 1 : 0,
                        GboardLiquidGlassSettings.readJellyEnabled(prefs) ? 1 : 0
                },
                new int[]{
                        GboardLiquidGlassSettings.DEFAULT_EDGE_INTENSITY,
                        GboardLiquidGlassSettings.DEFAULT_TINT_INTENSITY,
                        GboardLiquidGlassSettings.DEFAULT_DISPERSION,
                        GboardLiquidGlassSettings.DEFAULT_LENS_ENABLED ? 1 : 0,
                        GboardLiquidGlassSettings.DEFAULT_JELLY_ENABLED ? 1 : 0
                });
        int edgePct = cfg[0];
        int tintPct = cfg[1];
        int dispPct = cfg[2];
        boolean lensEnabled = cfg[3] != 0;
        boolean jellyEnabled = cfg[4] != 0;

        Drawable current = host.getBackground();
        if (current instanceof GboardLiquidGlassKeyDrawable existing
                && existing.matches(dark, actionKey, pillShape)) {
            existing.updateConfig(edgePct, tintPct, dispPct, lensEnabled, jellyEnabled);
            GboardLiquidGlassShader.trackKey(host);
            return;
        }
        if (current != null && !(current instanceof GboardLiquidGlassKeyDrawable)) {
            SAVED_ORIGINAL_BACKGROUNDS.put(host, current);
        } else if (current == null && !SAVED_ORIGINAL_BACKGROUNDS.containsKey(host)) {
            SAVED_ORIGINAL_BACKGROUNDS.put(host, null);
        }

        GboardLiquidGlassKeyDrawable drawable = new GboardLiquidGlassKeyDrawable(
                host, softKeyView, dark, actionKey, pillShape,
                edgePct, tintPct, dispPct, lensEnabled, jellyEnabled);
        host.setBackground(drawable);
        GboardLiquidGlassShader.trackKey(host);
        ensureReapplyListener(softKeyView, host);
    }

    private static void ensureReapplyListener(View softKeyView, View host) {
        if (REAPPLY_LISTENERS.containsKey(host)) return;
        View.OnLayoutChangeListener listener = (v, l, t, r, b, ol, ot, or, ob) -> {
            try {
                Context ctx = v.getContext();
                if (ctx == null || !GboardLiquidGlassSettings.isEnabled(ctx)) {
                    return;
                }
                if (!(v.getBackground() instanceof GboardLiquidGlassKeyDrawable)) {
                    afterSoftKeyBind(softKeyView);
                }
            } catch (Throwable ignored) {
            }
        };
        REAPPLY_LISTENERS.put(host, listener);
        host.addOnLayoutChangeListener(listener);
    }

    private static void ensureRootTiltWatcher(View softKeyView) {
        View root = softKeyView.getRootView();
        if (root == null || WATCHED_ROOTS.containsKey(root)) return;
        WATCHED_ROOTS.put(root, Boolean.TRUE);
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                updateTiltSensor(v, true);
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                updateTiltSensor(v, false);
            }
        });
        if (root.isAttachedToWindow()) {
            updateTiltSensor(root, true);
        }
    }

    private static void updateTiltSensor(View root, boolean attached) {
        try {
            Context ctx = root.getContext();
            if (ctx == null) return;
            boolean active = attached && GboardPatchesSettings.readRuntimeSetting(
                    ctx,
                    prefs -> GboardLiquidGlassSettings.readEnabled(prefs)
                            && GboardLiquidGlassSettings.readTiltLightEnabled(prefs),
                    false);
            GboardLiquidGlassShader.setTiltLightActive(ctx, active);
        } catch (Throwable ignored) {
        }
    }

    private static void restoreIfAttached(View view) {
        if (view.getBackground() instanceof GboardLiquidGlassKeyDrawable glass) {
            glass.detach();
            if (SAVED_ORIGINAL_BACKGROUNDS.containsKey(view)) {
                view.setBackground(SAVED_ORIGINAL_BACKGROUNDS.remove(view));
            } else {
                view.setBackground(null);
            }
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                restoreIfAttached(group.getChildAt(i));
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
        View actionHost = findTaggedChild(softKeyView, ACTION_KEY_BG_TAG, 4);
        if (actionHost != null) {
            return new Target(actionHost, true, false);
        }
        View spaceHost = findTaggedChild(softKeyView, SPACE_BAR_TAG, 4);
        if (spaceHost != null) {
            return new Target(spaceHost, false, false);
        }
        View keytopHost = findTaggedChild(softKeyView, KEYTOP_TAG, 4);
        if (keytopHost != null) {
            return new Target(keytopHost, false, false);
        }
        View micHost = findTaggedChild(softKeyView, MIC_BG_TAG, 4);
        if (micHost != null) {
            return new Target(micHost, false, true);
        }
        View menuHost = findTaggedChild(softKeyView, MENU_ICON_TAG, 4);
        if (menuHost != null) {
            return new Target(menuHost, false, true);
        }
        View sideHost = findTaggedChild(softKeyView, SIDE_FRAME_TAG, 4);
        if (sideHost != null) {
            return new Target(sideHost, false, false);
        }
        // Respect Toolbar Round Chips if enabled on top-bar access points.
        if (findTaggedChild(softKeyView, ACCESS_POINT_BAR_BG_TAG, 4) != null) {
            if (GboardToolbarRoundChipsSettings.isEnabled(context)) {
                return null;
            }
            return new Target(findTaggedChild(softKeyView, ACCESS_POINT_BAR_BG_TAG, 4), false, true);
        }
        View apBg = findTaggedChild(softKeyView, ACCESS_POINT_ITEM_BG_TAG, 4);
        if (apBg != null) {
            return new Target(apBg, false, false);
        }
        if (softKeyView.getBackground() != null) {
            return new Target(softKeyView, isActionTag(softKeyView), false);
        }
        return null;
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

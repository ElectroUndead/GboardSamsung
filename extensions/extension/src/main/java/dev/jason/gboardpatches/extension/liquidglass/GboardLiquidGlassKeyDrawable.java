package dev.jason.gboardpatches.extension.liquidglass;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.animation.PathInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;

/**
 * Glass keycap drawable using AGSL RuntimeShader on Android 13+ with gradient fallback on Android 12.
 * Supports action key accent tint, jelly press spring, and optional RenderEffect press lens.
 */
final class GboardLiquidGlassKeyDrawable extends Drawable {
    private final View host;
    private final View softKeyView;
    private final boolean dark;
    private final boolean actionKey;
    private final boolean pillShape;
    private final float dp;

    private final RectF cap = new RectF();
    private final RectF explicitCap = new RectF();
    private boolean hasExplicitCap;
    private final RectF innerEdge = new RectF();
    private final RectF outerEdge = new RectF();

    private final Paint glassPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fringePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int accentColor;
    private float edgeFactor;
    private float tintFactor;
    private float dispersionFactor;
    private boolean lensEnabled;
    private boolean jellyEnabled;

    private Object runtimeShader;
    private float lastWidth = -1f;
    private float lastHeight = -1f;
    private float lastRadius = -1f;
    private float lastLightX = Float.NaN;
    private float lastLightY = Float.NaN;
    private float lastPress = -1f;
    private float lastTint = -1f;
    private float lastEdge = -1f;
    private float lastDisp = -1f;
    private boolean paintsDirty = true;

    private boolean pressed;
    private float pressAmount;
    private ValueAnimator animator;

    GboardLiquidGlassKeyDrawable(
            View host,
            View softKeyView,
            boolean dark,
            boolean actionKey,
            boolean pillShape,
            int edgePct,
            int tintPct,
            int dispersionPct,
            boolean lensEnabled,
            boolean jellyEnabled) {
        this.host = host;
        this.softKeyView = softKeyView;
        this.dark = dark;
        this.actionKey = actionKey;
        this.pillShape = pillShape;
        this.dp = host.getResources().getDisplayMetrics().density;
        this.rimPaint.setStyle(Paint.Style.STROKE);
        this.rimPaint.setStrokeWidth(dp);
        this.lipPaint.setStyle(Paint.Style.STROKE);
        this.lipPaint.setStrokeWidth(1.4f * dp);
        this.fringePaint.setStyle(Paint.Style.STROKE);
        this.fringePaint.setStrokeWidth(dp);
        this.accentColor = actionKey ? resolveAccentTint(host.getContext()) : 0;
        updateConfig(edgePct, tintPct, dispersionPct, lensEnabled, jellyEnabled);
    }

    void updateConfig(
            int edgePct,
            int tintPct,
            int dispersionPct,
            boolean lensEnabled,
            boolean jellyEnabled) {
        float nextEdge = edgePct / 100f;
        float nextTint = tintPct / 100f;
        float nextDisp = dispersionPct / 100f;
        boolean changed = this.edgeFactor != nextEdge
                || this.tintFactor != nextTint
                || this.dispersionFactor != nextDisp
                || this.lensEnabled != lensEnabled
                || this.jellyEnabled != jellyEnabled;
        this.edgeFactor = nextEdge;
        this.tintFactor = nextTint;
        this.dispersionFactor = nextDisp;
        this.lensEnabled = lensEnabled;
        this.jellyEnabled = jellyEnabled;
        if (!jellyEnabled && softKeyView != null) {
            softKeyView.setScaleX(1f);
            softKeyView.setScaleY(1f);
        }
        if (!lensEnabled && softKeyView != null) {
            GboardLiquidGlassShader.clearPressLens(softKeyView);
        }
        if (changed) {
            paintsDirty = true;
            invalidateSelf();
        }
    }

    void setCapBounds(RectF bounds) {
        if (bounds == null || bounds.isEmpty()) {
            if (hasExplicitCap) {
                hasExplicitCap = false;
                syncCapFromBounds(getBounds());
            }
            return;
        }
        if (hasExplicitCap && explicitCap.equals(bounds)) {
            return;
        }
        explicitCap.set(bounds);
        hasExplicitCap = true;
        cap.set(bounds);
        paintsDirty = true;
        invalidateSelf();
    }

    boolean matches(boolean dark, boolean actionKey, boolean pillShape) {
        return this.dark == dark && this.actionKey == actionKey && this.pillShape == pillShape;
    }

    void detach() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        pressAmount = 0f;
        pressed = false;
        if (softKeyView != null) {
            softKeyView.setScaleX(1f);
            softKeyView.setScaleY(1f);
            GboardLiquidGlassShader.clearPressLens(softKeyView);
        }
    }

    @Override
    protected void onBoundsChange(@NonNull Rect bounds) {
        syncCapFromBounds(bounds);
    }

    private void syncCapFromBounds(Rect bounds) {
        if (bounds == null || bounds.isEmpty()) {
            cap.setEmpty();
            return;
        }
        if (hasExplicitCap && !explicitCap.isEmpty()) {
            cap.set(explicitCap);
        } else if (host == softKeyView) {
            float ix = 2.5f * dp;
            float iy = 4.0f * dp;
            cap.set(bounds.left + ix, bounds.top + iy, bounds.right - ix, bounds.bottom - iy);
        } else {
            cap.set(bounds);
        }
        paintsDirty = true;
    }

    private float resolveCornerRadius() {
        if (cap.isEmpty()) return 0f;
        if (pillShape) {
            return Math.min(cap.width(), cap.height()) * 0.5f;
        }
        return Math.min(8.5f * dp, Math.min(cap.width(), cap.height()) * 0.28f);
    }

    @Override
    public void getOutline(@NonNull Outline outline) {
        if (cap.isEmpty()) {
            outline.setEmpty();
            return;
        }
        outline.setRoundRect(
                (int) cap.left, (int) cap.top, (int) cap.right, (int) cap.bottom,
                resolveCornerRadius());
        // Prevent Android elevation shadows from rendering a dark rectangle under translucent glass.
        outline.setAlpha(0f);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (cap.isEmpty()) return;
        float radius = resolveCornerRadius();
        if (accentColor != 0) {
            accentPaint.setColor(accentColor);
            canvas.drawRoundRect(cap, radius, radius, accentPaint);
        }
        if (Build.VERSION.SDK_INT >= 33
                && GboardLiquidGlassShader.isShaderAvailable()
                && canvas.isHardwareAccelerated()) {
            if (drawShaderApi33(canvas, radius)) {
                GboardLiquidGlassShader.consecutiveFailures = 0;
                return;
            }
        }
        drawFallbackPaints(canvas, radius);
    }

    @RequiresApi(33)
    private boolean drawShaderApi33(Canvas canvas, float radius) {
        int saved = -1;
        try {
            RuntimeShader shader = (RuntimeShader) runtimeShader;
            if (shader == null) {
                shader = new RuntimeShader(GboardLiquidGlassShader.CAP_AGSL);
                runtimeShader = shader;
                glassPaint.setShader(shader);
                shader.setFloatUniform("dark", dark ? 1f : 0f);
                shader.setFloatUniform("dp", dp);
            }
            float w = cap.width();
            float h = cap.height();
            if (lastWidth != w || lastHeight != h) {
                shader.setFloatUniform("size", w, h);
                lastWidth = w;
                lastHeight = h;
            }
            if (lastRadius != radius) {
                shader.setFloatUniform("radius", radius);
                lastRadius = radius;
            }
            float lx = GboardLiquidGlassShader.lightX;
            float ly = GboardLiquidGlassShader.lightY;
            if (lastLightX != lx || lastLightY != ly) {
                shader.setFloatUniform("light", lx, ly);
                lastLightX = lx;
                lastLightY = ly;
            }
            if (lastPress != pressAmount) {
                shader.setFloatUniform("press", pressAmount);
                lastPress = pressAmount;
            }
            if (lastTint != tintFactor) {
                shader.setFloatUniform("tintK", tintFactor);
                lastTint = tintFactor;
            }
            if (lastEdge != edgeFactor) {
                shader.setFloatUniform("edgeK", edgeFactor);
                lastEdge = edgeFactor;
            }
            if (lastDisp != dispersionFactor) {
                shader.setFloatUniform("dispK", dispersionFactor);
                lastDisp = dispersionFactor;
            }
            saved = canvas.save();
            canvas.translate(cap.left, cap.top);
            canvas.drawRect(0f, 0f, w, h, glassPaint);
            canvas.restore();
            return true;
        } catch (Throwable ignored) {
            if (saved >= 0) {
                try {
                    canvas.restoreToCount(saved);
                } catch (Throwable ignoredRestore) {
                }
            }
            if (++GboardLiquidGlassShader.consecutiveFailures >= 3) {
                GboardLiquidGlassShader.shaderBroken = true;
            }
            return false;
        }
    }

    private void drawFallbackPaints(Canvas canvas, float radius) {
        if (paintsDirty) {
            updateFallbackPaints();
            paintsDirty = false;
        }
        canvas.drawRoundRect(cap, radius, radius, fillPaint);
        canvas.drawRoundRect(cap, radius, radius, specPaint);
        if (pressAmount > 0.01f) {
            glowPaint.setAlpha((int) (255 * Math.min(1f, pressAmount)));
            canvas.drawRoundRect(cap, radius, radius, glowPaint);
        }
        float innerRadius = Math.max(0f, radius - 1.5f * dp);
        canvas.drawRoundRect(innerEdge, innerRadius, innerRadius, lipPaint);
        canvas.drawRoundRect(outerEdge, radius, radius, rimPaint);
        if (dispersionFactor > 0.01f) {
            canvas.drawRoundRect(outerEdge, radius, radius, fringePaint);
        }
    }

    private void updateFallbackPaints() {
        innerEdge.set(cap);
        innerEdge.inset(1.5f * dp, 1.5f * dp);
        outerEdge.set(cap);
        outerEdge.inset(0.5f * dp, 0.5f * dp);
        fillPaint.setShader(new LinearGradient(
                0f, cap.top, 0f, cap.bottom,
                white(dark ? 46 : 140, tintFactor),
                white(dark ? 18 : 89, tintFactor),
                Shader.TileMode.CLAMP));
        rimPaint.setShader(new LinearGradient(
                cap.left, cap.top, cap.right, cap.bottom,
                new int[]{
                        white(dark ? 140 : 255, edgeFactor),
                        white(dark ? 26 : 102, edgeFactor),
                        white(dark ? 64 : 179, edgeFactor)
                },
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
        lipPaint.setShader(new LinearGradient(
                0f, cap.bottom - 8f * dp, 0f, cap.bottom,
                0x00ffffff,
                white(dark ? 51 : 128, edgeFactor),
                Shader.TileMode.CLAMP));
        float specRadius = Math.max(1f, Math.max(cap.width(), cap.height()) * 0.7f);
        specPaint.setShader(new RadialGradient(
                cap.left + cap.width() * 0.3f, cap.top, specRadius,
                white(dark ? 48 : 115, edgeFactor), 0x00ffffff, Shader.TileMode.CLAMP));
        float glowRadius = Math.max(1f, Math.max(cap.width(), cap.height()) * 0.8f);
        glowPaint.setShader(new RadialGradient(
                cap.centerX(), cap.centerY(), glowRadius,
                dark ? 0x40ffffff : 0x66ffffff, 0x00ffffff, Shader.TileMode.CLAMP));
        fringePaint.setShader(new LinearGradient(
                cap.left, cap.top, cap.right, cap.bottom,
                new int[]{0x194ecbff, 0x00ffffff, 0x19ff78b5},
                null,
                Shader.TileMode.CLAMP));
        fringePaint.setAlpha(Math.min(255, Math.round(32 * dispersionFactor)));
    }

    private static int white(int alpha, float factor) {
        return (Math.min(255, Math.round(alpha * factor)) << 24) | 0x00ffffff;
    }

    @Override
    public boolean isStateful() {
        return true;
    }

    @Override
    protected boolean onStateChange(@NonNull int[] state) {
        boolean nextPressed = false;
        for (int s : state) {
            if (s == android.R.attr.state_pressed) {
                nextPressed = true;
                break;
            }
        }
        if (nextPressed == pressed) return false;
        pressed = nextPressed;
        animatePress(nextPressed);
        return true;
    }

    private void animatePress(boolean down) {
        if (animator != null) {
            animator.cancel();
        }
        animator = ValueAnimator.ofFloat(pressAmount, down ? 1f : 0f);
        animator.setDuration(down ? 85L : 360L);
        animator.setInterpolator(down
                ? new PathInterpolator(0.2f, 0f, 0f, 1f)
                : new PathInterpolator(0.34f, 1.48f, 0.64f, 1f));
        animator.addUpdateListener(anim -> {
            pressAmount = (Float) anim.getAnimatedValue();
            if (softKeyView != null) {
                if (jellyEnabled) {
                    softKeyView.setScaleX(1f + 0.055f * pressAmount);
                    softKeyView.setScaleY(1f - 0.07f * pressAmount);
                }
                if (lensEnabled) {
                    GboardLiquidGlassShader.applyPressLens(softKeyView, pressAmount, dispersionFactor);
                }
            }
            invalidateSelf();
        });
        animator.start();
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    private static int resolveAccentTint(Context context) {
        if (context == null) return 0x553b82f6;
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                int c = context.getColor(android.R.color.system_accent1_400);
                return (0x5c << 24) | (c & 0x00ffffff);
            }
            TypedArray a = context.obtainStyledAttributes(new int[]{android.R.attr.colorAccent});
            try {
                int c = a.getColor(0, 0x3b82f6);
                return (0x5c << 24) | (c & 0x00ffffff);
            } finally {
                a.recycle();
            }
        } catch (Throwable ignored) {
            return 0x553b82f6;
        }
    }
}

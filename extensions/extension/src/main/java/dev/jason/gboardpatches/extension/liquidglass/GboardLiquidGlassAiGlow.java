package dev.jason.gboardpatches.extension.liquidglass;

import android.content.Context;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import java.lang.ref.WeakReference;

/**
 * Animated iridescent rainbow border glow around the keyboard body and Translate input field
 * when Gboard's Translate panel is active (Android 13+ AGSL shader).
 */
final class GboardLiquidGlassAiGlow extends View {
    private static final String SHADER = ""
            + "uniform float2 size;\n"
            + "uniform float t;\n"
            + "uniform float dp;\n"
            + "uniform float radius;\n"
            + "uniform float rbot;\n"
            + "uniform float alpha;\n"
            + "half3 hue(float h) {\n"
            + "  return half3(0.5 + 0.5 * cos(6.28318 * (h + float3(0.0, 0.33, 0.67))));\n"
            + "}\n"
            + "half4 main(float2 p) {\n"
            + "  float2 c = size * 0.5;\n"
            + "  float r = p.y < c.y ? radius : rbot;\n"
            + "  float2 q = abs(p - c) - (c - r);\n"
            + "  float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n"
            + "  float inside = max(0.0, -d);\n"
            + "  float ang = atan(p.y - c.y, p.x - c.x);\n"
            + "  float breathe = 0.85 + 0.15 * sin(t * 2.2);\n"
            + "  float shimmer = 0.7 + 0.3 * sin(ang * 3.0 - t * 2.6) * sin(ang * 1.7 + t * 1.3);\n"
            + "  float rim = exp(-inside / (3.2 * dp));\n"
            + "  float bloom = exp(-inside / (22.0 * dp)) * 0.52;\n"
            + "  float top = 1.0 + 0.32 * (1.0 - smoothstep(0.0, c.y, p.y));\n"
            + "  float inShape = 1.0 - smoothstep(-0.75 * dp, 0.5 * dp, d);\n"
            + "  float g = (rim + bloom) * shimmer * breathe * top * alpha * inShape;\n"
            + "  half3 col = hue(fract(ang / 6.28318 + t * 0.11));\n"
            + "  col = mix(col, half3(1.0), half(0.18 * rim));\n"
            + "  return half4(col * g, g);\n"
            + "}\n";

    private static GboardLiquidGlassAiGlow instance;
    private static boolean failed;
    private static int failures;

    private final Object shaderObj;
    private final Paint paint = new Paint();
    private float t;
    private float alpha;
    private float target;
    private float prog;
    private long lastNs;
    private boolean ticking;
    private WeakReference<View> kbRoot;

    private GboardLiquidGlassAiGlow(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (Build.VERSION.SDK_INT >= 33) {
            RuntimeShader rs = new RuntimeShader(SHADER);
            shaderObj = rs;
            paint.setShader(rs);
            paint.setBlendMode(BlendMode.PLUS);
        } else {
            shaderObj = null;
        }
        setWillNotDraw(false);
    }

    static void update(View root, boolean active) {
        if (root == null || Build.VERSION.SDK_INT < 33 || failed) return;
        try {
            View rv = root.getRootView();
            if (!(rv instanceof FrameLayout host)) {
                return;
            }
            if (instance == null) {
                if (!active) return;
                instance = new GboardLiquidGlassAiGlow(root.getContext());
                host.addView(instance, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        Gravity.TOP));
            }
            GboardLiquidGlassAiGlow g = instance;
            g.kbRoot = new WeakReference<>(root);
            if (g.getParent() != host) {
                if (g.getParent() instanceof ViewGroup oldParent) {
                    oldParent.removeView(g);
                }
                host.addView(g, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        Gravity.TOP));
            }
            Rect bounds = resolveKeyboardAreaRect(root, host);
            if (bounds != null && !bounds.isEmpty()) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) g.getLayoutParams();
                if (lp.topMargin != bounds.top || lp.height != bounds.height()
                        || lp.leftMargin != bounds.left || lp.width != bounds.width()) {
                    lp.topMargin = bounds.top;
                    lp.height = bounds.height();
                    lp.leftMargin = bounds.left;
                    lp.width = bounds.width();
                    lp.gravity = Gravity.TOP | Gravity.LEFT;
                    g.setLayoutParams(lp);
                }
            }
            if (host.indexOfChild(g) != host.getChildCount() - 1) {
                g.bringToFront();
            }
            float want = active ? 1f : 0f;
            if (want != g.target) {
                g.target = want;
                g.start();
            }
            if (want > 0f && !g.ticking && g.isShown()) {
                g.start();
            }
            failures = 0;
        } catch (Throwable ignored) {
            failed = ++failures >= 3;
        }
    }

    static void attachFieldStroke(View editText) {
        if (editText == null || Build.VERSION.SDK_INT < 33) return;
        float dp = editText.getResources().getDisplayMetrics().density;
        View target = editText;
        if (editText.getParent() instanceof ViewGroup parent
                && parent.isShown()
                && parent.getWidth() >= editText.getWidth()
                && parent.getHeight() > 0
                && parent.getHeight() <= editText.getHeight() + Math.round(32f * dp)
                && parent.getBackground() != null) {
            target = parent;
        }
        if (!(target.getForeground() instanceof RainbowFieldStroke)) {
            target.setForeground(new RainbowFieldStroke(target, dp));
        }
    }

    static void clearFieldStroke(View editText) {
        if (editText == null) return;
        if (editText.getForeground() instanceof RainbowFieldStroke) {
            editText.setForeground(null);
        }
        if (editText.getParent() instanceof View parent
                && parent.getForeground() instanceof RainbowFieldStroke) {
            parent.setForeground(null);
        }
    }

    private static Rect resolveKeyboardAreaRect(View root, View host) {
        View target = findKeyboardBaseArea(root);
        if (target == null || !target.isShown() || target.getWidth() <= 0 || target.getHeight() <= 0) {
            target = root;
        }
        int[] a = new int[2];
        int[] b = new int[2];
        target.getLocationInWindow(a);
        host.getLocationInWindow(b);
        int left = Math.max(0, a[0] - b[0]);
        int top = Math.max(0, a[1] - b[1]);
        int right = Math.min(host.getWidth(), left + target.getWidth());
        int bottom = host.getHeight();
        if (right <= left || bottom <= top) return null;
        return new Rect(left, top, right, bottom);
    }

    private static View findKeyboardBaseArea(View v) {
        if (v == null) return null;
        Object tag = v.getTag();
        if (tag instanceof String s && s.contains(".keyboard-base-area")) {
            return v;
        }
        if (v instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findKeyboardBaseArea(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private void start() {
        if (ticking) return;
        ticking = true;
        lastNs = 0L;
        Choreographer.getInstance().postFrameCallback(frame);
    }

    private final Choreographer.FrameCallback frame = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long ns) {
            try {
                float dt = lastNs == 0L ? (1f / 120f) : Math.min(0.05f, (ns - lastNs) / 1e9f);
                lastNs = ns;
                t += dt;
                float rate = target > prog ? 3.2f : 2.2f;
                prog += Math.signum(target - prog) * Math.min(Math.abs(target - prog), rate * dt);
                alpha = prog * prog * (3f - 2f * prog);
                invalidate();
                if (prog <= 0.001f && target == 0f) {
                    alpha = 0f;
                    prog = 0f;
                    ticking = false;
                    invalidate();
                    return;
                }
                if (target > 0f && !isShown()) {
                    ticking = false;
                    return;
                }
                Choreographer.getInstance().postFrameCallback(this);
            } catch (Throwable ignored) {
                ticking = false;
            }
        }
    };

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        if (Build.VERSION.SDK_INT < 33 || !(shaderObj instanceof RuntimeShader shader)) return;
        if (alpha <= 0.001f || getWidth() <= 0 || getHeight() < 4) return;
        float dp = getResources().getDisplayMetrics().density;
        shader.setFloatUniform("size", getWidth(), getHeight());
        shader.setFloatUniform("t", t);
        shader.setFloatUniform("dp", dp);
        shader.setFloatUniform("radius", 26f * dp);
        shader.setFloatUniform("rbot", Math.min(28f * dp, Math.min(getWidth(), getHeight()) * 0.5f));
        shader.setFloatUniform("alpha", alpha);
        canvas.drawRect(0f, 0f, getWidth(), getHeight(), paint);
    }

    private static final class RainbowFieldStroke extends Drawable {
        private final View host;
        private final float dp;
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final int[] colors = {
                0xFF60A5FA, 0xFFC084FC, 0xFFF472B6, 0xFFFBBF24, 0xFF34D399, 0xFF60A5FA
        };
        private SweepGradient sweep;
        private int lastW;
        private int lastH;

        RainbowFieldStroke(View host, float dp) {
            this.host = host;
            this.dp = dp;
            this.strokePaint.setStyle(Paint.Style.STROKE);
            this.strokePaint.setStrokeWidth(2.2f * dp);
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            int w = getBounds().width();
            int h = getBounds().height();
            if (w <= 4 || h <= 4) return;
            if (sweep == null || lastW != w || lastH != h) {
                lastW = w;
                lastH = h;
                sweep = new SweepGradient(w * 0.5f, h * 0.5f, colors, null);
            }
            float phase = (SystemClock.uptimeMillis() % 3200L) / 3200f * 360f;
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.setRotate(phase, w * 0.5f, h * 0.5f);
            sweep.setLocalMatrix(m);
            strokePaint.setShader(sweep);
            rect.set(1.5f * dp, 1.5f * dp, w - 1.5f * dp, h - 1.5f * dp);
            float r = Math.min(rect.height() * 0.5f, 22f * dp);
            canvas.drawRoundRect(rect, r, r, strokePaint);
            if (host.isShown()) {
                host.postInvalidateOnAnimation();
            }
        }

        @Override public void setAlpha(int alpha) { strokePaint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter colorFilter) { strokePaint.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}

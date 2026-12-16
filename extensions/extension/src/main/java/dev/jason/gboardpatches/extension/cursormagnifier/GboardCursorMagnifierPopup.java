package dev.jason.gboardpatches.extension.cursormagnifier;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.Layout;
import android.text.Selection;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.EditText;
import android.widget.PopupWindow;
import android.widget.TextView;

import java.lang.ref.WeakReference;

import dev.jason.gboardpatches.extension.frostedglass.GboardFrostedGlassSettingsRuntime;
import dev.jason.gboardpatches.extension.liquidglass.GboardLiquidGlassSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;
import dev.jason.gboardpatches.extension.textshortcuts.GboardTextShortcutsRuntime;

/**
 * Adaptive floating cursor magnifier shown during spacebar cursor control.
 * Supports both external InputConnection editors and internal Gboard EditText fields
 * (Translate, Emoji/GIF search), automatically adapts to Liquid Glass, Frosted Glass,
 * and Stock themes (dark and light), and is strictly disabled on password fields.
 */
public final class GboardCursorMagnifierPopup {
    public static final int STYLE_STOCK = 0;
    public static final int STYLE_FROSTED_GLASS = 1;
    public static final int STYLE_LIQUID_GLASS = 2;

    private static final int MAX_SIDE_CHARS = 18;
    private static final int PROBE_CHARS = 48;

    private static volatile WeakReference<PopupWindow> popupRef = new WeakReference<>(null);
    private static volatile WeakReference<MagnifierView> viewRef = new WeakReference<>(null);

    private GboardCursorMagnifierPopup() {
    }

    public static final class WindowText {
        public final String left;
        public final String right;
        public final boolean clippedLeft;
        public final boolean clippedRight;

        public WindowText(String left, String right, boolean clippedLeft, boolean clippedRight) {
            this.left = left;
            this.right = right;
            this.clippedLeft = clippedLeft;
            this.clippedRight = clippedRight;
        }
    }

    public static WindowText buildWindowText(CharSequence before, CharSequence after) {
        String leftRaw = before == null ? "" : before.toString().replace("\r", "");
        int lastNl = leftRaw.lastIndexOf('\n');
        if (lastNl >= 0) {
            leftRaw = leftRaw.substring(lastNl + 1);
        }
        boolean clippedLeft = false;
        if (leftRaw.length() > MAX_SIDE_CHARS) {
            leftRaw = leftRaw.substring(leftRaw.length() - MAX_SIDE_CHARS);
            clippedLeft = true;
        }

        String rightRaw = after == null ? "" : after.toString().replace("\r", "");
        int firstNl = rightRaw.indexOf('\n');
        if (firstNl >= 0) {
            rightRaw = rightRaw.substring(0, firstNl);
        }
        boolean clippedRight = false;
        if (rightRaw.length() > MAX_SIDE_CHARS) {
            rightRaw = rightRaw.substring(0, MAX_SIDE_CHARS);
            clippedRight = true;
        }

        return new WindowText(leftRaw, rightRaw, clippedLeft, clippedRight);
    }

    public static void showOrUpdate(
            View holder,
            InputMethodService service,
            EditText internalEditor) {
        if (holder == null || !holder.isShown()) {
            return;
        }
        Context context = holder.getContext();
        if (!GboardCursorMagnifierSettings.isEnabled(context)) {
            return;
        }
        try {
            WindowText windowText = null;
            if (internalEditor != null) {
                if (isPasswordInputType(internalEditor.getInputType())) {
                    hide();
                    return;
                }
                Editable text = internalEditor.getText();
                if (text == null) {
                    return;
                }
                int sel = Math.max(0, Math.min(text.length(), Selection.getSelectionEnd(text)));
                CharSequence before = text.subSequence(Math.max(0, sel - PROBE_CHARS), sel);
                CharSequence after = text.subSequence(sel, Math.min(text.length(), sel + PROBE_CHARS));
                windowText = buildWindowText(before, after);
            } else if (service != null) {
                EditorInfo editorInfo = service.getCurrentInputEditorInfo();
                if (GboardTextShortcutsRuntime.isPasswordEditor(editorInfo)) {
                    hide();
                    return;
                }
                InputConnection ic = service.getCurrentInputConnection();
                if (ic == null) {
                    hide();
                    return;
                }
                CharSequence before = ic.getTextBeforeCursor(PROBE_CHARS, 0);
                CharSequence after = ic.getTextAfterCursor(PROBE_CHARS, 0);
                if (before == null && after == null) {
                    return;
                }
                windowText = buildWindowText(before, after);
            } else {
                return;
            }

            int style = resolveStyle(context);
            boolean dark = isDarkTheme(context, holder);
            boolean amoled = style == STYLE_FROSTED_GLASS
                    && GboardFrostedGlassSettingsRuntime.isAmoledBlackEnabled();
            int stockSurface = style == STYLE_STOCK ? sampleStockSurfaceColor(holder, dark) : 0;

            float dp = context.getResources().getDisplayMetrics().density;
            int screenW = context.getResources().getDisplayMetrics().widthPixels;
            int pillW = Math.min(Math.round(280f * dp), Math.max(Math.round(136f * dp), screenW - Math.round(32f * dp)));
            int pillH = Math.round(48f * dp);

            int[] anchor = resolveAnchorPosition(holder, internalEditor, pillW, pillH, dp);
            PopupWindow popup = ensurePopup(context, pillW, pillH, style, dp);
            MagnifierView magView = viewRef.get();
            if (magView == null) {
                return;
            }
            magView.updateState(windowText, style, dark, amoled, stockSurface);

            if (!popup.isShowing()) {
                popup.showAtLocation(holder, Gravity.NO_GRAVITY, anchor[0], anchor[1]);
                magView.animateShow();
            } else {
                popup.update(anchor[0], anchor[1], pillW, pillH);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void hide() {
        try {
            PopupWindow popup = popupRef.get();
            if (popup != null && popup.isShowing()) {
                popup.dismiss();
            }
        } catch (Throwable ignored) {
        }
    }

    private static PopupWindow ensurePopup(
            Context context, int pillW, int pillH, int style, float dp) {
        PopupWindow existing = popupRef.get();
        MagnifierView magView = viewRef.get();
        if (existing != null && magView != null) {
            existing.setWidth(pillW);
            existing.setHeight(pillH);
            applyPopupBlurIfSupported(existing, style, dp);
            return existing;
        }
        magView = new MagnifierView(context);
        PopupWindow popup = new PopupWindow(magView, pillW, pillH, false);
        popup.setTouchable(false);
        popup.setOutsideTouchable(false);
        popup.setClippingEnabled(false);
        popup.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        popup.setAnimationStyle(0);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            popup.setTouchModal(false);
        }
        applyPopupBlurIfSupported(popup, style, dp);
        popupRef = new WeakReference<>(popup);
        viewRef = new WeakReference<>(magView);
        return popup;
    }

    private static void applyPopupBlurIfSupported(PopupWindow popup, int style, float dp) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || popup == null) {
            return;
        }
        try {
            int radius = style == STYLE_FROSTED_GLASS
                    ? Math.round(22f * dp)
                    : (style == STYLE_LIQUID_GLASS ? Math.round(14f * dp) : 0);
            java.lang.reflect.Method m = PopupWindow.class.getMethod("setBackgroundBlurRadius", int.class);
            m.invoke(popup, radius);
        } catch (Throwable ignored) {
        }
    }

    private static int[] resolveAnchorPosition(
            View holder, EditText internalEditor, int pillW, int pillH, float dp) {
        int screenW = holder.getResources().getDisplayMetrics().widthPixels;
        int minTop = Math.round(28f * dp);
        int gap = Math.round(10f * dp);

        if (internalEditor != null && internalEditor.isShown() && internalEditor.getWidth() > 0) {
            int[] edLoc = new int[2];
            internalEditor.getLocationOnScreen(edLoc);
            int x = edLoc[0] + (internalEditor.getWidth() - pillW) / 2;
            Layout layout = internalEditor.getLayout();
            if (layout != null && internalEditor.getText() != null) {
                int sel = Math.max(0, Math.min(internalEditor.getText().length(),
                        Selection.getSelectionEnd(internalEditor.getText())));
                float cursorX = edLoc[0] + internalEditor.getTotalPaddingLeft()
                        + layout.getPrimaryHorizontal(sel) - internalEditor.getScrollX();
                x = Math.round(cursorX - pillW * 0.5f);
            }
            x = Math.max(Math.round(12f * dp), Math.min(screenW - pillW - Math.round(12f * dp), x));
            int y = Math.max(minTop, edLoc[1] - pillH - gap);
            return new int[]{x, y};
        }

        View baseArea = findKeyboardBaseArea(holder.getRootView());
        View anchorView = (baseArea != null && baseArea.isShown() && baseArea.getWidth() > 0)
                ? baseArea
                : holder;
        int[] loc = new int[2];
        anchorView.getLocationOnScreen(loc);
        int x = loc[0] + (anchorView.getWidth() - pillW) / 2;
        x = Math.max(Math.round(12f * dp), Math.min(screenW - pillW - Math.round(12f * dp), x));
        int y = Math.max(minTop, loc[1] - pillH - gap);
        return new int[]{x, y};
    }

    private static View findKeyboardBaseArea(View view) {
        if (view == null) return null;
        Object tag = view.getTag();
        if (tag instanceof String s && s.contains("keyboard-base-area")) {
            return view;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = findKeyboardBaseArea(group.getChildAt(i));
                if (match != null) return match;
            }
        }
        return null;
    }

    public static int resolveStyle(Context context) {
        if (context == null) {
            return STYLE_STOCK;
        }
        boolean liquid = GboardPatchesSettings.readRuntimeSetting(
                context, GboardLiquidGlassSettings::readEnabled, false);
        if (liquid) {
            return STYLE_LIQUID_GLASS;
        }
        if (GboardFrostedGlassSettingsRuntime.isEnabled()) {
            return STYLE_FROSTED_GLASS;
        }
        return STYLE_STOCK;
    }

    private static boolean isDarkTheme(Context context, View holder) {
        int night = context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        if (night == Configuration.UI_MODE_NIGHT_YES) {
            return true;
        }
        TextView sample = findFirstVisibleTextView(holder);
        if (sample != null) {
            int color = sample.getCurrentTextColor();
            float lum = (0.2126f * Color.red(color)
                    + 0.7152f * Color.green(color)
                    + 0.0722f * Color.blue(color)) / 255f;
            return lum > 0.55f;
        }
        return false;
    }

    private static TextView findFirstVisibleTextView(View view) {
        if (view == null || view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof TextView tv && tv.getText() != null && tv.getText().length() > 0) {
            return tv;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findFirstVisibleTextView(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static int sampleStockSurfaceColor(View holder, boolean dark) {
        View cur = holder;
        for (int i = 0; i < 4 && cur != null; i++) {
            Drawable bg = cur.getBackground();
            if (bg instanceof ColorDrawable cd) {
                int c = cd.getColor();
                if (Color.alpha(c) > 200) {
                    return adjustSurfaceBrightness(c, dark);
                }
            }
            cur = cur.getParent() instanceof View p ? p : null;
        }
        return dark ? 0xFF2B2E33 : 0xFFFFFFFF;
    }

    private static int adjustSurfaceBrightness(int color, boolean dark) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        if (dark) {
            hsv[2] = Math.min(0.28f, Math.max(0.14f, hsv[2] + 0.06f));
        } else {
            hsv[2] = Math.max(0.95f, hsv[2]);
            hsv[1] = Math.min(0.08f, hsv[1]);
        }
        return Color.HSVToColor(255, hsv);
    }

    private static boolean isPasswordInputType(int inputType) {
        int clazz = inputType & InputType.TYPE_MASK_CLASS;
        int variation = inputType & InputType.TYPE_MASK_VARIATION;
        if (clazz == InputType.TYPE_CLASS_TEXT) {
            return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                    || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                    || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
        }
        if (clazz == InputType.TYPE_CLASS_NUMBER) {
            return variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
        }
        return false;
    }

    private static final class MagnifierView extends View {
        private final float dp;
        private final RectF cardRect = new RectF();
        private final RectF innerRect = new RectF();
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint specPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint caretPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private String left = "";
        private String right = "";
        private int style = STYLE_STOCK;
        private boolean dark = true;
        private boolean amoled = false;
        private int stockSurface = 0xFF2B2E33;

        MagnifierView(Context context) {
            super(context);
            this.dp = context.getResources().getDisplayMetrics().density;
            setLayerType(LAYER_TYPE_SOFTWARE, null);
            borderPaint.setStyle(Paint.Style.STROKE);
            specPaint.setStyle(Paint.Style.STROKE);
            textPaint.setTextSize(17.5f * dp);
            textPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            caretPaint.setStyle(Paint.Style.STROKE);
            caretPaint.setStrokeCap(Paint.Cap.ROUND);
            caretPaint.setStrokeWidth(2.2f * dp);
        }

        void updateState(WindowText wt, int style, boolean dark, boolean amoled, int stockSurface) {
            this.left = wt != null ? wt.left : "";
            this.right = wt != null ? wt.right : "";
            this.style = style;
            this.dark = dark;
            this.amoled = amoled;
            this.stockSurface = stockSurface != 0 ? stockSurface : (dark ? 0xFF2B2E33 : 0xFFFFFFFF);
            invalidate();
        }

        void animateShow() {
            animate().cancel();
            setAlpha(0f);
            setScaleX(0.94f);
            setScaleY(0.94f);
            animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(115L)
                    .start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float pad = 4f * dp;
            cardRect.set(pad, pad, w - pad, h - pad);
            float radius = cardRect.height() * 0.5f;

            if (style == STYLE_LIQUID_GLASS) {
                int topColor = dark ? 0xCC3B434E : 0xD9FFFFFF;
                int botColor = dark ? 0xCC252B33 : 0xCCF0F4FA;
                bgPaint.setShader(new LinearGradient(
                        0f, cardRect.top, 0f, cardRect.bottom,
                        topColor, botColor, Shader.TileMode.CLAMP));
                bgPaint.setShadowLayer(5f * dp, 0f, 2f * dp, dark ? 0x66000000 : 0x26000000);
                canvas.drawRoundRect(cardRect, radius, radius, bgPaint);

                borderPaint.setStrokeWidth(1.1f * dp);
                borderPaint.setColor(dark ? 0x55FFFFFF : 0x88FFFFFF);
                canvas.drawRoundRect(cardRect, radius, radius, borderPaint);

                innerRect.set(cardRect.left + 1.2f * dp, cardRect.top + 1.2f * dp,
                        cardRect.right - 1.2f * dp, cardRect.bottom - 1.2f * dp);
                specPaint.setStrokeWidth(1.0f * dp);
                specPaint.setShader(new LinearGradient(
                        0f, innerRect.top, 0f, innerRect.top + 14f * dp,
                        dark ? 0x55FFFFFF : 0xAAFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                canvas.drawRoundRect(innerRect, radius - 1.2f * dp, radius - 1.2f * dp, specPaint);

                textPaint.setColor(dark ? 0xFFF5F7FA : 0xFF1A1D21);
                caretPaint.setColor(dark ? 0xFF64B5F6 : 0xFF1A73E8);
            } else if (style == STYLE_FROSTED_GLASS) {
                bgPaint.setShader(null);
                bgPaint.setColor(dark ? (amoled ? 0xE60B0D10 : 0xD920242A) : 0xD9F4F6FA);
                bgPaint.setShadowLayer(5f * dp, 0f, 2f * dp, dark ? 0x55000000 : 0x22000000);
                canvas.drawRoundRect(cardRect, radius, radius, bgPaint);

                borderPaint.setStrokeWidth(1.0f * dp);
                borderPaint.setColor(dark ? 0x38FFFFFF : 0x24000000);
                canvas.drawRoundRect(cardRect, radius, radius, borderPaint);

                textPaint.setColor(dark ? 0xFFF1F3F4 : 0xFF1F2329);
                caretPaint.setColor(dark ? 0xFF8AB4F8 : 0xFF1A73E8);
            } else {
                bgPaint.setShader(null);
                bgPaint.setColor(stockSurface);
                bgPaint.setShadowLayer(5f * dp, 0f, 2f * dp, dark ? 0x60000000 : 0x28000000);
                canvas.drawRoundRect(cardRect, radius, radius, bgPaint);

                borderPaint.setStrokeWidth(1.0f * dp);
                borderPaint.setColor(dark ? 0xFF42474F : 0xFFDADCE0);
                canvas.drawRoundRect(cardRect, radius, radius, borderPaint);

                textPaint.setColor(dark ? 0xFFF1F3F4 : 0xFF1F2329);
                caretPaint.setColor(dark ? 0xFF8AB4F8 : 0xFF1A73E8);
            }

            float innerPadX = 16f * dp;
            float clipLeft = cardRect.left + innerPadX;
            float clipRight = cardRect.right - innerPadX;
            float innerW = clipRight - clipLeft;

            float leftW = textPaint.measureText(left);
            float rightW = textPaint.measureText(right);
            float totalW = leftW + rightW;

            float startX;
            if (totalW <= innerW) {
                startX = cardRect.centerX() - totalW * 0.5f;
            } else {
                startX = cardRect.centerX() - leftW;
            }
            float caretX = startX + leftW;

            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float baseline = cardRect.centerY() - (fm.ascent + fm.descent) * 0.5f;

            canvas.save();
            canvas.clipRect(clipLeft - 2f * dp, cardRect.top + 2f * dp,
                    clipRight + 2f * dp, cardRect.bottom - 2f * dp);
            if (!left.isEmpty()) {
                canvas.drawText(left, startX, baseline, textPaint);
            }
            if (!right.isEmpty()) {
                canvas.drawText(right, caretX, baseline, textPaint);
            }
            float caretHalfH = 10.5f * dp;
            canvas.drawLine(caretX, cardRect.centerY() - caretHalfH,
                    caretX, cardRect.centerY() + caretHalfH, caretPaint);
            canvas.restore();
        }
    }
}

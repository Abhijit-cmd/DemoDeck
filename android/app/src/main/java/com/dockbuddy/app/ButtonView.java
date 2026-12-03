package com.dockbuddy.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

/** A deck key with a raised face, an inset icon, and a short label. */
public class ButtonView extends View {
    private final Paint surface = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint face = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float density;
    private Deck.Button button;
    private IconDrawable icon;
    private Bitmap image;   // custom image icon, once downloaded
    private final Rect src = new Rect();
    private final Rect dst = new Rect();
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private boolean busy;
    private boolean useButtonColors;
    private int topColor, bottomColor, rimColor;

    public ButtonView(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Tile.font(c));
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(density);
    }

    /** An unused board cell. */
    public void bindEmpty() {
        button = null;
        image = null;
        setContentDescription(null);
        invalidate();
    }

    public void bind(Deck.Button b) {
        if (button == b) return;
        button = b;
        icon = new IconDrawable(IconCache.isCustom(b.icon) ? "" : b.icon, b.label);
        image = null;
        if (IconCache.isCustom(b.icon)) {
            final String key = b.icon;
            image = IconCache.get(getContext(), key, new IconCache.Ready() {
                @Override public void onReady() {
                    if (button != null && key.equals(button.icon)) {
                        image = IconCache.get(getContext(), key, null);
                        invalidate();
                    }
                }
            });
        }
        setContentDescription(b.label.length() == 0 ? b.type : b.label);
        applyPalette();
        invalidate();
    }

    void useButtonColors(boolean value) {
        if (useButtonColors == value) return;
        useButtonColors = value;
        if (button != null) applyPalette();
        invalidate();
    }

    private void applyPalette() {
        boolean light = "open".equals(button.type) || "desktop".equals(button.icon) || "screen".equals(button.icon);
        topColor = light ? 0xFFF9F7FC : 0xFF34313D;
        bottomColor = light ? 0xFFE0DAE6 : 0xFF1C1A22;
        if (useButtonColors) {
            int tint = Tile.BG;
            try { tint = Color.parseColor(button.color); } catch (IllegalArgumentException ignored) { }
            float brightness = (Color.red(tint) * 0.2126f + Color.green(tint) * 0.7152f + Color.blue(tint) * 0.0722f);
            light = brightness > 155;
            topColor = Tile.mix(tint, Color.WHITE, light ? 0.23f : 0.08f);
            bottomColor = Tile.mix(tint, Tile.INK, light ? 0.08f : 0.25f);
        }
        rimColor = Tile.mix(topColor, Color.WHITE, light ? 0.68f : 0.16f);
        int foreground = light ? 0xFF211D2B : Tile.TEXT;
        icon.setColorFilter(new PorterDuffColorFilter(foreground, PorterDuff.Mode.SRC_IN));
        text.setColor(foreground);
        updateGradient();
    }

    public void setBusy(boolean busy) {
        this.busy = busy;
        invalidate();
    }

    @Override protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        boolean exact = MeasureSpec.getMode(w) == MeasureSpec.EXACTLY && MeasureSpec.getMode(h) == MeasureSpec.EXACTLY;
        setMeasuredDimension(width, exact ? MeasureSpec.getSize(h) : width); // widgets can be wider/taller than one cube
    }

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        if (button != null) updateGradient();
    }

    private void updateGradient() {
        face.setShader(new LinearGradient(0, 0, 0, Math.max(getHeight(), 1),
                topColor, bottomColor, Shader.TileMode.CLAMP));
    }

    @Override public boolean performClick() {
        if (isEnabled() && isClickable()) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        return super.performClick();
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Button");
    }

    @Override protected void onDraw(Canvas c) {
        if (button == null) return;
        float pad = Tile.pad(density);
        float s = Math.min(getWidth(), getHeight());
        if (s <= 2 * pad + 6 * density) return;
        float depth = Math.min(5 * density, s * 0.075f);
        float press = isPressed() ? depth * 0.62f : 0;
        float r = Tile.radius(density) + density;
        rect.set(pad, pad, getWidth() - pad, getHeight() - pad);
        surface.setColor(0xFF0C0B10);
        c.drawRoundRect(rect, r, r, surface);
        rect.inset(density, density);
        surface.setColor(0xFF292530);
        c.drawRoundRect(rect, r - density, r - density, surface);
        rect.top += press;
        rect.bottom -= depth - press;
        c.drawRoundRect(rect, r - density, r - density, face);
        rim.setColor(isFocused() || isActivated() || busy ? Tile.ACCENT : rimColor);
        c.drawRoundRect(rect, r - density, r - density, rim);

        if (isActivated() || busy) {
            surface.setColor(Tile.ACCENT);
            c.drawCircle(rect.right - 8 * density, rect.top + 8 * density, 2 * density, surface);
        }

        boolean compact = s < 50 * density;
        float iconSize = s * (compact ? 0.60f : 0.42f);
        float top = rect.centerY() - iconSize / 2f - (compact ? 0 : s * 0.10f);
        float left = (getWidth() - iconSize) / 2f;
        if (image != null) {
            // Fit the picture inside the icon square, keeping its proportions.
            float k = Math.min(iconSize / image.getWidth(), iconSize / image.getHeight());
            int w = Math.round(image.getWidth() * k), h = Math.round(image.getHeight() * k);
            int l = (int) (left + (iconSize - w) / 2f), t = (int) (top + (iconSize - h) / 2f);
            src.set(0, 0, image.getWidth(), image.getHeight());
            dst.set(l, t, l + w, t + h);
            c.drawBitmap(image, src, dst, bitmapPaint);
        } else {
            icon.setBounds((int) left, (int) top, (int) (left + iconSize), (int) (top + iconSize));
            icon.draw(c);
        }

        if (compact) return;
        float labelSize = Math.min(14 * density, s * 0.16f);
        float labelWidth = rect.width() - 6 * density;
        text.setTextSize(labelSize);
        float measured = text.measureText(button.label);
        if (measured > labelWidth) text.setTextSize(labelSize * Math.max(0.86f, labelWidth / measured));
        String label = TextUtils.ellipsize(button.label, text, labelWidth, TextUtils.TruncateAt.END).toString();
        c.drawText(label, rect.centerX(), rect.centerY() + s * 0.24f, text);
    }
}

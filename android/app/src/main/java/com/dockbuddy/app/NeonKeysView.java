package com.dockbuddy.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** The action keys of the landscape dashboard. Extra actions have a pager of their own. */
final class NeonKeysView extends ViewGroup {
    interface Listener { void onButton(Deck.Button button, View source); }

    private static final int COLUMNS = 3;
    private static final int PER_GROUP = 6;
    private static final int CREAM = AlbumPalette.CREAM;
    private static final int LIME = AlbumPalette.LIME;

    private final Listener listener;
    private final List<Keycap> shortcuts = new ArrayList<>();
    private final List<Keycap> utilities = new ArrayList<>();
    private final TextView previous, next, pageLabel, emptyLabel;
    private List<Deck.Button> boundButtons;
    private AlbumPalette palette = AlbumPalette.DEFAULT;
    private int group;
    private int columnGap, rowGap, rowCount, rowHeight, gridTop, utilityTop, utilityHeight, pagerTop, pagerHeight;

    NeonKeysView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        previous = arrow("\u2039", "Previous shortcut set", -1);
        next = arrow("\u203a", "Next shortcut set", 1);
        pageLabel = label(11, CREAM);
        pageLabel.setAlpha(0.72f);
        emptyLabel = label(14, CREAM);
        emptyLabel.setText("No shortcuts on this page");
        addView(previous);
        addView(pageLabel);
        addView(next);
        addView(emptyLabel);
        updateGroup();
    }

    private TextView label(int sp, int color) {
        TextView view = new TextView(getContext());
        view.setGravity(Gravity.CENTER);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setTypeface(Tile.font(getContext()));
        view.setSingleLine(true);
        view.setIncludeFontPadding(false);
        return view;
    }

    private TextView arrow(String glyph, String description, final int direction) {
        TextView view = label(24, CREAM);
        view.setText(glyph);
        view.setContentDescription(description);
        view.setFocusable(true);
        view.setBackgroundDrawable(pagerBackground());
        view.setOnClickListener(v -> {
            group += direction;
            updateGroup();
        });
        return view;
    }

    private StateListDrawable pagerBackground() {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, rounded(palette.rail, LIME));
        states.addState(new int[]{android.R.attr.state_focused}, rounded(palette.top, LIME));
        states.addState(new int[0], rounded(Color.TRANSPARENT, Color.TRANSPARENT));
        return states;
    }

    void setPalette(AlbumPalette value) {
        if (value == palette) return;
        palette = value;
        previous.setBackgroundDrawable(pagerBackground());
        next.setBackgroundDrawable(pagerBackground());
        for (Keycap key : shortcuts) key.setColors();
        for (Keycap key : utilities) key.setColors();
    }

    private GradientDrawable rounded(int color, int stroke) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(8));
        background.setStroke(dp(1), stroke);
        return background;
    }

    void bind(List<Deck.Button> buttons, Map<String, Boolean> toggles) {
        if (boundButtons != buttons) {
            boundButtons = buttons;
            for (Keycap key : shortcuts) removeView(key);
            for (Keycap key : utilities) removeView(key);
            shortcuts.clear();
            utilities.clear();
            List<Deck.Button> ordered = new ArrayList<>(buttons);
            Collections.sort(ordered, new Comparator<Deck.Button>() {
                @Override public int compare(Deck.Button a, Deck.Button b) {
                    boolean aTransport = isTransport(a), bTransport = isTransport(b);
                    if (aTransport != bTransport) return aTransport ? 1 : -1;
                    int aSlot = a.slot < 0 ? Integer.MAX_VALUE : a.slot;
                    int bSlot = b.slot < 0 ? Integer.MAX_VALUE : b.slot;
                    return aSlot < bSlot ? -1 : aSlot == bSlot ? 0 : 1;
                }
            });
            boolean hasPrimaryKeys = false;
            for (Deck.Button button : ordered) hasPrimaryKeys |= !isUtility(button);
            for (Deck.Button button : ordered) {
                boolean utility = hasPrimaryKeys && utilities.size() < COLUMNS && isUtility(button);
                Keycap key = new Keycap(button, utility);
                (utility ? utilities : shortcuts).add(key);
                addView(key);
            }
            updateGroup();
        }
        for (Keycap key : shortcuts) key.updateFace(Boolean.TRUE.equals(toggles.get(key.button.id)));
        for (Keycap key : utilities) key.updateFace(Boolean.TRUE.equals(toggles.get(key.button.id)));
    }

    private static boolean isUtility(Deck.Button button) {
        return "system".equals(button.type) || isTaskManager(button);
    }

    private static boolean isTaskManager(Deck.Button button) {
        return "ctrl+shift+esc".equalsIgnoreCase(button.value);
    }

    private static boolean isTransport(Deck.Button button) {
        return "keys".equals(button.type) && ("media_prev".equalsIgnoreCase(button.value)
                || "media_play_pause".equalsIgnoreCase(button.value) || "media_next".equalsIgnoreCase(button.value));
    }

    void resetGroup() {
        group = 0;
        updateGroup();
    }

    void setBusy(View source, boolean busy) {
        if (source instanceof Keycap) ((Keycap) source).setBusy(busy);
    }

    private void updateGroup() {
        int count = Math.max(1, (shortcuts.size() + PER_GROUP - 1) / PER_GROUP);
        group = Math.max(0, Math.min(group, count - 1));
        int start = group * PER_GROUP;
        for (int i = 0; i < shortcuts.size(); i++) {
            shortcuts.get(i).setVisibility(i >= start && i < start + PER_GROUP ? VISIBLE : GONE);
        }
        emptyLabel.setVisibility(shortcuts.isEmpty() && utilities.isEmpty() ? VISIBLE : GONE);
        int pager = count > 1 ? VISIBLE : GONE;
        previous.setVisibility(pager);
        next.setVisibility(pager);
        pageLabel.setVisibility(pager);
        previous.setEnabled(group > 0);
        previous.setAlpha(group > 0 ? 1f : 0.4f);
        next.setEnabled(group < count - 1);
        next.setAlpha(group < count - 1 ? 1f : 0.4f);
        pageLabel.setText((group + 1) + " / " + count);
        pageLabel.setContentDescription("Shortcut set " + (group + 1) + " of " + count);
        requestLayout();
    }

    private int visibleShortcuts() {
        return Math.max(0, Math.min(PER_GROUP, shortcuts.size() - group * PER_GROUP));
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec), height = MeasureSpec.getSize(heightMeasureSpec);
        setMeasuredDimension(width, height);
        columnGap = Math.round(width * 0.031f);
        // Keep the grid steady on pages with a single shortcut set.
        int pagerSpace = Math.min(height / 4, Math.max(dp(40), Math.round(height * 0.09f)));
        pagerHeight = pageLabel.getVisibility() == VISIBLE ? pagerSpace : 0;
        pagerTop = height - pagerSpace;
        int available = pagerTop - Math.round(height * 0.014f);
        int count = visibleShortcuts();
        rowCount = (count + COLUMNS - 1) / COLUMNS;
        rowGap = Math.round(available * 0.043f);
        utilityHeight = utilities.isEmpty() ? 0
                : Math.min(available / 4, Math.max(dp(40), Math.round(available * 0.155f)));
        utilityTop = available - utilityHeight;
        int gridBottom = utilityTop - (utilityHeight > 0 ? Math.round(available * 0.061f) : 0);
        rowHeight = rowCount == 0 ? 0 : Math.max(0, Math.min(Math.round(available * 0.48f),
                (gridBottom - (rowCount - 1) * rowGap) / rowCount));
        gridTop = Math.max(0, (gridBottom - rowCount * rowHeight - Math.max(0, rowCount - 1) * rowGap) / 2);
        int start = group * PER_GROUP;
        int cell = Math.max(0, (width - dp(1) * 2 - columnGap * (COLUMNS - 1)) / COLUMNS);
        for (int i = 0; i < rowCount; i++) {
            int rowStart = i * COLUMNS;
            int end = start + Math.min(count, rowStart + COLUMNS);
            for (int index = start + rowStart; index < end; index++) {
                measureExact(shortcuts.get(index), cell, rowHeight);
            }
        }
        measureUtilities(cell);
        if (pagerHeight > 0) {
            int pagerWidth = Math.max(0, Math.min(dp(48), (width - columnGap * 2) / 3));
            measureExact(previous, pagerWidth, pagerHeight);
            measureExact(next, pagerWidth, pagerHeight);
            measureExact(pageLabel, pagerWidth, pagerHeight);
        }
        if (emptyLabel.getVisibility() == VISIBLE) measureExact(emptyLabel, width, height);
    }

    private void measureUtilities(int cell) {
        int count = utilities.size();
        if (count == 0) return;
        float total = 0, narrowest = Float.MAX_VALUE, widest = 0;
        for (Keycap key : utilities) {
            float width = key.utilityLabelWidth(utilityHeight);
            total += width;
            narrowest = Math.min(narrowest, width);
            widest = Math.max(widest, width);
        }
        float average = total / count;
        float spread = Math.max(widest - average, average - narrowest);
        // Give long utility labels more room while keeping the row aligned to the grid.
        float weight = Math.min(0.48f, cell * 0.14f / Math.max(1, spread));
        int remaining = cell * count;
        for (int i = 0; i < count; i++) {
            Keycap key = utilities.get(i);
            int width = i == count - 1 ? remaining
                    : cell + Math.round((key.utilityLabelWidth(utilityHeight) - average) * weight);
            measureExact(key, width, utilityHeight);
            remaining -= width;
        }
    }

    private static void measureExact(View child, int width, int height) {
        child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int width = right - left, count = visibleShortcuts();
        int start = group * PER_GROUP;
        for (int row = 0; row < rowCount; row++) {
            int rowStart = row * COLUMNS;
            layoutRow(shortcuts, start + rowStart, Math.min(COLUMNS, count - rowStart), width,
                    gridTop + row * (rowHeight + rowGap));
        }
        layoutRow(utilities, 0, utilities.size(), width, utilityTop);
        if (pagerHeight > 0) {
            int center = width / 2;
            int half = pageLabel.getMeasuredWidth() / 2;
            put(previous, center - half - columnGap - previous.getMeasuredWidth(), pagerTop);
            put(pageLabel, center - half, pagerTop);
            put(next, center + half + columnGap, pagerTop);
        }
        if (emptyLabel.getVisibility() == VISIBLE) put(emptyLabel, 0, 0);
    }

    private void layoutRow(List<Keycap> keys, int start, int count, int width, int top) {
        if (count == 0) return;
        int rowWidth = (count - 1) * columnGap;
        for (int i = 0; i < count; i++) rowWidth += keys.get(start + i).getMeasuredWidth();
        int x = (width - rowWidth) / 2;
        for (int i = 0; i < count; i++) {
            Keycap key = keys.get(start + i);
            put(key, x, top);
            x += key.getMeasuredWidth() + columnGap;
        }
    }

    private static void put(View view, int x, int y) {
        view.layout(x, y, x + view.getMeasuredWidth(), y + view.getMeasuredHeight());
    }

    private int dp(int value) { return Ui.dp(getContext(), value); }

    private final class Keycap extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final TextPaint caption = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF faceBounds = new RectF();
        private final RectF imageBounds = new RectF();
        private final Paint utilityIcon = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Deck.Button button;
        private final boolean utility;
        private Deck.Button face;
        private Bitmap image;
        private IconDrawable icon;
        private LinearGradient faceGradient, edgeGradient;
        private RadialGradient cornerGlow;
        private float top, bottom, radius;
        private boolean busy;
        private long nextIconLookup;
        private int iconLookups;

        Keycap(Deck.Button button, boolean utility) {
            super(NeonKeysView.this.getContext());
            this.button = button;
            this.utility = utility;
            caption.setColor(CREAM);
            caption.setTypeface(Tile.font(getContext()));
            caption.setFakeBoldText(true);
            utilityIcon.setColor(CREAM);
            utilityIcon.setStyle(Paint.Style.STROKE);
            utilityIcon.setStrokeJoin(Paint.Join.ROUND);
            utilityIcon.setStrokeCap(Paint.Cap.ROUND);
            setFocusable(true);
            setOnClickListener(view -> {
                if (busy) return;
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                listener.onButton(button, this);
            });
        }

        void updateFace(boolean active) {
            Deck.Button next = active && button.alt != null ? button.alt : button;
            if (next == face) return;
            face = next;
            setActivated(next != button);
            icon = new IconDrawable(IconCache.isCustom(next.icon) ? "" : next.icon, labelText());
            icon.setColorFilter(new PorterDuffColorFilter(CREAM, PorterDuff.Mode.SRC_IN));
            image = null;
            iconLookups = 0;
            nextIconLookup = 0;
            updateDescription();
            if (utility) requestLayout();
            invalidate();
        }

        private String labelText() {
            if (isTaskManager(face) && "Task Mgr".equals(face.label)) return "Task Manager";
            return face.label.isEmpty() ? ("macro".equals(face.type) ? "Macro" : "Shortcut") : face.label;
        }

        private void updateDescription() {
            if (face != null) setContentDescription(labelText() + (busy ? ", running" : isActivated() ? ", active" : ""));
        }

        void setBusy(boolean value) {
            busy = value;
            updateDescription();
            invalidate();
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName("android.widget.Button");
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            faceBounds.setEmpty();
            if (w < dp(14) || h < dp(14)) return;
            radius = Math.min(w * 0.15f, h * (utility ? 0.35f : 0.20f));
            float inset = Math.max(1, dp(1)) * 0.6f;
            top = inset;
            bottom = h - inset;
            faceBounds.set(inset, top, w - inset, bottom);
            setColors();
        }

        void setColors() {
            if (faceBounds.isEmpty()) return;
            float left = faceBounds.left, right = faceBounds.right;
            int rim = Tile.mix(palette.edge, palette.bottom, 0.45f);
            faceGradient = new LinearGradient(left, top, right, bottom,
                    new int[]{Tile.mix(palette.top, palette.bottom, 0.62f), palette.bottom,
                            Tile.mix(palette.bottom, palette.top, 0.19f)},
                    new float[]{0f, 0.53f, 1f}, Shader.TileMode.CLAMP);
            edgeGradient = new LinearGradient(left, top, right, bottom,
                    new int[]{CREAM, palette.highlight, rim, rim, palette.highlight, CREAM},
                    new float[]{0f, 0.09f, 0.27f, 0.79f, 0.95f, 1f}, Shader.TileMode.CLAMP);
            cornerGlow = new RadialGradient(left + radius * 0.52f, top + radius * 0.16f, radius * 1.55f,
                    (palette.highlight & 0x00FFFFFF) | 0x26000000, palette.highlight & 0x00FFFFFF,
                    Shader.TileMode.CLAMP);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            if (face == null || faceBounds.isEmpty()) return;
            paint.setStyle(Paint.Style.FILL);
            canvas.save();
            if (isPressed()) canvas.translate(0, dp(1));
            paint.setColor(Color.WHITE);
            paint.setShader(faceGradient);
            canvas.drawRoundRect(faceBounds, radius, radius, paint);
            paint.setShader(cornerGlow);
            canvas.drawRoundRect(faceBounds, radius, radius, paint);
            if (isPressed()) {
                paint.setShader(null);
                paint.setColor(0x12FFFFFF);
                canvas.drawRoundRect(faceBounds, radius, radius, paint);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1, dp(1)) * 0.82f);
            paint.setColor(Color.WHITE);
            paint.setShader(edgeGradient);
            canvas.drawRoundRect(faceBounds, radius, radius, paint);
            paint.setShader(null);
            if (isFocused() || isActivated()) {
                paint.setColor(LIME);
                paint.setStrokeWidth(dp(2));
                float inset = paint.getStrokeWidth() / 2f;
                float focusRadius = Math.max(0, radius - inset);
                imageBounds.set(faceBounds);
                imageBounds.inset(inset, inset);
                canvas.drawRoundRect(imageBounds, focusRadius, focusRadius, paint);
            }
            if (busy || isActivated()) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(busy ? CREAM : LIME);
                canvas.drawCircle(getWidth() * 0.83f, top + dp(8), dp(2), paint);
            }
            drawFace(canvas);
            canvas.restore();
        }

        private float fontScale() {
            return Math.min(1.35f, getResources().getConfiguration().fontScale);
        }

        private float utilityLabelSize(float height) {
            return Math.min(dp(26), height * 0.36f) * fontScale();
        }

        float utilityLabelWidth(float height) {
            if (face == null) return 0;
            caption.setTextSize(utilityLabelSize(height));
            return caption.measureText(labelText());
        }

        private void drawFace(Canvas canvas) {
            float h = bottom - top, w = getWidth();
            if (utility) {
                drawUtilityFace(canvas, h, w);
                return;
            }
            float width = w * 0.91f;
            float size = Math.min(Math.min(dp(29), h * 0.185f), w * 0.175f) * fontScale();
            caption.setTextSize(size);
            String label = labelText();
            float measured = caption.measureText(label);
            String secondLine = null;
            boolean commandPalette = "palette".equals(face.icon) && "Command Palette".equals(label);
            if ((commandPalette || measured > width) && h >= dp(48)) {
                int middle = label.length() / 2;
                int split = label.lastIndexOf(' ', middle);
                if (split < 1) split = label.indexOf(' ', middle);
                if (split > 0 && split < label.length() - 1) {
                    secondLine = label.substring(split + 1);
                    label = label.substring(0, split);
                    measured = Math.max(caption.measureText(label), caption.measureText(secondLine));
                }
            }
            if (measured > width) caption.setTextSize(size * Math.max(0.78f, width / measured));
            caption.setTextAlign(Paint.Align.CENTER);
            float baseline = bottom - h * 0.185f;
            float iconSide = Math.min(Math.min(dp(84), w * 0.49f), h * (secondLine == null ? 0.58f : 0.43f));
            float iconCenter = top + h * (secondLine == null ? 0.39f : 0.24f);
            float textTop = baseline + caption.ascent() - (secondLine == null ? 0 : caption.getTextSize());
            float iconRoom = textTop - iconCenter - h * 0.02f;
            iconSide = Math.min(iconSide, Math.max(h * 0.15f, iconRoom * 2.6f));
            drawIcon(canvas, (w - iconSide) / 2f, iconCenter - iconSide / 2f, iconSide);
            if (secondLine != null) {
                canvas.drawText(TextUtils.ellipsize(secondLine, caption, width, TextUtils.TruncateAt.END).toString(), w / 2f, baseline, caption);
                baseline -= caption.getTextSize();
            }
            String fitted = TextUtils.ellipsize(label, caption, width, TextUtils.TruncateAt.END).toString();
            canvas.drawText(fitted, w / 2f, baseline, caption);
        }

        private void drawUtilityFace(Canvas canvas, float h, float w) {
            float inset = w * 0.075f;
            float iconSide = Math.min(Math.min(dp(36), h * 0.68f), w * 0.24f);
            float left = inset + iconSide + Math.min(h * 0.09f, w * 0.06f);
            float width = w - left - inset;
            float size = utilityLabelSize(h);
            caption.setTextSize(size);
            caption.setTextAlign(Paint.Align.LEFT);
            String label = labelText();
            float measured = caption.measureText(label);
            if (measured > width) caption.setTextSize(size * Math.max(0.76f, width / measured));
            float baseline = top + (h - caption.ascent() - caption.descent()) / 2f;
            drawIcon(canvas, inset, top + (h - iconSide) / 2f, iconSide);
            String fitted = TextUtils.ellipsize(label, caption, width, TextUtils.TruncateAt.END).toString();
            canvas.drawText(fitted, left, baseline, caption);
        }

        private void drawIcon(Canvas canvas, float x, float y, float size) {
            if (image == null && IconCache.isCustom(face.icon)) lookupIcon();
            if (image == null) {
                if (drawDefaultAppIcon(canvas, x, y, size)) return;
                icon.setBounds(Math.round(x), Math.round(y), Math.round(x + size), Math.round(y + size));
                icon.draw(canvas);
                return;
            }
            float scale = size / Math.max(image.getWidth(), image.getHeight());
            float width = image.getWidth() * scale, height = image.getHeight() * scale;
            float left = x + (size - width) / 2f, top = y + (size - height) / 2f;
            imageBounds.set(left, top, left + width, top + height);
            canvas.drawBitmap(image, null, imageBounds, bitmapPaint);
        }

        private boolean drawDefaultAppIcon(Canvas canvas, float x, float y, float size) {
            boolean notepad = "app".equals(face.icon) && "notepad.exe".equalsIgnoreCase(face.value);
            boolean calculator = "app".equals(face.icon) && "calc.exe".equalsIgnoreCase(face.value);
            boolean capture = "screen".equals(face.icon) && "win+shift+s".equalsIgnoreCase(face.value);
            if (!notepad && !calculator && !capture) return false;
            utilityIcon.setStrokeWidth(size * 0.067f);
            float left = x + size * 0.18f, right = x + size * 0.82f;
            float top = y + size * 0.2f, bottom = y + size * 0.84f;
            if (capture) {
                float arm = size * 0.18f;
                canvas.drawLine(left, top, left + arm, top, utilityIcon);
                canvas.drawLine(left, top, left, top + arm, utilityIcon);
                canvas.drawLine(right, top, right - arm, top, utilityIcon);
                canvas.drawLine(right, top, right, top + arm, utilityIcon);
                canvas.drawLine(left, bottom, left + arm, bottom, utilityIcon);
                canvas.drawLine(left, bottom, left, bottom - arm, utilityIcon);
                canvas.drawLine(right, bottom, right - arm, bottom, utilityIcon);
                canvas.drawLine(right, bottom, right, bottom - arm, utilityIcon);
                float centerY = (top + bottom) / 2f;
                canvas.drawLine(x + size * 0.39f, centerY, x + size * 0.61f, centerY, utilityIcon);
                canvas.drawLine(x + size * 0.5f, centerY - size * 0.11f, x + size * 0.5f, centerY + size * 0.11f, utilityIcon);
            } else {
                imageBounds.set(left, top, right, bottom);
                canvas.drawRoundRect(imageBounds, size * 0.08f, size * 0.08f, utilityIcon);
                if (notepad) {
                    for (int i = 0; i < 3; i++) {
                        float line = y + size * (0.4f + i * 0.14f);
                        float ring = x + size * (0.34f + i * 0.16f);
                        canvas.drawLine(x + size * 0.33f, line, x + size * 0.67f, line, utilityIcon);
                        canvas.drawLine(ring, y + size * 0.13f, ring, y + size * 0.25f, utilityIcon);
                    }
                } else {
                    canvas.drawLine(x + size * 0.34f, y + size * 0.39f, x + size * 0.66f, y + size * 0.39f, utilityIcon);
                    for (int row = 0; row < 2; row++) for (int column = 0; column < 2; column++) {
                        float center = x + size * (0.35f + column * 0.27f);
                        float line = y + size * (0.57f + row * 0.13f);
                        canvas.drawPoint(center, line, utilityIcon);
                    }
                }
            }
            return true;
        }

        private void lookupIcon() {
            long now = SystemClock.uptimeMillis();
            if (now < nextIconLookup || iconLookups >= 4) return;
            long delay = 250L << iconLookups++;
            nextIconLookup = now + delay;
            String key = face.icon;
            image = IconCache.get(getContext(), key, () -> {
                if (key.equals(face.icon)) {
                    image = IconCache.get(getContext(), key, null);
                    invalidate();
                }
            });
            if (image == null && iconLookups < 4) postInvalidateDelayed(delay);
        }
    }

}

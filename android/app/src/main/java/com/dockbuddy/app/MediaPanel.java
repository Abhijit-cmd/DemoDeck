package com.dockbuddy.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Sizes the same media controls for the available rectangle of deck cells. */
final class MediaPanel extends ViewGroup {
    private static final int INK = 0xFF111016;
    private static final int RIM = 0xFF484251;
    private static final int SECONDARY_KEY = 0xFF302C39;
    private static final String[] ICONS = {"prev", "play", "next"};
    private static final String[] LABELS = {"Previous track", "Play", "Next track"};

    private final Summary summary;
    private final TransportKey[] keys = new TransportKey[3];
    private final Rect summaryBounds = new Rect();
    private final Rect[] keyBounds = {new Rect(), new Rect(), new Rect()};
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF progressBar = new RectF();
    private final Rect progressBounds = new Rect();
    private int duration, position;

    MediaPanel(Context context, MediaWidget widget) {
        super(context);
        setWillNotDraw(false);
        summary = new Summary(context, false);
        summary.setOnClickListener(v -> widget.showPlayer());
        summary.setFocusable(true);
        summary.setBackgroundDrawable(feedback(context, Color.TRANSPARENT, 0xFF3B3548, 0xFF464054));
        addView(summary);
        for (int i = 0; i < keys.length; i++) {
            keys[i] = new TransportKey(context, widget, i);
            addView(keys[i]);
        }
        setTint(Tile.BG);
    }

    void setTint(int color) {
        int surface = blend(Tile.BG, color, 0.30f);
        GradientDrawable panel = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{surface, blend(INK, surface, 0.73f)});
        panel.setStroke(dp(1), blend(RIM, color, 0.24f));
        panel.setCornerRadius(dp(12));
        setBackgroundDrawable(new InsetDrawable(panel, dp(4)));
    }

    private static int blend(int base, int tint, float amount) {
        float rest = 1 - amount;
        return Color.rgb(Math.round(Color.red(base) * rest + Color.red(tint) * amount),
                Math.round(Color.green(base) * rest + Color.green(tint) * amount),
                Math.round(Color.blue(base) * rest + Color.blue(tint) * amount));
    }

    void render(MediaWidget.State state, Bitmap image, boolean playing) {
        summary.render(state, image, playing);
        for (TransportKey key : keys) key.render(state, playing);
        duration = state.duration;
        position = state.position;
        invalidate();
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = MeasureSpec.getSize(heightMeasureSpec);
        setMeasuredDimension(w, h);
        int left = Math.min(dp(10), w / 6), right = w - left;
        int top = Math.min(dp(8), h / 6);
        boolean hasProgressSpace = w >= dp(140) && h >= dp(58);
        int bottom = Math.max(top, h - (hasProgressSpace ? dp(14) : top));
        for (Rect bounds : keyBounds) bounds.setEmpty();
        progressBounds.setEmpty();
        if (hasProgressSpace) progressBounds.set(left + dp(2), h - dp(11), right - dp(2), h - dp(9));
        summaryBounds.set(left, top, right, bottom);

        if (w >= dp(216) && h >= dp(58) && h < dp(120)) {
            int keyWidth = Math.min(dp(48), Math.max(dp(38), w / 7));
            int keyHeight = Math.min(dp(48), bottom - top);
            int keyLeft = right - keyWidth * keys.length;
            int y = top + (bottom - top - keyHeight) / 2;
            placeRow(keyLeft, y, keyWidth, keyHeight);
            summaryBounds.right = keyLeft - dp(2);
        } else if (w >= dp(144) && h >= dp(120)) {
            int keyWidth = Math.min(dp(64), (right - left) / keys.length);
            int keyLeft = left + (right - left - keyWidth * keys.length) / 2;
            placeRow(keyLeft, bottom - dp(48), keyWidth, dp(48));
            summaryBounds.bottom = bottom - dp(52);
        } else if (h >= dp(183)) {
            int keyHeight = dp(44);
            int keyWidth = Math.min(dp(64), right - left);
            int keyLeft = left + (right - left - keyWidth) / 2;
            int keyTop = bottom - keyHeight * keys.length;
            for (int i = 0; i < keys.length; i++) {
                int y = keyTop + i * keyHeight;
                keyBounds[i].set(keyLeft, y, keyLeft + keyWidth, y + keyHeight);
            }
            summaryBounds.bottom = keyTop - dp(3);
        } else if (w >= dp(114) && h >= dp(45)) {
            int keyHeight = Math.min(dp(48), bottom - top);
            int keyLeft = right - dp(44);
            int y = top + (bottom - top - keyHeight) / 2;
            keyBounds[MediaWidget.PLAY_PAUSE].set(keyLeft, y, right, y + keyHeight);
            summaryBounds.right = keyLeft - dp(1);
        }

        boolean showTitle = summaryBounds.width() >= dp(70) && summaryBounds.height() >= dp(24);
        boolean showDetail = showTitle && summaryBounds.height() >= dp(38);
        int artSize = 0;
        if (!showTitle || summaryBounds.width() >= dp(100)) {
            int preferredSize = summaryBounds.width() >= dp(128) || !showTitle ? dp(42) : dp(32);
            artSize = Math.max(0, Math.min(preferredSize, Math.min(summaryBounds.width(), summaryBounds.height()) - dp(4)));
        }
        summary.arrange(artSize, showTitle, showDetail, showDetail && summaryBounds.height() >= dp(53));
        fit(summary, summaryBounds);
        for (int i = 0; i < keys.length; i++) fit(keys[i], keyBounds[i]);
    }

    private void placeRow(int left, int top, int width, int height) {
        for (int i = 0; i < keys.length; i++) {
            int x = left + i * width;
            keyBounds[i].set(x, top, x + width, top + height);
        }
    }

    private static void fit(View view, Rect bounds) {
        show(view, !bounds.isEmpty());
        view.measure(MeasureSpec.makeMeasureSpec(Math.max(0, bounds.width()), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.max(0, bounds.height()), MeasureSpec.EXACTLY));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        place(summary, summaryBounds);
        for (int i = 0; i < keys.length; i++) place(keys[i], keyBounds[i]);
    }

    private static void place(View view, Rect bounds) {
        view.layout(bounds.left, bounds.top, bounds.right, bounds.bottom);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (duration <= 0 || progressBounds.isEmpty()) return;
        progressBar.set(progressBounds);
        line.setColor(RIM);
        float radius = progressBar.height() / 2f;
        canvas.drawRoundRect(progressBar, radius, radius, line);
        if (position > 0) {
            line.setColor(Tile.ACCENT);
            progressBar.right = progressBar.left + progressBar.width() * position / duration;
            canvas.drawRoundRect(progressBar, radius, radius, line);
        }
    }

    private int dp(int value) { return Ui.dp(getContext(), value); }

    static GradientDrawable rounded(Context context, int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(Ui.dp(context, radius));
        return bg;
    }

    private static StateListDrawable feedback(Context context, int normal, int pressed, int disabled) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled}, rounded(context, disabled, 8));
        states.addState(new int[]{android.R.attr.state_pressed}, rounded(context, pressed, 8));
        states.addState(new int[]{android.R.attr.state_focused}, rounded(context, pressed, 8));
        states.addState(new int[0], rounded(context, normal, 8));
        return states;
    }

    private static void show(View view, boolean visible) {
        int visibility = visible ? View.VISIBLE : View.GONE;
        if (view.getVisibility() != visibility) view.setVisibility(visibility);
    }

    static final class TransportKey extends ImageButton {
        private final int command;
        private boolean playing;

        TransportKey(Context context, MediaWidget widget, int command) {
            super(context);
            this.command = command;
            boolean primary = command == MediaWidget.PLAY_PAUSE;
            StateListDrawable bg = feedback(context, primary ? Tile.ACCENT : SECONDARY_KEY,
                    primary ? 0xFFE3D8FF : 0xFF5E526E, 0xFF25232C);
            int margin = Ui.dp(context, 3);
            setBackgroundDrawable(new InsetDrawable(bg, margin));
            int pad = Ui.dp(context, 11);
            setPadding(pad, pad, pad, pad);
            setScaleType(ScaleType.CENTER_INSIDE);
            setContentDescription(LABELS[command]);
            setImageDrawable(new FittedIcon(ICONS[command]));
            setOnClickListener(v -> widget.control(command));
            setFocusable(true);
        }

        void render(MediaWidget.State state, boolean nowPlaying) {
            if (command == MediaWidget.PLAY_PAUSE && playing != nowPlaying) {
                playing = nowPlaying;
                setImageDrawable(new FittedIcon(playing ? "pause" : "play"));
                setContentDescription(playing ? "Pause" : "Play");
            }
            boolean enabled = state.canRun(command);
            if (isEnabled() != enabled) setEnabled(enabled);
            setColorFilter(!enabled ? 0xFF777080 : command == MediaWidget.PLAY_PAUSE ? INK : Tile.TEXT);
        }

        private final class FittedIcon extends IconDrawable {
            FittedIcon(String name) { super(name, ""); }
            @Override public int getIntrinsicWidth() { return Ui.dp(TransportKey.this.getContext(), 22); }
            @Override public int getIntrinsicHeight() { return getIntrinsicWidth(); }
        }
    }

    static final class Summary extends LinearLayout {
        private final Cover artwork;
        private final TextView title, detail, source;
        private final boolean expanded;
        private MediaWidget.State state;
        private boolean playing;
        private boolean separateSource;

        Summary(Context context, boolean expanded) {
            super(context);
            this.expanded = expanded;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            artwork = new Cover(context);
            addView(artwork, new LayoutParams(0, 0));

            LinearLayout text = new LinearLayout(context);
            text.setOrientation(VERTICAL);
            text.setGravity(Gravity.CENTER_VERTICAL);
            title = text(context, Tile.TEXT, expanded ? 22 : 13);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            detail = text(context, Tile.MUTED, expanded ? 15 : 11);
            source = text(context, Tile.ACCENT, expanded ? 13 : 10);
            text.addView(title, Ui.matchWrap());
            text.addView(detail, Ui.matchWrap());
            text.addView(source, Ui.matchWrap());
            addView(text, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
            if (Build.VERSION.SDK_INT >= 16) {
                artwork.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                if (!expanded) {
                    title.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                    detail.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                    source.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                }
            }
        }

        void arrange(int artSize, boolean showTitle, boolean showDetail, boolean showSource) {
            boolean showArtwork = artSize > 0;
            show(artwork, showArtwork);
            show(title, showTitle);
            show(detail, showDetail);
            show(source, showSource);
            setGravity(showTitle ? Gravity.CENTER_VERTICAL : Gravity.CENTER);
            if (!expanded) setPadding(Ui.dp(getContext(), showTitle ? 3 : 0), 0, 0, 0);
            LayoutParams lp = (LayoutParams) artwork.getLayoutParams();
            int margin = Ui.dp(getContext(), showTitle ? (expanded ? 14 : 7) : 0);
            if (lp.width != artSize || lp.rightMargin != margin) {
                lp.width = lp.height = artSize;
                lp.rightMargin = margin;
                artwork.setLayoutParams(lp);
            }
            show(getChildAt(1), showTitle);
            if (separateSource != showSource) {
                separateSource = showSource;
                updateText();
            }
        }

        void render(MediaWidget.State state, Bitmap cover, boolean playing) {
            this.state = state;
            this.playing = playing;
            artwork.setCover(cover);
            updateText();
        }

        private void updateText() {
            if (state == null) return;
            String stateDetail = state.detail(playing);
            setText(title, state.displayTitle());
            setText(detail, separateSource && state.hasSession ? state.artist : stateDetail);
            setText(source, separateSource ? state.sourceAndStatus(playing) : "");
            if (!expanded) {
                String description = "Open Now Playing. " + state.displayTitle();
                if (!stateDetail.isEmpty()) description += ". " + stateDetail;
                if (!description.contentEquals(getContentDescription() == null ? "" : getContentDescription())) {
                    setContentDescription(description);
                }
            }
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            if (!expanded) info.setClassName("android.widget.Button");
        }

        private static void setText(TextView view, String text) {
            if (!text.contentEquals(view.getText())) view.setText(text);
        }

        private static TextView text(Context context, int color, int size) {
            TextView text = new TextView(context);
            text.setSingleLine(true);
            text.setEllipsize(TextUtils.TruncateAt.END);
            text.setIncludeFontPadding(false);
            text.setTextColor(color);
            text.setTextSize(size);
            return text;
        }
    }

    private static final class Cover extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Matrix matrix = new Matrix();
        private final RectF rect = new RectF();
        private Bitmap bitmap;
        private BitmapShader shader;

        Cover(Context context) { super(context); }

        void setCover(Bitmap cover) {
            if (cover == bitmap) return;
            bitmap = cover;
            shader = cover == null ? null : new BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float side = Math.min(w, h);
            rect.set(0, 0, w, h);
            if (shader != null) {
                float scale = Math.max(w / bitmap.getWidth(), h / bitmap.getHeight());
                matrix.setScale(scale, scale);
                matrix.postTranslate((w - bitmap.getWidth() * scale) / 2f, (h - bitmap.getHeight() * scale) / 2f);
                shader.setLocalMatrix(matrix);
                paint.setShader(shader);
            } else {
                paint.setColor(SECONDARY_KEY);
            }
            canvas.drawRoundRect(rect, side * 0.16f, side * 0.16f, paint);
            paint.setShader(null);
            if (bitmap != null) return;

            // A small record marks the expanded media control when the PC has no cover art.
            paint.setColor(0xFF514664);
            canvas.drawCircle(w / 2f, h / 2f, side * 0.31f, paint);
            paint.setColor(0xFF26212C);
            canvas.drawCircle(w / 2f, h / 2f, side * 0.23f, paint);
            paint.setColor(Tile.ACCENT);
            canvas.drawCircle(w / 2f, h / 2f, side * 0.105f, paint);
            paint.setColor(INK);
            canvas.drawCircle(w / 2f, h / 2f, side * 0.038f, paint);
        }
    }
}

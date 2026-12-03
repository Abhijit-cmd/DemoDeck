package com.dockbuddy.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;

/** The dashboard player with album art, transport, position, and PC volume. */
final class NeonPlayerView extends ViewGroup {
    interface Listener {
        void onTransport(int command);
        void onSeek(int seconds);
        void onVolume(int level);
        void onOpenPlayer();
    }

    private static final int INK = 0xFF091711;
    private static final int CREAM = AlbumPalette.CREAM;
    private static final int LIME = AlbumPalette.LIME;
    private static final int RAIL = 0xFF40533E;
    private static final int EDGE = 0xFF344737;
    private static final String NO_TIME = "\u2014:\u2014";
    private static final String[] TRANSPORT_LABELS = {"Previous track", "Play", "Next track"};
    private static final String[] TRANSPORT_ICONS = {"prev", "play", "next"};

    private final Sleeve sleeve;
    private final LinearLayout timeline, keys, volumeRow;
    private final ConsoleSlider position, volume;
    private final TextView elapsed, duration, volumeValue;
    private final ImageView speaker;
    private final TransportKey[] transport = new TransportKey[3];
    private MediaWidget.State state = new MediaWidget.State(false, null), dragTrack;
    private boolean changingVolume, muted;
    private final Rect sleeveBounds = new Rect();
    private final Rect timelineBounds = new Rect();
    private final Rect transportBounds = new Rect();
    private final Rect volumeBounds = new Rect();
    private int accent = LIME, rail = RAIL, edge = EDGE;

    NeonPlayerView(Context context, Listener listener) {
        super(context);
        sleeve = new Sleeve(context);
        sleeve.setFocusable(true);
        sleeve.setOnClickListener(v -> listener.onOpenPlayer());
        addView(sleeve);

        timeline = row(context);
        elapsed = label(context, CREAM, 12);
        duration = label(context, CREAM, 12);
        duration.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        position = new ConsoleSlider(context, "Playback position", true);
        position.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { dragTrack = state; }

            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (!fromUser) return;
                setText(elapsed, clock(value));
                if (dragTrack == null && state.canSeek) listener.onSeek(value);
            }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                if (dragTrack != null && state.canSeek && dragTrack.isSameTrack(state)) {
                    listener.onSeek(bar.getProgress());
                }
                dragTrack = null;
            }
        });
        timeline.addView(elapsed, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        timeline.addView(position, weighted());
        timeline.addView(duration, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addView(timeline);

        keys = row(context);
        for (int i = 0; i < transport.length; i++) {
            final int command = i;
            TransportKey key = new TransportKey(context, TRANSPORT_LABELS[i], TRANSPORT_ICONS[i], i == MediaWidget.PLAY_PAUSE);
            key.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                listener.onTransport(command);
            });
            transport[i] = key;
            keys.addView(key, weighted());
        }
        addView(keys);

        volumeRow = row(context);
        speaker = new ImageView(context);
        speaker.setScaleType(ImageView.ScaleType.FIT_CENTER);
        setSpeakerIcon();
        volume = new ConsoleSlider(context, "PC volume", false);
        volume.setMax(100);
        volumeValue = label(context, CREAM, 12);
        volumeValue.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { changingVolume = true; }

            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (!fromUser) return;
                setText(volumeValue, value + "%");
                if (!changingVolume && state.connected) listener.onVolume(value);
            }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                changingVolume = false;
                if (state.connected) listener.onVolume(bar.getProgress());
            }
        });
        volumeRow.addView(speaker, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
        volumeRow.addView(volume, weighted());
        volumeRow.addView(volumeValue, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
        addView(volumeRow);
        render(state, null, false);
        updateVolume(0, false);
    }

    void setPalette(int accent, int rail, int edge) {
        if (this.accent == accent && this.rail == rail && this.edge == edge) return;
        this.accent = accent;
        this.rail = rail;
        this.edge = edge;
        position.setPalette(accent, rail);
        volume.setPalette(accent, rail);
        sleeve.setPalette(accent, edge);
        for (TransportKey key : transport) key.setPalette(accent, rail, edge);
    }

    void render(MediaWidget.State state, Bitmap cover, boolean playing) {
        this.state = state;
        sleeve.render(state, cover, playing);
        transport[MediaWidget.PLAY_PAUSE].setGlyph(playing ? "pause" : "play", playing ? "Pause" : "Play");
        for (int i = 0; i < transport.length; i++) transport[i].setEnabled(state.canRun(i));
        position.setEnabled(state.canSeek);
        position.setHasTimeline(state.duration > 0);
        volume.setEnabled(state.connected);
        if (dragTrack == null) {
            position.setMax(Math.max(1, state.duration));
            position.setProgress(state.position);
            setText(elapsed, state.duration > 0 ? clock(state.position) : NO_TIME);
        }
        setText(duration, state.duration > 0 ? clock(state.duration) : NO_TIME);
    }

    void updateVolume(int level, boolean muted) {
        if (this.muted != muted) {
            this.muted = muted;
            setSpeakerIcon();
        }
        if (!changingVolume) {
            volume.setProgress(Math.max(0, Math.min(100, level)));
            setText(volumeValue, volume.getProgress() + "%");
        }
    }

    private void setSpeakerIcon() {
        IconDrawable icon = new IconDrawable(muted ? "mute" : "volume_up", "");
        icon.setColorFilter(CREAM, PorterDuff.Mode.SRC_IN);
        speaker.setImageDrawable(icon);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        final int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(width, height);
        sleeveBounds.set(Math.round(width * 0.059f), 0, width, Math.round(height * 0.472f));
        timelineBounds.set(0, sleeveBounds.bottom, width, Math.round(height * 0.663f));
        transportBounds.set(Math.round(width * 0.20f), Math.round(height * 0.686f),
                Math.round(width * 0.80f), Math.round(height * 0.893f));
        volumeBounds.set(Math.round(width * 0.04f), Math.round(height * 0.898f), Math.round(width * 0.866f), height);

        float scale = Math.min(width / 907f, height / 595f);
        float density = getResources().getDisplayMetrics().density;
        resizeText(elapsed, Math.max(10f, 27f * scale / density));
        resizeText(duration, Math.max(10f, 27f * scale / density));
        resizeText(volumeValue, Math.max(10f, 27f * scale / density));
        int timelineInset = Math.round(width * 0.019f);
        position.setRailInsets(timelineInset, timelineInset);
        volume.setRailInsets(Math.round(width * 0.019f), Math.round(width * 0.016f));

        int iconSize = Math.min(volumeBounds.height(), Math.round(width * 0.055f));
        speaker.getLayoutParams().width = iconSize;
        volumeValue.getLayoutParams().width = Math.max(Math.round(width * 0.064f),
                Math.round(volumeValue.getPaint().measureText("100%")) + 1);

        measure(sleeve, sleeveBounds);
        measure(timeline, timelineBounds);
        measure(keys, transportBounds);
        measure(volumeRow, volumeBounds);
    }

    private static void measure(View view, Rect bounds) {
        view.measure(MeasureSpec.makeMeasureSpec(bounds.width(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(bounds.height(), MeasureSpec.EXACTLY));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        place(sleeve, sleeveBounds);
        place(timeline, timelineBounds);
        place(keys, transportBounds);
        place(volumeRow, volumeBounds);
    }

    private static void place(View view, Rect bounds) {
        view.layout(bounds.left, bounds.top, bounds.right, bounds.bottom);
    }

    private static LinearLayout row(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private static LinearLayout.LayoutParams weighted() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
    }

    private static TextView label(Context context, int color, int size) {
        TextView view = Ui.text(context, "", size);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setIncludeFontPadding(false);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setTypeface(Tile.font(context));
        view.setTextColor(color);
        return view;
    }

    private static void setText(TextView target, String value) {
        if (!value.contentEquals(target.getText())) target.setText(value);
    }

    private static void resizeText(TextView label, float size) {
        float pixels = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, label.getResources().getDisplayMetrics());
        if (Math.abs(label.getTextSize() - pixels) >= 1f) label.setTextSize(size);
    }

    private static String clock(int seconds) {
        return seconds >= 3600
                ? String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds % 3600 / 60, seconds % 60)
                : String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    /** Native seek controls with different visuals for playback and PC volume. */
    private static final class ConsoleSlider extends SeekBar {
        // The PC sends playback position, so the waveform is a fixed visual for the seek track.
        private static final int[] WAVE_HEIGHTS = {
                5, 8, 13, 18, 28, 40, 32, 26, 20, 23, 27, 33, 39, 45, 28, 22, 24,
                29, 42, 60, 55, 74, 76, 59, 45, 38, 27, 22, 17, 28, 39, 55, 68, 88, 100,
                87, 72, 85, 62, 48, 36, 27, 23, 22, 20, 30, 35, 51, 58, 49, 38, 30, 26,
                34, 49, 62, 78, 81, 94, 77, 63, 44, 40, 34, 28, 24, 20, 22, 29, 46, 61,
                42, 30, 26, 33, 42, 36, 30, 22, 17, 8
        };
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rail = new RectF();
        private final boolean waveform;
        private int trackColor = RAIL, accent = LIME;
        private boolean hasTimeline;
        private Shader waveTint;

        ConsoleSlider(Context context, String description, boolean waveform) {
            super(context);
            this.waveform = waveform;
            setThumb(null);
            setThumbOffset(0);
            setBackgroundDrawable(null);
            setContentDescription(description);
            setFocusable(true);
            paint.setStrokeCap(Paint.Cap.ROUND);
            if (Build.VERSION.SDK_INT >= 17) setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        }

        void setRailInsets(int left, int right) {
            if (getPaddingLeft() != left || getPaddingRight() != right) setPadding(left, 0, right, 0);
        }

        void setPalette(int accent, int rail) {
            this.accent = accent;
            trackColor = rail;
            updateWaveTint(getHeight());
            invalidate();
        }

        void setHasTimeline(boolean hasTimeline) {
            if (this.hasTimeline == hasTimeline) return;
            this.hasTimeline = hasTimeline;
            invalidate();
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            updateWaveTint(h);
        }

        private void updateWaveTint(int height) {
            if (!waveform || height == 0) return;
            int light = Tile.mix(Tile.mix(trackColor, 0xFF88A273, 0.78f), CREAM, 0.14f);
            int dark = Tile.mix(trackColor, INK, 0.12f);
            waveTint = new LinearGradient(0, 0, 0, height, light, dark, Shader.TileMode.CLAMP);
        }

        @Override protected synchronized void onDraw(Canvas canvas) {
            float start = getPaddingLeft(), end = getWidth() - getPaddingRight();
            if (end <= start) return;
            float progress = getProgress() / Math.max(1f, getMax());
            if (waveform) drawWaveform(canvas, start, end, progress);
            else drawVolume(canvas, start, end, progress);
        }

        private void drawWaveform(Canvas canvas, float start, float end, float progress) {
            float density = getResources().getDisplayMetrics().density;
            int bars = Math.max(1, Math.min(WAVE_HEIGHTS.length, (int) ((end - start) / (density * 2.6f))));
            float step = (end - start) / bars;
            float y = getHeight() * 0.5f;
            float maxBar = y * 0.99f - step * 0.28f;
            if (maxBar <= 0) return;

            paint.setStrokeWidth(step * 0.57f);
            paint.setShader(waveTint);
            paint.setColor(hasTimeline ? Color.WHITE : 0xAAFFFFFF);
            for (int i = 0; i < bars; i++) {
                float at = (i + 0.5f) / bars;
                float half = maxBar * waveHeight(at);
                float x = start + (end - start) * at;
                canvas.drawLine(x, y - half, x, y + half, paint);
            }
            paint.setShader(null);

            if (hasTimeline) {
                float cursor = start + (end - start) * progress;
                paint.setColor(isEnabled() ? accent : Tile.mix(trackColor, accent, 0.64f));
                for (int i = 0; i < bars; i++) {
                    float at = (i + 0.5f) / bars;
                    if (at >= progress) break;
                    float half = maxBar * waveHeight(at);
                    float x = start + (end - start) * at;
                    canvas.drawLine(x, y - half, x, y + half, paint);
                }
                float marker = maxBar * Math.max(0.37f, waveHeight(progress));
                paint.setColor(CREAM);
                paint.setStrokeWidth(step * (hasFocus() || isPressed() ? 0.76f : 0.57f));
                canvas.drawLine(cursor, y - marker, cursor, y + marker, paint);
            }
        }

        private static float waveHeight(float progress) {
            return WAVE_HEIGHTS[Math.round(progress * (WAVE_HEIGHTS.length - 1))] / 100f;
        }

        private void drawVolume(Canvas canvas, float start, float end, float progress) {
            float y = getHeight() * 0.5f;
            float r = Math.max(1f, getHeight() * 0.064f);
            float cursor = start + (end - start) * progress;
            rail.set(start, y - r, end, y + r);
            paint.setColor(trackColor);
            canvas.drawRoundRect(rail, r, r, paint);
            paint.setColor(isEnabled() ? accent : Tile.mix(trackColor, accent, 0.64f));
            if (cursor > start) {
                rail.right = cursor;
                canvas.drawRoundRect(rail, r, r, paint);
            }
            if (isEnabled()) {
                if (hasFocus() || isPressed()) paint.setColor(CREAM);
                canvas.drawCircle(cursor, y, Math.max(r, getHeight() * 0.184f), paint);
            }
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }
    }

    private static final class TransportKey extends View {
        private final boolean primary;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private String glyph;
        private IconDrawable icon;
        private int accent = LIME, rail = RAIL, edge = EDGE;

        TransportKey(Context context, String description, String glyph, boolean primary) {
            super(context);
            this.primary = primary;
            setGlyph(glyph, description);
            setFocusable(true);
        }

        void setGlyph(String glyph, String description) {
            if (glyph.equals(this.glyph)) return;
            this.glyph = glyph;
            icon = new IconDrawable(glyph, "");
            icon.setColorFilter(primary ? accent : CREAM, PorterDuff.Mode.SRC_IN);
            setContentDescription(description);
            invalidate();
        }

        void setPalette(int accent, int rail, int edge) {
            this.accent = accent;
            this.rail = rail;
            this.edge = edge;
            icon.setColorFilter(primary ? accent : CREAM, PorterDuff.Mode.SRC_IN);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float x = getWidth() * 0.5f, y = getHeight() * 0.5f;
            float radius = Math.min(x, y) * (primary ? 0.88f : 0.74f);
            boolean emphasized = isPressed() || isFocused();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(translucent(Tile.mix(INK, rail, emphasized ? 0.72f : 0.25f), emphasized ? 220 : 86));
            canvas.drawCircle(x, y, radius, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, radius * (primary || emphasized ? 0.058f : 0.040f)));
            paint.setColor(emphasized ? CREAM : primary ? accent : Tile.mix(edge, CREAM, 0.16f));
            canvas.drawCircle(x, y, radius, paint);
            float glyphRadius = radius * 0.52f;
            icon.setBounds(Math.round(x - glyphRadius), Math.round(y - glyphRadius),
                    Math.round(x + glyphRadius), Math.round(y + glyphRadius));
            icon.draw(canvas);
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            setAlpha(isEnabled() ? 1f : 0.55f);
            invalidate();
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName("android.widget.Button");
        }
    }

    /** Square cover art with a separate readable metadata column. */
    private static final class Sleeve extends ViewGroup {
        private final TextView eyebrow, title, artist;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Rect coverBounds = new Rect();
        private final RectF coverShape = new RectF();
        private final Matrix matrix = new Matrix();
        private Bitmap cover;
        private BitmapShader artwork;
        private Shader placeholderTint, coverOutline;
        private int accent = LIME, edge = EDGE;
        private int coverSize, coverTop, textLeft, textTop, textGap;
        private int titleLines = 2;

        Sleeve(Context context) {
            super(context);
            setWillNotDraw(false);

            eyebrow = label(context, LIME, 12);
            eyebrow.setText("Now playing");
            eyebrow.setTypeface(Tile.font(context), Typeface.BOLD_ITALIC);
            addView(eyebrow);

            title = label(context, CREAM, 30);
            title.setTypeface(Tile.font(context), Typeface.BOLD);
            title.setSingleLine(false);
            title.setMaxLines(2);
            addView(title);
            artist = label(context, CREAM, 16);
            addView(artist);
            if (Build.VERSION.SDK_INT >= 16) {
                eyebrow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                title.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                artist.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            }
        }

        void render(MediaWidget.State state, Bitmap cover, boolean playing) {
            setText(title, state.displayTitle());
            String detail = state.artist.isEmpty() ? state.detail(playing) : state.artist;
            if (!playing && state.status.equals("paused") && !state.artist.isEmpty()) detail += " · Paused";
            setText(artist, detail);
            String description = "Open Now Playing. " + state.displayTitle();
            String accessibleDetail = state.detail(playing);
            if (!accessibleDetail.isEmpty()) description += ". " + accessibleDetail;
            if (!description.contentEquals(getContentDescription() == null ? "" : getContentDescription())) {
                setContentDescription(description);
            }
            if (cover == this.cover) return;
            this.cover = cover;
            artwork = cover == null ? null : new BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            updateCrop();
            invalidate();
        }

        void setPalette(int accent, int edge) {
            this.accent = accent;
            this.edge = edge;
            eyebrow.setTextColor(accent);
            updateCoverTints();
            invalidate();
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            final int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
            setMeasuredDimension(width, height);
            coverSize = Math.min(Math.round(height * 0.95f), Math.round(width * 0.319f));
            coverTop = Math.round((height - coverSize) * 0.67f);
            textLeft = Math.min(width, coverSize + Math.round(coverSize * 0.157f));
            textTop = coverTop + Math.round(coverSize * 0.09f);
            textGap = Math.max(2, Math.round(coverSize * 0.043f));

            int textWidth = Math.max(0, width - textLeft);
            int heightAvailable = Math.max(0, height - textTop);
            float density = getResources().getDisplayMetrics().density;
            float scale = Math.min(width / 853f, height / 281f) / density;
            resizeText(title, Math.max(15f, 64 * scale));
            resizeText(artist, Math.max(11f, 34 * scale));
            resizeText(eyebrow, Math.max(10f, 26 * scale));

            // Prioritize the live title when the controls and cover share very little vertical space.
            boolean showEyebrow = heightAvailable >= eyebrow.getLineHeight() + title.getLineHeight()
                    + artist.getLineHeight() + 2 * textGap;
            setLabelVisible(eyebrow, showEyebrow);
            if (showEyebrow) {
                measureLabel(eyebrow, textWidth, heightAvailable);
                heightAvailable -= eyebrow.getMeasuredHeight() + textGap;
            }
            boolean showArtist = heightAvailable >= title.getLineHeight() + artist.getLineHeight() + textGap;
            setLabelVisible(artist, showArtist);
            if (showArtist) {
                measureLabel(artist, textWidth, artist.getLineHeight());
                heightAvailable -= artist.getMeasuredHeight() + textGap;
            }
            int lines = heightAvailable >= 2 * title.getLineHeight() ? 2 : 1;
            if (titleLines != lines) {
                titleLines = lines;
                title.setMaxLines(lines);
            }
            measureLabel(title, textWidth, Math.max(0, heightAvailable));
        }

        private static void setLabelVisible(TextView label, boolean visible) {
            int visibility = visible ? VISIBLE : GONE;
            if (label.getVisibility() != visibility) label.setVisibility(visibility);
        }

        private static void measureLabel(TextView label, int width, int height) {
            label.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST));
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            if (coverBounds.right != coverSize || coverBounds.top != coverTop) {
                coverBounds.set(0, coverTop, coverSize, coverTop + coverSize);
                coverShape.set(coverBounds);
                updateCoverTints();
                updateCrop();
            }
            int y = textTop;
            if (eyebrow.getVisibility() == VISIBLE) y = layOutLabel(eyebrow, y) + textGap;
            y = layOutLabel(title, y) + textGap;
            if (artist.getVisibility() == VISIBLE) layOutLabel(artist, y);
        }

        private int layOutLabel(TextView view, int top) {
            int bottom = top + view.getMeasuredHeight();
            view.layout(textLeft, top, getWidth(), bottom);
            return bottom;
        }

        private void updateCoverTints() {
            if (coverBounds.isEmpty()) return;
            placeholderTint = new LinearGradient(0, coverBounds.top, coverBounds.right, coverBounds.bottom,
                    Tile.mix(edge, 0xFF786041, 0.37f), INK, Shader.TileMode.CLAMP);
            coverOutline = new LinearGradient(0, coverBounds.top, coverBounds.right, coverBounds.bottom,
                    translucent(CREAM, 162), translucent(0xFFAD8248, 122), Shader.TileMode.CLAMP);
        }

        private void updateCrop() {
            if (artwork == null || coverBounds.isEmpty()) return;
            float scale = Math.max(coverBounds.width() / (float) cover.getWidth(), coverBounds.height() / (float) cover.getHeight());
            matrix.setScale(scale, scale);
            matrix.postTranslate(coverShape.centerX() - cover.getWidth() * scale * 0.5f,
                    coverShape.centerY() - cover.getHeight() * scale * 0.5f);
            artwork.setLocalMatrix(matrix);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (coverBounds.isEmpty()) return;
            float radius = coverSize * 0.089f;
            paint.setColor(Color.WHITE);
            paint.setShader(artwork == null ? placeholderTint : artwork);
            canvas.drawRoundRect(coverShape, radius, radius, paint);
            paint.setShader(null);
            if (artwork == null) drawRecord(canvas);
            paint.setStyle(Paint.Style.STROKE);
            boolean emphasized = isFocused() || isPressed();
            paint.setStrokeWidth(Math.max(1f, coverSize * (emphasized ? 0.010f : 0.004f)));
            paint.setColor(emphasized ? accent : Color.WHITE);
            if (!emphasized) paint.setShader(coverOutline);
            canvas.drawRoundRect(coverShape, radius, radius, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
        }

        private void drawRecord(Canvas canvas) {
            float x = coverShape.centerX(), y = coverShape.centerY();
            paint.setColor(Tile.mix(INK, edge, 0.42f));
            canvas.drawCircle(x, y, coverSize * 0.31f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, coverSize * 0.005f));
            paint.setColor(translucent(CREAM, 46));
            canvas.drawCircle(x, y, coverSize * 0.31f, paint);
            canvas.drawCircle(x, y, coverSize * 0.25f, paint);
            canvas.drawCircle(x, y, coverSize * 0.19f, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Tile.mix(edge, 0xFFC6975C, 0.65f));
            canvas.drawCircle(x, y, coverSize * 0.11f, paint);
            paint.setColor(INK);
            canvas.drawCircle(x, y, coverSize * 0.024f, paint);
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName("android.widget.Button");
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }
    }

    private static int translucent(int color, int alpha) { return (alpha << 24) | (color & 0x00FFFFFF); }
}

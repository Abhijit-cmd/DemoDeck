package com.dockbuddy.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Collections;
import java.util.Map;

/** The landscape Album layout. The cover adds a tint to its dark green backdrop. */
final class NeonDashboard extends FrameLayout {
    private static final int CREAM = AlbumPalette.CREAM;
    private static final int LIME = AlbumPalette.LIME;
    private static final int MUTED = 0xFFBDC2AF;
    private static final float TRAIL_HEIGHT = 0.838f;

    private final NeonKeysView keys;
    private final NeonPlayerView player;
    private final RoamingCatView roamingCat;
    private final LinearLayout header;
    private final TextView brand, connection, page;
    private final HeaderIcon mark, chevron, menu;
    private final LinearLayout pagePicker;
    private final View headerDivider;
    private final FrameLayout petStage, commands;
    private final LinearLayout offlinePanel;
    private final TextView offlineText, wake;
    private final StatStrip stats;
    private final Paint backdropPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path trail = new Path();
    private final Rect headerBounds = new Rect(), playerBounds = new Rect(), commandBounds = new Rect();
    private final Rect petBounds = new Rect(), statsBounds = new Rect();
    private final RectF catLane = new RectF();
    private AlbumPalette palette = AlbumPalette.DEFAULT;
    private Bitmap themedCover;
    private Shader base, greenLight, coverLight, coverHaze, trailHalo, trailLight;
    private boolean roaming, danceMode, deckActive, offline, connected;
    private String deckError = "";
    private int currentPage = -1, connectionDotSize, headerSizingWidth;
    private float scale, headerSizingScale = -1;

    NeonDashboard(Context context, NeonPlayerView player, NeonKeysView.Listener actions, Runnable selectPage,
                  Runnable showMenu, Runnable showMonitor, Runnable wakePc) {
        super(context);
        this.player = player;
        setWillNotDraw(false);

        header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        addView(header);
        mark = new HeaderIcon(context, HeaderIcon.MARK);
        header.addView(mark, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT));
        brand = label(getResources().getString(R.string.app_name), 23, CREAM, Typeface.BOLD);
        header.addView(brand, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
        connection = label("Connecting\u2026", 13, CREAM, Typeface.BOLD);
        header.addView(connection, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        headerDivider = new View(context);
        headerDivider.setBackgroundColor(0xBFCBC5A2);
        header.addView(headerDivider, new LinearLayout.LayoutParams(0, 0));

        pagePicker = new LinearLayout(context);
        pagePicker.setGravity(Gravity.CENTER_VERTICAL);
        pagePicker.setFocusable(true);
        pagePicker.setBackgroundDrawable(pressedBackground(Color.TRANSPARENT));
        pagePicker.setOnClickListener(v -> selectPage.run());
        header.addView(pagePicker, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        page = label("Main", 14, CREAM, Typeface.BOLD);
        pagePicker.addView(page, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        chevron = new HeaderIcon(context, HeaderIcon.CHEVRON);
        pagePicker.addView(chevron, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT));

        menu = new HeaderIcon(context, HeaderIcon.MENU);
        menu.setContentDescription("Menu");
        menu.setFocusable(true);
        menu.setBackgroundDrawable(pressedBackground(Color.TRANSPARENT));
        menu.setOnClickListener(v -> showMenu.run());
        header.addView(menu, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT));

        addView(player);
        commands = new FrameLayout(context);
        addView(commands);
        keys = new NeonKeysView(context, actions);
        commands.addView(keys, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        offlinePanel = Ui.column(context);
        offlinePanel.setGravity(Gravity.CENTER);
        offlineText = label("PC is offline", 17, CREAM, Typeface.BOLD);
        offlineText.setSingleLine(false);
        offlineText.setGravity(Gravity.CENTER);
        offlinePanel.addView(offlineText, Ui.matchWrap());
        wake = label("Wake PC", 14, palette.backdrop, Typeface.BOLD);
        wake.setGravity(Gravity.CENTER);
        wake.setMinWidth(dp(112));
        wake.setBackgroundDrawable(pressedBackground(LIME));
        wake.setFocusable(true);
        wake.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            wakePc.run();
        });
        LinearLayout.LayoutParams wakeParams = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(48));
        wakeParams.topMargin = dp(12);
        offlinePanel.addView(wake, wakeParams);
        offlinePanel.setVisibility(GONE);
        commands.addView(offlinePanel, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        petStage = new FrameLayout(context);
        addView(petStage);
        stats = new StatStrip(context);
        stats.setFocusable(true);
        stats.setOnClickListener(v -> showMonitor.run());
        addView(stats);
        roamingCat = new RoamingCatView(context);
        roamingCat.setVisibility(GONE);
        addView(roamingCat);
        updatePalette();
    }

    void setPetActions(Runnable showPet, Runnable quickPet) {
        roamingCat.setOnClickListener(v -> showPet.run());
        roamingCat.setOnLongClickListener(v -> {
            quickPet.run();
            return true;
        });
    }

    void reactToPet(PetCareDialog.Care action) { roamingCat.react(action); }

    void setPet(View pet) {
        if (pet.getParent() == petStage) return;
        if (pet.getParent() instanceof ViewGroup) ((ViewGroup) pet.getParent()).removeView(pet);
        petStage.addView(pet, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    void setPetMovement(Prefs.PetMovement movement) {
        boolean enabled = movement != Prefs.PetMovement.DOCK;
        roaming = enabled;
        boolean dancing = movement == Prefs.PetMovement.DANCE;
        if (dancing != danceMode) {
            danceMode = dancing;
            updateCatLane();
        }
        roamingCat.setDancing(danceMode);
        roamingCat.setVisibility(enabled ? VISIBLE : GONE);
        petStage.setVisibility(enabled ? GONE : VISIBLE);
        if (!enabled && petStage.getChildCount() != 0) petStage.getChildAt(0).setVisibility(VISIBLE);
        roamingCat.setActive(enabled && deckActive);
    }

    void setDeckActive(boolean active) {
        deckActive = active;
        roamingCat.setActive(active && roaming);
    }

    void setPlaying(boolean playing) { roamingCat.setPlaying(playing); }

    void setBeatTiming(long nextBeatUptimeMs, int periodMs) { roamingCat.setBeatTiming(nextBeatUptimeMs, periodMs); }

    void setCover(Bitmap cover) {
        if (themedCover == cover) return;
        themedCover = cover;
        palette = AlbumPalette.from(cover);
        updatePalette();
    }

    private void updatePalette() {
        offlinePanel.setBackgroundDrawable(round(palette.bottom, dp(16)));
        keys.setPalette(palette);
        player.setPalette(LIME, palette.rail, palette.edge);
        updateBackdrop();
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        setMeasuredDimension(width, height);
        scale = Math.min(height / 856f, width / 1530f);
        int headerHeight = Math.min(height, Math.max(dp(40), Math.round(height * 0.09f)));
        headerBounds.set(Math.round(width * 0.033f), 0, Math.round(width * 0.990f), headerHeight);
        int bodyTop = Math.max(headerHeight, Math.round(height * 0.11f));
        playerBounds.set(Math.round(width * 0.021f), bodyTop, Math.round(width * 0.516f), Math.round(height * 0.805f));
        commandBounds.set(Math.round(width * 0.538f), bodyTop, Math.round(width * 0.985f), Math.round(height * 0.81f));
        statsBounds.set(Math.round(width * 0.0375f), Math.round(height * 0.870f),
                Math.round(width * 0.970f), Math.round(height * 0.962f));

        int petSize = Math.min(dp(76), Math.round(height * 0.14f));
        int dock = Math.round(width * 0.537f), floor = Math.round(height * TRAIL_HEIGHT);
        petBounds.set(dock - petSize / 2, floor - petSize, dock - petSize / 2 + petSize, floor);

        sizeHeader();
        measureExact(header, headerBounds.width(), headerBounds.height());
        measureExact(player, playerBounds.width(), playerBounds.height());
        measureExact(commands, commandBounds.width(), commandBounds.height());
        measureExact(petStage, petBounds.width(), petBounds.height());
        measureExact(stats, statsBounds.width(), statsBounds.height());
        measureExact(roamingCat, width, height);
    }

    private void sizeHeader() {
        int width = headerBounds.width();
        if (width == headerSizingWidth && scale == headerSizingScale) return;
        headerSizingWidth = width;
        headerSizingScale = scale;
        setHeaderText(brand, 46, 18);
        setHeaderText(connection, 28, 12);
        setHeaderText(page, 30, 12);
        connection.setMaxWidth(Math.round(width * 0.24f));
        page.setMaxWidth(Math.round(width * 0.27f));
        resize(mark, Math.round(76 * scale), LayoutParams.MATCH_PARENT, 0);
        resize(headerDivider, Math.max(1, Math.round(1.5f * scale)), Math.round(30 * scale), Math.round(28 * scale));
        resize(chevron, Math.round(48 * scale), LayoutParams.MATCH_PARENT, 0);
        resize(menu, Math.max(dp(42), Math.round(54 * scale)), LayoutParams.MATCH_PARENT, Math.round(17 * scale));
        ((LinearLayout.LayoutParams) menu.getLayoutParams()).rightMargin = 0;
        connection.setCompoundDrawablePadding(Math.max(dp(5), Math.round(13 * scale)));
        int dot = Math.max(dp(6), Math.round(17 * scale));
        if (dot != connectionDotSize) {
            connectionDotSize = dot;
            updateConnectionDot();
        }
    }

    private void setHeaderText(TextView view, int referencePx, int minSp) {
        float density = getResources().getDisplayMetrics().density;
        float scaledDensity = getResources().getDisplayMetrics().scaledDensity;
        float textSize = Math.max(minSp * density, referencePx * scale) * scaledDensity / density;
        if (Math.abs(view.getTextSize() - textSize) > 0.01f) view.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize);
    }

    private static void resize(View view, int width, int height, int margin) {
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) view.getLayoutParams();
        lp.width = width;
        lp.height = height;
        lp.leftMargin = lp.rightMargin = margin;
    }

    private static void measureExact(View view, int width, int height) {
        view.measure(MeasureSpec.makeMeasureSpec(Math.max(0, width), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.max(0, height), MeasureSpec.EXACTLY));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        place(header, headerBounds);
        place(player, playerBounds);
        place(commands, commandBounds);
        place(petStage, petBounds);
        place(stats, statsBounds);
        roamingCat.layout(0, 0, right - left, bottom - top);
        updateCatLane();
    }

    private void updateCatLane() {
        float width = getWidth(), ground = getHeight() * TRAIL_HEIGHT;
        catLane.set(width * (danceMode ? 0.470f : 0.477f), ground,
                width * (danceMode ? 0.625f : 0.602f), ground + 1f);
        roamingCat.setAnchors(catLane, Collections.emptyList());
    }

    private static void place(View view, Rect bounds) {
        view.layout(bounds.left, bounds.top, bounds.right, Math.max(bounds.top, bounds.bottom));
    }

    void setConnection(String name, boolean connected, boolean offline) {
        connection.setText(connected ? name : offline ? "PC offline" : "Connecting\u2026");
        connection.setContentDescription(connected ? "Connected to " + name : connection.getText());
        if (this.connected != connected) {
            this.connected = connected;
            updateConnectionDot();
        }
    }

    private void updateConnectionDot() {
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(connected ? LIME : MUTED);
        dot.setBounds(0, 0, connectionDotSize, connectionDotSize);
        connection.setCompoundDrawables(dot, null, null, null);
    }

    void showPage(Deck deck, int index, Map<String, Boolean> toggles) {
        String name = deck.pages.get(index).name;
        page.setText(name + " " + (index + 1) + "/" + deck.pages.size());
        pagePicker.setContentDescription(name + ". Page " + (index + 1) + " of " + deck.pages.size() + ". Choose page");
        if (index != currentPage) keys.resetGroup();
        currentPage = index;
        keys.bind(deck.pages.get(index).buttons, toggles);
    }

    void showOffline(boolean value, boolean wakeSent) {
        offline = value;
        offlineText.setText(value ? wakeSent ? "Wake signal sent" : "PC is offline" : deckError);
        updateStatusPanel();
    }

    void showDeckError(String error) {
        deckError = error;
        if (!offline) offlineText.setText(error);
        updateStatusPanel();
    }

    private void updateStatusPanel() {
        boolean show = offline || !deckError.isEmpty();
        keys.setVisibility(show ? GONE : VISIBLE);
        offlinePanel.setVisibility(show ? VISIBLE : GONE);
        wake.setVisibility(offline ? VISIBLE : GONE);
    }

    void setBusy(View v, boolean busy) { keys.setBusy(v, busy); }

    void showStats(JSONObject data) { stats.read(data); }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        updateBackdrop();
    }

    private void updateBackdrop() {
        float width = getWidth(), height = getHeight();
        if (width <= 0 || height <= 0) return;
        base = new LinearGradient(0, 0, width, height, new int[]{0xFF141B11, palette.backdrop, 0xFF0B1913},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
        greenLight = glow(width * 0.43f, height * 0.55f, width * 0.75f, height * 0.95f, palette.glow, 0x92);
        coverHaze = glow(0, height * 0.51f, width * 0.31f, height * 0.71f, palette.secondGlow, 0x54);
        coverLight = glow(-width * 0.015f, height * 0.535f, width * 0.165f, height * 0.29f, palette.secondGlow, 0xD2);
        float floor = height * TRAIL_HEIGHT;
        trailHalo = glow(width * 0.50f, floor, width * 0.21f, height * 0.037f, 0xFFFFB749, 0x60);
        trailLight = new LinearGradient(width * 0.26f, floor, width * 0.74f, floor,
                new int[]{0x00B97934, 0x38935D25, 0xFAFFD579, 0x769C6D2E, 0x00B97934},
                new float[]{0f, 0.29f, 0.51f, 0.69f, 1f}, Shader.TileMode.CLAMP);
        trail.reset();
        trail.moveTo(width * 0.26f, floor + height * 0.005f);
        trail.cubicTo(width * 0.37f, floor - height * 0.011f, width * 0.44f, floor - height * 0.011f,
                width * 0.49f, floor);
        trail.cubicTo(width * 0.55f, floor + height * 0.017f, width * 0.60f, floor - height * 0.027f,
                width * 0.74f, floor - height * 0.011f);
        invalidate();
    }

    private static Shader glow(float x, float y, float width, float height, int color, int alpha) {
        int rgb = color & 0x00FFFFFF;
        RadialGradient shader = new RadialGradient(0, 0, 1,
                new int[]{rgb | (alpha << 24), rgb | (Math.round(alpha * 0.37f) << 24), rgb},
                new float[]{0f, 0.43f, 1f}, Shader.TileMode.CLAMP);
        Matrix matrix = new Matrix();
        matrix.setScale(width, height);
        matrix.postTranslate(x, y);
        shader.setLocalMatrix(matrix);
        return shader;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (base == null) return;
        drawLayer(canvas, base);
        drawLayer(canvas, greenLight);
        drawLayer(canvas, coverHaze);
        drawLayer(canvas, coverLight);
        drawLayer(canvas, trailHalo);
        backdropPaint.setShader(trailLight);
        backdropPaint.setStyle(Paint.Style.STROKE);
        backdropPaint.setStrokeWidth(Math.max(1f, scale * 4f));
        backdropPaint.setAlpha(60);
        canvas.drawPath(trail, backdropPaint);
        backdropPaint.setStrokeWidth(Math.max(0.65f, scale * 1.25f));
        backdropPaint.setAlpha(255);
        canvas.drawPath(trail, backdropPaint);
        backdropPaint.setStyle(Paint.Style.FILL);
        backdropPaint.setShader(null);
    }

    private void drawLayer(Canvas canvas, Shader shader) {
        backdropPaint.setShader(shader);
        canvas.drawPaint(backdropPaint);
    }

    private int dp(int value) { return Ui.dp(getContext(), value); }

    private TextView label(String content, int size, int color, int style) {
        TextView view = Ui.text(getContext(), content, size);
        view.setSingleLine(true);
        view.setIncludeFontPadding(false);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setTypeface(Tile.font(getContext()), style);
        return view;
    }

    private StateListDrawable pressedBackground(int normal) {
        int active = normal == LIME ? 0xFFE2FF7A : 0x3DCBC5A2;
        StateListDrawable shape = new StateListDrawable();
        shape.addState(new int[]{android.R.attr.state_pressed}, round(active, dp(9)));
        shape.addState(new int[]{android.R.attr.state_focused}, round(active, dp(9)));
        shape.addState(new int[0], round(normal, dp(9)));
        return shape;
    }

    private static GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(radius);
        return shape;
    }

    private final class HeaderIcon extends View {
        private static final int MARK = 0, CHEVRON = 1, MENU = 2;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path iconPath = new Path();
        private final int kind;

        HeaderIcon(Context context, int kind) {
            super(context);
            this.kind = kind;
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override protected void onDraw(Canvas canvas) {
            float u = scale, midY = getHeight() / 2f, midX = getWidth() / 2f;
            if (kind == MARK) {
                paint.setColor(LIME);
                paint.setStyle(Paint.Style.FILL);
                for (int row = 0; row < 2; row++) {
                    for (int column = 0; column < 2; column++) {
                        float x = ((1 - row) * 9 + column * 23 + 2) * u;
                        float y = midY + (row * 18 - 14) * u;
                        iconPath.reset();
                        iconPath.moveTo(x + 8 * u, y);
                        iconPath.lineTo(x + 26 * u, y);
                        iconPath.lineTo(x + 19 * u, y + 14 * u);
                        iconPath.lineTo(x, y + 14 * u);
                        iconPath.close();
                        canvas.drawPath(iconPath, paint);
                    }
                }
                return;
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(CREAM);
            paint.setStrokeWidth(Math.max(1.5f, 4.3f * u));
            if (kind == CHEVRON) {
                iconPath.reset();
                iconPath.moveTo(midX - 10 * u, midY - 5 * u);
                iconPath.lineTo(midX, midY + 5 * u);
                iconPath.lineTo(midX + 10 * u, midY - 5 * u);
                canvas.drawPath(iconPath, paint);
            } else {
                for (int row = -1; row <= 1; row++) {
                    float y = midY + row * 10.5f * u;
                    canvas.drawLine(midX - 14 * u, y, midX + 14 * u, y, paint);
                }
            }
        }
    }

    private final class StatStrip extends View {
        private final String[] labels = {"CPU", "GPU", "RAM", "Disk"};
        private final float[] columns = {0f, 0.196f, 0.405f, 0.630f, 0.854f, 1f};
        private final String[] values = {"\u2014", "\u2014", "\u2014", "\u2014", "\u2014"};
        private final int[] percentages = {-1, -1, -1, -1};
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF track = new RectF();
        private final Path download = new Path();

        StatStrip(Context context) {
            super(context);
            paint.setTypeface(Typeface.create(Tile.font(context), Typeface.BOLD));
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            read(null);
        }

        void read(JSONObject json) {
            JSONObject gpu = json == null ? null : json.optJSONObject("gpu");
            JSONArray disks = json == null ? null : json.optJSONArray("disks");
            JSONObject disk = disks == null ? null : disks.optJSONObject(0);
            double diskSize = disk == null ? 0 : disk.optDouble("totalGb", 0);
            percent(0, json == null ? -1 : json.optDouble("cpu", -1));
            percent(1, gpu == null ? -1 : gpu.optDouble("load", -1));
            percent(2, json == null ? -1 : json.optDouble("ramPercent", -1));
            percent(3, diskSize <= 0 ? -1 : disk.optDouble("usedGb", 0) * 100 / diskSize);
            values[4] = json == null ? "\u2014" : DeckActivity.rate(json.optDouble("netDownKbps", 0));
            setContentDescription("PC monitor. CPU " + values[0] + ", GPU " + values[1] + ", RAM " + values[2]
                    + ", disk " + values[3] + ", download " + values[4]);
            invalidate();
        }

        private void percent(int index, double value) {
            int rounded = value < 0 || Double.isNaN(value) ? -1 : (int) Math.round(Math.min(100, value));
            percentages[index] = rounded;
            values[index] = rounded >= 0 ? rounded + "%" : "\u2014";
        }

        @Override protected void onDraw(Canvas canvas) {
            float width = getWidth(), height = getHeight();
            float gutter = Math.min(width * 0.019f, height * 0.45f);
            float baseline = height * 0.40f;
            float trackTop = height * 0.66f;
            float radius = height * 0.082f;
            float textSize = Math.min(height * 0.37f, width * 0.018f);
            if (isPressed() || isFocused()) {
                paint.setColor(0x338DAD85);
                track.set(0, 0, width, height);
                canvas.drawRoundRect(track, radius, radius, paint);
            }
            for (int i = 0; i < values.length; i++) {
                float divider = width * columns[i];
                float x = divider + (i == 0 ? 0 : gutter);
                float right = width * columns[i + 1] - (i == values.length - 1 ? 0 : gutter);
                if (i > 0) {
                    paint.setColor(palette.highlight);
                    paint.setStrokeWidth(Math.max(1f, height * 0.019f));
                    canvas.drawLine(divider, height * 0.09f, divider, height * 0.83f, paint);
                }
                boolean network = i == labels.length;
                paint.setTextSize(textSize);
                float labelSize = network ? textSize * 0.86f : paint.measureText(labels[i]);
                float labelGap = textSize * 0.5f;
                float textWidth = labelSize + labelGap + paint.measureText(values[i]);
                float fit = Math.min(1f, (right - x) / Math.max(1f, textWidth));
                float fittedSize = textSize * fit;
                paint.setTextSize(fittedSize);
                paint.setColor(CREAM);
                if (network) drawDownload(canvas, x + fittedSize * 0.3f, baseline, fittedSize);
                else canvas.drawText(labels[i], x, baseline, paint);
                paint.setColor(LIME);
                canvas.drawText(values[i], x + (labelSize + labelGap) * fit, baseline, paint);

                track.set(x, trackTop, right, trackTop + radius * 2f);
                paint.setColor(palette.rail);
                canvas.drawRoundRect(track, radius, radius, paint);
                if (!network && percentages[i] > 0) {
                    track.right = x + (right - x) * percentages[i] / 100f;
                    paint.setColor(LIME);
                    canvas.drawRoundRect(track, radius, radius, paint);
                }
            }
        }

        private void drawDownload(Canvas canvas, float x, float baseline, float size) {
            float end = baseline + size * 0.11f;
            float tip = size * 0.27f;
            download.reset();
            download.moveTo(x, baseline - size * 0.75f);
            download.lineTo(x, end);
            download.moveTo(x - tip, end - tip);
            download.lineTo(x, end);
            download.lineTo(x + tip, end - tip);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, size * 0.11f));
            canvas.drawPath(download, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }
}

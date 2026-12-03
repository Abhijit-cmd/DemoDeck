package com.dockbuddy.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import java.io.IOException;
import java.io.InputStream;

/** The desk cat, drawn at a whole-number pixel scale from LuizMelo's sprite frames. */
public class MascotTile extends View {
    private static final long FRAME_MS = 75;
    private static final long NAP_AFTER_MS = 20000;
    private static final int FRAME_WIDTH = 30;
    private static final int FRAME_HEIGHT = 18;

    private enum Pose {
        IDLE(0, 10, 155),
        STRETCH(1, 13, 75),
        CHEER(2, 4, 150),
        TRACK(2, 4, 150),
        LIE_DOWN(3, 8, 100),
        SLEEP(4, 1, 500),
        PET(1, 13, 100),
        FEED(2, 4, 350),
        PLAY(2, 4, 350),
        BRUSH(1, 13, 100),
        CALL(0, 10, 105),
        NAP(4, 1, 4400);

        final int row, frameCount, frameMs;

        Pose(int row, int frameCount, int frameMs) {
            this.row = row;
            this.frameCount = frameCount;
            this.frameMs = frameMs;
        }

        int duration() { return frameCount * frameMs; }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Paint surface = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spritePaint = new Paint();
    private final Paint effects = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint caption = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Rect frame = new Rect();
    private final RectF tile = new RectF();
    private final RectF shape = new RectF();
    private final int[] location = new int[2];
    private final Bitmap atlas;
    private final float density;

    private int tint = 0xFF252238;
    private String petName = "";
    private boolean scenic;
    private boolean opensPet;
    private boolean started = true;
    private boolean attached;
    private boolean running;
    private boolean holding;
    private boolean facesLeft;
    private long frameTime, lastActive, idleStarted, reactionStarted;
    private Pose reaction;

    public MascotTile(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        atlas = loadAtlas(context);
        // Keep integer-upscaled sprite pixels sharp on renderers that force bitmap filtering.
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        spritePaint.setFilterBitmap(false);
        caption.setColor(Tile.TEXT);
        caption.setTextAlign(Paint.Align.CENTER);
        caption.setTypeface(Tile.font(context));
        updateDescription();
        setOnClickListener(view -> react(Pose.STRETCH));
    }

    private static Bitmap loadAtlas(Context context) {
        try (InputStream stream = context.getAssets().open("pet/cat.png")) {
            return BitmapFactory.decodeStream(stream);
        } catch (IOException e) {
            return null;
        }
    }

    public void setColor(int color) {
        tint = color;
        invalidate();
    }

    void setPetName(String name) {
        petName = name;
        updateDescription();
        invalidate();
    }

    void setPetLauncher(Runnable openPet) {
        opensPet = true;
        setOnClickListener(view -> openPet.run());
        setFocusable(true);
        updateDescription();
        invalidate();
    }

    void setScenic(boolean value) {
        if (scenic == value) return;
        scenic = value;
        invalidate();
    }

    private void updateDescription() {
        String name = petName.isEmpty() ? (opensPet ? "My pet" : "Desk cat") : petName;
        setContentDescription(name + (opensPet ? ". Open pet care." : ". Tap to stretch."));
    }

    public void start() {
        started = true;
        updateAnimation();
    }

    public void stop() {
        started = false;
        updateAnimation();
    }

    /** A successful button gets a little jump. */
    public void cheer() { react(Pose.CHEER); }

    /** The PC started playing a different track. */
    public void reactToTrack() { react(Pose.TRACK); }

    void pet() { react(Pose.PET); }

    void feed() { react(Pose.FEED); }

    void play() { react(Pose.PLAY); }

    void brush() { react(Pose.BRUSH); }

    void call() { react(Pose.CALL); }

    void nap() { react(Pose.NAP); }

    private void react(Pose pose) {
        if (!running) return;
        wakeUp();
        reaction = pose;
        reactionStarted = frameTime;
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, FRAME_MS);
        invalidate();
    }

    /** Turn toward a point in screen coordinates. */
    public void lookAt(float rawX, float rawY) {
        if (!running) return;
        getLocationOnScreen(location);
        float dx = rawX - (location[0] + getWidth() / 2f);
        if (Math.abs(dx) > 5 * density) facesLeft = dx < 0;
        wakeUp();
        holding = true;
        invalidate();
    }

    public void release() {
        holding = false;
        if (running) wakeUp();
    }

    private void wakeUp() {
        frameTime = SystemClock.uptimeMillis();
        if (frameTime - lastActive >= NAP_AFTER_MS) idleStarted = frameTime;
        lastActive = frameTime;
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            frameTime = SystemClock.uptimeMillis();
            if (reaction != null && frameTime - reactionStarted >= reaction.duration()) {
                reaction = null;
                idleStarted = frameTime;
            }
            invalidate();
            boolean asleep = !holding && frameTime - lastActive >= NAP_AFTER_MS + Pose.LIE_DOWN.duration();
            handler.postDelayed(this, asleep ? 250 : FRAME_MS);
        }
    };

    private void updateAnimation() {
        boolean animate = started && attached && getWindowVisibility() == VISIBLE && isShown();
        if (running == animate) return;
        running = animate;
        if (running) {
            wakeUp();
            idleStarted = frameTime;
            handler.post(tick);
        } else {
            handler.removeCallbacks(tick);
            holding = false;
            reaction = null;
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        updateAnimation();
    }

    @Override protected void onDetachedFromWindow() {
        attached = false;
        updateAnimation();
        super.onDetachedFromWindow();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updateAnimation();
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updateAnimation();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float pad = Tile.pad(density);
        tile.set(pad, pad, getWidth() - pad, getHeight() - pad);
        if (tile.isEmpty()) return;
        if (!scenic) drawSurface(canvas);

        float unit = Math.min(tile.width(), tile.height()) / 32f;
        if (unit >= 1f) unit = (int) unit;
        float center = Math.round(tile.centerX());
        float floor = Math.round(tile.centerY() + 7f * unit);
        long idleAge = holding ? 0 : frameTime - lastActive - NAP_AFTER_MS;
        Pose pose = Pose.IDLE;
        long elapsed = frameTime - idleStarted;
        if (reaction != null) {
            pose = reaction;
            elapsed = frameTime - reactionStarted;
        } else if (idleAge >= Pose.LIE_DOWN.duration()) {
            pose = Pose.SLEEP;
            elapsed = idleAge - Pose.LIE_DOWN.duration();
        } else if (!holding && idleAge >= 0) {
            pose = Pose.LIE_DOWN;
            elapsed = idleAge;
        }

        shape.set(center - 11 * unit, floor - unit, center + 11 * unit, floor + 2 * unit);
        effects.setColor(scenic ? 0x90090520 : 0x44000000);
        canvas.drawOval(shape, effects);

        float bounce = 0;
        if (pose == Pose.CHEER || pose == Pose.TRACK) {
            bounce = Math.round(4 * Math.sin(Math.PI * elapsed / pose.duration()));
        } else if (pose == Pose.PLAY) {
            bounce = Math.round(6 * Math.abs(Math.sin(2 * Math.PI * elapsed / pose.duration())));
        }
        float lean = pose == Pose.BRUSH ? Math.round(2 * Math.sin(2 * Math.PI * elapsed / pose.duration())) : 0;
        boolean fallingAsleep = pose == Pose.NAP && elapsed < Pose.LIE_DOWN.duration();
        drawCat(canvas, center + lean * unit, floor - bounce * unit, unit,
                fallingAsleep ? Pose.LIE_DOWN : pose, elapsed);
        if (pose == Pose.CHEER || pose == Pose.TRACK || pose == Pose.SLEEP) {
            drawReaction(canvas, center, floor, unit, pose, elapsed);
        } else if (pose == Pose.NAP && !fallingAsleep) {
            drawReaction(canvas, center, floor, unit, Pose.SLEEP, elapsed - Pose.LIE_DOWN.duration());
        } else if (pose == Pose.PET || pose == Pose.FEED || pose == Pose.PLAY) {
            drawCare(canvas, center, floor, unit, pose, elapsed);
        } else if (pose == Pose.BRUSH) {
            drawBrush(canvas, center, floor, unit, elapsed);
        } else if (pose == Pose.CALL) {
            drawCall(canvas, center, floor, unit, elapsed);
        }
        if ((opensPet || !petName.isEmpty()) && tile.height() >= 50 * density) {
            drawCaption(canvas, center);
        }
    }

    private void drawCaption(Canvas canvas, float center) {
        caption.setTextSize(Math.min(12 * density, tile.height() * 0.14f));
        String label = petName.isEmpty() ? "My pet" : petName;
        String name = TextUtils.ellipsize(label, caption, tile.width() - 16 * density, TextUtils.TruncateAt.END).toString();
        float base = tile.bottom - 6 * density;
        if (scenic) {
            float halfWidth = caption.measureText(name) / 2 + 7 * density;
            shape.set(center - halfWidth, base + caption.ascent() - 2 * density,
                    center + halfWidth, base + 3 * density);
            surface.setColor(isPressed() || isFocused() ? 0xFF352950 : 0xEA100C27);
            canvas.drawRoundRect(shape, 4 * density, 4 * density, surface);
        }
        caption.setColor(isPressed() || isFocused() ? 0xFFCAFA31 : 0xFFFFF0D7);
        canvas.drawText(name, center, base, caption);
    }

    private void drawSurface(Canvas canvas) {
        float radius = Tile.radius(density);
        surface.setColor(0xFF101015);
        canvas.drawRoundRect(tile, radius, radius, surface);
        shape.set(tile.left + density, tile.top + density, tile.right - density,
                tile.bottom - (isPressed() ? density : 3 * density));
        surface.setColor(tint);
        canvas.drawRoundRect(shape, radius - density, radius - density, surface);
    }

    private void drawCat(Canvas canvas, float center, float bottom, float unit, Pose pose, long elapsed) {
        if (atlas == null) return;
        int column = (int) (elapsed / pose.frameMs % pose.frameCount);
        int x = column * FRAME_WIDTH;
        int y = pose.row * FRAME_HEIGHT;
        // Skip the transparent top row so sampling cannot pick up the frame directly above.
        frame.set(x, y + 1, x + FRAME_WIDTH, y + FRAME_HEIGHT);
        float halfWidth = FRAME_WIDTH * unit / 2f;
        shape.set(center - halfWidth, bottom - (FRAME_HEIGHT - 1) * unit, center + halfWidth, bottom);
        canvas.save();
        boolean lookBack = pose == Pose.CALL && elapsed < pose.duration() / 2;
        if (facesLeft != lookBack) canvas.scale(-1, 1, center, bottom);
        canvas.drawBitmap(atlas, frame, shape, spritePaint);
        canvas.restore();
    }

    private void drawReaction(Canvas canvas, float center, float floor, float unit, Pose pose, long elapsed) {
        float x = center + (facesLeft ? -11 : 8) * unit;
        float y = floor - (pose == Pose.SLEEP ? 12 : 20) * unit;
        effects.setColor(0xFFCCBCFF);
        if (pose == Pose.SLEEP) {
            y -= (elapsed / 500 % 3) * unit;
            effects.setStrokeWidth(unit);
            canvas.drawLine(x, y, x + 3 * unit, y, effects);
            canvas.drawLine(x + 3 * unit, y, x, y + 3 * unit, effects);
            canvas.drawLine(x, y + 3 * unit, x + 3 * unit, y + 3 * unit, effects);
        } else if (pose == Pose.TRACK) {
            canvas.drawRect(x, y + 3 * unit, x + 2 * unit, y + 5 * unit, effects);
            canvas.drawRect(x + unit, y - unit, x + 2 * unit, y + 4 * unit, effects);
            canvas.drawRect(x + 2 * unit, y - unit, x + 4 * unit, y, effects);
        } else {
            canvas.drawRect(x, y + unit, x + 5 * unit, y + 2 * unit, effects);
            canvas.drawRect(x + 2 * unit, y - unit, x + 3 * unit, y + 4 * unit, effects);
        }
    }

    private void drawCare(Canvas canvas, float center, float floor, float unit, Pose pose, long elapsed) {
        float x = center + (facesLeft ? -12 : 7) * unit;
        float y = floor - (17 + elapsed / 300) * unit;
        if (pose == Pose.PET) {
            effects.setColor(0xFFFF5FAD);
            canvas.drawRect(x, y, x + 2 * unit, y + 2 * unit, effects);
            canvas.drawRect(x + 3 * unit, y, x + 5 * unit, y + 2 * unit, effects);
            canvas.drawRect(x + unit, y + 2 * unit, x + 4 * unit, y + 3 * unit, effects);
            canvas.drawRect(x + 2 * unit, y + 3 * unit, x + 3 * unit, y + 4 * unit, effects);
        } else if (pose == Pose.FEED) {
            effects.setColor(0xFFFFC86C);
            canvas.drawRect(x + unit, y, x + 4 * unit, y + unit, effects);
            canvas.drawRect(x, y + unit, x + 5 * unit, y + 4 * unit, effects);
            canvas.drawRect(x + unit, y + 4 * unit, x + 4 * unit, y + 5 * unit, effects);
            effects.setColor(0xFF713638);
            canvas.drawRect(x + unit, y + 2 * unit, x + 2 * unit, y + 3 * unit, effects);
            canvas.drawRect(x + 3 * unit, y + 3 * unit, x + 4 * unit, y + 4 * unit, effects);
        } else {
            effects.setColor(0xFFCAFA31);
            float ballY = floor - unit * Math.round(4 + 6 * Math.abs(Math.sin(2 * Math.PI * elapsed / pose.duration())));
            canvas.drawCircle(x + 3 * unit, ballY, 2 * unit, effects);
        }
    }

    private void drawBrush(Canvas canvas, float center, float floor, float unit, long elapsed) {
        float stroke = (elapsed % 650) / 650f;
        float x = center + Math.round((facesLeft ? -1 : 1) * (6 - 13 * stroke)) * unit;
        float y = floor - 13 * unit;
        effects.setColor(0xFFB1EAC4);
        canvas.drawRect(x, y, x + 5 * unit, y + unit, effects);
        for (int tooth = 0; tooth < 5; tooth += 2) {
            float left = x + tooth * unit;
            canvas.drawRect(left, y + unit, left + unit, y + 3 * unit, effects);
        }
    }

    private void drawCall(Canvas canvas, float center, float floor, float unit, long elapsed) {
        boolean lookBack = elapsed < Pose.CALL.duration() / 2;
        int direction = facesLeft != lookBack ? -1 : 1;
        float x = center + direction * 12 * unit;
        float y = floor - 14 * unit;
        float reach = direction * (2 + (elapsed / 125) % 3) * unit;
        effects.setColor(0xFFF8DBA1);
        effects.setStrokeWidth(unit);
        canvas.drawLine(x, y - 3 * unit, x + reach, y - 6 * unit, effects);
        canvas.drawLine(x, y, x + reach, y, effects);
        canvas.drawLine(x, y + 3 * unit, x + reach, y + 6 * unit, effects);
    }
}

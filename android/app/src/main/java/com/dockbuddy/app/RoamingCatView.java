package com.dockbuddy.app;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Draws a roaming cat and limits its touch target to the space around its paws and body. */
final class RoamingCatView extends View {
    private static final int FRAME_MS = 20;
    private static final int DANCE_FRAME_MS = 33;
    private static final int DANCE_LANDING_MS = 220;
    private static final long PAUSE_AT_HOME_MS = 600;
    private static final float FACE_ORIGIN = 32f;
    private static final float FEET = 39f;

    private enum Pose { ASLEEP, WAKING, WALKING, HOPPING, WAITING, SETTLING, DANCING, DANCE_LANDING }

    private enum DanceMove { SHUFFLE, BOW, HOP, WAVE, HOLD, TRAVEL }

    private static final DanceMove[] DANCE_MOVES = DanceMove.values();

    private static final class BeatGrid {
        private static final int MAX_AGE_MS = 2500;
        private static final int MIN_PERIOD_MS = 280;
        private static final int MAX_PERIOD_MS = 1100;

        private long receivedAt;
        private double anchor, period;

        void update(long now, long next, int periodMs) {
            if (periodMs < MIN_PERIOD_MS || periodMs > MAX_PERIOD_MS
                    || Math.abs((double) next - now) > 2d * periodMs) {
                period = 0;
                return;
            }
            if (period(now) == 0 || Math.abs(periodMs - period) > period * 0.16d) {
                anchor = next;
                period = periodMs;
            } else {
                double projected = anchor + Math.round((next - anchor) / period) * period;
                // Correct phase gently so jitter in one report does not move the next gesture.
                anchor = projected + Math.max(-32d, Math.min(32d, (next - projected) * 0.32d));
                period += (periodMs - period) * 0.25d;
            }
            receivedAt = now;
        }

        double period(long now) { return now - receivedAt <= MAX_AGE_MS ? period : 0; }

        long boundary(long now) {
            // A frame arriving just after a beat can still begin the gesture on that beat.
            return Math.round(anchor + Math.ceil((now - anchor - DANCE_FRAME_MS * 1.5d) / period) * period);
        }
    }

    private static final class DancePose {
        static final int REAR = 0, FRONT = 1, FAR_REAR = 2, FAR_FRONT = 3;
        float bodyDrop, headDrop, tailFlick;
        final float[] reach = new float[4];
        final float[] rise = new float[4];

        void clear() {
            bodyDrop = headDrop = tailFlick = 0f;
            for (int i = 0; i < reach.length; i++) paw(i, 0f, 0f);
        }

        void paw(int leg, float forward, float up) {
            reach[leg] = forward;
            rise[leg] = up;
        }

        void scaleFrom(DancePose source, float scale) {
            bodyDrop = source.bodyDrop * scale;
            headDrop = source.headDrop * scale;
            tailFlick = source.tailFlick * scale;
            for (int i = 0; i < reach.length; i++) paw(i, source.reach[i] * scale, source.rise[i] * scale);
        }
    }

    private static final class Ledge {
        final float left, right, top;

        Ledge(float left, float right, float top) {
            this.left = left;
            this.right = right;
            this.top = top;
        }

        float center() { return (left + right) * 0.5f; }
    }

    private final float density;
    private final int touchSlop;
    private final boolean careStage;
    private final CatRig rig = new CatRig();
    private final DancePose dancePose = new DancePose();
    private final DancePose landingPose = new DancePose();
    private final Random danceRandom = new Random();
    private final BeatGrid beatGrid = new BeatGrid();
    private final RectF sleeve = new RectF();
    private final List<RectF> keyRects = new ArrayList<>();
    private final List<Ledge> ledges = new ArrayList<>();
    private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint detail = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path symbol = new Path();
    private final RectF shadowBounds = new RectF();
    private final RectF catBounds = new RectF();
    private final RectF touchBounds = new RectF();
    private final int[] screenLocation = new int[2];

    private boolean active, attached, running, playing, dancing, reducedMotion;
    private float unit, x, footY, baseline, stand, gait, tuck, face = 1f;
    private float startX, startY, endX, endY, turnFrom, turnTo = 1f, standFrom;
    private float landingX, jumpHeight;
    private int currentLedge, landingLedge, nextKey = 1, stopsAway;
    private boolean strollAfterLanding;
    private Pose pose = Pose.ASLEEP;
    private long startedAt, duration;
    private DanceMove danceMove;
    private long danceBeatMs;
    private int movesSinceTravel;
    private float danceFromX, danceToX, danceFromFace, danceToFace;
    private float landingFootY, landingTuck, landingStrideScale;
    private PetCareDialog.Care reaction;
    private long reactionStarted, reactionDuration;
    private float reactionX, reactionStand;
    private boolean takingNap, capturedTouch, cancelledTouch, hoveredCat;

    RoamingCatView(Context context) {
        this(context, false);
    }

    RoamingCatView(Context context, boolean careStage) {
        super(context);
        this.careStage = careStage;
        density = getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        shadow.setColor(0x77000000);
        detail.setStrokeCap(Paint.Cap.ROUND);
        setFocusable(true);
        setContentDescription(careStage ? "Pet your cat" : "Cat. Open My pet. Touch and hold to pet.");
        if (Build.VERSION.SDK_INT >= 16) setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    void setAnchors(RectF sleeveBounds, List<RectF> keyBounds) {
        if (sleeveBounds == null) sleeveBounds = new RectF();
        if (sleeve.equals(sleeveBounds) && keyRects.equals(keyBounds)) return;
        sleeve.set(sleeveBounds);
        keyRects.clear();
        for (RectF key : keyBounds) keyRects.add(new RectF(key));
        updateLedges();
    }

    void setPlaying(boolean value) {
        if (careStage || playing == value) return;
        playing = value;
        if (!value) setBeatTiming(0, 0);
        if (!running || ledges.isEmpty() || reaction != null || takingNap) return;
        long now = SystemClock.uptimeMillis();
        if (dancing) {
            if (value) beginDance(now);
            else settleDance(now);
            scheduleFrame();
            return;
        }
        if (reducedMotion) {
            park(value);
            return;
        }

        if (value) {
            if (pose == Pose.ASLEEP || pose == Pose.SETTLING) wake(now);
        } else if (pose != Pose.HOPPING && pose != Pose.ASLEEP && pose != Pose.SETTLING) {
            returnHome(now);
        }
        scheduleFrame();
    }

    void setBeatTiming(long nextBeatUptimeMs, int periodMs) {
        beatGrid.update(SystemClock.uptimeMillis(), nextBeatUptimeMs, periodMs);
    }

    void setActive(boolean value) {
        if (active == value) return;
        active = value;
        updateRunning();
    }

    void setDancing(boolean enabled) {
        if (careStage || dancing == enabled) return;
        dancing = enabled;
        if (!running || ledges.isEmpty() || takingNap || reaction != null) return;
        reducedMotion = reducedMotion();
        long now = SystemClock.uptimeMillis();
        if (enabled) {
            if (playing) beginDance(now);
            else settleDance(now);
        } else {
            park(reducedMotion && playing);
            if (!reducedMotion && playing) wake(now);
        }
        scheduleFrame();
    }

    void react(PetCareDialog.Care action) {
        if (careStage || !active || ledges.isEmpty()) return;
        reducedMotion = reducedMotion();
        reaction = action;
        reactionStarted = SystemClock.uptimeMillis();
        reactionDuration = action == PetCareDialog.Care.NAP ? 1750 : 1200;
        reactionX = x;
        reactionStand = stand;
        takingNap = action == PetCareDialog.Care.NAP;
        pose = Pose.ASLEEP;
        footY = baseline;
        gait = tuck = 0f;
        advanceReaction(reactionStarted);
        scheduleFrame();
        if (Build.VERSION.SDK_INT >= 16) announceForAccessibility(action.feedback);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (!containsCat(event) || !isClickable()) return false;
            touchBounds.set(catBounds);
            touchBounds.inset(-touchSlop, -touchSlop);
            cancelledTouch = false;
            capturedTouch = super.onTouchEvent(event);
            return capturedTouch;
        }
        if (!capturedTouch) return false;
        if (!cancelledTouch && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP
                || action == MotionEvent.ACTION_POINTER_DOWN)
                && (action == MotionEvent.ACTION_POINTER_DOWN || !touchBounds.contains(event.getX(), event.getY()))) {
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.onTouchEvent(cancel);
            cancel.recycle();
            cancelledTouch = true;
        }
        if (!cancelledTouch) super.onTouchEvent(event);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) capturedTouch = false;
        return true;
    }

    @Override public boolean dispatchHoverEvent(MotionEvent event) {
        int action = event.getActionMasked();
        boolean inside = action != MotionEvent.ACTION_HOVER_EXIT && containsCat(event);
        if (inside != hoveredCat) {
            hoveredCat = inside;
            MotionEvent edge = MotionEvent.obtain(event);
            edge.setAction(inside ? MotionEvent.ACTION_HOVER_ENTER : MotionEvent.ACTION_HOVER_EXIT);
            boolean handled = super.dispatchHoverEvent(edge);
            edge.recycle();
            return inside && handled;
        }
        return inside && super.dispatchHoverEvent(event);
    }

    private boolean containsCat(MotionEvent event) {
        updateCatBounds();
        return catBounds.contains(event.getX(), event.getY());
    }

    private void updateCatBounds() {
        if (!active || ledges.isEmpty()) {
            catBounds.setEmpty();
            return;
        }
        float halfWidth = Math.max(24 * density, 32 * unit + 3 * density);
        float top = footY - Math.max(42 * density, 35 * unit + 3 * density);
        if (!careStage && ledges.size() == 1) top = Math.max(top, sleeve.top - getHeight() * 0.115f);
        catBounds.set(Math.max(0, x - halfWidth), Math.max(0, top),
                Math.min(getWidth(), x + halfWidth), Math.min(getHeight(), footY + 4 * density));
    }

    @Override public void getFocusedRect(Rect rect) {
        updateCatBounds();
        catBounds.roundOut(rect);
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Button");
        Rect bounds = new Rect();
        getFocusedRect(bounds);
        if (bounds.isEmpty()) {
            if (Build.VERSION.SDK_INT >= 16) info.setVisibleToUser(false);
            return;
        }
        getLocationOnScreen(screenLocation);
        Rect screen = new Rect(bounds);
        screen.offset(screenLocation[0], screenLocation[1]);
        info.setBoundsInScreen(screen);
        bounds.offset(getLeft(), getTop());
        info.setBoundsInParent(bounds);
    }

    @Override protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        updateRunning();
    }

    @Override protected void onDetachedFromWindow() {
        attached = false;
        updateRunning();
        super.onDetachedFromWindow();
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (attached) updateRunning();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (attached) updateRunning();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (careStage) {
            float floor = height - Math.min(9 * density, height * 0.15f);
            sleeve.set(0f, floor, width, floor + 1f);
        }
        updateLedges();
    }

    private void updateRunning() {
        boolean visible = active && attached && isShown() && getWindowVisibility() == VISIBLE;
        if (running == visible) return;
        running = visible;
        removeCallbacks(frame);
        if (running) {
            reducedMotion = reducedMotion();
            long now = SystemClock.uptimeMillis();
            if (reaction != null && !ledges.isEmpty()) {
                advanceReaction(now);
            } else if (!takingNap) {
                park(careStage || dancing || (reducedMotion && playing));
                if (!ledges.isEmpty()) {
                    if (dancing && playing) beginDance(now);
                    else if (!dancing && playing && !reducedMotion) wake(now);
                }
            }
            scheduleFrame();
        }
        invalidate();
    }

    private boolean reducedMotion() {
        ContentResolver resolver = getContext().getContentResolver();
        if (Build.VERSION.SDK_INT >= 17) {
            return Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
        }
        return Settings.System.getFloat(resolver, "animator_duration_scale", 1f) == 0f;
    }

    private void updateLedges() {
        removeCallbacks(frame);
        ledges.clear();
        int width = getWidth(), height = getHeight();
        if (width <= 0 || height <= 0 || sleeve.isEmpty()) {
            invalidate();
            return;
        }
        float artWidth = careStage ? Math.min(width * 0.78f, height * 1.15f)
                : Math.min(76 * density, Math.min(width * 0.09f, height * 0.23f));
        float sleeveTop = Math.max(1f, Math.min(height - 3 * density, sleeve.top));
        unit = Math.min(artWidth / 64f, Math.max(0.2f, (sleeveTop - density * 3) / FEET));
        addLedge(sleeve);
        if (ledges.isEmpty()) {
            invalidate();
            return;
        }
        for (RectF key : keyRects) addLedge(key);
        park(!takingNap && (careStage || dancing || (reducedMotion && playing)));
        if (reaction != null) {
            reactionX = x;
            advanceReaction(SystemClock.uptimeMillis());
        } else if (running && !takingNap) {
            long now = SystemClock.uptimeMillis();
            if (dancing && playing) beginDance(now);
            else if (!dancing && playing && !reducedMotion) wake(now);
        }
        scheduleFrame();
        invalidate();
    }

    private void addLedge(RectF bounds) {
        if (bounds.isEmpty() || bounds.bottom < 0 || bounds.top >= getHeight()
                || bounds.right <= 0 || bounds.left >= getWidth()) return;
        float border = FACE_ORIGIN * unit + density * 2;
        float rawLeft = Math.max(0, bounds.left), rawRight = Math.min(getWidth(), bounds.right);
        float pawInset = Math.min(14 * unit, (rawRight - rawLeft) * 0.40f);
        float left = clamp(rawLeft + pawInset, border, getWidth() - border);
        float right = clamp(rawRight - pawInset, left, getWidth() - border);
        ledges.add(new Ledge(left, right, clamp(bounds.top, minFootY(), getHeight() - density * 2)));
    }

    private float minFootY() { return FEET * unit + 2 * density; }

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            if (!running || !isShown() || ledges.isEmpty()) return;
            long now = SystemClock.uptimeMillis();
            if (reaction != null) advanceReaction(now);
            else advance(now);
            invalidate();
            if (reaction != null) {
                postDelayed(this, reducedMotion ? Math.max(FRAME_MS, reactionStarted + reactionDuration - now) : FRAME_MS);
            } else if (pose == Pose.DANCING || pose == Pose.DANCE_LANDING) {
                postDelayed(this, DANCE_FRAME_MS);
            } else if (pose == Pose.WAITING) postDelayed(this, Math.max(FRAME_MS, startedAt + duration - now));
            else if (pose != Pose.ASLEEP) postDelayed(this, FRAME_MS);
        }
    };

    private void scheduleFrame() {
        removeCallbacks(frame);
        if (running && !ledges.isEmpty() && (reaction != null || (!reducedMotion && pose != Pose.ASLEEP))) post(frame);
        invalidate();
    }

    private void advanceReaction(long now) {
        long elapsed = Math.max(0, now - reactionStarted);
        float settle = reducedMotion ? 1f : ease(clamp(elapsed / 320f, 0f, 1f));
        float progress = clamp((float) elapsed / reactionDuration, 0f, 1f);
        float flourish = reducedMotion || progress >= 1f ? 0f : (float) Math.sin(progress * Math.PI);
        stand = mix(reactionStand, takingNap ? 0f : 1f, settle);
        switch (reaction) {
            case PET:
                stand -= 0.26f * flourish;
                break;
            case FEED:
                stand -= 0.48f * flourish;
                break;
            case PLAY:
                tuck = flourish * flourish;
                footY = baseline - 5 * unit * tuck;
                break;
            case BRUSH:
                stand -= 0.18f * flourish;
                gait = 130f * flourish;
                break;
            case CALL:
                Ledge home = ledges.get(0);
                float arrival = reducedMotion ? 1f : ease(clamp(elapsed / 720f, 0f, 1f));
                if (Math.abs(home.center() - reactionX) > density) {
                    face = home.center() < reactionX ? -1f : 1f;
                }
                x = mix(reactionX, home.center(), arrival);
                baseline = footY = home.top;
                currentLedge = 0;
                gait = arrival < 1f && Math.abs(x - reactionX) > density ? elapsed : 0f;
                break;
            default:
                break;
        }
        if (progress < 1f) return;
        reaction = null;
        gait = tuck = 0f;
        footY = baseline;
        if (takingNap) return;
        if (dancing) {
            if (playing) beginDance(now);
            else holdDance();
        } else if (reducedMotion) park(playing);
        else if (playing) begin(Pose.WAITING, now, 420);
        else returnHome(now);
    }

    private void park(boolean awake) {
        pose = Pose.ASLEEP;
        currentLedge = 0;
        nextKey = 1;
        stopsAway = 0;
        stand = awake ? 1 : 0;
        tuck = gait = 0;
        face = turnTo = -1;
        if (!ledges.isEmpty()) {
            Ledge home = ledges.get(0);
            x = home.center();
            baseline = footY = home.top;
        }
        invalidate();
    }

    private void wake(long now) {
        standFrom = stand;
        begin(Pose.WAKING, now, 520);
    }

    private void beginDance(long now) {
        if (reducedMotion) {
            holdDance();
            return;
        }
        currentLedge = 0;
        stand = 1f;
        // Start moving on the first beat and avoid repeating the previous move after a pause.
        DanceMove first = danceMove == DanceMove.TRAVEL
                ? DANCE_MOVES[danceRandom.nextInt(DanceMove.HOLD.ordinal())] : DanceMove.TRAVEL;
        startDanceMove(first, now);
    }

    private void startDanceMove(DanceMove move, long now) {
        danceMove = move;
        Ledge floor = ledges.get(0);
        danceFromX = clamp(x, floor.left, floor.right);
        danceToX = danceFromX;
        danceFromFace = face;
        long length;
        if (move == DanceMove.TRAVEL) {
            movesSinceTravel = 0;
            danceToX = danceDestination(floor, danceFromX);
            danceToFace = danceToX < danceFromX ? -1f : 1f;
            float distanceDp = Math.abs(danceToX - danceFromX) / density;
            length = (long) clamp(710f + distanceDp * (4.3f + 2.4f * danceRandom.nextFloat())
                    + danceRandom.nextInt(130), 880f, 1620f);
        } else {
            movesSinceTravel++;
            danceToFace = danceRandom.nextBoolean() ? -1f : 1f;
            length = move == DanceMove.HOLD ? 330 + danceRandom.nextInt(230) : 510 + danceRandom.nextInt(330);
        }
        danceBeatMs = Math.round(beatGrid.period(now));
        long start = now;
        if (danceBeatMs > 0) {
            start = beatGrid.boundary(now);
            int beats = 2;
            if (move == DanceMove.HOLD) beats = 1;
            if (move == DanceMove.TRAVEL) beats = Math.max(2, Math.min(6, Math.round((float) length / danceBeatMs)));
            length = beats * danceBeatMs;
        }
        begin(Pose.DANCING, start, length);
        advanceDance(now);
    }

    private float danceDestination(Ledge floor, float from) {
        float stride = (floor.right - floor.left) * 0.42f;
        float leftEnd = from - stride;
        float rightStart = from + stride;
        boolean canGoLeft = leftEnd >= floor.left;
        boolean canGoRight = rightStart <= floor.right;
        if (canGoLeft && (!canGoRight || danceRandom.nextBoolean())) {
            return mix(floor.left, leftEnd, danceRandom.nextFloat());
        }
        return mix(rightStart, floor.right, danceRandom.nextFloat());
    }

    private void nextDanceMove(long now) {
        // Leave enough time for a couple of gestures before crossing the floor again.
        if (movesSinceTravel >= 2) {
            startDanceMove(DanceMove.TRAVEL, now);
            return;
        }
        int next = danceRandom.nextInt(DANCE_MOVES.length - 1);
        if (next >= danceMove.ordinal()) next++;
        startDanceMove(DANCE_MOVES[next], now);
    }

    private void advanceDance(long now) {
        long elapsed = Math.max(0, Math.min(duration, now - startedAt));
        float phase = (float) elapsed / duration;
        float accent = (float) Math.sin(phase * Math.PI);
        float sway = (float) Math.sin(phase * 2f * Math.PI);
        boolean onBeat = danceBeatMs > 0;
        float beatPhase = onBeat ? (float) (elapsed % danceBeatMs) / danceBeatMs : 0f;
        float pulse = onBeat ? beatPulse(beatPhase) : 0f;
        float pawSway = onBeat ? (elapsed / danceBeatMs % 2L == 0L ? pulse : -pulse) : sway;
        float leftPaw = Math.max(0f, pawSway), rightPaw = Math.max(0f, -pawSway);
        Ledge floor = ledges.get(0);
        float travel = Math.min(8.5f * density, (floor.right - floor.left) * 0.16f) * danceToFace;
        float step = 0f;
        float jump = 0f;
        tuck = gait = 0f;
        dancePose.clear();

        switch (danceMove) {
            case SHUFFLE:
                step = travel * pawSway;
                dancePose.bodyDrop = 1.4f * (onBeat ? pulse : accent);
                dancePose.headDrop = 1.8f * Math.abs(pawSway);
                dancePose.tailFlick = -3.7f * pawSway;
                dancePose.paw(DancePose.FRONT, 4.8f * pawSway, 4.1f * leftPaw);
                dancePose.paw(DancePose.FAR_REAR, 3.7f * pawSway, 4f * leftPaw);
                dancePose.paw(DancePose.FAR_FRONT, -4.8f * pawSway, 4.1f * rightPaw);
                dancePose.paw(DancePose.REAR, -3.7f * pawSway, 4f * rightPaw);
                break;
            case BOW:
                step = 0.55f * travel * accent;
                dancePose.bodyDrop = 2.5f * accent;
                dancePose.headDrop = 5.2f * accent;
                dancePose.tailFlick = -5.6f * sway;
                dancePose.paw(DancePose.FRONT, 4.3f * accent, 0f);
                dancePose.paw(DancePose.FAR_FRONT, 3.2f * accent, 0f);
                break;
            case HOP:
                step = 0.7f * travel * accent;
                jump = 8.5f * unit * accent;
                tuck = accent * accent;
                dancePose.headDrop = -2f * accent;
                dancePose.tailFlick = 4.8f * accent;
                break;
            case WAVE:
                step = 0.47f * travel * pawSway;
                dancePose.bodyDrop = 0.9f * (onBeat ? pulse : accent);
                dancePose.headDrop = -2.7f * Math.abs(pawSway);
                dancePose.tailFlick = 4.6f * pawSway;
                dancePose.paw(DancePose.FRONT, 7.5f * leftPaw, 8.5f * leftPaw);
                dancePose.paw(DancePose.FAR_FRONT, 7.5f * rightPaw, 8.5f * rightPaw);
                break;
            case HOLD:
                dancePose.headDrop = -1.5f * (onBeat ? pulse : accent);
                dancePose.tailFlick = 3.4f * sway;
                break;
            case TRAVEL:
                // Half a stride per beat places alternating paws down on successive beats.
                gait = onBeat ? elapsed * (310f / danceBeatMs) : elapsed * (1.25f + 0.35f * accent);
                float bounce = (onBeat ? (float) Math.sin(beatPhase * Math.PI)
                        : Math.abs((float) Math.sin(gait * Math.PI / 310f))) * accent;
                jump = 3.8f * unit * bounce;
                dancePose.bodyDrop = 1.3f * pulse * accent;
                dancePose.headDrop = -2.8f * bounce;
                dancePose.tailFlick = 3.5f * sway;
                break;
        }

        x = clamp(mix(danceFromX, danceToX, ease(phase)) + step, floor.left, floor.right);
        face = mix(danceFromFace, danceToFace, ease(clamp(elapsed / 150f, 0f, 1f)));
        baseline = floor.top;
        footY = Math.max(minFootY(), baseline - jump);
        if (phase >= 1f) nextDanceMove(now);
    }

    private static float beatPulse(float phase) {
        if (phase < 0.13f) return ease(phase / 0.13f);
        return 1f - ease(clamp((phase - 0.13f) / 0.62f, 0f, 1f));
    }

    private void settleDance(long now) {
        if (reducedMotion || pose != Pose.DANCING) {
            holdDance();
            return;
        }
        landingPose.scaleFrom(dancePose, 1f);
        landingFootY = footY;
        landingTuck = tuck;
        landingStrideScale = 1f;
        danceFromFace = face;
        danceToFace = face < 0f ? -1f : 1f;
        begin(Pose.DANCE_LANDING, now, DANCE_LANDING_MS);
    }

    private void landDance(long now) {
        float settled = ease(clamp((float) (now - startedAt) / duration, 0f, 1f));
        dancePose.scaleFrom(landingPose, 1f - settled);
        footY = mix(landingFootY, baseline, settled);
        tuck = landingTuck * (1f - settled);
        landingStrideScale = 1f - settled;
        face = mix(danceFromFace, danceToFace, settled);
        if (settled >= 1f) holdDance();
    }

    private void holdDance() {
        pose = Pose.ASLEEP;
        stand = 1f;
        gait = tuck = 0f;
        footY = baseline;
        face = face < 0f ? -1f : 1f;
    }

    private void begin(Pose action, long now, long millis) {
        pose = action;
        startedAt = now;
        duration = millis;
    }

    private void advance(long now) {
        if (pose == Pose.DANCING) {
            advanceDance(now);
            return;
        }
        if (pose == Pose.DANCE_LANDING) {
            landDance(now);
            return;
        }
        float elapsed = now - startedAt;
        float t = clamp(elapsed / duration, 0f, 1f);
        if (pose == Pose.WALKING || pose == Pose.HOPPING) {
            float progress = ease(t);
            x = mix(startX, endX, progress);
            baseline = mix(startY, endY, progress);
            face = mix(turnFrom, turnTo, ease(clamp(elapsed / 170f, 0f, 1f)));
            stand = 1f;
            if (pose == Pose.HOPPING) {
                tuck = (float) Math.sin(Math.PI * t);
                gait = 0;
                footY = Math.max(minFootY(), baseline - tuck * jumpHeight);
            } else {
                tuck = 0;
                gait = elapsed;
                footY = baseline;
            }
        } else if (pose == Pose.WAKING || pose == Pose.SETTLING) {
            stand = mix(standFrom, pose == Pose.WAKING ? 1f : 0f, ease(t));
        }

        if (t < 1f) return;
        switch (pose) {
            case WAKING:
            case WAITING:
                if (playing) chooseDestination(now);
                else if (atHome()) {
                    standFrom = stand;
                    begin(Pose.SETTLING, now, 440);
                } else returnHome(now);
                break;
            case WALKING:
                gait = 0;
                if (landingLedge != currentLedge) beginHop(now);
                else if (!playing && !atHome()) returnHome(now);
                else begin(Pose.WAITING, now, playing ? 840 : PAUSE_AT_HOME_MS);
                break;
            case HOPPING:
                currentLedge = landingLedge;
                tuck = 0;
                if (!playing) returnHome(now);
                else if (strollAfterLanding) stroll(now);
                else begin(Pose.WAITING, now, 900);
                break;
            case SETTLING:
                if (playing) wake(now);
                else pose = Pose.ASLEEP;
                break;
            default:
                break;
        }
    }

    private void chooseDestination(long now) {
        if (ledges.size() == 1) {
            stroll(now);
        } else if (currentLedge != 0 && stopsAway >= 2) {
            stopsAway = 0;
            travelTo(0, ledges.get(0).center(), false, now);
        } else {
            if (nextKey >= ledges.size()) nextKey = 1;
            int key = nextKey++;
            if (key == currentLedge) {
                if (ledges.size() == 2) key = 0;
                else {
                    if (nextKey >= ledges.size()) nextKey = 1;
                    key = nextKey++;
                }
            }
            if (key != 0) stopsAway++;
            else stopsAway = 0;
            travelTo(key, ledges.get(key).center(), key != 0, now);
        }
    }

    private void stroll(long now) {
        Ledge ledge = ledges.get(currentLedge);
        float target = x >= ledge.center() ? ledge.left : ledge.right;
        travelTo(currentLedge, target, false, now);
    }

    private boolean atHome() {
        return !ledges.isEmpty() && currentLedge == 0 && Math.abs(x - ledges.get(0).center()) < density * 3;
    }

    private void returnHome(long now) {
        if (atHome()) begin(Pose.WAITING, now, PAUSE_AT_HOME_MS);
        else travelTo(0, ledges.get(0).center(), false, now);
    }

    private void travelTo(int index, float target, boolean stroll, long now) {
        landingLedge = index;
        landingX = target;
        strollAfterLanding = stroll;
        if (index == currentLedge) {
            beginWalk(target, now);
            return;
        }
        Ledge ledge = ledges.get(currentLedge);
        float edge = target < x ? ledge.left : ledge.right;
        if (Math.abs(edge - x) < density * 5) beginHop(now);
        else beginWalk(edge, now);
    }

    private void beginWalk(float target, long now) {
        if (Math.abs(target - x) < density * 2) {
            begin(Pose.WAITING, now, playing ? 850 : PAUSE_AT_HOME_MS);
            return;
        }
        stand = 1f;
        tuck = 0f;
        plan(target, ledges.get(currentLedge).top);
        long time = (long) clamp(Math.abs(target - x) * 12 / density, 310, 2200);
        begin(Pose.WALKING, now, time);
    }

    private void beginHop(long now) {
        Ledge destination = ledges.get(landingLedge);
        plan(landingX, destination.top);
        float gap = (float) Math.hypot(endX - startX, endY - startY) / density;
        jumpHeight = Math.min(52, 13 + gap * 0.17f) * density;
        begin(Pose.HOPPING, now, (long) clamp(440 + 3 * gap, 460, 1250));
    }

    private void plan(float targetX, float targetY) {
        startX = x;
        startY = footY;
        endX = targetX;
        endY = targetY;
        turnFrom = Math.abs(face) < 0.15f ? turnTo : face;
        if (Math.abs(targetX - x) >= density) turnTo = targetX < x ? -1f : 1f;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!active || ledges.isEmpty()) return;
        if (isFocused() || isPressed()) {
            updateCatBounds();
            detail.setColor(isPressed() ? 0x80FFE5B7 : AlbumPalette.LIME);
            detail.setStrokeWidth(Math.max(1f, density));
            detail.setStyle(Paint.Style.STROKE);
            canvas.drawRoundRect(catBounds, 6 * density, 6 * density, detail);
        }
        float spread = 17f * unit * (1f - 0.22f * tuck);
        shadowBounds.set(x - spread, baseline - unit * 0.4f, x + spread, baseline + unit * 2.8f);
        canvas.drawOval(shadowBounds, shadow);
        canvas.save();
        canvas.translate(x, footY);
        canvas.scale(unit * face, unit);
        canvas.translate(-FACE_ORIGIN, -FEET);
        boolean landing = pose == Pose.DANCE_LANDING;
        rig.draw(canvas, stand, gait, tuck, landing ? landingStrideScale : 1f,
                pose == Pose.DANCING || landing ? dancePose : null);
        canvas.restore();
        if (reaction != null) drawReaction(canvas);
    }

    private void drawReaction(Canvas canvas) {
        float progress = reducedMotion ? 0.25f : clamp((float) (SystemClock.uptimeMillis() - reactionStarted)
                / reactionDuration, 0f, 1f);
        int alpha = reducedMotion ? 255 : (int) (255f * clamp((1f - progress) / 0.24f, 0f, 1f));
        float direction = face < 0f ? -1f : 1f;
        float high = footY - (35f + 7f * progress) * unit;
        detail.setStyle(Paint.Style.FILL);
        switch (reaction) {
            case PET:
                detail.setColor(0xFFFFAFC6);
                detail.setAlpha(alpha);
                heart(canvas, x + direction * 12 * unit, high, unit);
                break;
            case FEED:
                detail.setColor(0xFFFFBE67);
                detail.setAlpha((int) (alpha * clamp((0.58f - progress) * 3.4f, 0f, 1f)));
                spark(canvas, clamp(x + direction * (29f + 7f * (1f - progress)) * unit, 4f * unit, getWidth() - 4f * unit),
                        footY - 12f * unit, 3f * unit);
                break;
            case PLAY:
                detail.setColor(AlbumPalette.LIME);
                detail.setAlpha(alpha);
                float bounce = reducedMotion ? 0f : Math.abs((float) Math.sin(progress * Math.PI * 3));
                canvas.drawCircle(clamp(x + direction * (29f + progress * 9f) * unit, 4f * unit, getWidth() - 4f * unit),
                        baseline - (3f + 8f * bounce) * unit, 3.3f * unit, detail);
                break;
            case BRUSH:
                detail.setColor(0xFFF8DEAB);
                detail.setAlpha(alpha);
                spark(canvas, x - direction * 12f * unit, high, 4f * unit);
                spark(canvas, x - direction * 24f * unit, high + 5f * unit, 2.5f * unit);
                break;
            case CALL:
                detail.setColor(AlbumPalette.LIME);
                detail.setAlpha(alpha);
                detail.setStyle(Paint.Style.STROKE);
                detail.setStrokeWidth(1.1f * unit);
                float head = x + direction * 20f * unit;
                canvas.drawLine(head, high + 5f * unit, head, high - 1f * unit, detail);
                canvas.drawLine(head - 3f * unit, high + 6f * unit, head - 6f * unit, high + 1f * unit, detail);
                canvas.drawLine(head + 3f * unit, high + 6f * unit, head + 6f * unit, high + 1f * unit, detail);
                break;
            case NAP:
                detail.setColor(0xFFD9E0B1);
                detail.setAlpha(alpha);
                detail.setStyle(Paint.Style.STROKE);
                detail.setStrokeWidth(1.1f * unit);
                drawSleepMark(canvas, x + direction * 14f * unit, high + 8f * unit, 4f * unit);
                drawSleepMark(canvas, x + direction * 23f * unit, high + 3f * unit, 5f * unit);
                break;
        }
    }

    private void heart(Canvas canvas, float x, float y, float width) {
        symbol.reset();
        symbol.moveTo(x, y + 4f * width);
        symbol.cubicTo(x - 10f * width, y - 2f * width, x - 4f * width, y - 8f * width, x, y - 3f * width);
        symbol.cubicTo(x + 4f * width, y - 8f * width, x + 10f * width, y - 2f * width, x, y + 4f * width);
        symbol.close();
        canvas.drawPath(symbol, detail);
    }

    private void spark(Canvas canvas, float x, float y, float radius) {
        float inner = radius * 0.27f;
        symbol.reset();
        symbol.moveTo(x, y - radius);
        symbol.lineTo(x + inner, y - inner);
        symbol.lineTo(x + radius, y);
        symbol.lineTo(x + inner, y + inner);
        symbol.lineTo(x, y + radius);
        symbol.lineTo(x - inner, y + inner);
        symbol.lineTo(x - radius, y);
        symbol.lineTo(x - inner, y - inner);
        symbol.close();
        canvas.drawPath(symbol, detail);
    }

    private void drawSleepMark(Canvas canvas, float x, float y, float size) {
        symbol.reset();
        symbol.moveTo(x, y);
        symbol.lineTo(x + size, y);
        symbol.lineTo(x, y + size);
        symbol.lineTo(x + size, y + size);
        canvas.drawPath(symbol, detail);
    }

    private static float clamp(float value, float min, float max) { return Math.max(min, Math.min(max, value)); }
    private static float mix(float a, float b, float t) { return a + (b - a) * t; }
    private static float ease(float t) { return t * t * (3f - 2f * t); }

    /** Canvas adaptation of AsleepX's SVG rig and diagonal walking pose (MIT, see assets/roaming-cat). */
    private static final class CatRig {
        private static final int INK = 0xFF08150F;
        private static final int CREAM = 0xFFFFE5B7;
        private static final float[] BODY_ASLEEP = {11,31,10,23,16,18,25,18,33,18,36,22,43,23,
                48,24,50,29,46,34,42,40,16,40,11,36,9,34,11,31};
        private static final float[] BODY_AWAKE = {11,26,10,18,16,13,25,13,33,13,36,17,43,18,
                48,19,50,24,46,29,40,35,18,37,13,31,11,29,11,26};
        private static final float[] TAIL_ASLEEP = {13,31,5,34,10,40,22,39,30,39,39,39,44,36};
        private static final float[] TAIL_AWAKE = {13,26,5,28,2,21,5,16,6,13,9,14,8,17};
        private static final float[][] LEG_JOINTS = {{20,26,24,33,21,39}, {43,25,42,33,44,39},
                {20,26,16,33,18,39}, {43,25,46,33,44,39}};

        private final Path body = new Path();
        private final Path tail = new Path();
        private final Path head = new Path();
        private final Path eyes = new Path();
        private final Path[] legs = {new Path(), new Path(), new Path(), new Path()};
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        CatRig() {
            head.moveTo(40, 23);
            head.lineTo(40, 14);
            head.quadTo(40, 11, 42, 12);
            head.lineTo(46, 16);
            head.quadTo(48, 16, 50, 17);
            head.lineTo(54, 14);
            head.quadTo(56, 13, 56, 16);
            head.lineTo(56, 23);
            head.quadTo(58, 25, 55, 27);
            head.cubicTo(51, 31, 43, 30, 40, 26);
            head.close();
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        void draw(Canvas canvas, float awake, float time, float tuck, float strideScale, DancePose dance) {
            float stride = time / 620f;
            float sway = time == 0 ? 0 : (float) Math.sin(stride * Math.PI * 2) * strideScale;
            float lift = sway * 0.43f * awake - tuck * 0.8f;
            float tailCurl = sway * 1.7f * awake + tuck * 2.2f;
            float headDrop = 5f * (1f - awake);
            if (dance != null) {
                lift += dance.bodyDrop;
                tailCurl += dance.tailFlick;
                headDrop += dance.headDrop;
            }
            shapeBody(awake, lift);
            shapeTail(awake, tailCurl, lift);
            for (int i = 0; i < legs.length; i++) {
                float reach = dance == null ? 0f : dance.reach[i];
                float rise = dance == null ? 0f : dance.rise[i];
                shapeLeg(i, stride, awake, tuck, lift, reach, rise, strideScale);
            }

            drawAppendages(canvas, CREAM, 5.05f, awake);
            traceTorso(canvas, headDrop + lift, CREAM, 1.7f);
            drawAppendages(canvas, INK, 3.3f, awake);
            traceTorso(canvas, headDrop + lift, INK, 0f);
            drawFace(canvas, headDrop + lift, awake);
        }

        private void shapeBody(float awake, float lift) {
            body.reset();
            body.moveTo(point(BODY_ASLEEP, BODY_AWAKE, 0, awake), point(BODY_ASLEEP, BODY_AWAKE, 1, awake) + lift);
            for (int i = 2; i < 26; i += 6) {
                body.cubicTo(point(BODY_ASLEEP, BODY_AWAKE, i, awake), point(BODY_ASLEEP, BODY_AWAKE, i + 1, awake) + lift,
                        point(BODY_ASLEEP, BODY_AWAKE, i + 2, awake), point(BODY_ASLEEP, BODY_AWAKE, i + 3, awake) + lift,
                        point(BODY_ASLEEP, BODY_AWAKE, i + 4, awake), point(BODY_ASLEEP, BODY_AWAKE, i + 5, awake) + lift);
            }
            body.quadTo(point(BODY_ASLEEP, BODY_AWAKE, 26, awake), point(BODY_ASLEEP, BODY_AWAKE, 27, awake) + lift,
                    point(BODY_ASLEEP, BODY_AWAKE, 28, awake), point(BODY_ASLEEP, BODY_AWAKE, 29, awake) + lift);
            body.close();
        }

        private void shapeTail(float awake, float wag, float lift) {
            float unfurl = ease(clamp(awake * 1.35f, 0f, 1f));
            tail.reset();
            tail.moveTo(point(TAIL_ASLEEP, TAIL_AWAKE, 0, unfurl), point(TAIL_ASLEEP, TAIL_AWAKE, 1, unfurl) + lift);
            for (int i = 2; i < 14; i += 6) {
                tail.cubicTo(point(TAIL_ASLEEP, TAIL_AWAKE, i, unfurl), point(TAIL_ASLEEP, TAIL_AWAKE, i + 1, unfurl) + lift + wag * 0.3f,
                        point(TAIL_ASLEEP, TAIL_AWAKE, i + 2, unfurl), point(TAIL_ASLEEP, TAIL_AWAKE, i + 3, unfurl) + lift + wag * 0.6f,
                        point(TAIL_ASLEEP, TAIL_AWAKE, i + 4, unfurl), point(TAIL_ASLEEP, TAIL_AWAKE, i + 5, unfurl) + lift + wag);
            }
        }

        private void shapeLeg(int index, float stride, float awake, float tuck, float lift, float reach, float rise,
                              float strideScale) {
            float[] joint = LEG_JOINTS[index];
            float cycle = (stride + (index == 0 || index == 3 ? 0.5f : 0f)) % 1f;
            float swing = stride == 0 ? 0 : ease(cycle < 0.5f ? cycle * 2f : (1f - cycle) * 2f) * 2f - 1f;
            float raised = stride > 0 && cycle >= 0.5f ? (float) Math.sin((cycle - 0.5f) * Math.PI * 2) * 3.4f : 0f;
            float spread = swing * awake * strideScale;
            float folded = (1f - awake) * 5f + tuck * 6f;
            Path leg = legs[index];
            leg.reset();
            leg.moveTo(joint[0], joint[1] + (1f - awake) * 4f + lift);
            leg.quadTo(joint[2] + spread * 2.1f + reach * 0.45f, joint[3] - folded * 0.55f - rise * 0.3f,
                    joint[4] + spread * 5.5f + (index % 2 == 0 ? 2.4f : -1.7f) * tuck + reach,
                    joint[5] - raised * awake * strideScale - folded - rise);
        }

        private void drawAppendages(Canvas canvas, int color, float width, float awake) {
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(width);
            if (awake > 0.07f) for (Path leg : legs) canvas.drawPath(leg, paint);
            canvas.drawPath(tail, paint);
        }

        private void traceTorso(Canvas canvas, float headDrop, int color, float outline) {
            paint.setColor(color);
            paint.setStyle(outline > 0f ? Paint.Style.FILL_AND_STROKE : Paint.Style.FILL);
            paint.setStrokeWidth(outline);
            canvas.drawPath(body, paint);
            canvas.save();
            canvas.translate(0, headDrop);
            canvas.drawPath(head, paint);
            canvas.restore();
        }

        private void drawFace(Canvas canvas, float headDrop, float awake) {
            canvas.save();
            canvas.translate(0, headDrop);
            paint.setColor(CREAM);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(0.62f);
            canvas.drawLine(55.5f, 24.3f, 61f, 22.8f, paint);
            canvas.drawLine(55.5f, 25.3f, 61f, 25.4f, paint);
            if (awake < 0.38f) {
                canvas.drawLine(49.8f, 22.4f, 52.9f, 22.3f, paint);
            } else {
                eyes.reset();
                eyes.moveTo(48.8f, 21.6f);
                eyes.quadTo(51.1f, 19.9f, 53.6f, 21.5f);
                eyes.quadTo(51.6f, 23.4f, 48.8f, 21.6f);
                eyes.close();
                paint.setStyle(Paint.Style.FILL);
                canvas.drawPath(eyes, paint);
                paint.setColor(INK);
                canvas.drawCircle(52f, 21.5f, 0.72f, paint);
            }
            canvas.restore();
        }

        private float point(float[] asleep, float[] awake, int i, float t) { return mix(asleep[i], awake[i], t); }
    }
}

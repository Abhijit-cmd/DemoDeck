package com.dockbuddy.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** A cube-styled vertical fader: drag up and down to set the PC volume. */
public class VolumeTile extends View {

    public interface Listener {
        void onVolumeChosen(int level);
    }

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF bar = new RectF();
    private final RectF track = new RectF();
    private final float density;
    private final IconDrawable speaker = new IconDrawable("volume_up", "");
    private final IconDrawable muteIcon = new IconDrawable("mute", "");
    private int accent = Tile.ACCENT;
    private int level;
    private boolean muted;
    private boolean dragging;
    private Listener listener;

    public VolumeTile(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        bg.setColor(Tile.BG);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(density);
        rim.setColor(Tile.TRACK);
        text.setColor(Tile.TEXT);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Tile.font(c));
        updateDescription();
    }

    public void setListener(Listener l) { listener = l; }

    /** The color of the filled part of the fader. */
    public void setAccent(int color) {
        accent = color;
        invalidate();
    }

    public boolean isDragging() { return dragging; }

    public void setLevel(int level) {
        if (dragging) return;
        this.level = Math.max(0, Math.min(100, level));
        updateDescription();
        invalidate();
    }

    public void setMuted(boolean muted) {
        this.muted = muted;
        updateDescription();
        invalidate();
    }

    private void updateDescription() {
        setContentDescription("PC volume " + level + " percent" + (muted ? ", muted" : ""));
    }

    /** A widget wider than tall becomes a horizontal fader. */
    private boolean isHorizontal() { return getWidth() > getHeight(); }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        float pad = Tile.pad(density);
        rect.set(pad, pad, w - pad, h - pad);
        if (isHorizontal()) {
            float inset = Math.min(42 * density, rect.width() * 0.28f);
            track.set(rect.left + inset, rect.centerY() - 3 * density, rect.right - inset, rect.centerY() + 3 * density);
        } else {
            float inset = Math.min(34 * density, rect.height() * 0.33f);
            track.set(rect.centerX() - 3 * density, rect.top + inset, rect.centerX() + 3 * density, rect.bottom - inset);
        }
    }

    @Override protected void onDraw(Canvas c) {
        float r = Tile.radius(density);
        c.drawRoundRect(rect, r, r, bg);
        c.drawRoundRect(rect, r, r, rim);

        boolean horiz = isHorizontal();
        fill.setColor(Tile.TRACK);
        c.drawRoundRect(track, 3 * density, 3 * density, fill);
        float thumbX = horiz ? track.left + track.width() * level / 100f : track.centerX();
        float thumbY = horiz ? track.centerY() : track.bottom - track.height() * level / 100f;
        if (horiz) bar.set(track.left, track.top, thumbX, track.bottom);
        else bar.set(track.left, thumbY, track.right, track.bottom);
        fill.setColor(muted ? Tile.MUTED : accent);
        if (level > 0) c.drawRoundRect(bar, 3 * density, 3 * density, fill);
        c.drawCircle(thumbX, thumbY, (dragging ? 6 : 4.5f) * density, fill);

        float icon = Math.min(22 * density, Math.min(getWidth(), getHeight()) * 0.36f);
        text.setTextSize(Math.min(15 * density, Math.min(getWidth(), getHeight()) * 0.25f));
        IconDrawable d = muted ? muteIcon : speaker;
        if (horiz) {
            float left = (rect.left + track.left - icon) / 2f, top = rect.centerY() - icon / 2f;
            d.setBounds((int) left, (int) top, (int) (left + icon), (int) (top + icon));
            d.draw(c);
            c.drawText(level + "%", (track.right + rect.right) / 2f, rect.centerY() + text.getTextSize() * 0.35f, text);
        } else {
            float left = (getWidth() - icon) / 2f, top = (rect.top + track.top - icon) / 2f;
            d.setBounds((int) left, (int) top, (int) (left + icon), (int) (top + icon));
            d.draw(c);
            c.drawText(level + "%", rect.centerX(), (track.bottom + rect.bottom) / 2f + text.getTextSize() * 0.35f, text);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                moveTo(e);
                return true;
            case MotionEvent.ACTION_MOVE:
                moveTo(e);
                return true;
            case MotionEvent.ACTION_UP:
                moveTo(e);
                dragging = false;
                updateDescription();
                invalidate();
                if (listener != null) listener.onVolumeChosen(level);
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                invalidate();
                return true;
        }
        return super.onTouchEvent(e);
    }

    private void moveTo(MotionEvent e) {
        float frac;
        if (isHorizontal()) frac = (e.getX() - track.left) / Math.max(1, track.width());
        else frac = (track.bottom - e.getY()) / Math.max(1, track.height());
        level = Math.max(0, Math.min(100, Math.round(100f * frac)));
        invalidate();
    }
}

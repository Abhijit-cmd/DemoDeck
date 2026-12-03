package com.dockbuddy.app;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;

/** Full transport and seek controls, including from a very small tile or the deck menu. */
final class MediaPlayerView {
    private final Context context;
    private final MediaPanel.Summary summary;
    private final MediaPanel.TransportKey[] transport = new MediaPanel.TransportKey[3];
    private final SeekBar position;
    private final TextView elapsed, duration;
    private final LinearLayout progress;
    private final LinearLayout content;
    private final Button close;
    private MediaWidget.State state, dragTrack;

    MediaPlayerView(Context context, MediaWidget widget) {
        this.context = context;
        content = Ui.column(context);
        content.setBackgroundDrawable(MediaPanel.rounded(context, Tile.BG, 18));

        LinearLayout heading = new LinearLayout(context);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = label("Now Playing", Tile.TEXT, 17);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        heading.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        close = new Button(context);
        close.setText("Done");
        close.setAllCaps(false);
        close.setTextSize(13);
        close.setTextColor(Tile.ACCENT);
        heading.addView(close, new LinearLayout.LayoutParams(dp(76), dp(48)));
        content.addView(heading, Ui.matchWrap());

        summary = new MediaPanel.Summary(context, true);
        summary.arrange(dp(60), true, true, true);
        LinearLayout.LayoutParams summaryParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(72));
        summaryParams.topMargin = dp(5);
        content.addView(summary, summaryParams);

        progress = new LinearLayout(context);
        progress.setOrientation(LinearLayout.VERTICAL);
        position = new SeekBar(context);
        position.setContentDescription("Playback position");
        position.setPadding(dp(4), 0, dp(4), 0);
        tintPosition();
        position.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (!fromUser) return;
                elapsed.setText(clock(value));
                if (dragTrack == null) widget.seek(value);
            }

            @Override public void onStartTrackingTouch(SeekBar bar) { dragTrack = state; }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                if (dragTrack != null && dragTrack.isSameTrack(state)) widget.seek(bar.getProgress());
                dragTrack = null;
            }
        });
        progress.addView(position, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        LinearLayout times = new LinearLayout(context);
        elapsed = label("", Tile.MUTED, 12);
        duration = label("", Tile.MUTED, 12);
        duration.setGravity(Gravity.RIGHT);
        times.addView(elapsed, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        times.addView(duration, Ui.wrap());
        progress.addView(times, Ui.matchWrap());
        content.addView(progress, Ui.matchWrap());

        LinearLayout actions = new LinearLayout(context);
        actions.setGravity(Gravity.CENTER);
        for (int i = 0; i < transport.length; i++) {
            transport[i] = new MediaPanel.TransportKey(context, widget, i);
            actions.addView(transport[i], new LinearLayout.LayoutParams(0, dp(54), 1));
        }
        LinearLayout.LayoutParams actionParams = Ui.matchWrap();
        actionParams.topMargin = dp(10);
        content.addView(actions, actionParams);
    }

    Dialog createDialog() {
        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(true);
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.addView(content);
        dialog.setContentView(scroll);
        close.setOnClickListener(v -> dialog.dismiss());
        return dialog;
    }

    void show(Dialog dialog) {
        dialog.show();
        Window window = dialog.getWindow();
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        int width = Math.min(dp(440), context.getResources().getDisplayMetrics().widthPixels - dp(24));
        window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    void render(MediaWidget.State newState, Bitmap cover, boolean playing) {
        state = newState;
        summary.render(state, cover, playing);
        for (MediaPanel.TransportKey key : transport) key.render(state, playing);
        progress.setVisibility(state.duration > 0 ? View.VISIBLE : View.GONE);
        position.setEnabled(state.canSeek);
        if (dragTrack == null) {
            position.setMax(Math.max(1, state.duration));
            position.setProgress(state.position);
            elapsed.setText(clock(state.position));
        }
        duration.setText(clock(state.duration));
    }

    private void tintPosition() {
        Drawable bar = position.getProgressDrawable();
        if (bar instanceof LayerDrawable) {
            LayerDrawable layers = (LayerDrawable) bar.mutate();
            tint(layers.findDrawableByLayerId(android.R.id.background), 0xFF4B4755);
            tint(layers.findDrawableByLayerId(android.R.id.progress), Tile.ACCENT);
        }
        if (Build.VERSION.SDK_INT >= 16) tint(position.getThumb(), Tile.ACCENT);
    }

    private static void tint(Drawable drawable, int color) {
        if (drawable != null) drawable.mutate().setColorFilter(color, PorterDuff.Mode.SRC_IN);
    }

    private TextView label(String text, int color, int size) {
        TextView view = Ui.text(context, text, size);
        view.setTextColor(color);
        return view;
    }

    private int dp(int value) { return Ui.dp(context, value); }

    private static String clock(int seconds) {
        if (seconds >= 3600) {
            return String.format(Locale.getDefault(), "%d:%02d:%02d", seconds / 3600, seconds % 3600 / 60, seconds % 60);
        }
        return String.format(Locale.getDefault(), "%d:%02d", seconds / 60, seconds % 60);
    }
}

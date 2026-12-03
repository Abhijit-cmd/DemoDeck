package com.dockbuddy.app;

import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;
import android.view.View;

import org.json.JSONException;
import org.json.JSONObject;

/** The board and expanded player share the PC's media state and transport. */
final class MediaWidget extends DeckWidget {
    interface ArtworkListener { void onCoverChanged(Bitmap cover); }

    static final int PREVIOUS = 0, PLAY_PAUSE = 1, NEXT = 2;
    private static final String[] COMMANDS = {"prev", "playpause", "next"};
    private static final int MAX_ARTWORK_BYTES = 256 * 1024;

    private final MediaPanel panel;
    private final NeonPlayerView neonPlayer;
    private Dialog playerDialog;
    private MediaPlayerView player;
    private boolean started;
    private boolean neonVisible;
    private String desiredArtwork = "", requestedArtwork = "", cachedArtwork = "";
    private Bitmap cover;
    private long retryArtworkAfter;
    private long optimisticUntil;
    private boolean optimisticPlaying;
    private int playRequest;
    private State state = new State(false, null);
    private ArtworkListener artworkListener;

    MediaWidget(DeckHost host) {
        super(host);
        panel = new MediaPanel(host.context(), this);
        neonPlayer = new NeonPlayerView(host.context(), new NeonPlayerView.Listener() {
            @Override public void onTransport(int command) { control(command); }
            @Override public void onSeek(int seconds) { seek(seconds); }
            @Override public void onVolume(int level) {
                try { host.sendVolume(new JSONObject().put("level", level)); }
                catch (JSONException e) { host.toast(e.getMessage()); }
            }
            @Override public void onOpenPlayer() { showPlayer(); }
        });
        render();
    }

    @Override public View view() { return panel; }

    NeonPlayerView neonView() { return neonPlayer; }

    void setArtworkListener(ArtworkListener listener) {
        artworkListener = listener;
        listener.onCoverChanged(currentCover());
    }

    void setNeonVisible(boolean neonVisible) {
        this.neonVisible = neonVisible;
        loadArtwork();
    }

    @Override public void onVolume(int level, boolean muted) { neonPlayer.updateVolume(level, muted); }

    @Override public void onConfigChanged(Deck.Widget config, int cellPx) {
        super.onConfigChanged(config, cellPx);
        panel.setTint(color(Tile.BG));
        loadArtwork();
    }

    @Override public void onStart() {
        started = true;
        loadArtwork();
    }

    @Override public void onStop() {
        started = false;
        if (playerDialog != null) playerDialog.dismiss();
    }

    @Override public void onNowPlaying(JSONObject json) {
        State next = new State(true, json);
        if (!next.hasSession || !next.isSameTrack(state)) {
            optimisticUntil = 0;
            ++playRequest;
        }
        state = next;
        if (state.playing == optimisticPlaying) optimisticUntil = 0;
        if (!desiredArtwork.equals(next.artworkId)) {
            desiredArtwork = next.artworkId;
            retryArtworkAfter = 0;
        }
        loadArtwork();
        render();
    }

    void showPlayer() {
        if (!started || playerDialog != null) return;
        player = new MediaPlayerView(host.context(), this);
        playerDialog = player.createDialog();
        playerDialog.setOnDismissListener(dialog -> {
            playerDialog = null;
            player = null;
        });
        loadArtwork();
        render();
        player.show(playerDialog);
    }

    void control(int command) {
        if (!state.canRun(command)) return;
        boolean toggle = command == PLAY_PAUSE;
        int request = playRequest;
        if (toggle && state.hasSession) {
            request = ++playRequest;
            optimisticPlaying = !isPlaying();
            optimisticUntil = SystemClock.uptimeMillis() + 2500;
            render();
        }
        final int currentRequest = request;
        send(COMMANDS[command], () -> {
            if (toggle && currentRequest == playRequest) {
                optimisticUntil = 0;
                render();
            }
        });
    }

    void seek(int seconds) {
        if (state.canSeek) send("seekto:" + Math.max(0, Math.min(seconds, state.duration)), null);
    }

    private void send(String command, Runnable onFailure) {
        try {
            JSONObject body = new JSONObject().put("type", "media").put("value", command);
            host.api().post("/api/action", body, (json, error) -> {
                if (error == null && json != null && json.optBoolean("ok")) return;
                String message = json == null ? "Media control failed" : json.optString("error", "Media control failed");
                if (started) host.toast(error == null ? message : error);
                if (onFailure != null) onFailure.run();
            });
        } catch (JSONException e) {
            if (started) host.toast(e.getMessage());
            if (onFailure != null) onFailure.run();
        }
    }

    private void loadArtwork() {
        if (!started || (player == null && !neonVisible && panel.getVisibility() != View.VISIBLE)
                || desiredArtwork.isEmpty() || cachedArtwork.equals(desiredArtwork)
                || !requestedArtwork.isEmpty() || SystemClock.uptimeMillis() < retryArtworkAfter) return;
        final String id = desiredArtwork;
        requestedArtwork = id;
        host.api().getBytes("/api/nowplaying/artwork/" + id, MAX_ARTWORK_BYTES, data -> {
            requestedArtwork = "";
            if (id.equals(desiredArtwork)) {
                Bitmap bitmap = decodeCover(data);
                if (bitmap != null) {
                    cachedArtwork = id;
                    cover = bitmap;
                } else {
                    retryArtworkAfter = SystemClock.uptimeMillis() + 15000;
                }
                render();
            }
            loadArtwork();
        });
    }

    private static Bitmap decodeCover(byte[] data) {
        if (data == null) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (options.outWidth <= 0 || options.outHeight <= 0) return null;
        int edge = Math.max(options.outWidth, options.outHeight);
        options.inSampleSize = 1;
        while (edge / options.inSampleSize > 384) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        return BitmapFactory.decodeByteArray(data, 0, data.length, options);
    }

    private boolean isPlaying() {
        return SystemClock.uptimeMillis() < optimisticUntil ? optimisticPlaying : state.playing;
    }

    private Bitmap currentCover() { return cachedArtwork.equals(desiredArtwork) ? cover : null; }

    private void render() {
        Bitmap currentCover = currentCover();
        panel.render(state, currentCover, isPlaying());
        neonPlayer.render(state, currentCover, isPlaying());
        if (player != null) player.render(state, currentCover, isPlaying());
        if (artworkListener != null) artworkListener.onCoverChanged(currentCover);
    }

    static final class State {
        final String title, artist, app, status, artworkId;
        final boolean connected, hasSession, playing, canSeek;
        final int duration, position;
        private final boolean canPlayPause, canPrevious, canNext;

        State(boolean received, JSONObject json) {
            connected = json != null;
            status = json == null ? (received ? "disconnected" : "connecting") : json.optString("status", "none");
            hasSession = connected && !status.equals("none");
            playing = status.equals("playing");
            title = hasSession ? field(json, "title") : "";
            artist = hasSession ? field(json, "artist") : "";
            app = hasSession ? field(json, "app") : "";
            duration = hasSession ? Math.max(0, json.optInt("durationSeconds")) : 0;
            position = hasSession ? Math.min(duration, Math.max(0, json.optInt("positionSeconds"))) : 0;
            canSeek = duration > 0 && json.optBoolean("canSeek");
            canPlayPause = connected && json.optBoolean("canPlayPause", true);
            canPrevious = connected && json.optBoolean("canPrevious", true);
            canNext = connected && json.optBoolean("canNext", true);
            String id = hasSession ? field(json, "artworkId") : "";
            artworkId = id.matches("[A-Za-z0-9_-]{1,128}") ? id : "";
        }

        String displayTitle() {
            if (!title.isEmpty()) return title;
            if (hasSession) return "Untitled media";
            if (connected) return "No media playing";
            return status.equals("connecting") ? "Connecting to PC" : "PC disconnected";
        }

        String detail(boolean isPlaying) {
            if (!hasSession) return connected ? "Play something on your PC" : "";
            return join(artist, sourceAndStatus(isPlaying));
        }

        String sourceAndStatus(boolean isPlaying) {
            if (!hasSession) return "";
            String displayStatus = isPlaying ? "Playing" : (status.equals("stopped") ? "Stopped" : "Paused");
            return join(app, displayStatus);
        }

        boolean canRun(int command) {
            return command == PLAY_PAUSE ? canPlayPause : (command == PREVIOUS ? canPrevious : canNext);
        }

        boolean isSameTrack(State other) {
            return title.equals(other.title) && artist.equals(other.artist) && app.equals(other.app);
        }

        private static String field(JSONObject json, String key) {
            return json.isNull(key) ? "" : json.optString(key).trim();
        }

        private static String join(String left, String right) {
            if (left.isEmpty()) return right;
            if (right.isEmpty()) return left;
            return left + " · " + right;
        }
    }
}

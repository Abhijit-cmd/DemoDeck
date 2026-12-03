package com.dockbuddy.app;

import android.os.Handler;
import android.os.Looper;

/** Converts the PC's relative beat timing to the phone animation clock. */
final class BeatPoller {
    private static final int POLL_MS = 350;
    private static final int RETRY_MS = 4000;
    private static final int MAX_ROUND_TRIP_MS = 250;

    interface Listener { void onTiming(long nextBeatUptimeMs, int periodMs); }

    private final ApiClient api;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::read;
    private boolean active;
    private int generation;

    BeatPoller(ApiClient api, Listener listener) {
        this.api = api;
        this.listener = listener;
    }

    void setActive(boolean value) {
        if (active == value) return;
        active = value;
        generation++;
        handler.removeCallbacks(poll);
        if (active) handler.post(poll);
        else listener.onTiming(0, 0);
    }

    private void read() {
        int request = generation;
        api.getTimed("/api/beats", (data, sentAt, receivedAt) -> {
            if (!active || request != generation) return;
            if (data == null || !data.optBoolean("ready")) {
                listener.onTiming(0, 0);
            } else {
                int period = data.optInt("periodMs", 0);
                int untilBeat = data.optInt("toNextBeatMs", -1);
                long roundTrip = receivedAt - sentAt;
                if (period >= 280 && period <= 1100 && untilBeat >= 0 && untilBeat <= period
                        && roundTrip <= MAX_ROUND_TRIP_MS) {
                    listener.onTiming(sentAt + roundTrip / 2 + untilBeat, period);
                }
            }
            handler.postDelayed(poll, data == null ? RETRY_MS : POLL_MS);
        });
    }
}

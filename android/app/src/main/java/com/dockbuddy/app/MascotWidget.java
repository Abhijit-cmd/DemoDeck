package com.dockbuddy.app;

import android.view.MotionEvent;
import android.view.View;

import org.json.JSONObject;

/** Keeps the deck cat in sync with touches, button results, and PC playback. */
class MascotWidget extends DeckWidget {
    private final MascotTile tile;
    private final PetCareDialog petCare;
    private PetCareDialog.CareListener roamingReaction;
    private String lastTrack;

    MascotWidget(DeckHost host) {
        super(host);
        tile = new MascotTile(host.context());
        Prefs prefs = new Prefs(host.context());
        petCare = new PetCareDialog(host.context(), prefs, tile, action -> {
            if (roamingReaction != null) roamingReaction.onCare(action);
        });
        tile.setPetName(prefs.petName());
        tile.setPetLauncher(this::showPet);
        tile.setOnLongClickListener(view -> {
            petCare.showRename();
            return true;
        });
    }

    void showPet() { petCare.show(); }

    void quickPet() { petCare.care(PetCareDialog.Care.PET); }

    void setDeckFocused(boolean focused) { petCare.setDeckFocused(focused); }

    void setRoamingReaction(PetCareDialog.CareListener listener) { roamingReaction = listener; }

    void setScenic(boolean scenic) { tile.setScenic(scenic); }

    @Override public View view() { return tile; }

    @Override public void onConfigChanged(Deck.Widget config, int cellPx) {
        super.onConfigChanged(config, cellPx);
        tile.setColor(color(0x252238));
    }

    @Override public void onStart() { tile.start(); }

    @Override public void onStop() {
        petCare.close();
        tile.stop();
    }

    @Override public void onButtonResult(Deck.Button button, boolean ok) { if (ok) tile.cheer(); }

    @Override public void onNowPlaying(JSONObject nowPlaying) {
        if (nowPlaying == null || !"playing".equals(nowPlaying.optString("status"))) return;
        String title = nowPlaying.optString("title", "").trim();
        if (title.isEmpty()) return;

        String track = nowPlaying.optString("app", "") + '\0' + title + '\0'
                + nowPlaying.optString("artist", "");
        if (lastTrack != null && !lastTrack.equals(track)) tile.reactToTrack();
        lastTrack = track;
    }

    @Override public void onScreenTouch(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) tile.lookAt(e.getRawX(), e.getRawY());
        else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) tile.release();
    }
}

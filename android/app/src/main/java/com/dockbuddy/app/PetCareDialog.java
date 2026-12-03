package com.dockbuddy.app;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.NumberFormat;

/** A local space to spend time with and name the deck cat. */
final class PetCareDialog extends Dialog {
    private static final AlbumPalette PALETTE = AlbumPalette.DEFAULT;
    private static final int CREAM = AlbumPalette.CREAM, LIME = AlbumPalette.LIME, MUTED = 0xFFB9C5AF;
    private static final int COLUMNS = 3;

    private interface Reaction { void play(MascotTile cat); }

    interface CareListener { void onCare(Care action); }

    enum Care {
        PET("Pet", "pet", "pat", "pats", "Your cat purrs.", 0xFFFFA6CB, MascotTile::pet),
        FEED("Feed", "feed", "treat", "treats", "Your cat enjoys the treat.", 0xFFFFC879, MascotTile::feed),
        PLAY("Play", "play", "game", "games", "Your cat chases the ball.", LIME, MascotTile::play),
        BRUSH("Brush", "brush", "brush", "brushes", "Your cat leans into the brush.", 0xFFB1EAC4, MascotTile::brush),
        CALL("Call", "call", "call", "calls", "Your cat perks up at your call.", 0xFFF8DBA1, MascotTile::call),
        NAP("Nap", "nap", "nap", "naps", "Your cat curls up for a nap.", 0xFFD2CCF8, MascotTile::nap);

        final String label, key, singular, plural, feedback;
        final int color;
        final Reaction reaction;

        Care(String label, String key, String singular, String plural, String feedback, int color, Reaction reaction) {
            this.label = label;
            this.key = key;
            this.singular = singular;
            this.plural = plural;
            this.feedback = feedback;
            this.color = color;
            this.reaction = reaction;
        }
    }

    private final Context context;
    private final Prefs prefs;
    private final SharedPreferences progress;
    private final MascotTile deckCat;
    private final CareListener listener;
    private final Button[] careKeys = new Button[Care.values().length];
    private RoamingCatView avatar;
    private TextView catName;
    private AlertDialog nameEditor;
    private Care pendingCare;
    private boolean deckFocused;

    PetCareDialog(Context context, Prefs prefs, MascotTile deckCat, CareListener listener) {
        super(context);
        this.context = context;
        this.prefs = prefs;
        this.deckCat = deckCat;
        this.listener = listener;
        progress = context.getSharedPreferences("dockbuddy_pet", Context.MODE_PRIVATE);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCanceledOnTouchOutside(true);
        setOnDismissListener(dialog -> playPendingCare());
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout panel = Ui.column(context);
        panel.setPadding(dp(14), dp(10), dp(14), dp(14));
        panel.setBackgroundDrawable(surface(PALETTE.top, PALETTE.backdrop, PALETTE.rail, 16));

        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label("My pet", 20, CREAM);
        title.setPaintFlags(title.getPaintFlags() | android.graphics.Paint.FAKE_BOLD_TEXT_FLAG);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button rename = button(CREAM, 13);
        rename.setText("Rename");
        rename.setOnClickListener(v -> showRename());
        header.addView(rename, Ui.lp(dp(76), dp(48)));
        Button close = button(CREAM, 13);
        close.setText("Done");
        close.setOnClickListener(v -> dismiss());
        LinearLayout.LayoutParams closeSize = Ui.lp(dp(62), dp(48));
        closeSize.leftMargin = dp(6);
        header.addView(close, closeSize);
        panel.addView(header, Ui.matchWrap());

        LinearLayout stage = new LinearLayout(context);
        stage.setGravity(Gravity.CENTER_VERTICAL);
        stage.setBackgroundDrawable(surface(0xFF223426, PALETTE.bottom, PALETTE.edge, 12));
        avatar = new RoamingCatView(context, true);
        stage.addView(avatar, Ui.lp(dp(145), dp(104)));

        catName = label("", 24, CREAM);
        catName.setPadding(dp(7), 0, dp(10), 0);
        catName.setSingleLine(true);
        catName.setEllipsize(TextUtils.TruncateAt.END);
        stage.addView(catName, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams stageSize = Ui.matchWrap();
        stageSize.topMargin = dp(8);
        panel.addView(stage, stageSize);
        refreshName();

        Care[] actions = Care.values();
        for (int start = 0; start < actions.length; start += COLUMNS) {
            LinearLayout row = new LinearLayout(context);
            LinearLayout.LayoutParams rowSize = Ui.matchWrap();
            rowSize.topMargin = dp(start == 0 ? 9 : 6);
            panel.addView(row, rowSize);
            for (int i = start; i < Math.min(start + COLUMNS, actions.length); i++) {
                Care action = actions[i];
                Button key = button(action.color, 16);
                careKeys[i] = key;
                updateCount(action, key);
                key.setOnClickListener(v -> care(action, v));
                LinearLayout.LayoutParams keySize = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                key.setMinHeight(dp(56));
                keySize.leftMargin = dp(i == start ? 0 : 6);
                row.addView(key, keySize);
            }
        }
        avatar.setOnClickListener(v -> care(Care.PET, v));

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.addView(panel);
        setContentView(scroll);
    }

    @Override public void show() {
        super.show();
        Window window = getWindow();
        if (window == null) return;
        window.setWindowAnimations(0);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        int available = context.getResources().getDisplayMetrics().widthPixels - dp(20);
        window.setLayout(Math.max(1, Math.min(dp(430), available)), ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    @Override protected void onStart() {
        super.onStart();
        avatar.setActive(true);
    }

    @Override protected void onStop() {
        avatar.setActive(false);
        super.onStop();
    }

    void close() {
        deckFocused = false;
        pendingCare = null;
        if (nameEditor != null) nameEditor.dismiss();
        if (isShowing()) dismiss();
    }

    void setDeckFocused(boolean focused) {
        deckFocused = focused;
        playPendingCare();
    }

    void showRename() {
        if (nameEditor != null) return;
        EditText name = new EditText(context);
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        name.setHint("Name");
        name.setText(prefs.petName());
        name.setSelectAllOnFocus(true);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24)});
        LinearLayout form = Ui.column(context);
        form.addView(name, Ui.matchWrap());
        nameEditor = new AlertDialog.Builder(context).setTitle("Name your cat").setView(form)
                .setNegativeButton("Cancel", null).setPositiveButton("Save", (dialog, which) -> {
                    prefs.setPetName(name.getText().toString().trim());
                    refreshName();
                }).create();
        nameEditor.setOnDismissListener(dialog -> nameEditor = null);
        nameEditor.show();
    }

    private void refreshName() {
        String name = prefs.petName();
        deckCat.setPetName(name);
        if (catName != null) catName.setText(name.isEmpty() ? "Your cat" : name);
    }

    void care(Care action) { care(action, null); }

    private void care(Care action, View source) {
        progress.edit().putLong(action.key, progress.getLong(action.key, 0) + 1).apply();
        Button key = careKeys[action.ordinal()];
        if (key != null) updateCount(action, key);
        if (source != null) source.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        pendingCare = action;
        if (isShowing()) dismiss();
        else playPendingCare();
    }

    private void playPendingCare() {
        if (pendingCare == null || !deckFocused || isShowing()) return;
        Care action = pendingCare;
        pendingCare = null;
        action.reaction.play(deckCat);
        listener.onCare(action);
        if (Build.VERSION.SDK_INT >= 16 && deckCat.isShown()) deckCat.announceForAccessibility(action.feedback);
    }

    private void updateCount(Care action, Button key) {
        long count = progress.getLong(action.key, 0);
        String details = NumberFormat.getIntegerInstance().format(count) + " " + (count == 1 ? action.singular : action.plural);
        SpannableString label = new SpannableString(action.label + "\n" + details);
        int secondLine = action.label.length() + 1;
        label.setSpan(new RelativeSizeSpan(0.7f), secondLine, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new ForegroundColorSpan(MUTED), secondLine, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        key.setText(label);
        key.setContentDescription(action.label + ", " + details);
    }

    private TextView label(String text, int size, int color) {
        TextView view = Ui.text(context, text, size);
        view.setTypeface(Tile.font(context));
        view.setTextColor(color);
        return view;
    }

    private Button button(int color, int size) {
        Button key = new Button(context);
        key.setTextColor(color);
        key.setTextSize(size);
        key.setTypeface(Tile.font(context));
        key.setAllCaps(false);
        key.setGravity(Gravity.CENTER);
        key.setPadding(dp(5), 0, dp(5), 0);
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_pressed}, surface(PALETTE.rail, PALETTE.top, color, 9));
        background.addState(new int[]{android.R.attr.state_focused}, surface(0xFF263D2B, PALETTE.top, color, 9));
        background.addState(new int[0], surface(PALETTE.top, PALETTE.bottom, PALETTE.edge, 9));
        key.setBackgroundDrawable(background);
        return key;
    }

    private GradientDrawable surface(int top, int bottom, int stroke, int radius) {
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom});
        background.setCornerRadius(dp(radius));
        background.setStroke(dp(1), stroke);
        return background;
    }

    private int dp(int value) { return Ui.dp(context, value); }
}

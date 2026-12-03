package com.dockbuddy.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;

/** Shared look for every cube on the deck. */
final class Tile {
    private Tile() {}

    static final int INK = 0xFF101015;
    static final int BG = 0xFF201E26;
    static final int TRACK = 0xFF35303E;
    static final int ACCENT = 0xFFB19AFF;
    static final int TEXT = 0xFFF3F0F7;
    static final int MUTED = 0xFFB8B2C6;
    static final int GOOD = 0xFF43A047, WARN = 0xFFFB8C00, BAD = 0xFFE53935;

    private static Typeface typeface;

    static Typeface font(Context context) {
        if (typeface == null) {
            try {
                typeface = Typeface.createFromAsset(context.getAssets(), "type/SpaceGrotesk-Medium.ttf");
            } catch (RuntimeException e) {
                typeface = Typeface.DEFAULT;
            }
        }
        return typeface;
    }

    static int mix(int a, int b, float amount) {
        return Color.rgb(mixChannel(Color.red(a), Color.red(b), amount),
                mixChannel(Color.green(a), Color.green(b), amount),
                mixChannel(Color.blue(a), Color.blue(b), amount));
    }

    private static int mixChannel(int a, int b, float amount) {
        return Math.round(a + (b - a) * amount);
    }

    /** Gap between neighbouring cubes is twice this. */
    static float pad(float density) { return 4 * density; }

    static float radius(float density) { return 10 * density; }

    static int levelColor(int percent) {
        return percent < 60 ? GOOD : percent < 85 ? WARN : BAD;
    }
}

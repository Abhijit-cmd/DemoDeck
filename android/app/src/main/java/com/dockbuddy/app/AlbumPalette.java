package com.dockbuddy.app;

import android.graphics.Bitmap;
import android.graphics.Color;

/** Keeps the deck readable while letting the cover tint the light at its edge. */
final class AlbumPalette {
    static final int CREAM = 0xFFF8F2E5;
    static final int LIME = 0xFFC5FA25;
    static final AlbumPalette DEFAULT = new AlbumPalette(0xFFDFA44B);

    final int backdrop = 0xFF091711;
    final int glow = 0xFF13271B;
    final int top = 0xFF16261C;
    final int bottom = 0xFF0A1712;
    final int rail = 0xFF40533E;
    final int edge = 0xFF344737;
    final int highlight = 0xFFCBC5A2;
    final int secondGlow;

    private AlbumPalette(int light) {
        secondGlow = light;
    }

    static AlbumPalette from(Bitmap cover) {
        if (cover == null) return DEFAULT;
        final int bands = 12;
        float[] weights = new float[bands];
        float[] red = new float[bands], green = new float[bands], blue = new float[bands];
        float[] hsv = new float[3];
        for (int y = 0; y < 22; y++) {
            for (int x = 0; x < 22; x++) {
                int sample = cover.getPixel((2 * x + 1) * cover.getWidth() / 44,
                        (2 * y + 1) * cover.getHeight() / 44);
                if (Color.alpha(sample) < 128) continue;
                Color.colorToHSV(sample, hsv);
                if (hsv[1] < 0.16f || hsv[2] < 0.18f) continue;
                int band = Math.min(bands - 1, (int) (hsv[0] * bands / 360));
                float weight = hsv[1] * hsv[2] * (1 + hsv[1]);
                weights[band] += weight;
                red[band] += Color.red(sample) * weight;
                green[band] += Color.green(sample) * weight;
                blue[band] += Color.blue(sample) * weight;
            }
        }
        int strongest = 0;
        for (int i = 1; i < bands; i++) {
            if (weights[i] > weights[strongest]) strongest = i;
        }
        float weight = weights[strongest];
        if (weight < 1f) return DEFAULT;
        int tint = Color.rgb(Math.round(red[strongest] / weight), Math.round(green[strongest] / weight),
                Math.round(blue[strongest] / weight));
        return new AlbumPalette(Tile.mix(DEFAULT.secondGlow, tint, 0.28f));
    }
}

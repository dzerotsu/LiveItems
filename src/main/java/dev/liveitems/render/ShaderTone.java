package dev.liveitems.render;

import com.mojang.blaze3d.platform.NativeImage;

import dev.liveitems.pack.LiveDef;

/**
 * Shader packs light a figure with the full sun and then compress bright colours, which turns painted skin white.
 * For them every texture gets a second version with richer colours, above all in light warm tones.
 */
public final class ShaderTone {
    private ShaderTone() {}

    /** Without Iris the second version would only waste memory. */
    public static boolean possible() {
        return Iris.present();
    }

    /** Is a shader pack switched on right now? */
    static boolean active() {
        return Iris.shaders();
    }

    public static NativeImage apply(NativeImage source, LiveDef.Tone tone) {
        NativeImage out = new NativeImage(source.getWidth(), source.getHeight(), false);
        int w = source.getWidth();
        int[] pixels = source.getPixelsABGR();
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) out.setPixelABGR(x, y, color(pixels[y * w + x], tone.brightness(), tone.skin(), tone.color()));
        }
        return out;
    }

    /** @param c alpha, blue, green, red from the highest byte down */
    private static int color(int c, float bright, float warm, float rest) {
        float r = (c & 255) * bright, g = (c >> 8 & 255) * bright, b = (c >> 16 & 255) * bright;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        float gray = 0.3f * r + 0.59f * g + 0.11f * b, boost = rest;
        if (r > g && g >= b * 0.9f && max > 0) {
            // skin, but not gold, which is colourful enough
            float light = Math.clamp((max / 255 - 0.45f) * 4, 0f, 1f), pale = Math.clamp((0.5f - (max - min) / max) * 4, 0f, 1f);
            boost += (warm - rest) * light * pale;
        }
        // not so much that a channel would be cut off
        if (max > gray) boost = Math.min(boost, Math.max(1, (255 - gray) / (max - gray)));
        if (gray > min) boost = Math.min(boost, Math.max(1, gray / (gray - min)));
        return c & 0xFF000000 | channel(gray + (b - gray) * boost) << 16 | channel(gray + (g - gray) * boost) << 8 | channel(gray + (r - gray) * boost);
    }

    private static int channel(float v) {
        return Math.clamp(Math.round(v), 0, 255);
    }
}
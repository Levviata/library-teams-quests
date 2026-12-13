/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.theme;

import java.awt.Color;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The One Color theme: every flat color is the Minecraft theme's color moved by the same hue shift, saturation ratio and
 * brightness shift that takes the original base color ({@link #DEFAULT_BASE}, the fill of the quest window) to the chosen one.
 * With the default base the colors come out as they were.
 */
public final class OneColor {

    public static final int DEFAULT_BASE = 0xFF1F2228;
    /** The value that means "nothing" (a flat panel, no base color), as opposed to a key a theme leaves out. */
    public static final String NONE = "none";

    private OneColor() {}

    /** Moves a color the way the base color moved; the alpha is kept. */
    public static int shade(int base, int original) {
        float[] b = hsb(clampBase(base));
        float[] r = hsb(DEFAULT_BASE);
        float[] o = hsb(original);
        float h = o[0] + (b[0] - r[0]);
        h -= (float) Math.floor(h);
        float ratio = r[1] <= 0.001f ? 1f : Math.max(0f, Math.min(4f, b[1] / r[1]));
        float s = Math.max(0f, Math.min(1f, o[1] * ratio));
        float v = Math.max(0f, Math.min(1f, o[2] + (b[2] - r[2])));
        return (original & 0xFF000000) | Color.HSBtoRGB(h, s, v) & 0xFFFFFF;
    }

    private static int clampBase(int base) {
        float[] hsb = hsb(base);
        float v = Math.max(0.10f, Math.min(0.92f, hsb[2]));
        return 0xFF000000 | Color.HSBtoRGB(hsb[0], hsb[1], v) & 0xFFFFFF;
    }

    private static float[] hsb(int argb) {
        return Color.RGBtoHSB(argb >> 16 & 255, argb >> 8 & 255, argb & 255, null);
    }

    /** The values of the One Color theme for a base color: flat panels, flat buttons, no textures. */
    public static Map<String, String> derive(int base) {
        int fixed = clampBase(base);
        Map<String, String> out = new LinkedHashMap<>();
        out.put(Tok.BASE_COLOR.key, ThemeFile.hex(0xFF000000 | base & 0xFFFFFF));
        for (Tok t : Tok.values()) {
            if (t.ftb || t == Tok.BASE_COLOR) {
                continue;
            }
            switch (t.kind) {
                case TEXTURE -> out.put(t.key, NONE);
                case COLOR -> {
                    if (t.key.endsWith("_tint")) {
                        out.put(t.key, "#FFFFFFFF");
                    } else if (t.group.equals("Option values") || t.group.equals("Translation")) {
                        // These tell the value types apart (or warn about missing text), so the base color must not shift their hues.
                        out.put(t.key, t.fallback);
                    } else if (t == Tok.TEXT) {
                        float v = hsb(fixed)[2];
                        out.put(t.key, v > 0.62f ? "#FF1B1D1E" : t.fallback);
                    } else {
                        out.put(t.key, ThemeFile.hex(shade(base, ThemeFile.parseColor(t.fallback, 0xFF000000))));
                    }
                }
                default -> out.put(t.key, t.fallback);
            }
        }
        out.put(Tok.BUTTON_STYLE.key, "flat");
        return out;
    }

    /** The default One Color theme as a theme file. */
    public static ThemeFile theme(int base) {
        ThemeFile f = new ThemeFile();
        for (Map.Entry<String, String> e : derive(base).entrySet()) {
            f.general().put(e.getKey(), e.getValue());
        }
        return f;
    }
}

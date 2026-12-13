/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.util.Random;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.levviata.reflibquests.model.TextBox;

/** Draws a text object. Everything here is in map pixels at 100% zoom; the caller scales and places the box. */
@SideOnly(Side.CLIENT)
final class TextBoxRenderer {

    private static final Random RANDOM = new Random();
    private static final String SCRAMBLE = "abcdefghjknopqrsuvxyzABCDEFGHJKLMNOPQRSTUVWXYZ0123456789";

    static final TextBox.Measure MEASURE = new TextBox.Measure() {
        @Override
        public double width(char c, TextBox.Style s) {
            TextFonts.Face face = TextFonts.face(s.font(), s.bold(), s.italic());
            if (face != null) {
                return face.glyph(c).advance * (s.size() / (double) face.line());
            }
            FontRenderer fr = minecraftFont(s.font());
            boolean unicode = fr.getUnicodeFlag();
            fr.setUnicodeFlag(unicode || s.font().equals(TextFonts.UNICODE));
            double w = fr.getCharWidth(c) + (s.bold() ? 1 : 0);
            fr.setUnicodeFlag(unicode);
            return w * s.size() / 9.0;
        }

        @Override
        public double height(TextBox.Style s) {
            return s.size();
        }
    };

    private TextBoxRenderer() {}

    private static FontRenderer minecraftFont(String name) {
        Minecraft mc = Minecraft.getMinecraft();
        return name.equals(TextFonts.GALACTIC) ? mc.standardGalacticFontRenderer : mc.fontRenderer;
    }

    private static int argb(int color, int alpha) {
        return alpha << 24 | color & 0xFFFFFF;
    }

    /** The background and the text of a box of that size, its top left corner at the origin. */
    static void draw(TextBox box, double width, double height, float alphaScale) {
        GlStateManager.enableBlend();
        if (box.background() >= 0) {
            int a = Math.round(box.backgroundAlpha() * alphaScale);
            fill(0, 0, width, height, argb(box.background(), a));
        }
        String text = box.text();
        for (TextBox.Row row : box.layout(MEASURE, width)) {
            double x = row.x();
            for (int i = row.start(); i < row.end(); i++) {
                TextBox.Style s = box.styleAt(i);
                char c = text.charAt(i);
                double w = MEASURE.width(c, s);
                int alpha = Math.round(s.alpha() * alphaScale);
                // Minecraft's font renderer treats an alpha below 4 as opaque.
                if (alpha >= 4) {
                    // Characters of different sizes stand on the bottom of the line.
                    double y = row.top() + row.height() - s.size() * box.spacing() / 100.0;
                    glyph(c, s, x, y, w, argb(s.color(), alpha));
                    if (s.underline()) {
                        fill(x, y + s.size() * 0.95, x + w, y + s.size() * 1.06, argb(s.color(), alpha));
                    }
                    if (s.strikethrough()) {
                        fill(x, y + s.size() * 0.42, x + w, y + s.size() * 0.53, argb(s.color(), alpha));
                    }
                }
                x += w;
            }
        }
    }

    private static void glyph(char c, TextBox.Style s, double x, double y, double width, int argb) {
        if (c == ' ') {
            return;
        }
        char shown = c;
        TextFonts.Face face = TextFonts.face(s.font(), s.bold(), s.italic());
        if (face != null) {
            double scale = s.size() / (double) face.line();
            double squeeze = 1;
            if (s.obfuscated()) {
                shown = SCRAMBLE.charAt(RANDOM.nextInt(SCRAMBLE.length()));
                int advance = face.glyph(shown).advance;
                squeeze = advance <= 0 ? 1 : width / (advance * scale);
            }
            TextFonts.Glyph glyph = face.glyph(shown);
            if (s.shadow()) {
                double off = s.size() / 9.0;
                TextFonts.draw(face, glyph, x + off, y + off, scale, squeeze, argb & 0xFF000000 | (argb & 0xFCFCFC) >> 2);
            }
            TextFonts.draw(face, glyph, x, y, scale, squeeze, argb);
            return;
        }
        FontRenderer fr = minecraftFont(s.font());
        boolean unicode = fr.getUnicodeFlag();
        fr.setUnicodeFlag(unicode || s.font().equals(TextFonts.UNICODE));
        String codes = (s.italic() ? "§o" : "") + (s.bold() ? "§l" : "") + (s.obfuscated() ? "§k" : "");
        GlStateManager.pushMatrix();
        GlStateManager.translate(x, y, 0);
        double k = s.size() / 9.0;
        GlStateManager.scale(k, k, 1);
        fr.drawString(codes + shown, 0, 0, argb, s.shadow());
        GlStateManager.popMatrix();
        GlStateManager.enableBlend();
        fr.setUnicodeFlag(unicode);
    }

    /** A filled rectangle with edges that need not be whole numbers. */
    static void fill(double x0, double y0, double x1, double y1, int argb) {
        GlStateManager.pushMatrix();
        GlStateManager.translate(x0, y0, 0);
        GlStateManager.scale((x1 - x0) / 256.0, (y1 - y0) / 256.0, 1);
        Gui.drawRect(0, 0, 256, 256, argb);
        GlStateManager.popMatrix();
        GlStateManager.enableBlend();
        GlStateManager.color(1f, 1f, 1f, 1f);
    }
}

/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.annotation.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.ResourcePackRepository;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import org.lwjgl.opengl.GL11;

/**
 * The fonts of text objects: Minecraft's own, and the {@code .ttf} and {@code .otf} files that the enabled resource packs
 * hold in {@code assets/reflibquests/fonts/}. The packs are read directly, because the resource manager cannot list files
 * and does not take capitals in their names. A font's name is its file name.
 */
@SideOnly(Side.CLIENT)
final class TextFonts {

    static final String UNICODE = "unicode";
    static final String GALACTIC = "galactic";
    static final String FOLDER = "assets/reflibquests/fonts/";

    private static final long RESCAN_MS = 1000;
    private static final long MAX_FONT_BYTES = 20L << 20;
    /** The height, in texture pixels, that resource pack fonts are drawn at. */
    private static final int RASTER = 48;
    private static final int PAD = 12;
    private static final int PAGE = 1024;

    private static final Map<String, byte[]> FILES = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private static final Map<String, Face> FACES = new HashMap<>();
    private static final List<DynamicTexture> PAGES = new ArrayList<>();
    private static int penX;
    private static int penY;
    private static boolean dirty;
    private static List<String> scanned = new ArrayList<>();
    private static long scannedAt;

    private TextFonts() {}

    /** Every font name to choose from; "" is Minecraft's default. */
    static List<String> names() {
        refresh();
        List<String> out = new ArrayList<>();
        out.add("");
        out.add(UNICODE);
        out.add(GALACTIC);
        out.addAll(FILES.keySet());
        return out;
    }

    static String label(String name) {
        if (name.isEmpty()) {
            return "Minecraft";
        }
        if (name.equals(UNICODE)) {
            return "Unicode";
        }
        if (name.equals(GALACTIC)) {
            return "Enchanting Table";
        }
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static void refresh() {
        long now = System.currentTimeMillis();
        if (now - scannedAt < RESCAN_MS) {
            return;
        }
        scannedAt = now;
        ResourcePackRepository repository = Minecraft.getMinecraft().getResourcePackRepository();
        List<String> packs = new ArrayList<>();
        for (ResourcePackRepository.Entry entry : repository.getRepositoryEntries()) {
            packs.add(entry.getResourcePackName());
        }
        if (packs.equals(scanned)) {
            return;
        }
        scanned = packs;
        FILES.clear();
        FACES.clear();
        for (DynamicTexture page : PAGES) {
            page.deleteGlTexture();
        }
        PAGES.clear();
        penX = 0;
        penY = 0;
        // A later pack in the list wins, as it does for textures.
        for (String pack : packs) {
            read(new File(repository.getDirResourcepacks(), pack));
        }
    }

    private static boolean isFont(String file) {
        String name = file.toLowerCase(Locale.ROOT);
        return (name.endsWith(".ttf") || name.endsWith(".otf")) && com.levviata.reflibquests.model.TextBox.validFont(file);
    }

    private static void read(File pack) {
        try {
            if (pack.isDirectory()) {
                File[] files = new File(pack, FOLDER).listFiles();
                for (File f : files == null ? new File[0] : files) {
                    if (f.isFile() && isFont(f.getName()) && f.length() <= MAX_FONT_BYTES) {
                        FILES.put(f.getName(), Files.readAllBytes(f.toPath()));
                    }
                }
                return;
            }
            try (ZipFile zip = new ZipFile(pack)) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry e = entries.nextElement();
                    String path = e.getName();
                    if (e.isDirectory() || !path.startsWith(FOLDER) || e.getSize() > MAX_FONT_BYTES) {
                        continue;
                    }
                    String file = path.substring(FOLDER.length());
                    if (file.indexOf('/') < 0 && isFont(file)) {
                        try (InputStream in = zip.getInputStream(e)) {
                            FILES.put(file, readAll(in));
                        }
                    }
                }
            }
        } catch (IOException ex) {
            org.apache.logging.log4j.LogManager.getLogger("reflibquests").warn("Cannot read the fonts of {}", pack, ex);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n; (n = in.read(buffer)) >= 0; ) {
            out.write(buffer, 0, n);
            if (out.size() > MAX_FONT_BYTES) {
                throw new IOException("font file is too large");
            }
        }
        return out.toByteArray();
    }

    /** A glyph's place on a page, and how far the pen moves after it, in raster pixels. */
    static final class Glyph {
        private final DynamicTexture page;
        private final int u;
        private final int v;
        private final int w;
        private final int h;
        final int advance;

        private Glyph(DynamicTexture page, int u, int v, int w, int h, int advance) {
            this.page = page;
            this.u = u;
            this.v = v;
            this.w = w;
            this.h = h;
            this.advance = advance;
        }
    }

    static final class Face {
        private final Font font;
        private final FontMetrics metrics;
        private final Map<Character, Glyph> glyphs = new HashMap<>();

        private Face(Font font) {
            this.font = font;
            Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
            this.metrics = g.getFontMetrics(font);
            g.dispose();
        }

        /** Raster pixels per line. */
        int line() {
            return Math.max(1, metrics.getAscent() + metrics.getDescent());
        }

        Glyph glyph(char c) {
            return glyphs.computeIfAbsent(c, this::draw);
        }

        private Glyph draw(char c) {
            int advance = Math.max(0, metrics.charWidth(c));
            int w = Math.min(PAGE, advance + 2 * PAD);
            int h = Math.min(PAGE, line() + 2 * PAD);
            BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = image.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g.setFont(font);
            g.setColor(Color.WHITE);
            g.drawString(String.valueOf(c), PAD, PAD + metrics.getAscent());
            g.dispose();
            if (penX + w > PAGE) {
                penX = 0;
                penY += h;
            }
            if (PAGES.isEmpty() || penY + h > PAGE) {
                PAGES.add(new DynamicTexture(PAGE, PAGE));
                penX = 0;
                penY = 0;
            }
            DynamicTexture page = PAGES.get(PAGES.size() - 1);
            image.getRGB(0, 0, w, h, page.getTextureData(), penY * PAGE + penX, PAGE);
            Glyph glyph = new Glyph(page, penX, penY, w, h, advance);
            penX += w;
            dirty = true;
            return glyph;
        }
    }

    /** The resource pack font of that name, or null when this player's packs have none (Minecraft's is used then). */
    @Nullable
    static Face face(String name, boolean bold, boolean italic) {
        refresh();
        byte[] bytes = FILES.get(name);
        if (bytes == null) {
            return null;
        }
        String key = name + '|' + bold + italic;
        if (!FACES.containsKey(key)) {
            Face face = null;
            try {
                int style = (bold ? Font.BOLD : 0) | (italic ? Font.ITALIC : 0);
                Font base = Font.createFont(Font.TRUETYPE_FONT, new java.io.ByteArrayInputStream(bytes));
                face = new Face(base.deriveFont(style, (float) RASTER));
            } catch (FontFormatException | IOException ex) {
                org.apache.logging.log4j.LogManager.getLogger("reflibquests").warn("Cannot read the font {}", name, ex);
            }
            FACES.put(key, face);
        }
        return FACES.get(key);
    }

    /** Draws one glyph with its pen position at (x, y), y being the top of the line. */
    static void draw(Face face, Glyph glyph, double x, double y, double scale, double squeeze, int argb) {
        boolean upload = dirty;
        if (upload) {
            for (DynamicTexture page : PAGES) {
                page.updateDynamicTexture();
                GlStateManager.bindTexture(page.getGlTextureId());
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            }
            dirty = false;
        }
        GlStateManager.bindTexture(glyph.page.getGlTextureId());
        GlStateManager.enableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.color((argb >> 16 & 255) / 255f, (argb >> 8 & 255) / 255f, (argb & 255) / 255f, (argb >>> 24) / 255f);
        double x0 = x - PAD * scale * squeeze;
        double y0 = y - PAD * scale;
        double x1 = x0 + glyph.w * scale * squeeze;
        double y1 = y0 + glyph.h * scale;
        double u0 = glyph.u / (double) PAGE;
        double v0 = glyph.v / (double) PAGE;
        double u1 = (glyph.u + glyph.w) / (double) PAGE;
        double v1 = (glyph.v + glyph.h) / (double) PAGE;
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
        buf.pos(x0, y1, 0).tex(u0, v1).endVertex();
        buf.pos(x1, y1, 0).tex(u1, v1).endVertex();
        buf.pos(x1, y0, 0).tex(u1, v0).endVertex();
        buf.pos(x0, y0, 0).tex(u0, v0).endVertex();
        tess.draw();
        GlStateManager.color(1f, 1f, 1f, 1f);
    }
}

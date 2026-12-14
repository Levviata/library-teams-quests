/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import javax.annotation.Nullable;

import net.minecraft.client.gui.toasts.GuiToast;
import net.minecraft.client.gui.toasts.IToast;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
final class QuestToast implements IToast {

    private static final ResourceLocation TEXTURE = new ResourceLocation("textures/gui/toasts.png");
    private static final long SHOW_MS = 5000L;
    private static final long TITLE_MS = 2000L;
    private static final long FADE_MS = 300L;

    static int live;

    private final String title;
    private final String subtitle;
    @Nullable
    private final ItemStack icon;

    @Nullable
    net.minecraftforge.fluids.Fluid fluid;

    /** The task a quest's icon is linked to; drawn in place of {@link #icon} when set. */
    @Nullable
    com.levviata.reflibquests.model.Definitions.Task task;

    private final boolean info;

    int titleColor = 0xFFFF55;

    private boolean blocked;

    static QuestToast blocked(String text) {
        QuestToast t = new QuestToast("", text, null, true);
        t.blocked = true;
        return t;
    }

    QuestToast(String title, String subtitle, @Nullable ItemStack icon) {
        this(title, subtitle, icon, false);
    }

    QuestToast(String title, String subtitle, @Nullable ItemStack icon, boolean info) {
        this.title = title;
        this.subtitle = subtitle;
        this.icon = icon;
        this.info = info;
    }

    @Override
    public Visibility draw(GuiToast gui, long delta) {
        if (blocked) {
            net.minecraft.client.gui.FontRenderer bfr = gui.getMinecraft().fontRenderer;
            java.util.List<String> blockedLines = bfr.listFormattedStringToWidth(subtitle, 124);
            if (blockedLines.size() > 6) {
                blockedLines = blockedLines.subList(0, 6);
            }
            int bh = Math.max(32, blockedLines.size() * 10 + 12);
            drawFrame(gui, bh);
            drawNoSign(17, bh / 2, 8);
            int by = (bh - blockedLines.size() * 10 + 1) / 2;
            for (String line : blockedLines) {
                bfr.drawStringWithShadow(line, 32, by, 0xFFFFFF55);
                by += 10;
            }
            return delta >= SHOW_MS ? Visibility.HIDE : Visibility.SHOW;
        }
        if (info) {
            drawFrame(gui, 32);
            GlStateManager.color(1f, 1f, 1f, 1f);
            Ui.questsGui("info", 9, 8, 16, 16, 0xFF4DA6FF);
            Ui.drawText(gui.getMinecraft().fontRenderer, title, 30, 7, 0xFFFFFF55, 124);
            Ui.drawText(gui.getMinecraft().fontRenderer, subtitle, 30, 18, 0xFFFFFFFF, 124);
            return delta >= SHOW_MS ? Visibility.HIDE : Visibility.SHOW;
        }
        net.minecraft.client.gui.FontRenderer fr = gui.getMinecraft().fontRenderer;

        java.util.List<String> nameLines = fr.listFormattedStringToWidth(subtitle, 118);
        boolean sequential = nameLines.size() > 1;
        boolean namePhase = sequential && delta >= TITLE_MS;
        java.util.List<String> lines = sequential
                ? (namePhase ? nameLines : fr.listFormattedStringToWidth(title, 118))
                : new java.util.ArrayList<>();
        if (!sequential) {
            lines.add(title);
            if (!subtitle.isEmpty()) {
                lines.add(subtitle);
            }
        }
        int h = Math.max(32, lines.size() * 10 + 12);
        drawFrame(gui, h);
        float fade = 1f;
        if (sequential) {
            fade = delta < TITLE_MS - FADE_MS ? 1f
                    : delta < TITLE_MS ? (TITLE_MS - delta) / (float) FADE_MS
                    : delta < TITLE_MS + FADE_MS ? (delta - TITLE_MS) / (float) FADE_MS : 1f;
        }
        int alpha = Math.max(4, Math.min(255, Math.round(fade * 255)));
        GlStateManager.enableBlend();
        int ty = (h - lines.size() * 10 + 1) / 2;
        for (int i = 0; i < lines.size(); i++) {
            boolean isTitle = !sequential ? i == 0 : !namePhase;
            int rgb = isTitle ? titleColor : 0xFFFFFF;
            fr.drawStringWithShadow(lines.get(i), 30, ty, alpha << 24 | rgb);
            ty += 10;
        }
        if (task != null) {
            GlStateManager.color(1f, 1f, 1f, 1f);
            QuestBookWidget.drawTaskLook(task, 8, (h - 16) / 2, 16);
            GlStateManager.disableBlend();
        } else if (QuestArt.taskFluid(fluid, 8, (h - 16) / 2, 16)) {
            GlStateManager.disableBlend();
        } else if (icon != null && !icon.isEmpty()) {
            RenderHelper.enableGUIStandardItemLighting();
            gui.getMinecraft().getRenderItem().renderItemAndEffectIntoGUI(icon, 8, (h - 16) / 2);
            RenderHelper.disableStandardItemLighting();
        }
        if (delta >= SHOW_MS + (sequential ? TITLE_MS : 0)) {
            live = Math.max(0, live - 1);
            return Visibility.HIDE;
        }
        return Visibility.SHOW;
    }

    /**
     * Minecraft's own toast background, {@code h} tall: the top and bottom of the vanilla card with its middle row repeated, so
     * every toast (quest, notice, blocked) shares the one look and a toast with more lines just grows.
     */
    private static void drawFrame(GuiToast gui, int h) {
        gui.getMinecraft().getTextureManager().bindTexture(TEXTURE_TOASTS);
        GlStateManager.color(1f, 1f, 1f, 1f);
        int top = Math.min(h, 28);
        gui.drawTexturedModalRect(0, 0, 0, 0, 160, top);
        for (int y = top; y < h - 4; y++) {
            gui.drawTexturedModalRect(0, y, 0, 28, 160, 1);
        }
        if (h > top) {
            gui.drawTexturedModalRect(0, h - 4, 0, 28, 160, 4);
        }
    }

    private static void drawNoSign(double cx, double cy, double r) {
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.color(1f, 0.15f, 0.1f, 1f);
        org.lwjgl.opengl.GL11.glLineWidth(2.2f);
        net.minecraft.client.renderer.Tessellator tess = net.minecraft.client.renderer.Tessellator.getInstance();
        net.minecraft.client.renderer.BufferBuilder bb = tess.getBuffer();
        bb.begin(org.lwjgl.opengl.GL11.GL_LINE_LOOP, net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION);
        for (int i = 0; i < 28; i++) {
            double a = i / 28.0 * Math.PI * 2;
            bb.pos(cx + Math.cos(a) * r, cy + Math.sin(a) * r, 0).endVertex();
        }
        tess.draw();
        bb.begin(org.lwjgl.opengl.GL11.GL_LINES, net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION);
        bb.pos(cx - r * 0.7, cy + r * 0.7, 0).endVertex();
        bb.pos(cx + r * 0.7, cy - r * 0.7, 0).endVertex();
        tess.draw();
        GlStateManager.color(1f, 1f, 1f, 1f);
        GlStateManager.enableTexture2D();
    }
}

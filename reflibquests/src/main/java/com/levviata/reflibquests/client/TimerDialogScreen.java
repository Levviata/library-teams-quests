/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.io.IOException;
import java.util.function.Consumer;

import javax.annotation.Nullable;

import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import org.lwjgl.input.Keyboard;

import com.levviata.reflib.gui.Rect;
import com.levviata.reflibquests.model.EmergencyStore;

/**
 * Sets the timer of emergency item entries as days, hours, minutes and seconds. "Use General" takes the timer off the
 * entries, so they follow the general cooldown again; 0 in every field means no cooldown.
 */
@SideOnly(Side.CLIENT)
final class TimerDialogScreen extends GuiScreen {

    private static final String[] LABELS = {"Days", "Hours", "Minutes", "Seconds"};
    private static final int W = 232;
    private static final int H = 92;

    private final GuiScreen parent;
    private final String title;
    private final Consumer<Long> accepted;
    private final TextEditor[] fields = new TextEditor[4];
    private int focus;

    /**
     * @param seconds the timer to start from, or null for an entry that follows the general cooldown
     * @param accepted called with the chosen seconds, or with null when the timer is taken off
     */
    TimerDialogScreen(GuiScreen parent, String title, @Nullable Long seconds, long generalSeconds, Consumer<Long> accepted) {
        this.parent = parent;
        this.title = title;
        this.accepted = accepted;
        long total = Math.max(0, seconds == null ? generalSeconds : seconds);
        long[] parts = {total / 86400, total / 3600 % 24, total / 60 % 60, total % 60};
        for (int i = 0; i < 4; i++) {
            fields[i] = new TextEditor(String.valueOf(parts[i]), 7);
        }
        fields[0].selectAll();
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void initGui() {
        super.initGui();
        Keyboard.enableRepeatEvents(true);
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        super.onGuiClosed();
    }

    private Rect box() {
        return new Rect((width - W) / 2, (height - H) / 2, W, H);
    }

    private Rect fieldRect(Rect b, int i) {
        int w = (W - 16 - 3 * 6) / 4;
        return new Rect(b.x() + 8 + i * (w + 6), b.y() + 34, w, 14);
    }

    private Rect okRect(Rect b) {
        return new Rect(b.x() + b.width() - 8 - Ui.DIALOG_W, b.y() + b.height() - 26, Ui.DIALOG_W, Ui.DIALOG_H);
    }

    private Rect noRect(Rect b) {
        Rect ok = okRect(b);
        return new Rect(ok.x() - 4 - Ui.DIALOG_W, ok.y(), Ui.DIALOG_W, Ui.DIALOG_H);
    }

    private Rect generalRect(Rect b) {
        return new Rect(b.x() + 8, b.y() + b.height() - 26, 78, Ui.DIALOG_H);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        Ui.drawBehind(parent, this, partialTicks);
        drawDefaultBackground();
        Rect b = box();
        Ui.shadow(b);
        Ui.popup(b);
        fontRenderer.drawStringWithShadow(title, b.x() + 8, b.y() + 7, 0xFFFFFF);
        Rect info = new Rect(b.x() + 8 + fontRenderer.getStringWidth(title) + 2, b.y() + 6, 10, 10);
        Ui.infoBox(info, info.contains(mouseX, mouseY));
        Ui.questsGui("info", info.x() + 1, info.y() + 1, 8, 8, 0xFFFFFFFF);
        for (int i = 0; i < 4; i++) {
            Rect f = fieldRect(b, i);
            fontRenderer.drawStringWithShadow(LABELS[i], f.x() + 1, f.y() - 10, 0xCCCCCC);
            Ui.field(f, fields[i], i == focus, null);
        }
        Rect general = generalRect(b);
        Ui.vanillaButton(general, general.contains(mouseX, mouseY));
        fontRenderer.drawStringWithShadow("Use General", general.x() + 6, general.y() + 6, general.contains(mouseX, mouseY) ? Ui.HOVER_TEXT : 0xFFFFFFFF);
        Rect ok = okRect(b);
        Rect no = noRect(b);
        Ui.dialogButton(ok, true, ok.contains(mouseX, mouseY));
        Ui.dialogButton(no, false, no.contains(mouseX, mouseY));
        if (info.contains(mouseX, mouseY)) {
            drawHoveringText(java.util.List.of("Days, hours, minutes and seconds before the entry can be claimed again.",
                    "\u00a77All fields at 0 means no cooldown.",
                    "\u00a77Use General makes the entry follow the general cooldown."), mouseX, mouseY);
        }
    }

    private long seconds() {
        long total = 0;
        long[] unit = {86400, 3600, 60, 1};
        for (int i = 0; i < 4; i++) {
            String text = fields[i].text().replaceAll("[^0-9]", "");
            long n = 0;
            if (!text.isEmpty()) {
                try {
                    n = Math.max(0, Long.parseLong(text));
                } catch (NumberFormatException ex) {
                    n = 0;
                }
            }
            total += Math.min(n, EmergencyStore.MAX_SECONDS) * unit[i];
        }
        return Math.min(total, EmergencyStore.MAX_SECONDS);
    }

    private void accept() {
        long total = seconds();
        mc.displayGuiScreen(parent);
        accepted.accept(total);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) throws IOException {
        Rect b = box();
        if (button != 0) {
            return;
        }
        if (okRect(b).contains(mouseX, mouseY)) {
            accept();
            return;
        }
        if (generalRect(b).contains(mouseX, mouseY)) {
            mc.displayGuiScreen(parent);
            accepted.accept(null);
            return;
        }
        if (noRect(b).contains(mouseX, mouseY) || !b.contains(mouseX, mouseY)) {
            mc.displayGuiScreen(parent);
            return;
        }
        for (int i = 0; i < 4; i++) {
            if (fieldRect(b, i).contains(mouseX, mouseY)) {
                focus = i;
                fields[i].selectAll();
            }
        }
    }

    @Override
    protected void keyTyped(char typed, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parent);
        } else if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
            accept();
        } else if (keyCode == Keyboard.KEY_TAB) {
            focus = (focus + (isShiftKeyDown() ? 3 : 1)) % 4;
            fields[focus].selectAll();
        } else {
            RewardTablesScreen.typeInto(fields[focus], typed, keyCode, true);
        }
    }
}

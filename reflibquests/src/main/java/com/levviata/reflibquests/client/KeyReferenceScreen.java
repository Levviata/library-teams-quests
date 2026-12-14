/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import com.levviata.reflib.gui.Rect;

@SideOnly(Side.CLIENT)
final class KeyReferenceScreen extends GuiScreen {

    private static final int ROW = 10;
    private static final int KEY_COLOR = 0xFFD8DEE9;
    private static final int ACTION_COLOR = 0xFFA8ACAF;

    private final GuiScreen parent;
    private int scroll;
    private boolean dragging;
    private int contentHeight;

    KeyReferenceScreen(GuiScreen parent) {
        this.parent = parent;
    }

    private static String[][] lines() {
        return new String[][] {
            {"General Controls"},
            {BookKeys.label(BookKeys.ZOOM_OUT), "Zoom Out"},
            {BookKeys.label(BookKeys.ZOOM_IN), "Zoom In"},
            {BookKeys.label(BookKeys.ZOOM_RESET), "Reset Zoom"},
            {BookKeys.label(BookKeys.NEXT_CHAPTER), "Next Chapter"},
            {BookKeys.label(BookKeys.PREVIOUS_CHAPTER), "Previous Chapter"},
            {BookKeys.label(BookKeys.RECENTER), "Recenter GUI"},
            {BookKeys.label(BookKeys.SEARCH), "Search"},
            {BookKeys.label(BookKeys.EXTENDED_INFO), "Show Extra Quest Info (hold)"},
            {"Up Arrow", "Scroll Up / Move Selection"},
            {"Down Arrow", "Scroll Down / Move Selection"},
            {"Left Arrow", "Scroll Left / Move Selection"},
            {"Right Arrow", "Scroll Right / Move Selection"},
            {"Left Mouse", "View Quest Details"},
            {"Mouse Wheel", "Scroll Up/Down"},
            {"SHIFT + Mouse Wheel", "Scroll Left/Right"},
            {"CTRL + Mouse Wheel", "Zoom In/Out"},
            {"Backspace", "In a quest, go back to the last one you viewed"},
            {BookKeys.label(BookKeys.PREFERENCES), "Player Preferences"},
            {BookKeys.label(BookKeys.CYCLE_TRACKER), "Cycle Pinned Tracker (outside the book)"},
            {},
            {"Editor Mode"},
            {"CTRL + Left Mouse", "Toggle Selection"},
            {"LEFT ALT + Left Mouse", "Properties Editor"},
            {"RIGHT ALT + Left Mouse", "Copy Quest"},
            {"Middle Mouse", "Move Selected Quest(s)"},
            {"SHIFT + Move", "Move Without Grid Snapping"},
            {"Right Mouse", "Context Menu"},
            {"Middle Mouse: Drag", "Select Quests in Drag Box"},
            {"CTRL + Middle Mouse: Drag", "Toggle Selection in Box"},
            {BookKeys.label(BookKeys.SELECT_ALL), "Select All"},
            {BookKeys.label(BookKeys.SELECT_NONE), "Select None"},
            {BookKeys.label(BookKeys.DELETE), "Delete Quest(s)"},
            {"SHIFT + " + BookKeys.label(BookKeys.DELETE), "Delete Quest(s) Without Asking"},
            {BookKeys.label(BookKeys.TOGGLE_CROSSHAIRS), "Toggle Crosshairs"},
            {"T", "Toggle Grid"},
            {BookKeys.label(BookKeys.COPY), "Copy"},
            {BookKeys.label(BookKeys.PASTE), "Paste"},
            {"+ SHIFT", "Paste Quest, Skip Dependencies"},
            {"+ ALT", "Paste as Link"},
            {"ALT + C", "Force-complete Hovered"},
            {"ALT + R", "Force-reset Hovered"},
            {"CTRL + S", "Save Quests Now"},
            {},
            {"Quest View Panel"},
            {"T", "Edit Title"},
            {"S", "Edit Subtitle"},
            {"D", "Edit Description"},
            {"P", "Insert Page Break"},
            {"L", "Insert Line"},
            {"I", "Insert Image"},
            {"Q", "Edit Quest Properties"},
        };
    }

    private int keyWidest() {
        int w = 0;
        for (String[] row : lines()) {
            if (row.length == 2) {
                w = Math.max(w, fontRenderer.getStringWidth(row[0]));
            }
        }
        return w;
    }

    private int actionWidest() {
        int w = 0;
        for (String[] row : lines()) {
            if (row.length == 2) {
                w = Math.max(w, Math.min(fontRenderer.getStringWidth(row[1]), 150));
            }
        }
        return w;
    }

    private Rect window() {
        int w = Math.min(width - 50, keyWidest() + actionWidest() + 52);
        int h = Math.min(height - 40, 330);
        return new Rect((width - w) / 2, (height - h) / 2 + 6, w, h);
    }

    private Rect list(Rect win) {
        return new Rect(win.x() + 4, win.y() + 4, win.width() - 8, win.height() - 8);
    }

    private Rect track(Rect list) {
        return new Rect(list.x() + list.width() - com.levviata.reflib.gui.Metrics.SCROLL_W, list.y(), com.levviata.reflib.gui.Metrics.SCROLL_W, list.height());
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private Rect closeBox(Rect win) {
        return new Rect(win.x() + win.width() + 4, win.y() + 2, 18, 18);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        Rect win = window();
        fontRenderer.drawStringWithShadow("Key Reference", win.x() + win.width() / 2 - fontRenderer.getStringWidth("Key Reference") / 2, win.y() - 11, 0x55FFFF);
        Ui.window(win, 0);

        Rect close = closeBox(win);
        Ui.closeButton(close, close.contains(mouseX, mouseY));

        Rect list = list(win);
        String[][] rows = lines();
        int textRight = list.x() + list.width() - com.levviata.reflib.gui.Metrics.SCROLL_W - 3;
        int keyEnd = list.x() + (int) ((textRight - list.x()) * 0.40) + 6;
        int actionCol = keyEnd + 8;

        List<Object[]> laid = new ArrayList<>();
        int total = 0;
        for (String[] row : rows) {
            if (row.length == 2) {
                List<String> wrapped = fontRenderer.listFormattedStringToWidth(row[1], Math.max(40, textRight - actionCol));
                laid.add(new Object[] {2, row[0], wrapped});
                total += wrapped.size() * ROW;
            } else if (row.length == 1) {
                laid.add(new Object[] {1, row[0], null});
                total += ROW + 1;
            } else {
                laid.add(new Object[] {0, null, null});
                total += ROW;
            }
        }
        contentHeight = total + 6;
        scroll = Math.max(0, Math.min(Math.max(0, contentHeight - list.height()), scroll));
        scissor(list);
        int y = list.y() + 4 - scroll;
        for (Object[] row : laid) {
            int type = (Integer) row[0];
            if (type == 1) {
                String heading = (String) row[1];
                int hw = fontRenderer.getStringWidth(heading);
                fontRenderer.drawStringWithShadow("§e§n" + heading, list.x() + (int) ((textRight - list.x()) * 0.48) - hw / 2, y + 1, 0xFFFF55);
                y += ROW + 1;
            } else if (type == 2) {
                String key = (String) row[1];
                fontRenderer.drawStringWithShadow(key, keyEnd - fontRenderer.getStringWidth(key), y + 1, KEY_COLOR);
                @SuppressWarnings("unchecked")
                List<String> wrapped = (List<String>) row[2];
                for (String piece : wrapped) {
                    fontRenderer.drawStringWithShadow(piece, actionCol, y + 1, ACTION_COLOR);
                    y += ROW;
                }
            } else {
                y += ROW;
            }
        }
        unscissor();

        Rect t = track(list);
        int max = Math.max(0, contentHeight - list.height());
        if (max > 0) {
            Ui.scrollTrack(t, scroll, list.height(), contentHeight, dragging);
        } else {
            com.levviata.reflib.gui.Draw.fill(t, Theme.chrome(0xFF2E3440));
        }
    }

    private void scissor(Rect r) {
        com.levviata.reflib.gui.Draw.scissor(r);
    }

    private void unscissor() {
        com.levviata.reflib.gui.Draw.unscissor();
    }

    private void dragTo(int mouseY) {
        Rect list = list(window());
        Rect t = track(list);
        int max = Math.max(0, contentHeight - list.height());
        int thumb = com.levviata.reflib.gui.Metrics.thumbHeight(list.height(), contentHeight, t.height() - 4);
        double f = (mouseY - t.y() - 2 - thumb / 2.0) / Math.max(1, t.height() - 4 - thumb);
        scroll = (int) Math.round(Math.max(0, Math.min(1, f)) * max);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) throws IOException {
        Rect win = window();
        if (button == 0 && track(list(win)).contains(mouseX, mouseY)) {
            dragging = true;
            dragTo(mouseY);
        } else if (closeBox(win).contains(mouseX, mouseY) || !win.contains(mouseX, mouseY)) {
            mc.displayGuiScreen(parent);
        } else if (button == 0 && list(win).contains(mouseX, mouseY)) {
            listDrag.press(mouseY);
        }
    }

    private final DragScroll listDrag = new DragScroll();

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int button, long timeSinceLastClick) {
        if (dragging) {
            dragTo(mouseY);
            return;
        }
        int moved = listDrag.drag(mouseY, 1);
        if (moved != 0) {
            scroll = Math.max(0, Math.min(Math.max(0, contentHeight - list(window()).height()), scroll + moved));
        }
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        dragging = false;
        listDrag.release();
    }

    @Override
    protected void keyTyped(char typed, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parent);
        }
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            scroll -= Integer.signum(wheel) * 20;
        }
    }
}

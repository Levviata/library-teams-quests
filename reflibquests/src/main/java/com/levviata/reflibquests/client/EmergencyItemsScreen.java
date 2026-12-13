/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflib.gui.Rect;
import com.levviata.reflibquests.model.EmergencyStore;
import com.levviata.reflibquests.model.ItemEntries;
import com.levviata.reflibquests.model.OreLists;
import com.levviata.reflibquests.model.QuestBook;
import com.levviata.reflibquests.net.QuestNet;

/**
 * The emergency items of the quest book. A click selects an entry that is ready, a double click claims it at once, the
 * Claim button claims the selected ones and Enter claims every ready entry. Each entry's tooltip shows how long it
 * has left; the server decides what is actually given.
 */
@SideOnly(Side.CLIENT)
final class EmergencyItemsScreen extends GuiScreen {

    private static final int ROW = 26;
    private static final int HEADER = 28;
    private static final int BAR = 30;
    private static final long DOUBLE_CLICK_MS = 300;

    private final GuiScreen parent;
    private final Set<Integer> selected = new TreeSet<>();
    private final RewardTablesScreen.Scroller scroller = new RewardTablesScreen.Scroller();
    private final List<Object[]> hits = new ArrayList<>();
    private int lastRow = -1;
    private long lastClickAt;

    EmergencyItemsScreen(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private static DataNode.Compound settings() {
        QuestBook book = ClientQuests.book();
        return book == null ? DataNode.Compound.empty() : book.settings;
    }

    private Rect win() {
        int w = Math.min(width - 20, 300);
        int h = Math.min(height - 20, 240);
        return new Rect((width - w) / 2, (height - h) / 2, w, h);
    }

    private Rect listArea(Rect win) {
        return new Rect(win.x() + 1, win.y() + HEADER, win.width() - 2, win.height() - HEADER - BAR);
    }

    private Rect claimAllR(Rect win) {
        return new Rect(win.x() + win.width() - 6 - 70, win.y() + win.height() - 26, 70, Ui.DIALOG_H);
    }

    private Rect claimR(Rect win) {
        Rect all = claimAllR(win);
        return new Rect(all.x() - 4 - 56, all.y(), 56, Ui.DIALOG_H);
    }

    private static boolean ready(DataNode.Compound entry, int index) {
        return EmergencyStore.claimable(entry) && ClientQuests.emergencyRemaining(index) == 0;
    }

    private ItemStack stackOf(DataNode.Compound entry) {
        ItemStack s = QuestText.stackOf(entry);
        return s == null ? QuestText.missing(QuestText.entryLabel(entry)) : s;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        hits.clear();
        List<String> tip = new ArrayList<>();
        Ui.drawBehind(parent, this, partialTicks);
        Rect win = win();
        Ui.shadow(win);
        Ui.window(win, HEADER);
        fontRenderer.drawStringWithShadow("Emergency Items", win.x() + 8, win.y() + 10, 0xFFFFFF);

        List<DataNode.Compound> entries = EmergencyStore.entries(settings());
        selected.removeIf(i -> i >= entries.size() || !ready(entries.get(i), i));

        Rect list = listArea(win);
        scroller.layout(list, entries.size() * ROW, ROW);
        int rowWidth = list.width() - (scroller.max() > 0 ? com.levviata.reflib.gui.Metrics.SCROLL_W + 1 : 2);
        RewardTablesScreen.scissor(mc, list);
        int y = list.y() - scroller.offset;
        for (int i = 0; i < entries.size(); i++, y += ROW) {
            if (y + ROW >= list.y() && y <= list.y() + list.height()) {
                drawRow(i, entries.get(i), new Rect(list.x() + 1, y, rowWidth, ROW - 1), list, mouseX, mouseY, tip);
            }
        }
        RewardTablesScreen.unscissor();
        if (entries.isEmpty()) {
            fontRenderer.drawStringWithShadow("This quest book has no emergency items.", list.x() + 8, list.y() + 8, 0x888899);
        }
        scroller.draw();

        boolean anySelected = !selected.isEmpty();
        boolean anyReady = false;
        for (int i = 0; i < entries.size(); i++) {
            anyReady |= ready(entries.get(i), i);
        }
        Rect claim = claimR(win);
        Rect all = claimAllR(win);
        drawButton(claim, "Claim", anySelected, claim.contains(mouseX, mouseY));
        drawButton(all, "Claim All", anyReady, all.contains(mouseX, mouseY));
        if (claim.contains(mouseX, mouseY)) {
            tip.add(anySelected ? "Claim the selected items" : "Click ready items to select them");
        } else if (all.contains(mouseX, mouseY)) {
            tip.add(anyReady ? "Claim every ready item" : "Nothing is ready");
            if (anyReady) {
                tip.add("\u00a77[Enter]");
            }
        }
        drawFooter(win, claim);
        if (!tip.isEmpty()) {
            drawHoveringText(tip, mouseX, mouseY);
        }
    }

    /** The footer shows the hint, and what the server said about a claim in its place until that message ends. */
    private void drawFooter(Rect win, Rect claim) {
        String message = ClientQuests.emergencyMessage();
        int x = win.x() + 8;
        if (message.isEmpty()) {
            fontRenderer.drawStringWithShadow(selected.size() > 1 ? selected.size() + " selected" : "Double-click claims one",
                    x, win.y() + win.height() - 21, 0x9A9AAA);
            return;
        }
        List<String> lines = fontRenderer.listFormattedStringToWidth(message, Math.max(20, claim.x() - 4 - x));
        int y = win.y() + win.height() - (lines.size() > 1 ? 26 : 21);
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            fontRenderer.drawStringWithShadow(lines.get(i), x, y + i * 10, 0xFFFFFF);
        }
    }

    private void drawButton(Rect r, String label, boolean enabled, boolean hover) {
        Ui.vanillaButton(r, hover && enabled, enabled);
        int color = !enabled ? 0xFF7A7A7A : hover ? Ui.HOVER_TEXT : 0xFFFFFFFF;
        fontRenderer.drawStringWithShadow(label, r.x() + (r.width() - fontRenderer.getStringWidth(label)) / 2f, r.y() + 6, color);
    }

    private void drawRow(int i, DataNode.Compound entry, Rect row, Rect list, int mouseX, int mouseY, List<String> tip) {
        boolean ready = ready(entry, i);
        boolean claimable = EmergencyStore.claimable(entry);
        hits.add(new Object[] {RewardTablesScreen.clip(row, list), (Runnable) () -> rowClicked(i)});
        boolean over = row.contains(mouseX, mouseY) && list.contains(mouseX, mouseY) && !scroller.dragging;
        if (selected.contains(i)) {
            Gui.drawRect(row.x(), row.y(), row.x() + row.width(), row.y() + row.height(), 0x553C78D8);
        }
        if (over && ready) {
            com.levviata.reflib.gui.Draw.hoverOverlay(row);
        }
        Ui.entryLine(row.x(), row.y() + row.height(), row.width());
        ItemStack icon = stackOf(entry);
        if (QuestText.isMissing(icon)) {
            QuestArt.missingno(row.x() + 5, row.y() + 2, 20);
        } else {
            RenderHelper.enableGUIStandardItemLighting();
            GlStateManager.pushMatrix();
            GlStateManager.translate(row.x() + 5, row.y() + 2, 0);
            GlStateManager.scale(1.25f, 1.25f, 1f);
            itemRender.renderItemAndEffectIntoGUI(icon, 0, 0);
            GlStateManager.popMatrix();
            RenderHelper.disableStandardItemLighting();
        }
        GlStateManager.disableLighting();

        long remaining = ClientQuests.emergencyRemaining(i);
        String status = !claimable ? "" : ready ? "\u00a7aReady" : "\u00a7c" + EmergencyStore.format(remaining);
        int statusW = fontRenderer.getStringWidth(status.isEmpty() ? "" : status.substring(2));
        long count = ItemEntries.entryCount(entry);
        String oreName = OreLists.oreOf(entry);
        String name = (count > 1 ? "\u00a7bx" + count + " \u00a7f" : "") + (oreName != null ? oreName : icon.getDisplayName());
        int textColor = ready ? 0xFFFFFFFF : 0xFF9A9AA5;
        Ui.drawText(fontRenderer, name, row.x() + 32, row.y() + 9, textColor, Math.max(10, row.width() - 32 - statusW - 10));
        if (!status.isEmpty()) {
            fontRenderer.drawStringWithShadow(status, row.x() + row.width() - statusW - 6, row.y() + 9, 0xFFFFFF);
        }
        if (over && list.contains(mouseX, mouseY)) {
            tip.add(oreName != null ? oreName : icon.getDisplayName());
            if (!claimable) {
                tip.add("\u00a77Can't be claimed");
            } else if (ready) {
                tip.add("\u00a7aReady");
            } else {
                tip.add("\u00a77Ready in \u00a7f" + EmergencyStore.format(remaining));
            }
        }
    }

    private void rowClicked(int i) {
        List<DataNode.Compound> entries = EmergencyStore.entries(settings());
        if (i < 0 || i >= entries.size() || !ready(entries.get(i), i)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (i == lastRow && now - lastClickAt <= DOUBLE_CLICK_MS) {
            lastRow = -1;
            selected.remove(i);
            claim(List.of(i));
            return;
        }
        lastRow = i;
        lastClickAt = now;
        if (!selected.remove(i)) {
            selected.add(i);
        }
    }

    private void claim(List<Integer> indices) {
        if (indices.isEmpty()) {
            return;
        }
        // Edits made in the quest screens are held on the client; the server needs them before it starts a timer.
        TableEdits.flush();
        QuestNet.claimEmergency(indices.stream().mapToInt(Integer::intValue).toArray());
        selected.removeAll(indices);
    }

    private void claimAll() {
        List<DataNode.Compound> entries = EmergencyStore.entries(settings());
        List<Integer> ready = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            if (ready(entries.get(i), i)) {
                ready.add(i);
            }
        }
        claim(ready);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) throws IOException {
        Rect win = win();
        if (button != 0) {
            return;
        }
        if (claimR(win).contains(mouseX, mouseY)) {
            claim(new ArrayList<>(selected));
            return;
        }
        if (claimAllR(win).contains(mouseX, mouseY)) {
            claimAll();
            return;
        }
        if (!win.contains(mouseX, mouseY)) {
            mc.displayGuiScreen(parent);
            return;
        }
        if (scroller.press(mouseX, mouseY)) {
            return;
        }
        for (int k = hits.size() - 1; k >= 0; k--) {
            Rect r = (Rect) hits.get(k)[0];
            Runnable action = (Runnable) hits.get(k)[1];
            if (r.contains(mouseX, mouseY)) {
                if (!scroller.deferPress(mouseX, mouseY, action)) {
                    action.run();
                }
                return;
            }
        }
        scroller.beginDrag(mouseX, mouseY);
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int button, long timeSinceLastClick) {
        scroller.drag(mouseY);
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        scroller.release();
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            scroller.wheel(wheel);
        }
    }

    @Override
    protected void keyTyped(char typed, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parent);
        } else if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
            claimAll();
        }
    }
}

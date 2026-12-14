/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatAllowedCharacters;
import net.minecraft.util.text.TextComponentString;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflib.gui.Rect;
import com.levviata.reflibquests.io.Ids;
import com.levviata.reflibquests.model.DeepCopy;
import com.levviata.reflibquests.model.Definitions.Chapter;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.RewardTable;
import com.levviata.reflibquests.model.Definitions.WeightGroup;
import com.levviata.reflibquests.model.Definitions.WeightedReward;
import com.levviata.reflibquests.model.QuestBook;
import com.levviata.reflibquests.model.WeightGroups;
import com.levviata.reflibquests.text.RichText;
import com.levviata.reflibquests.theme.Tok;

@SideOnly(Side.CLIENT)
final class RewardTablesScreen extends GuiScreen {

    private static final int ROW = 20;

    private final GuiScreen parent;
    private final Set<String> fresh = new HashSet<>();
    private final List<Object[]> hits = new ArrayList<>();
    private final List<Object[]> rowRects = new ArrayList<>();
    private final Scroller scroller = new Scroller();
    private Map<String, int[]> usage = new HashMap<>();
    private long usageAt;
    private String scrollTo = "";
    private String editingId = "";
    private TextEditor edit = new TextEditor("", 1000);
    private String armedDelete = "";
    private long armedUntil;
    private List<String> pendingTip;
    private final TableTip.Focus tableTip = new TableTip.Focus();

    private TableEdits.Mark mark;

    RewardTablesScreen(GuiScreen parent) {
        this.parent = parent;
    }

    RewardTablesScreen(GuiScreen parent, String openTableId) {
        this.parent = parent;
        this.openOnStart = openTableId;
    }

    private String openOnStart = "";

    private void accept() {
        commitEdit();
        QuestBook book = ClientQuests.book();
        int empty = 0;
        if (book != null) {
            for (RewardTable t : book.tables().values()) {
                empty += (int) t.groups.stream().filter(g -> g.members().isEmpty()).count();
            }
        }
        if (empty > 0) {
            mc.displayGuiScreen(Confirm.screen(this, "Delete " + empty + (empty == 1 ? " empty group?" : " empty groups?"), () -> {
                removeEmptyGroups();
                finish();
            }));
            return;
        }
        finish();
    }

    private void finish() {
        TableEdits.accept(mark);
        mc.displayGuiScreen(parent);
    }

    private void removeEmptyGroups() {
        QuestBook book = ClientQuests.book();
        if (book == null) {
            return;
        }
        for (RewardTable t : List.copyOf(book.tables().values())) {
            RewardTable copy = DeepCopy.table(t);
            if (copy.groups.removeIf(g -> g.members().isEmpty())) {
                saveGroups(t, copy);
            }
        }
    }

    /** Records the difference between a table and an edited copy of it: removed entries, groups and new weights. */
    static void saveGroups(RewardTable before, RewardTable after) {
        if (before.groups.equals(after.groups) && before.entries.equals(after.entries)) {
            return;
        }
        Map<String, Float> old = new HashMap<>();
        before.entries.forEach(w -> old.put(w.reward().id(), w.weight()));
        DataNode.Compound weights = DataNode.Compound.empty();
        Set<String> kept = new HashSet<>();
        for (WeightedReward w : after.entries) {
            String id = w.reward().id();
            kept.add(id);
            Float was = old.get(id);
            if (was != null && was != w.weight()) {
                weights = weights.with(id, (double) w.weight());
            }
        }
        for (String id : old.keySet()) {
            if (!kept.contains(id)) {
                TableEdits.record("remove_table_entry", args("id", before.id).with("entry", id));
            }
        }
        TableEdits.record("set_table_groups", args("id", before.id).with("groups", WeightGroups.write(after.groups)).with("weights", weights));
    }

    private void cancel() {
        editingId = "";
        TableEdits.rollback(mark);
        mc.displayGuiScreen(parent);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void initGui() {
        super.initGui();
        Keyboard.enableRepeatEvents(true);
        if (mark == null) {
            mark = TableEdits.mark();
        }
        if (!openOnStart.isEmpty()) {
            String id = openOnStart;
            openOnStart = "";
            mc.displayGuiScreen(new TablePanel(this, id));
        }
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        commitEdit();
        tableTip.cancel();
        super.onGuiClosed();
    }

    static DataNode.Compound args(String k, String v) {
        return DataNode.Compound.empty().with(k, v);
    }

    static String newId() {
        long v = new Random().nextLong();
        return v == 0 ? "0000000000000001" : String.format("%016X", v);
    }

    static String plain(RewardTable t) {
        return RichText.stripCodes(t.title.isEmpty() ? t.id : t.title).toLowerCase(Locale.ROOT);
    }

    static ItemStack iconOf(RewardTable t) {
        if (!t.raw.getCompound("icon").entries().isEmpty()) {
            ItemStack own = QuestText.stackOf(t.raw.getCompound("icon"));
            if (own != null && !own.isEmpty()) {
                return own;
            }
        }
        List<ItemStack> icons = new ArrayList<>();
        for (WeightedReward w : t.entries) {
            ItemStack s = RewardsScreen.rewardIcon(w.reward());
            if (s != null && !s.isEmpty()) {
                icons.add(s);
            }
        }
        return icons.isEmpty() ? new ItemStack(Blocks.CHEST) : icons.get((int) ((System.currentTimeMillis() / 2000) % icons.size()));
    }

    static String trim(float v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(Math.round(v * 100) / 100f);
    }

    static Rect clip(Rect r, Rect to) {
        int x0 = Math.max(r.x(), to.x());
        int y0 = Math.max(r.y(), to.y());
        int x1 = Math.min(r.x() + r.width(), to.x() + to.width());
        int y1 = Math.min(r.y() + r.height(), to.y() + to.height());
        return new Rect(x0, y0, Math.max(0, x1 - x0), Math.max(0, y1 - y0));
    }

    static void scissor(net.minecraft.client.Minecraft mc, Rect r) {
        com.levviata.reflib.gui.Draw.scissor(r);
    }

    static void unscissor() {
        com.levviata.reflib.gui.Draw.unscissor();
    }

    static final class Scroller {
        int offset;
        private int content;
        private int step = 20;
        private Rect bar;
        private int thumb;
        boolean dragging;
        private Rect view;
        private final DragScroll contentDrag = new DragScroll();
        private Runnable pending;

        void layout(Rect view, int contentHeight, int rowStep) {
            this.view = view;
            content = contentHeight;
            step = rowStep;
            int max = Math.max(0, content - view.height());
            offset = Math.max(0, Math.min(max, offset));
            bar = max > 0 ? new Rect(view.x() + view.width() - com.levviata.reflib.gui.Metrics.SCROLL_W, view.y(), com.levviata.reflib.gui.Metrics.SCROLL_W, view.height()) : null;
            thumb = max > 0 ? com.levviata.reflib.gui.Metrics.thumbHeight(view.height(), content, view.height()) : 0;
        }

        int max() {
            return bar == null ? 0 : Math.max(0, content - bar.height());
        }

        void draw() {
            if (bar == null) {
                return;
            }
            com.levviata.reflib.gui.Draw.scrollbar(bar, offset, view.height(), content, Ui.palette(), dragging);
        }

        boolean press(int mx, int my) {
            if (bar != null && bar.contains(mx, my)) {
                dragging = true;
                follow(my);
                return true;
            }
            return false;
        }

        void follow(int my) {
            if (bar == null) {
                return;
            }
            double f = (my - bar.y() - thumb / 2.0) / Math.max(1, bar.height() - thumb);
            offset = (int) Math.round(Math.max(0, Math.min(1, f)) * max());
        }

        /**
         * A press on a row of the list: dragging scrolls it, and {@code action} is held back until the button comes up
         * without a drag. False when the list cannot scroll or the press is outside it; the caller then runs the action
         * straight away.
         */
        boolean deferPress(int mx, int my, Runnable action) {
            if (view == null || max() <= 0 || !view.contains(mx, my)) {
                return false;
            }
            contentDrag.press(my);
            pending = action;
            return true;
        }

        /** A press on the empty part of the list: dragging scrolls it. */
        void beginDrag(int mx, int my) {
            if (view != null && max() > 0 && view.contains(mx, my)) {
                contentDrag.press(my);
                pending = null;
            }
        }

        void drag(int my) {
            if (dragging) {
                follow(my);
                return;
            }
            int moved = contentDrag.drag(my, 1);
            if (moved != 0) {
                offset = Math.max(0, Math.min(max(), offset + moved));
            }
        }

        void release() {
            dragging = false;
            if (contentDrag.pressed()) {
                boolean dragged = contentDrag.release();
                Runnable held = pending;
                pending = null;
                if (!dragged && held != null) {
                    held.run();
                }
            }
        }

        void wheel(int direction) {
            offset = Math.max(0, Math.min(max(), offset - Integer.signum(direction) * step));
        }
    }

    private Rect window() {
        int w = Math.min(width - 20, 300);
        int h = Math.min(height - 20, 300);
        return new Rect((width - w) / 2, (height - h) / 2, w, h);
    }

    private void refreshUsage(QuestBook book) {
        long now = System.currentTimeMillis();
        if (now < usageAt) {
            return;
        }
        usageAt = now + 500;
        Map<String, int[]> counts = new HashMap<>();
        for (Chapter c : book.chapters()) {
            for (Quest q : c.quests) {
                for (Reward r : q.rewards) {
                    String id = Ids.tableId(r.params());
                    if (!id.isEmpty()) {
                        counts.computeIfAbsent(id, k -> new int[1])[0]++;
                    }
                }
            }
        }
        usage = counts;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        hits.clear();
        rowRects.clear();
        drawDefaultBackground();
        FontRenderer fr = fontRenderer;
        QuestBook book = ClientQuests.book();
        Rect win = window();
        Ui.window(win, 28);
        fr.drawStringWithShadow("Edit Reward Tables", win.x() + 8, win.y() + 10, 0xFFFFFF);
        if (book == null) {
            return;
        }
        refreshUsage(book);

        Rect add = new Rect(win.x() + win.width() - 64, win.y() + 4, 58, 20);
        Ui.vanillaButton(add, add.contains(mouseX, mouseY));
        if (!Ui.icon(Ui.LIBRARY, "textures/icons/add.png", add.x() + 5, add.y() + 3, 14, 14, 0xFFFFFFFF)) {
            fr.drawStringWithShadow("+", add.x() + 8, add.y() + 6, 0x7BD21E);
        }
        fr.drawStringWithShadow("Add", add.x() + 22, add.y() + 6, 0xFFFFFF);
        hits.add(new Object[] {add, (Runnable) this::addTable});

        Rect list = new Rect(win.x() + 6, win.y() + 28 + 6, win.width() - 12, win.height() - 28 - 6 - 30);
        Ui.content(list);
        List<RewardTable> tables = new ArrayList<>(book.tables().values());
        tables.sort((a, b) -> plain(a).compareTo(plain(b)));
        scroller.layout(list, tables.size() * ROW, ROW);
        if (!scrollTo.isEmpty()) {
            for (int i = 0; i < tables.size(); i++) {
                if (tables.get(i).id.equals(scrollTo)) {
                    scroller.offset = Math.max(0, Math.min(scroller.max(), i * ROW - (list.height() - ROW) / 2));
                }
            }
            scrollTo = "";
        }

        RewardTable hoverTable = null;
        scissor(mc, list);
        int rowWidth = list.width() - (scroller.max() > 0 ? com.levviata.reflib.gui.Metrics.SCROLL_W + 1 : 2);
        for (int i = 0; i < tables.size(); i++) {
            RewardTable t = tables.get(i);
            int y = list.y() + i * ROW - scroller.offset;
            if (y + ROW < list.y() || y > list.y() + list.height()) {
                continue;
            }
            Rect row = new Rect(list.x() + 1, y, rowWidth, ROW - 1);
            boolean over = row.contains(mouseX, mouseY) && list.contains(mouseX, mouseY) && !scroller.dragging;
            if (fresh.contains(t.id)) {
                Gui.drawRect(row.x(), row.y(), row.x() + row.width(), row.y() + row.height(), 0xFF2E7D32);
            } else if (over) {
                com.levviata.reflib.gui.Draw.hoverOverlay(row);
            }
            Ui.entryLine(row.x(), row.y() + row.height(), row.width());
            RenderHelper.enableGUIStandardItemLighting();
            itemRender.renderItemAndEffectIntoGUI(iconOf(t), row.x() + 3, row.y() + 1);
            RenderHelper.disableStandardItemLighting();
            GlStateManager.disableLighting();
            Rect trash = new Rect(row.x() + row.width() - 16, row.y() + 3, 13, 13);
            boolean armed = t.id.equals(armedDelete) && System.currentTimeMillis() < armedUntil;
            if (t.id.equals(editingId)) {
                drawField(fr, new Rect(row.x() + 22, row.y() + 2, row.width() - 44, ROW - 5), edit);
            } else {
                Untranslated.washIf(Untranslated.table(t.id), row.x() + 22, row.y() + 2, row.width() - 44, ROW - 5);
                Ui.drawText(fr, RichText.toRainbowAware(t.title.isEmpty() ? t.id : t.title), row.x() + 24, row.y() + 6,
                        over ? 0xFFFFE08A : 0xFFFFFFFF, row.width() - 44);
            }
            if (over || armed) {
                boolean overTrash = trash.contains(mouseX, mouseY);
                if (!Ui.icon(Ui.LIBRARY, "textures/icons/bin.png", trash.x(), trash.y(), 13, 13, armed || overTrash ? 0xFFFF5555 : 0xFFBBBBBB)) {
                    fr.drawString("x", trash.x() + 4, trash.y() + 3, armed || overTrash ? 0xFF5555 : 0xBBBBBB);
                }
                if (overTrash) {
                    pendingTip = List.of(armed ? "Click again to remove" : "Remove");
                } else if (over && !t.id.equals(editingId)) {
                    hoverTable = t;
                }
            }
            final String id = t.id;
            rowRects.add(new Object[] {clip(row, list), id});
            if (over || armed) {
                hits.add(new Object[] {clip(trash, list), (Runnable) () -> removeTable(id)});
            }
            hits.add(new Object[] {clip(row, list), (Runnable) () -> {
                if (editingId.equals(id)) {
                    return;
                }
                commitEdit();
                mc.displayGuiScreen(new TablePanel(this, id));
            }});
        }
        unscissor();
        if (tables.isEmpty()) {
            fr.drawStringWithShadow("No reward tables yet. Press Add.", list.x() + 8, list.y() + 8, 0x888899);
        }
        scroller.draw();

        Rect cancel = new Rect(win.x() + win.width() - 6 - Ui.DIALOG_W, win.y() + win.height() - 26, Ui.DIALOG_W, Ui.DIALOG_H);
        Rect accept = new Rect(cancel.x() - 4 - Ui.DIALOG_W, cancel.y(), Ui.DIALOG_W, Ui.DIALOG_H);
        boolean overAccept = accept.contains(mouseX, mouseY);
        boolean overCancel = cancel.contains(mouseX, mouseY);
        Ui.dialogButton(accept, true, overAccept);
        Ui.dialogButton(cancel, false, overCancel);
        hits.add(new Object[] {accept, (Runnable) this::accept});
        hits.add(new Object[] {cancel, (Runnable) this::cancel});
        Rect undo = new Rect(win.x() + 6, accept.y(), 20, 20);
        Rect redo = new Rect(undo.x() + 24, accept.y(), 20, 20);
        List<String> historyTip = historyButtons(fr, undo, redo, mouseX, mouseY, hits);
        if (overAccept) {
            pendingTip = List.of("§7[⇧ + Enter]");
        } else if (overCancel) {
            pendingTip = List.of("§7[ESC]");
        } else if (historyTip != null) {
            pendingTip = historyTip;
        }

        TableTip.Content content = null;
        if (pendingTip == null && hoverTable != null) {
            int uses = usage.getOrDefault(hoverTable.id, new int[1])[0];
            content = TableTip.content(hoverTable, "Used in " + uses + " Quest Rewards", 12, "...%d More. Press Shift to Inspect");
        }
        if (!tableTip.draw(fr, content, mouseX, mouseY, width, height) && pendingTip != null) {
            Ui.drawTooltip(fr, pendingTip, mouseX, mouseY, width, height);
        }
        pendingTip = null;
    }

    /**
     * Draws the undo and redo buttons of a reward table screen (the quest book's 20x20 buttons, dimmed when there is nothing to undo or
     * redo) and registers their clicks.
     *
     * @return the tooltip of the button the mouse is on, or null
     */
    static List<String> historyButtons(FontRenderer fr, Rect undo, Rect redo, int mouseX, int mouseY, List<Object[]> hits) {
        boolean canUndo = TableEdits.canUndoLocal();
        boolean canRedo = TableEdits.canRedoLocal();
        Ui.historyButton(undo, undo.contains(mouseX, mouseY), canUndo, false);
        Ui.historyButton(redo, redo.contains(mouseX, mouseY), canRedo, true);
        hits.add(new Object[] {undo, (Runnable) TableEdits::undoLocal});
        hits.add(new Object[] {redo, (Runnable) TableEdits::redoLocal});
        if (undo.contains(mouseX, mouseY)) {
            return List.of("Undo", "§7[Ctrl + Z]");
        }
        return redo.contains(mouseX, mouseY) ? List.of("Redo", "§7[Ctrl + Y]") : null;
    }

    static void drawField(FontRenderer fr, Rect r, TextEditor edit) {
        Ui.field(r, edit, true, null);
    }

    static void drawFieldText(FontRenderer fr, Rect r, TextEditor edit) {
        Ui.field(r, edit, true, null);
    }

    static boolean typeInto(TextEditor edit, char typed, int keyCode, boolean numeric) {
        boolean shift = isShiftKeyDown();
        if (isCtrlKeyDown()) {
            switch (keyCode) {
                case Keyboard.KEY_A -> edit.selectAll();
                case Keyboard.KEY_Z -> edit.undo();
                case Keyboard.KEY_Y -> edit.redo();
                case Keyboard.KEY_C -> {
                    if (edit.hasSelection()) {
                        setClipboardString(edit.selected());
                    }
                }
                case Keyboard.KEY_X -> {
                    if (edit.hasSelection()) {
                        setClipboardString(edit.selected());
                        edit.deleteSelection();
                    }
                }
                case Keyboard.KEY_V -> edit.insert(getClipboardString().replace("\n", " "), false);
                default -> { }
            }
            return true;
        }
        switch (keyCode) {
            case Keyboard.KEY_LEFT -> edit.left(shift);
            case Keyboard.KEY_RIGHT -> edit.right(shift);
            case Keyboard.KEY_HOME -> edit.setCaret(0, shift);
            case Keyboard.KEY_END -> edit.setCaret(edit.text().length(), shift);
            case Keyboard.KEY_BACK -> edit.backspace();
            case Keyboard.KEY_DELETE -> edit.delete();
            default -> {
                boolean ok = numeric ? Character.isDigit(typed) || typed == '.' : ChatAllowedCharacters.isAllowedCharacter(typed);
                if (ok) {
                    edit.insert(String.valueOf(typed));
                }
            }
        }
        return true;
    }

    private void startEdit(String id) {
        commitEdit();
        QuestBook book = ClientQuests.book();
        RewardTable t = book == null ? null : book.tables().get(id);
        if (t == null) {
            return;
        }
        editingId = id;
        edit = new TextEditor(t.title, 1000);
        edit.selectAll();
        scrollTo = id;
    }

    private void addTable() {
        commitEdit();
        String id = newId();
        TableEdits.record("create_table", args("title", "New table").with("id", id));
        fresh.add(id);
        startEdit(id);
    }

    private void tableMenu(String id, int x, int y) {
        QuestBook book = ClientQuests.book();
        RewardTable t = book == null ? null : book.tables().get(id);
        if (t == null) {
            return;
        }
        commitEdit();
        boolean crate = t.raw.has("loot_crate");
        mc.displayGuiScreen(new PopupMenu(this, x, y, List.of(
                new PopupMenu.Item("Edit", "quests:editor_white", () -> mc.displayGuiScreen(new TablePanel(this, id))),
                new PopupMenu.Item("Remove", "lib:bin", () -> TableEdits.record("delete_table", args("id", id))),
                new PopupMenu.Item(crate ? "Disable Loot Crate" : "Enable Loot Crate", "item:chest",
                        () -> TableEdits.record("set_table_prop", args("id", id).with("key", "loot_enabled").with("value", crate ? "false" : "true"))),
                new PopupMenu.Item("Copy ID", "lib:settings", () -> GuiScreen.setClipboardString(id)))));
    }

    private void removeTable(String id) {
        if (id.equals(armedDelete) && System.currentTimeMillis() < armedUntil) {
            armedDelete = "";
            if (id.equals(editingId)) {
                editingId = "";
            }
            TableEdits.record("delete_table", args("id", id));
            fresh.remove(id);
        } else {
            armedDelete = id;
            armedUntil = System.currentTimeMillis() + 3000;
        }
    }

    private void commitEdit() {
        if (editingId.isEmpty()) {
            return;
        }
        String id = editingId;
        editingId = "";
        String text = edit.text().strip();
        QuestBook book = ClientQuests.book();
        RewardTable t = book == null ? null : book.tables().get(id);
        if (t != null && !text.isEmpty() && (!text.equals(t.title) || Untranslated.flagged(Untranslated.table(id)))) {
            TableEdits.record("rename_table", args("id", id).with("title", text));
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) throws IOException {
        if (tableTip.press(mouseX, mouseY, button)) {
            return;
        }
        if (button == 1) {
            for (Object[] r : rowRects) {
                if (((Rect) r[0]).contains(mouseX, mouseY)) {
                    tableMenu((String) r[1], mouseX, mouseY);
                    return;
                }
            }
            return;
        }
        if (button != 0) {
            return;
        }
        if (scroller.press(mouseX, mouseY)) {
            return;
        }
        for (Object[] hit : hits) {
            if (((Rect) hit[0]).contains(mouseX, mouseY)) {
                Runnable action = (Runnable) hit[1];
                if (!scroller.deferPress(mouseX, mouseY, action)) {
                    action.run();
                }
                return;
            }
        }
        scroller.beginDrag(mouseX, mouseY);
        commitEdit();
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int button, long timeSinceLastClick) {
        if (!tableTip.drag(mouseY)) {
            scroller.drag(mouseY);
        }
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        if (!tableTip.release()) {
            scroller.release();
        }
    }

    @Override
    protected void keyTyped(char typed, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE && tableTip.focused()) {
            tableTip.cancel();
            return;
        }
        if (tableTip.key(keyCode)) {
            return;
        }
        if (editingId.isEmpty() && TableEdits.historyKey(keyCode, isCtrlKeyDown())) {
            return;
        }
        if (!editingId.isEmpty()) {
            if (keyCode == Keyboard.KEY_ESCAPE) {
                editingId = "";
            } else if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
                commitEdit();
            } else {
                typeInto(edit, typed, keyCode, false);
            }
            return;
        }
        if (keyCode == Keyboard.KEY_ESCAPE) {
            cancel();
        } else if ((keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) && isShiftKeyDown()) {
            accept();
        }
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0 && !tableTip.wheel(wheel)) {
            scroller.wheel(wheel);
        }
    }

    @SideOnly(Side.CLIENT)
    static final class TablePanel extends GuiScreen {

        private static final int ROW = 26;
        private static final int HEADER = 20;
        private static final int INDENT = 8;
        /** How far the mouse moves with the button held before a press on an entry becomes a drag. */
        private static final int DRAG_START = 4;

        private enum Field { NONE, ENTRY_WEIGHT, GROUP_WEIGHT, GROUP_TITLE }

        /** A drawn row: a group header (no reward id), or an entry with the id of its group or "". */
        private record Line(Rect rect, String groupId, String rewardId) {}

        private final GuiScreen parent;
        private final String tableId;
        private final List<Object[]> hits = new ArrayList<>();
        private final List<Line> lines = new ArrayList<>();
        private final Scroller scroller = new Scroller();
        private final Set<String> known = new HashSet<>();
        /** Entries dragged out of a group, which automatic sorting leaves alone until something calls for it again. */
        private final Set<String> heldOut = new HashSet<>();
        private boolean entered;
        private Field field = Field.NONE;
        private String editing = "";
        private TextEditor edit = new TextEditor("", 12);
        private Rect fieldRect;
        private Rect listArea;
        private String scrollToGroup = "";
        private String pressed = "";
        private Runnable pressedAction;
        private int pressX;
        private int pressY;
        private boolean dragging;

        TablePanel(GuiScreen parent, String tableId) {
            this.parent = parent;
            this.tableId = tableId;
        }

        @Override
        public boolean doesGuiPauseGame() {
            return false;
        }

        @Override
        public void initGui() {
            super.initGui();
            Keyboard.enableRepeatEvents(true);
            ClientPrefs.ensureLoaded();
            RewardTable t = table();
            if (!entered && t != null) {
                entered = true;
                t.entries.forEach(w -> known.add(w.reward().id()));
                if (ClientPrefs.autoWeightGroups) {
                    change(copy -> WeightGroups.sortAll(copy, RewardTablesScreen::newId));
                }
            }
        }

        @Override
        public void onGuiClosed() {
            Keyboard.enableRepeatEvents(false);
            commitField();
            stopDrag();
            super.onGuiClosed();
        }

        private Rect window() {
            int w = Math.min(width - 20, 340);
            int h = Math.min(height - 20, 300);
            return new Rect((width - w) / 2, (height - h) / 2, w, h);
        }

        private RewardTable table() {
            QuestBook book = ClientQuests.book();
            return book == null ? null : book.tables().get(tableId);
        }

        /** Applies a change to a copy of the table and records what differs. */
        private void change(java.util.function.Consumer<RewardTable> action) {
            RewardTable t = table();
            if (t == null) {
                return;
            }
            RewardTable copy = DeepCopy.table(t);
            action.accept(copy);
            // An entry that is in a group again is no longer one that was dragged out.
            heldOut.removeIf(id -> WeightGroups.groupOf(copy, id) != null);
            saveGroups(t, copy);
        }

        /** With automatic sorting, an entry that has just been added looks for its group. */
        private void sortNewEntries() {
            RewardTable t = table();
            if (t == null) {
                return;
            }
            List<String> added = new ArrayList<>();
            for (WeightedReward w : t.entries) {
                if (known.add(w.reward().id())) {
                    added.add(w.reward().id());
                }
            }
            if (ClientPrefs.autoWeightGroups) {
                for (String id : added) {
                    change(copy -> WeightGroups.sortOne(copy, id, heldOut, RewardTablesScreen::newId));
                }
            }
        }

        private void startField(Field kind, String id, String initial) {
            commitField();
            field = kind;
            editing = id;
            fieldRect = null;
            edit = new TextEditor(initial, kind == Field.GROUP_TITLE ? WeightGroups.MAX_TITLE : 12);
            edit.selectAll();
        }

        private void editEntryWeight(String rewardId) {
            commitField();
            RewardTable t = table();
            if (t != null) {
                t.entries.stream().filter(w -> w.reward().id().equals(rewardId)).findFirst()
                        .ifPresent(w -> startField(Field.ENTRY_WEIGHT, rewardId, trim(w.weight())));
            }
        }

        private void editGroupWeight(String groupId) {
            commitField();
            RewardTable t = table();
            WeightGroup g = t == null ? null : WeightGroups.byId(t, groupId);
            if (g != null) {
                startField(Field.GROUP_WEIGHT, groupId, trim(g.weight()));
            }
        }

        private void editTitle(String groupId) {
            commitField();
            RewardTable t = table();
            WeightGroup g = t == null ? null : WeightGroups.byId(t, groupId);
            if (g != null) {
                startField(Field.GROUP_TITLE, groupId, g.title());
            }
        }

        private void commitField() {
            if (field == Field.NONE) {
                return;
            }
            Field kind = field;
            String id = editing;
            String text = edit.text().strip();
            boolean changed = edit.changed();
            field = Field.NONE;
            editing = "";
            fieldRect = null;
            if (!changed || text.isEmpty()) {
                return;
            }
            if (kind == Field.GROUP_TITLE) {
                change(t -> {
                    WeightGroup g = WeightGroups.byId(t, id);
                    if (g != null && !g.title().equals(text)) {
                        WeightGroups.replace(t, g.withTitle(WeightGroups.uniqueTitle(t, text, id)));
                    }
                });
                return;
            }
            float value;
            try {
                value = Float.parseFloat(text);
            } catch (NumberFormatException ignored) {
                return;
            }
            if (!(value > 0 && value <= 1_000_000f)) {
                return;
            }
            boolean auto = ClientPrefs.autoWeightGroups;
            if (kind == Field.ENTRY_WEIGHT) {
                change(t -> WeightGroups.setEntryWeight(t, id, value, auto, heldOut, RewardTablesScreen::newId));
            } else {
                change(t -> WeightGroups.setGroupWeight(t, id, value, auto, heldOut));
            }
        }

        private void createGroup(String rewardId) {
            commitField();
            String[] made = {""};
            change(t -> made[0] = WeightGroups.create(t, rewardId, RewardTablesScreen::newId));
            scrollToGroup = made[0];
            editGroupWeight(made[0]);
        }

        private void sortPressed() {
            if (isShiftKeyDown()) {
                ClientPrefs.autoWeightGroups = !ClientPrefs.autoWeightGroups;
                ClientPrefs.save();
                if (!ClientPrefs.autoWeightGroups) {
                    return;
                }
            }
            heldOut.clear();
            change(t -> WeightGroups.sortAll(t, RewardTablesScreen::newId));
        }

        private void deleteGroup(String groupId) {
            commitField();
            RewardTable t = table();
            WeightGroup g = t == null ? null : WeightGroups.byId(t, groupId);
            if (g == null) {
                return;
            }
            if (!isShiftKeyDown()) {
                change(copy -> WeightGroups.delete(copy, groupId, false));
                return;
            }
            int n = g.members().size();
            String question = "Delete \"" + RichText.stripCodes(g.title()) + "\" and its " + n + (n == 1 ? " entry?" : " entries?");
            mc.displayGuiScreen(Confirm.screen(this, question, () -> change(copy -> WeightGroups.delete(copy, groupId, true))));
        }

        private void pickColor(String groupId) {
            commitField();
            ScaledResolution res = new ScaledResolution(mc);
            int px = Mouse.getX() / res.getScaleFactor();
            int py = (mc.displayHeight - Mouse.getY()) / res.getScaleFactor();
            mc.displayGuiScreen(new GroupColorPicker(this, px, py, color -> change(t -> {
                WeightGroup g = WeightGroups.byId(t, groupId);
                if (g != null) {
                    WeightGroups.replace(t, g.withColor(color));
                }
            })));
        }

        @Override
        public void drawScreen(int mouseX, int mouseY, float partialTicks) {
            hits.clear();
            lines.clear();
            fieldRect = null;
            drawDefaultBackground();
            FontRenderer fr = fontRenderer;
            sortNewEntries();
            RewardTable table = table();
            if (table == null) {
                mc.displayGuiScreen(parent);
                return;
            }
            Rect win = window();
            Ui.window(win, 32);
            RenderHelper.enableGUIStandardItemLighting();
            itemRender.renderItemAndEffectIntoGUI(iconOf(table), win.x() + 8, win.y() + 7);
            RenderHelper.disableStandardItemLighting();
            GlStateManager.disableLighting();
            Rect cog = new Rect(win.x() + win.width() - 26, win.y() + 5, 20, 20);
            Rect plus = new Rect(cog.x() - 24, cog.y(), 20, 20);
            Rect sort = new Rect(plus.x() - 3 - 20, cog.y(), 20, 20);
            Untranslated.washIf(Untranslated.table(table.id), win.x() + 28, win.y() + 7, sort.x() - win.x() - 32, 16);
            Ui.drawText(fr, RichText.toRainbowAware(table.title.isEmpty() ? table.id : table.title), win.x() + 30, win.y() + 11,
                    0xFFFFFFFF, sort.x() - win.x() - 34);
            Ui.vanillaButton(sort, sort.contains(mouseX, mouseY));
            RenderHelper.enableGUIStandardItemLighting();
            itemRender.renderItemAndEffectIntoGUI(new ItemStack(Blocks.HOPPER), sort.x() + 2, sort.y() + 2);
            RenderHelper.disableStandardItemLighting();
            GlStateManager.disableLighting();
            if (ClientPrefs.autoWeightGroups) {
                Ui.outline(sort, 0xFF55FF55);
            }
            Ui.vanillaButton(plus, plus.contains(mouseX, mouseY));
            if (!Ui.icon(Ui.LIBRARY, "textures/icons/add.png", plus.x() + 2, plus.y() + 2, 16, 16, 0xFFFFFFFF)) {
                fr.drawStringWithShadow("+", plus.x() + 7, plus.y() + 6, 0x7BD21E);
            }
            Ui.vanillaButton(cog, cog.contains(mouseX, mouseY));
            if (!Ui.questsGui("settings", cog.x() + 2, cog.y() + 2, 16, 16, 0xFFDBDBDB)) {
                fr.drawStringWithShadow("S", cog.x() + 7, cog.y() + 6, 0xFFFFFF);
            }

            Rect list = new Rect(win.x() + 6, win.y() + 32 + 6, win.width() - 12, win.height() - 32 - 6 - 30);
            listArea = list;
            Ui.content(list);
            drawRows(fr, table, list, mouseX, mouseY);
            scroller.draw();
            Rect back = new Rect(win.x() + win.width() - 6 - Ui.DIALOG_W, win.y() + win.height() - 26, Ui.DIALOG_W, Ui.DIALOG_H);
            Ui.vanillaButton(back, back.contains(mouseX, mouseY));
            fr.drawStringWithShadow("Back", back.x() + (back.width() - fr.getStringWidth("Back")) / 2, back.y() + (back.height() - 8) / 2, 0xFFFFFF);
            hits.add(new Object[] {back, (Runnable) () -> mc.displayGuiScreen(parent)});
            hits.add(new Object[] {cog, (Runnable) () -> mc.displayGuiScreen(new TableProperties(this, table()))});
            hits.add(new Object[] {plus, (Runnable) this::openAddMenu});
            hits.add(new Object[] {sort, (Runnable) this::sortPressed});
            Rect undo = new Rect(win.x() + 6, back.y(), 20, 20);
            Rect redo = new Rect(undo.x() + 24, back.y(), 20, 20);
            List<String> historyTip = historyButtons(fr, undo, redo, mouseX, mouseY, hits);

            if (dragging) {
                drawDragged(fr, table, mouseX, mouseY);
            } else if (historyTip != null) {
                Ui.drawTooltip(fr, historyTip, mouseX, mouseY, width, height);
            } else if (sort.contains(mouseX, mouseY)) {
                Ui.drawTooltip(fr, List.of("Sort into Weight Groups",
                        "§7[Shift+Left Click] Automatic Sorting: " + (ClientPrefs.autoWeightGroups ? "§aOn" : "§cOff")),
                        mouseX, mouseY, width, height);
            }
        }

        private void drawRows(FontRenderer fr, RewardTable table, Rect list, int mouseX, int mouseY) {
            int content = 0;
            int scrollTarget = -1;
            for (WeightGroup g : table.groups) {
                if (g.id().equals(scrollToGroup)) {
                    scrollTarget = content;
                }
                content += HEADER + (ClientPrefs.groupCollapsed(g.id()) ? 0 : WeightGroups.members(table, g).size() * ROW);
            }
            List<WeightedReward> loose = WeightGroups.loose(table);
            content += loose.size() * ROW;
            // While a grouped entry is dragged there is always empty room under the list to drop it out of its group.
            if (dragging && WeightGroups.groupOf(table, pressed) != null) {
                content += ROW;
            }
            scroller.layout(list, content, ROW);
            if (scrollTarget >= 0) {
                scroller.offset = Math.max(0, Math.min(scroller.max(), scrollTarget - (list.height() - HEADER) / 2));
                scrollToGroup = "";
            }
            int rowWidth = list.width() - (scroller.max() > 0 ? com.levviata.reflib.gui.Metrics.SCROLL_W + 1 : 2);
            String dropGroup = dragging ? dropGroup(table, mouseX, mouseY) : "";
            scissor(mc, list);
            int y = list.y() - scroller.offset;
            for (WeightGroup g : table.groups) {
                boolean target = g.id().equals(dropGroup);
                if (y + HEADER >= list.y() && y <= list.y() + list.height()) {
                    drawHeader(fr, g, new Rect(list.x() + 1, y, rowWidth, HEADER - 1), list, target, mouseX, mouseY);
                }
                y += HEADER;
                if (ClientPrefs.groupCollapsed(g.id())) {
                    continue;
                }
                for (WeightedReward w : WeightGroups.members(table, g)) {
                    if (y + ROW >= list.y() && y <= list.y() + list.height()) {
                        drawEntry(fr, table, w, g.id(), new Rect(list.x() + 1, y, rowWidth, ROW - 1), list, target, mouseX, mouseY);
                    }
                    y += ROW;
                }
            }
            for (WeightedReward w : loose) {
                if (y + ROW >= list.y() && y <= list.y() + list.height()) {
                    Rect row = new Rect(list.x() + 1, y, rowWidth, ROW - 1);
                    boolean target = dragging && !w.reward().id().equals(pressed) && row.contains(mouseX, mouseY) && list.contains(mouseX, mouseY)
                            && sameWeight(table, pressed, w.weight());
                    drawEntry(fr, table, w, "", row, list, target, mouseX, mouseY);
                }
                y += ROW;
            }
            unscissor();
            if (table.entries.isEmpty() && table.groups.isEmpty()) {
                fr.drawStringWithShadow("Nothing in this table yet. Press + to add.", list.x() + 8, list.y() + 8, 0x888899);
            }
        }

        private static boolean sameWeight(RewardTable table, String rewardId, float weight) {
            return table.entries.stream().anyMatch(w -> w.reward().id().equals(rewardId) && w.weight() == weight);
        }

        /** The group a drop at this point would put the dragged entry into, or "". */
        private String dropGroup(RewardTable table, int mouseX, int mouseY) {
            if (listArea == null || !listArea.contains(mouseX, mouseY)) {
                return "";
            }
            // The rows of the frame before are used: the ones of this frame are still being drawn.
            int y = listArea.y() - scroller.offset;
            for (WeightGroup g : table.groups) {
                int h = HEADER + (ClientPrefs.groupCollapsed(g.id()) ? 0 : WeightGroups.members(table, g).size() * ROW);
                if (mouseY >= y && mouseY < y + h) {
                    return g.members().contains(pressed) ? "" : g.id();
                }
                y += h;
            }
            return "";
        }

        private void drawHeader(FontRenderer fr, WeightGroup g, Rect row, Rect list, boolean target, int mouseX, int mouseY) {
            lines.add(new Line(clip(row, list), g.id(), ""));
            boolean over = row.contains(mouseX, mouseY) && list.contains(mouseX, mouseY) && !scroller.dragging;
            Ui.separator(row);
            if (over || target) {
                com.levviata.reflib.gui.Draw.hoverOverlay(row);
            }
            if (target) {
                Ui.outline(row, 0xFFFFFFFF);
            }
            boolean collapsed = ClientPrefs.groupCollapsed(g.id());
            int middle = row.x() + row.width() / 2;
            Rect fold = new Rect(middle - 15, row.y() + 3, 13, 13);
            Rect palette = new Rect(middle + 2, row.y() + 3, 13, 13);
            Rect remove = new Rect(row.x() + row.width() - 17, row.y() + 3, 13, 13);
            iconButton(fr, fold, mouseX, mouseY, list);
            if (!Ui.questsGui(collapsed ? "arrow_collapsed" : "arrow_expanded", fold.x() + 2, fold.y() + 2, 9, 9, 0xFFDDDDDD)) {
                fr.drawString(collapsed ? "+" : "-", fold.x() + 4, fold.y() + 3, 0xFFFFFF);
            }
            iconButton(fr, palette, mouseX, mouseY, list);
            if (!Ui.icon(Ui.LIBRARY, "textures/icons/color_rgb.png", palette.x() + 1, palette.y() + 1, 11, 11, 0xFFFFFFFF)) {
                Gui.drawRect(palette.x() + 3, palette.y() + 3, palette.x() + 10, palette.y() + 10, 0xFF000000 | GroupColorPicker.COLORS[g.color() & 15]);
            }
            Ui.closeButton(remove, remove.contains(mouseX, mouseY) && list.contains(mouseX, mouseY));

            String label = "Weight ";
            String value = trim(g.weight());
            Rect weight;
            if (field == Field.GROUP_WEIGHT && editing.equals(g.id())) {
                Rect box = new Rect(remove.x() - 4 - 40, row.y() + 2, 40, 15);
                weight = new Rect(box.x() - fr.getStringWidth(label), row.y() + 2, fr.getStringWidth(label) + box.width(), 15);
                fr.drawStringWithShadow(label, weight.x(), row.y() + 6, 0xFFFFFF);
                drawField(fr, box, edit);
                fieldRect = clip(weight, list);
            } else {
                int w = fr.getStringWidth(label + value);
                weight = new Rect(remove.x() - 6 - w, row.y() + 2, w + 2, 15);
                boolean hover = weight.contains(mouseX, mouseY) && list.contains(mouseX, mouseY);
                fr.drawStringWithShadow(label + value, weight.x() + 1, row.y() + 6, hover ? 0xFFE08A : 0xFFFFFF);
            }

            int right = Math.min(fold.x(), weight.x()) - 4;
            Rect title = new Rect(row.x() + 3, row.y() + 2, Math.max(10, right - row.x() - 3), 15);
            if (field == Field.GROUP_TITLE && editing.equals(g.id())) {
                drawField(fr, title, edit);
                fieldRect = clip(title, list);
            } else {
                String text = "§" + Integer.toHexString(g.color() & 15) + RichText.toRainbowAware(g.title());
                title = new Rect(title.x(), title.y(), Math.min(title.width(), Ui.width(fr, text) + 4), title.height());
                Ui.drawText(fr, text, title.x() + 2, row.y() + 6, 0xFFFFFFFF, right - title.x() - 2);
            }
            String id = g.id();
            hits.add(new Object[] {clip(fold, list), (Runnable) () -> ClientPrefs.toggleGroupCollapsed(id)});
            hits.add(new Object[] {clip(palette, list), (Runnable) () -> pickColor(id)});
            hits.add(new Object[] {clip(remove, list), (Runnable) () -> deleteGroup(id)});
            hits.add(new Object[] {clip(weight, list), (Runnable) () -> {
                if (field != Field.GROUP_WEIGHT || !editing.equals(id)) {
                    editGroupWeight(id);
                }
            }});
            hits.add(new Object[] {clip(title, list), (Runnable) () -> {
                if (field != Field.GROUP_TITLE || !editing.equals(id)) {
                    editTitle(id);
                }
            }});
        }

        private void drawEntry(FontRenderer fr, RewardTable table, WeightedReward w, String groupId, Rect row, Rect list, boolean target,
                               int mouseX, int mouseY) {
            String rid = w.reward().id();
            lines.add(new Line(clip(row, list), groupId, rid));
            boolean over = row.contains(mouseX, mouseY) && list.contains(mouseX, mouseY) && !scroller.dragging;
            if (over || target) {
                Gui.drawRect(row.x(), row.y(), row.x() + row.width(), row.y() + row.height(), com.levviata.reflib.gui.Palette.HOVER_OVERLAY);
            }
            Ui.entryLine(row.x(), row.y() + row.height(), row.width());
            if (target && groupId.isEmpty()) {
                Ui.outline(row, 0xFFFFFFFF);
            }
            int left = row.x() + (groupId.isEmpty() ? 0 : INDENT);
            ItemStack icon = RewardsScreen.rewardIcon(w.reward());
            if (icon != null) {
                RenderHelper.enableGUIStandardItemLighting();
                GlStateManager.pushMatrix();
                GlStateManager.translate(left + 5, row.y() + 2, 0);
                GlStateManager.scale(1.25f, 1.25f, 1f);
                itemRender.renderItemAndEffectIntoGUI(icon, 0, 0);
                GlStateManager.popMatrix();
                RenderHelper.disableStandardItemLighting();
                GlStateManager.disableLighting();
            }
            Rect del = new Rect(row.x() + row.width() - 4 - 13, row.y() + 6, 13, 13);
            Rect chance = new Rect(del.x() - 4 - 42, row.y() + 5, 42, 15);
            Ui.closeButton(del, del.contains(mouseX, mouseY) && list.contains(mouseX, mouseY));
            if (field == Field.ENTRY_WEIGHT && editing.equals(rid)) {
                drawChanceBox(chance);
                Ui.fieldText(chance, edit, true, null);
                fieldRect = clip(chance, list);
            } else {
                boolean hover = chance.contains(mouseX, mouseY) && list.contains(mouseX, mouseY);
                drawChanceBox(chance);
                if (hover) {
                    com.levviata.reflib.gui.Draw.hoverOverlay(chance);
                }
                String text = Math.round(10 * WeightGroups.chance(table, w.weight())) / 10.0 + "%";
                fr.drawString(text, chance.x() + chance.width() / 2 - fr.getStringWidth(text) / 2, chance.y() + 4, 0xFFFFFF);
            }
            Ui.drawText(fr, QuestText.reward(w.reward()), left + 32, row.y() + 9, 0xFFFFFFFF, Math.max(10, chance.x() - left - 38));
            hits.add(new Object[] {clip(del, list), (Runnable) () -> TableEdits.record("remove_table_entry", args("id", tableId).with("entry", rid))});
            hits.add(new Object[] {clip(chance, list), (Runnable) () -> {
                if (field != Field.ENTRY_WEIGHT || !editing.equals(rid)) {
                    editEntryWeight(rid);
                }
            }});
        }

        /** The sunken box behind an entry's chance: the box border, then a light top and left and a dark bottom and right. */
        private static void drawChanceBox(Rect r) {
            Gui.drawRect(r.x(), r.y(), r.x() + r.width(), r.y() + r.height(), Theme.color(Tok.WEIGHT_FILL));
            Ui.outline(r, Theme.color(Tok.BOX_BORDER));
            Ui.bevel(new Rect(r.x() + 1, r.y() + 1, r.width() - 2, r.height() - 2), Theme.color(Tok.WEIGHT_RIM_LIGHT),
                    Theme.color(Tok.WEIGHT_RIM_DARK));
        }

        private void drawDragged(FontRenderer fr, RewardTable table, int mouseX, int mouseY) {
            for (WeightedReward w : table.entries) {
                if (!w.reward().id().equals(pressed)) {
                    continue;
                }
                String name = QuestText.reward(w.reward());
                GlStateManager.pushMatrix();
                GlStateManager.translate(0, 0, 300);
                GlStateManager.disableDepth();
                Gui.drawRect(mouseX + 6, mouseY - 4, mouseX + 30 + Ui.width(fr, name), mouseY + 16, Theme.chrome(0xE02F343B));
                ItemStack icon = RewardsScreen.rewardIcon(w.reward());
                if (icon != null) {
                    RenderHelper.enableGUIStandardItemLighting();
                    itemRender.renderItemAndEffectIntoGUI(icon, mouseX + 8, mouseY - 2);
                    RenderHelper.disableStandardItemLighting();
                    GlStateManager.disableLighting();
                    GlStateManager.disableDepth();
                }
                Ui.drawText(fr, name, mouseX + 27, mouseY + 2, 0xFFFFFFFF, Integer.MAX_VALUE);
                GlStateManager.enableDepth();
                GlStateManager.popMatrix();
            }
        }

        private static final String GROUP_ICON = "item:heavy_weighted_pressure_plate";

        private static final String[][] TYPES = {
            {"Create Weight Group", GROUP_ICON}, {"Item", "item:diamond"}, {"Command", "item:command_block"}, {"Custom", "lib:color_hsb"},
            {"XP", "item:experience_bottle"}, {"XP Levels", "item:experience_bottle"}, {"Advancement", "item:wheat"}, {"Toast", "item:sign"},
            {"Stage", "lib:controller"}};

        /** The id of the reward on the clipboard when it can be an entry of a table (tables can't hold tables), else "". */
        private String pasteableReward() {
            com.levviata.reflibquests.model.QuestBook book = ClientQuests.book();
            String id = book == null ? "" : QuestBookWidget.clipboardReward(book);
            if (id.isEmpty()) {
                return "";
            }
            com.levviata.reflibquests.model.Definitions.Reward reward = book.reward(id);
            return reward != null && com.levviata.reflibquests.model.BookEditor.REWARD_TYPES.contains(reward.type()) ? id : "";
        }

        private void pasteReward(String rewardId) {
            TableEdits.record("paste_table_entry", args("id", tableId).with("reward", rewardId).with("entry", newId()));
            scroller.offset = Integer.MAX_VALUE;
        }

        /** The add menu's rows: the reward types, then "Paste Reward" when a reward that fits a table is on the clipboard. */
        private String[][] types() {
            if (pasteableReward().isEmpty()) {
                return TYPES;
            }
            String[][] all = java.util.Arrays.copyOf(TYPES, TYPES.length + 1);
            all[TYPES.length] = new String[] {"Paste Reward", "lib:add"};
            return all;
        }

        /** Opens the add menu at the mouse, the way every other context menu opens. */
        private void openAddMenu() {
            commitField();
            String[][] types = types();
            List<PopupMenu.Item> items = new ArrayList<>();
            for (int i = 0; i < types.length; i++) {
                final int which = i;
                boolean off = types[i][0].equals("Stage") && !com.levviata.reflibquests.game.Stages.available();
                Runnable action = off ? () -> { }
                        : which >= TYPES.length ? () -> pasteReward(pasteableReward()) : () -> addEntry(which);
                items.add(new PopupMenu.Item(types[i][0], off ? types[i][1] + PopupMenu.OFF : types[i][1], action));
            }
            ScaledResolution res = new ScaledResolution(mc);
            int px = Mouse.getX() / res.getScaleFactor();
            int py = (mc.displayHeight - Mouse.getY()) / res.getScaleFactor();
            mc.displayGuiScreen(new PopupMenu(this, px, py, items));
        }

        private void addWith(String type, DataNode.Compound params) {
            mc.displayGuiScreen(TaskRewardScreen.forRewardDraft(this, new TaskRewardScreen.RewardDraft(tableId, newId(), type, params)));
            scroller.offset = Integer.MAX_VALUE;
        }

        private void entryMenu(String rid, int x, int y) {
            commitField();
            RewardTable t = table();
            if (t == null) {
                return;
            }
            for (WeightedReward w : t.entries) {
                if (w.reward().id().equals(rid)) {
                    List<PopupMenu.Item> items = new java.util.ArrayList<>(List.of(
                            new PopupMenu.Item("Edit", "quests:editor_white", () -> mc.displayGuiScreen(TaskRewardScreen.forTableEntry(this, w.reward()))),
                            new PopupMenu.Item("Set Weight", "item:anvil", () -> editEntryWeight(rid)),
                            new PopupMenu.Item("Create Weight Group", GROUP_ICON, () -> createGroup(rid)),
                            new PopupMenu.Item("Copy ID", "lib:settings", () -> GuiScreen.setClipboardString(rid))));
                    String pasteable = pasteableReward();
                    if (!pasteable.isEmpty()) {
                        items.add(new PopupMenu.Item("Paste Reward", "lib:add", () -> pasteReward(pasteable)));
                    }
                    items.add(new PopupMenu.Item("Remove", "lib:bin", () -> TableEdits.record("remove_table_entry", args("id", tableId).with("entry", rid))));
                    mc.displayGuiScreen(new PopupMenu(this, x, y, items));
                    return;
                }
            }
        }

        private void groupMenu(String groupId, int x, int y) {
            commitField();
            mc.displayGuiScreen(new PopupMenu(this, x, y, List.of(
                    new PopupMenu.Item("Rename", "item:name_tag", () -> editTitle(groupId)),
                    new PopupMenu.Item("Delete", "lib:cancel", () -> deleteGroup(groupId)),
                    new PopupMenu.Item("Set Weight", "item:anvil", () -> editGroupWeight(groupId)))));
        }

        private void ask(String title, String initial, int max, java.util.function.Consumer<String> done) {
            ScaledResolution res = new ScaledResolution(mc);
            int px = Mouse.getX() / res.getScaleFactor();
            int py = (mc.displayHeight - Mouse.getY()) / res.getScaleFactor();
            mc.displayGuiScreen(new NamePrompt(this, px + 7, py + 12, title, initial, max, done));
        }

        private void addEntry(int which) {
            DataNode.Compound none = DataNode.Compound.empty();
            switch (which) {
                case 0 -> createGroup(null);
                case 1 -> mc.displayGuiScreen(SelectorScreen.items(this, true, (stack, n) -> {
                    DataNode.Compound item = DataNode.Compound.empty().with("id", String.valueOf(stack.getItem().getRegistryName()));
                    if (stack.getMetadata() != 0) {
                        item = item.with("damage", stack.getMetadata());
                    }
                    if (stack.hasTagCompound() && !stack.getTagCompound().isEmpty()) {
                        item = item.with("nbt", com.levviata.reflib.api.data.Snbt.parse(stack.getTagCompound().toString()));
                    }
                    addWith("item", DataNode.Compound.empty().with("item", com.levviata.reflibquests.model.ItemCaps.split(item)).with("count", n));
                }));
                case 2 -> addWith("command", none.with("command", "/say Hi, @p!"));
                case 3 -> addWith("custom", none);
                case 4 -> ask("XP", "100", 9, text -> addWith("xp", none.with("xp", parsePositive(text, 100))));
                case 5 -> ask("XP Levels", "5", 9, text -> addWith("xp_levels", none.with("xp_levels", parsePositive(text, 5))));
                case 6 -> addWith("advancement", none.with("advancement", "minecraft:story/root"));
                case 7 -> addWith("toast", none.with("description", "Well done!"));
                default -> ask("Stage", "", 100, text -> addWith("gamestage", none.with("stage", text.strip())));
            }
        }

        private static int parsePositive(String text, int fallback) {
            try {
                return Math.max(1, Integer.parseInt(text.trim()));
            } catch (NumberFormatException ex) {
                return fallback;
            }
        }

        private void small(FontRenderer fr, Rect r, String label, int mx, int my, Rect clipTo) {
            Ui.smallButton(r, label, r.contains(mx, my) && clipTo.contains(mx, my), true);
        }

        private void iconButton(FontRenderer fr, Rect r, int mx, int my, Rect clipTo) {
            small(fr, r, "", mx, my, clipTo);
        }

        @Override
        protected void mouseClicked(int mouseX, int mouseY, int button) throws IOException {
            if (dragging) {
                return;
            }
            if (field != Field.NONE && (fieldRect == null || !fieldRect.contains(mouseX, mouseY))) {
                commitField();
            }
            if (button == 1) {
                for (Line line : lines) {
                    if (line.rect().contains(mouseX, mouseY)) {
                        if (line.rewardId().isEmpty()) {
                            groupMenu(line.groupId(), mouseX, mouseY);
                        } else {
                            entryMenu(line.rewardId(), mouseX, mouseY);
                        }
                        return;
                    }
                }
                return;
            }
            if (button != 0) {
                return;
            }
            if (scroller.press(mouseX, mouseY)) {
                return;
            }
            Runnable action = null;
            for (Object[] hit : hits) {
                if (((Rect) hit[0]).contains(mouseX, mouseY)) {
                    action = (Runnable) hit[1];
                    break;
                }
            }
            // A press on an entry may become a drag, so its click waits for the button to come up. The remove button
            // acts at once.
            for (Line line : lines) {
                if (!line.rewardId().isEmpty() && line.rect().contains(mouseX, mouseY)
                        && mouseX < line.rect().x() + line.rect().width() - 17
                        && (fieldRect == null || !fieldRect.contains(mouseX, mouseY))) {
                    pressed = line.rewardId();
                    pressedAction = action;
                    pressX = mouseX;
                    pressY = mouseY;
                    return;
                }
            }
            if (action != null) {
                action.run();
                return;
            }
            if (fieldRect != null && fieldRect.contains(mouseX, mouseY)) {
                return;
            }
            if (!window().contains(mouseX, mouseY)) {
                mc.displayGuiScreen(parent);
            }
        }

        @Override
        protected void mouseClickMove(int mouseX, int mouseY, int button, long timeSinceLastClick) {
            if (pressed.isEmpty()) {
                scroller.drag(mouseY);
            } else if (!dragging && Math.abs(mouseX - pressX) + Math.abs(mouseY - pressY) >= DRAG_START) {
                commitField();
                dragging = true;
            }
        }

        @Override
        protected void mouseReleased(int mouseX, int mouseY, int state) {
            if (state == 0 && !pressed.isEmpty()) {
                String id = pressed;
                boolean dragged = dragging;
                Runnable action = pressedAction;
                stopDrag();
                if (dragged) {
                    drop(id, mouseX, mouseY);
                } else if (action != null) {
                    action.run();
                }
                return;
            }
            scroller.release();
        }

        private void stopDrag() {
            pressed = "";
            pressedAction = null;
            dragging = false;
        }

        /** Where a dragged entry lands. Outside the list nothing happens. */
        private void drop(String id, int mouseX, int mouseY) {
            if (listArea == null || !listArea.contains(mouseX, mouseY)) {
                return;
            }
            for (Line line : lines) {
                if (!line.rect().contains(mouseX, mouseY)) {
                    continue;
                }
                if (line.rewardId().equals(id)) {
                    return;
                }
                if (!line.groupId().isEmpty()) {
                    change(t -> WeightGroups.join(t, id, line.groupId()));
                } else {
                    change(t -> WeightGroups.dropOnEntry(t, id, line.rewardId(), heldOut, RewardTablesScreen::newId));
                }
                return;
            }
            change(t -> WeightGroups.dragOut(t, id, heldOut));
        }

        @Override
        protected void keyTyped(char typed, int keyCode) throws IOException {
            if (dragging) {
                if (keyCode == Keyboard.KEY_ESCAPE) {
                    stopDrag();
                }
                return;
            }
            if (field == Field.NONE && TableEdits.historyKey(keyCode, isCtrlKeyDown())) {
                return;
            }
            if (field != Field.NONE) {
                if (keyCode == Keyboard.KEY_ESCAPE) {
                    field = Field.NONE;
                    editing = "";
                    fieldRect = null;
                } else if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
                    commitField();
                } else {
                    typeInto(edit, typed, keyCode, field != Field.GROUP_TITLE);
                }
                return;
            }
            if (keyCode == Keyboard.KEY_ESCAPE) {
                mc.displayGuiScreen(parent);
            }
        }

        @Override
        public void handleMouseInput() throws IOException {
            super.handleMouseInput();
            int wheel = Mouse.getEventDWheel();
            if (wheel != 0) {
                scroller.wheel(wheel);
            }
        }
    }

    @SideOnly(Side.CLIENT)
    private static final class TableProperties extends SettingsScreen {
        private final RewardTable table;
        private String title;
        private String empty;
        private String loot;
        private final String initialTitle;
        private final String initialEmpty;
        private final String initialLoot;
        private String hideTip;
        private String useTitle;
        private final String initialHideTip;
        private final String initialUseTitle;

        private String tagsText;
        private String iconChoice = IconPicker.KEEP;
        private String crateColor;
        private String crateGlow;
        private String crateId;
        private String crateName;
        private String dropBoss;
        private String dropMonster;
        private String dropPassive;
        private final Map<String, String> initialCrate = new HashMap<>();

        TableProperties(GuiScreen parent, RewardTable t) {
            super(parent, RichText.stripCodes(t.title.isEmpty() ? t.id : t.title));
            this.table = t;
            this.title = t.title;
            this.empty = trim(t.emptyWeight);
            this.loot = String.valueOf(t.lootSize);
            this.initialTitle = title;
            this.initialEmpty = empty;
            this.initialLoot = loot;
            this.hideTip = t.raw.getBool("hide_tooltip", false) ? "true" : "false";
            this.useTitle = t.raw.getBool("use_title", false) ? "true" : "false";
            this.initialHideTip = hideTip;
            this.initialUseTitle = useTitle;
            StringBuilder tg = new StringBuilder();
            for (DataNode n : t.raw.getList("tags")) {
                if (n instanceof DataNode.Str st) {
                    tg.append(tg.length() > 0 ? ", " : "").append(st.value());
                }
            }
            this.tagsText = tg.toString();
            DataNode.Compound crate = t.raw.getCompound("loot_crate");
            DataNode.Compound drops = crate.getCompound("drops");
            this.crateColor = String.format("#%06X", crate.getInt("color", 0xFFFFFF) & 0xFFFFFF);
            this.crateGlow = crate.getBool("glow", false) ? "true" : "false";
            this.crateId = crate.getString("string_id", t.id);
            this.crateName = crate.getString("item_name", "");
            this.dropBoss = String.valueOf(drops.getInt("boss", 0));
            this.dropMonster = String.valueOf(drops.getInt("monster", 0));
            this.dropPassive = String.valueOf(drops.getInt("passive", 0));
            initialCrate.put("loot_color", crateColor);
            initialCrate.put("loot_glow", crateGlow);
            initialCrate.put("loot_string_id", crateId);
            initialCrate.put("loot_item_name", crateName);
            initialCrate.put("loot_boss", dropBoss);
            initialCrate.put("loot_monster", dropMonster);
            initialCrate.put("loot_passive", dropPassive);
            final String initialTags = tagsText;
            section("Reward Table");
            titleRow = text("Title", () -> title, v -> title = v).tip("Custom title").untranslated(Untranslated.table(table.id));
            IconPicker.decorate(choice("Icon", IconPicker.ICON_CHOICES, () -> iconChoice, v -> iconChoice = v).tip("Custom icon").defaults("None"), t.raw.getCompound("icon"));
            text("Tags", () -> tagsText, v -> tagsText = v);
            number("Empty Weight", false, () -> empty, v -> empty = trim(Math.max(0, Float.parseFloat(v))))
                    .tip("Chance of getting nothing, in the same units as the entry weights.");
            choice("Hide Tooltip", List.of("false", "true"), () -> hideTip, v -> hideTip = v).defaults("false");
            number("Loot Size", true, () -> loot, v -> loot = String.valueOf(Math.max(0, Math.min(100, Integer.parseInt(v)))))
                    .tip("How many things a crate from this table gives.");
            choice("Use Title", List.of("false", "true"), () -> useTitle, v -> useTitle = v).defaults("false");
            section("Reward Table \u2192 Loot Crate");
            text("Color", () -> crateColor, v -> crateColor = v.startsWith("#") ? v.toUpperCase(Locale.ROOT) : "#" + v.toUpperCase(Locale.ROOT)).plainText().withSwatch()
                    .tip("Crate color.").defaults("#FFFFFF");
            choice("Glow", List.of("false", "true"), () -> crateGlow, v -> crateGlow = v).tip("Crate glows.").defaults("false");
            text("ID", () -> crateId, v -> crateId = v).tip("Crate ID.");
            text("Item Name", () -> crateName, v -> crateName = v).tip("Crate item name. Empty uses the table's title.").defaults("");
            section("Reward Table \u2192 Loot Crate \u2192 Entity Drops");
            number("Boss", true, () -> dropBoss, v -> dropBoss = String.valueOf(Math.max(0, Integer.parseInt(v)))).tip("Weight of this crate in boss drops.").defaults("0");
            number("Monster", true, () -> dropMonster, v -> dropMonster = String.valueOf(Math.max(0, Integer.parseInt(v)))).tip("Weight of this crate in monster drops.").defaults("0");
            number("Passive", true, () -> dropPassive, v -> dropPassive = String.valueOf(Math.max(0, Integer.parseInt(v)))).tip("Weight of this crate in passive mob drops.").defaults("0");
            this.initialTagsText = initialTags;
        }

        private final String initialTagsText;
        private final Entry titleRow;

        private void crateChanged(String key, String now) {
            if (!now.equals(initialCrate.get(key))) {
                TableEdits.record("set_table_prop", args("id", table.id).with("key", key)
                        .with("value", key.equals("loot_glow") ? now.toLowerCase(Locale.ROOT) : now));
            }
        }

        @Override
        protected void accepted() {
            if (!title.strip().isEmpty() && (!title.equals(initialTitle) || titleRow.confirmedUntranslated())) {
                TableEdits.record("rename_table", args("id", table.id).with("title", title.strip()));
            }
            if (!empty.equals(initialEmpty)) {
                TableEdits.record("set_table_prop", args("id", table.id).with("key", "empty_weight").with("value", empty));
            }
            if (!loot.equals(initialLoot)) {
                TableEdits.record("set_table_prop", args("id", table.id).with("key", "loot_size").with("value", loot));
            }
            if (!hideTip.equals(initialHideTip)) {
                TableEdits.record("set_table_prop", args("id", table.id).with("key", "hide_tooltip").with("value", hideTip.toLowerCase(Locale.ROOT)));
            }
            if (!useTitle.equals(initialUseTitle)) {
                TableEdits.record("set_table_prop", args("id", table.id).with("key", "use_title").with("value", useTitle.toLowerCase(Locale.ROOT)));
            }
            if (!tagsText.equals(initialTagsText)) {
                TableEdits.record("set_table_prop", args("id", table.id).with("key", "tags").with("value", tagsText));
            }
            if (!iconChoice.equals(IconPicker.KEEP)) {
                String value = iconChoice.equals(IconPicker.CLEAR) ? "clear" : iconChoice;
                TableEdits.record("set_table_prop", args("id", table.id).with("key", "icon").with("value", value));
            }
            crateChanged("loot_color", crateColor);
            crateChanged("loot_glow", crateGlow);
            crateChanged("loot_string_id", crateId);
            crateChanged("loot_item_name", crateName);
            crateChanged("loot_boss", dropBoss);
            crateChanged("loot_monster", dropMonster);
            crateChanged("loot_passive", dropPassive);
        }

        @Override
        protected void cancelled() {

        }
    }
}

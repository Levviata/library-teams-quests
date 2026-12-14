/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ChatAllowedCharacters;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import com.levviata.reflib.gui.Rect;
import com.levviata.reflibquests.theme.Tok;

@SideOnly(Side.CLIENT)
abstract class SettingsScreen extends GuiScreen {

    private static final int ROW = 11;
    /** Height of the title bar. */
    private static final int TITLE = 24;
    /** The gap on every side of the list: the same under the title bar as left and right of it. */
    private static final int SIDE = 4;
    /** Height of the strip under the list that holds the buttons. */
    private static final int FOOT = 30;

    enum Kind { SECTION, BOOL, CHOICE, NUMBER, TEXT }

    static final class Entry {
        final Kind kind;
        final String label;
        List<String> options = List.of();
        Supplier<String> get = () -> "";
        Consumer<String> set = v -> { };
        boolean integer;
        boolean open = true;
        String tip = "";
        String def = "";
        String initial;

        Supplier<Boolean> enabled = () -> true;

        Supplier<Boolean> invalid;

        /** The lang key of the text this row edits; while the editing language has no translation for it the row gets the red background. */
        String untranslatedKey;

        /** The user went into this text or number row and confirmed it, whether or not the value changed. */
        boolean confirmed;

        boolean valueLine;
        String min = "";
        String max = "";

        Supplier<String> info;

        boolean listOptions;

        boolean plain;

        Consumer<Consumer<String>> pick;

        java.util.function.Function<String, String> format;

        boolean swatch;

        /** A second stored value that changes together with this row's (like a Match row's type); undo and redo restore it too. */
        Supplier<String> aux;

        Consumer<String> auxSet;

        /** Set just before a pick is applied; becomes the companion's new value in the same undo step. */
        String pendingAux;

        Entry(Kind kind, String label) {
            this.kind = kind;
            this.label = label;
        }

        Entry tip(String text) {
            this.tip = text;
            return this;
        }

        Entry defaults(String text) {
            this.def = text;
            return this;
        }

        Entry enabledIf(Supplier<Boolean> when) {
            this.enabled = when;
            return this;
        }

        Entry range(String lowest, String highest) {
            this.min = lowest;
            this.max = highest;
            return this;
        }

        Entry showValue() {
            this.valueLine = true;
            return this;
        }

        Entry info(Supplier<String> line) {
            this.info = line;
            return this;
        }

        Entry listing() {
            this.listOptions = true;
            return this;
        }

        Entry plainText() {
            this.plain = true;
            return this;
        }

        Entry formatted(java.util.function.Function<String, String> how) {
            this.format = how;
            return this;
        }

        Entry companion(Supplier<String> get, Consumer<String> set) {
            this.aux = get;
            this.auxSet = set;
            return this;
        }

        Entry withSwatch() {
            this.swatch = true;
            return this;
        }

        /** Marks the row as the editor of this lang key's text, so it is washed red while that text is untranslated. */
        Entry untranslated(String key) {
            this.untranslatedKey = key;
            return this;
        }

        /** Whether this row was confirmed while its text is still untranslated: it must be sent even when unchanged. */
        boolean confirmedUntranslated() {
            return confirmed && untranslatedKey != null && Untranslated.flagged(untranslatedKey);
        }

        /** Draws the value in red while {@code bad} is true. */
        Entry invalidIf(Supplier<Boolean> bad) {
            this.invalid = bad;
            return this;
        }
    }

    protected final GuiScreen parent;
    private final String title;
    protected final List<Entry> entries = new ArrayList<>();
    private int scroll;
    /** The row Tab moved the editing focus to, scrolled into view on the next draw. */
    private Entry reveal;
    private int listMax;
    private Rect listView;
    private final DragScroll listDrag = new DragScroll();
    private Runnable heldClick;
    private Rect scrollTrack;
    private int scrollMax;
    private int scrollThumb;
    private boolean draggingBar;

    private void dragBar(int mouseY) {
        if (scrollTrack == null) {
            return;
        }
        double f = (mouseY - scrollTrack.y() - 2 - scrollThumb / 2.0) / Math.max(1, scrollTrack.height() - 4 - scrollThumb);
        scroll = (int) Math.round(Math.max(0, Math.min(1, f)) * scrollMax);
    }

    private Entry editing;
    private TextEditor edit = new TextEditor("", 120);
    private Rect fieldRect;
    private final List<Object[]> hit = new ArrayList<>();
    private final List<Object[]> hoverRows = new ArrayList<>();
    private record Change(Entry entry, String before, String after, String auxBefore, String auxAfter) {}
    private final java.util.ArrayDeque<Change> undoStack = new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<Change> redoStack = new java.util.ArrayDeque<>();

    /** A red line at the bottom left of the panel, above the buttons; empty for none. */
    protected String footerMessage() {
        return "";
    }

    /** The widest message the panel can show, so the room for it is kept even while there is none; empty for none. */
    protected String footerReserve() {
        return "";
    }

    private int footExtra() {
        return footerMessage().isEmpty() && footerReserve().isEmpty() ? 0 : 12;
    }

    /** The title shown in the title bar; a screen whose title follows one of its values overrides this. */
    protected String titleText() {
        return title;
    }

    SettingsScreen(GuiScreen parent, String title) {
        this.parent = parent;
        this.title = title;
    }

    protected boolean showDefault() {
        return false;
    }

    protected abstract void accepted();

    protected abstract void cancelled();

    protected final void section(String label) {
        entries.add(new Entry(Kind.SECTION, label));
    }

    protected final Entry bool(String label, Supplier<Boolean> get, Consumer<Boolean> set) {
        Entry e = new Entry(Kind.BOOL, label);
        e.get = () -> String.valueOf(get.get());
        e.set = v -> set.accept(Boolean.parseBoolean(v));
        entries.add(e);
        return e;
    }

    protected final Entry choice(String label, List<String> options, Supplier<String> get, Consumer<String> set) {
        Entry e = new Entry(Kind.CHOICE, label);
        e.options = options;
        e.get = get;
        e.set = set;
        entries.add(e);
        return e;
    }

    protected final Entry number(String label, boolean integer, Supplier<String> get, Consumer<String> set) {
        Entry e = new Entry(Kind.NUMBER, label);
        e.integer = integer;
        e.get = get;
        e.set = set;
        entries.add(e);
        return e;
    }

    protected final Entry text(String label, Supplier<String> get, Consumer<String> set) {
        Entry e = new Entry(Kind.TEXT, label);
        e.get = get;
        e.set = set;
        entries.add(e);
        return e;
    }

    /** A row holding an image; clicking it opens the image selector, whose empty cell clears the value. */
    protected final Entry image(String label, Supplier<String> get, Consumer<String> set) {
        Entry e = text(label, get, set).plainText();
        e.pick = done -> mc.displayGuiScreen(SelectorScreen.images(this, done).allowEmpty().preselectImage(e.get.get()));
        return e;
    }

    private int rowsHeight() {
        int h = 0;
        boolean open = true;
        for (Entry e : entries) {
            if (e.kind == Kind.SECTION) {
                open = e.open;
                h += ROW + 2;
            } else if (open) {
                h += ROW;
            }
        }
        return h;
    }

    private int labelWidest() {
        int w = 0;
        for (Entry e : entries) {
            if (e.kind != Kind.SECTION) {
                w = Math.max(w, fontRenderer.getStringWidth(e.label));
            }
        }
        return w;
    }

    private int sectionWidest() {
        int w = 0;
        for (Entry e : entries) {
            if (e.kind == Kind.SECTION) {
                w = Math.max(w, Ui.headingWidth(fontRenderer, e.label));
            }
        }
        return w;
    }

    private int valueOffset() {
        return 15 + labelWidest() + 6;
    }

    private int valueWidest() {
        int w = 0;
        for (Entry e : entries) {
            if (e.kind == Kind.SECTION) {
                continue;
            }
            String v = e.get.get();
            String shown = e.format != null ? e.format.apply(v) : e.kind == Kind.TEXT && !e.plain ? "\"" + v + "\"" : v;
            w = Math.max(w, fontRenderer.getStringWidth(shown) + (e.swatch ? 12 : 0));
        }
        return w;
    }

    private int sectionCount() {
        int n = 0;
        for (Entry e : entries) {
            if (e.kind == Kind.SECTION) {
                n++;
            }
        }
        return n;
    }

    protected float uiScale() {
        return 1f;
    }

    private int vw() {
        return (int) (width / uiScale());
    }

    private int vh() {
        return (int) (height / uiScale());
    }

    private Rect window() {
        int rowCount = 0;
        int fullRows = 0;
        int fullHeight = 0;
        boolean openNow = true;
        for (Entry e : entries) {
            if (e.kind == Kind.SECTION) {
                openNow = e.open;
                rowCount += 2;
                fullRows += 2;
                fullHeight += ROW + 2;
            } else {
                fullRows++;
                fullHeight += ROW;
                if (openNow) {
                    rowCount++;
                }
            }
        }
        int cap = Math.min(vh() - 20, (int) (vh() * 0.866));
        int chrome = TITLE + SIDE + FOOT + footExtra();
        int h = Math.min(chrome - 3 + ROW * (rowCount + 2), cap);
        // Whether the list can scroll with every section open, so the room kept for the bar does not change as sections collapse.
        int fullH = Math.min(chrome - 3 + ROW * (fullRows + 2), cap);
        int bar = fullHeight > fullH - chrome ? 12 : 0;
        int pad = 2 * SIDE;
        int valueNeed = valueOffset() + valueWidest() + (showDefault() ? 52 : 6) + pad + bar;
        int sectionNeed = sectionWidest() + 15 + 6 + pad + bar;
        int titleNeed = Math.max(fontRenderer.getStringWidth(titleText()) + 8 + 8 + 36,
                Math.max(fontRenderer.getStringWidth(footerMessage()), fontRenderer.getStringWidth(footerReserve())) + 2 * SIDE + 4);
        int w = Math.max(Math.max(valueOffset() + 86, 262), Math.max(valueNeed, Math.max(sectionNeed, titleNeed)));
        w = Math.min(w, vw() - 20);
        return new Rect((vw() - w) / 2, (vh() - h) / 2, w, h);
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

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void drawScreen(int screenMouseX, int screenMouseY, float partialTicks) {
        drawDefaultBackground();
        GlStateManager.pushMatrix();
        GlStateManager.scale(uiScale(), uiScale(), 1f);
        drawWindow((int) (screenMouseX / uiScale()), (int) (screenMouseY / uiScale()));
        GlStateManager.popMatrix();
    }

    private void drawWindow(int mouseX, int mouseY) {
        hit.clear();
        hoverRows.clear();
        FontRenderer fr = fontRenderer;
        Rect win = window();
        Ui.window(win, 24);

        String shownTitle = titleText();
        fr.drawString(shownTitle.startsWith("§l") ? shownTitle : "§n" + shownTitle, win.x() + 8, win.y() + 8, Theme.color(Tok.TEXT));
        // Collapsing and expanding mean nothing with fewer than two categories, so the arrows only show for two or more.
        if (sectionCount() >= 2) {
            Rect collapse = new Rect(win.x() + win.width() - 34, win.y() + 4, 14, 14);
            Rect expand = new Rect(win.x() + win.width() - 18, win.y() + 4, 14, 14);

            if (!Ui.icon(Ui.LIBRARY, "textures/icons/collapse.png", collapse.x(), collapse.y(), 14, 14, 0xFFFFFFFF)) {
                fr.drawStringWithShadow("-", collapse.x() + 4, collapse.y() + 2, 0x66CCFF);
            }
            if (!Ui.icon(Ui.LIBRARY, "textures/icons/expand.png", expand.x(), expand.y(), 14, 14, 0xFFFFFFFF)) {
                fr.drawStringWithShadow("+", expand.x() + 4, expand.y() + 2, 0x66CCFF);
            }
            hit.add(new Object[] {collapse, (Runnable) () -> entries.stream().filter(e -> e.kind == Kind.SECTION).forEach(e -> e.open = false)});
            hit.add(new Object[] {expand, (Runnable) () -> entries.stream().filter(e -> e.kind == Kind.SECTION).forEach(e -> e.open = true)});
        }
        Rect list = new Rect(win.x() + SIDE, win.y() + TITLE + SIDE, win.width() - 2 * SIDE, win.height() - TITLE - SIDE - FOOT - footExtra());
        Ui.content(list);
        int contentHeight = 0;
        boolean open = true;
        List<Object[]> rows = new ArrayList<>();
        for (Entry e : entries) {
            if (e.kind == Kind.SECTION) {
                open = e.open;
                rows.add(new Object[] {e, contentHeight});
                contentHeight += ROW + 2;
            } else if (open) {
                rows.add(new Object[] {e, contentHeight});
                contentHeight += ROW;
            }
        }
        int maxScroll = Math.max(0, contentHeight - list.height());
        if (reveal != null) {
            for (Object[] row : rows) {
                if (row[0] == reveal) {
                    int top = (Integer) row[1];
                    scroll = Math.max(Math.min(scroll, top), top + ROW - list.height());
                }
            }
            reveal = null;
        }
        scroll = Math.max(0, Math.min(maxScroll, scroll));
        listMax = maxScroll;
        listView = list;
        scissor(list);
        int valueX = list.x() + valueOffset();
        int rowWidth = list.width() - (maxScroll > 0 ? com.levviata.reflib.gui.Metrics.SCROLL_W + 1 : 0);
        for (Object[] row : rows) {
            Entry e = (Entry) row[0];
            int y = list.y() + (Integer) row[1] - scroll;
            if (y + ROW < list.y() || y > list.y() + list.height()) {
                continue;
            }
            Rect line = new Rect(list.x(), y, rowWidth, e.kind == Kind.SECTION ? ROW + 1 : ROW);
            if (e.kind == Kind.SECTION) {
                Ui.separator(line);
                if (!Ui.questsGui(e.open ? "arrow_expanded" : "arrow_collapsed", line.x() + 3, line.y() + 2, 8, 8, 0xFF55FF55)) {
                    fr.drawString(e.open ? "v" : ">", line.x() + 4, line.y() + 2, 0x55FF55);
                }
                Ui.drawHeading(fr, e.label, line.x() + 15, line.y() + 2, 0xFFFF55);
                hit.add(new Object[] {line, (Runnable) () -> e.open = !e.open});
                continue;
            }
            if (e.untranslatedKey != null) {
                Untranslated.washIf(e.untranslatedKey, line);
            }
            if (line.contains(mouseX, mouseY)) {
                com.levviata.reflib.gui.Draw.hoverOverlay(line);
            }
            Rect infoBox = new Rect(line.x() + 2, line.y() + 1, 10, 10);
            Ui.infoBox(infoBox, infoBox.contains(mouseX, mouseY));
            Ui.questsGui("info", infoBox.x() + 1, infoBox.y() + 1, 8, 8, 0xFFFFFFFF);
            hoverRows.add(new Object[] {infoBox, e});
            boolean live = e.enabled.get();
            fr.drawStringWithShadow(e.label, line.x() + 15, line.y() + 2, live ? 0xFFFFFF : 0x6E727C);
            String value = e.get.get();
            if (e.initial == null) {
                e.initial = value;
            }
            int color;
            String shown;
            if (e == editing) {
                shown = "";
                color = 0xFFFFFFFF;
                fieldRect = new Rect(valueX - 2, line.y(), line.x() + line.width() - 2 - (valueX - 2), ROW);
                RewardTablesScreen.drawField(fr, fieldRect, edit);
            } else if (e.pick != null && e.kind != Kind.BOOL) {
                shown = e.kind == Kind.TEXT && !e.plain ? "\"" + value + "\"" : e.kind == Kind.NUMBER && !e.integer ? formatDouble(value) : value;
                color = Theme.color(Tok.VALUE_SELECTOR);
            } else if (e.kind == Kind.BOOL) {
                shown = value.equals("true") ? "true" : "false";
                color = Theme.color(value.equals("true") ? Tok.VALUE_TRUE : Tok.VALUE_FALSE);
            } else if (e.kind == Kind.CHOICE) {
                shown = value;
                color = Theme.color(value.equals("true") ? Tok.VALUE_TRUE : value.equals("false") ? Tok.VALUE_FALSE : Tok.VALUE_CHOICE);
            } else if (e.kind == Kind.NUMBER) {
                shown = e.integer ? value : formatDouble(value);
                color = Theme.color(Tok.VALUE_NUMBER);
            } else {
                shown = e.plain ? value : "\"" + value + "\"";
                color = Theme.color(Tok.VALUE_TEXT);
            }
            if (e.format != null && e != editing) {
                shown = e.format.apply(value);
            }
            if (e.swatch && e != editing) {
                color = Theme.color(Tok.VALUE_COLOR);
            }
            boolean bad = e.invalid != null && e != editing && e.invalid.get();
            if (bad) {
                color = Theme.color(Tok.VALUE_INVALID);
            }
            if (!live) {
                color = (color >> 1 & 0x7F7F7F) | 0xFF000000;
            }
            String fitted = fr.trimStringToWidth(shown, list.x() + list.width() - valueX - (showDefault() ? 52 : 6));
            fr.drawStringWithShadow(bad ? "\u00a7n" + fitted : fitted, valueX, line.y() + 2, color & 0xFFFFFF);
            if (e.swatch && e != editing) {
                int rgb = 0xFFFFFF;
                try {
                    rgb = Integer.parseInt(value.startsWith("#") ? value.substring(1) : value, 16) & 0xFFFFFF;
                } catch (NumberFormatException ex) {

                }
                int sx = valueX + fr.getStringWidth(shown) + 6;
                Gui.drawRect(sx, line.y() + 3, sx + 6, line.y() + 9, 0xFF000000 | rgb);
            }
            if (showDefault() && e != editing && !value.equals(e.initial)) {

                Rect back = new Rect(line.x() + line.width() - 46, line.y() + 1, 42, ROW - 1);
                Ui.smallButton(back, "Default", back.contains(mouseX, mouseY), true);
                final String restore = e.initial;
                hit.add(new Object[] {back, (Runnable) () -> change(e, restore)});
            }
            hit.add(new Object[] {line, (Runnable) () -> activate(e)});
        }
        unscissor();

        String footer = footerMessage();
        if (!footer.isEmpty()) {
            fr.drawStringWithShadow(fr.trimStringToWidth(footer, win.width() - 2 * SIDE), win.x() + SIDE, win.y() + win.height() - 24 - 11, 0xFFFF5555);
        }
        Rect accept = new Rect(win.x() + win.width() - 5 - Ui.DIALOG_W - 5 - Ui.DIALOG_W, win.y() + win.height() - 24, Ui.DIALOG_W, Ui.DIALOG_H);
        Rect cancel = new Rect(win.x() + win.width() - 5 - Ui.DIALOG_W, win.y() + win.height() - 24, Ui.DIALOG_W, Ui.DIALOG_H);
        Ui.dialogButton(accept, true, accept.contains(mouseX, mouseY));
        Ui.dialogButton(cancel, false, cancel.contains(mouseX, mouseY));
        Rect undo = new Rect(win.x() + 8, win.y() + win.height() - 24, 20, 20);
        Rect redo = new Rect(undo.x() + 24, undo.y(), 20, 20);
        Ui.historyButton(undo, undo.contains(mouseX, mouseY), !undoStack.isEmpty(), false);
        Ui.historyButton(redo, redo.contains(mouseX, mouseY), !redoStack.isEmpty(), true);
        hit.add(new Object[] {undo, (Runnable) this::undo});
        hit.add(new Object[] {redo, (Runnable) this::redo});
        hit.add(new Object[] {accept, (Runnable) this::accept});
        hit.add(new Object[] {cancel, (Runnable) this::cancel});
        scrollTrack = null;
        if (maxScroll > 0) {

            Rect t = new Rect(list.x() + list.width() - com.levviata.reflib.gui.Metrics.SCROLL_W, list.y(), com.levviata.reflib.gui.Metrics.SCROLL_W, list.height());
            scrollTrack = t;
            scrollMax = maxScroll;
            scrollThumb = Ui.scrollTrack(t, scroll, list.height(), contentHeight, draggingBar);
        }

        if (editing == null && list.contains(mouseX, mouseY)) {
            for (Object[] h : hoverRows) {
                Entry e = (Entry) h[1];
                if (((Rect) h[0]).contains(mouseX, mouseY) && (!e.tip.isEmpty() || !defaultOf(e).isEmpty() || e.kind == Kind.TEXT && !e.label.equals("Tags")
                        || e.info != null || e.valueLine || e.listOptions || !e.min.isEmpty())) {
                    List<String> lines = new ArrayList<>();
                    lines.add("§n" + e.label);
                    if (!e.tip.isEmpty()) {
                        for (String t : e.tip.split("\n")) {
                            lines.add("§7§o" + t);
                        }
                    }
                    lines.add("");
                    if (e.info != null) {
                        lines.add("§b" + e.info.get().replaceFirst(": ", ": §f"));
                    }
                    if (e.valueLine) {
                        lines.add("§bValue: §f\"" + e.get.get() + "\"");
                    }
                    String shownDefault = defaultOf(e);
                    boolean emptyTextDefault = e.kind == Kind.TEXT && !e.label.equals("Tags") && shownDefault.isEmpty();
                    if ((!shownDefault.isEmpty() || e.valueLine || emptyTextDefault) && e.info == null && !e.label.equals("Tags")) {
                        lines.add("§bDefault: §f" + (e.kind == Kind.TEXT && !e.plain ? "\"" + shownDefault + "\"" : shownDefault));
                    }
                    if (!e.min.isEmpty()) {
                        lines.add("§bMin: §f" + e.min);
                    }
                    if (!e.max.isEmpty()) {
                        lines.add("§bMax: §f" + e.max);
                    }
                    if (e.listOptions && e.kind == Kind.CHOICE) {
                        lines.add("");
                        for (String o : e.options) {
                            lines.add(o.equals(e.get.get()) ? "§b+ " + o : "§8- " + o);
                        }
                    }
                    while (lines.size() > 1 && lines.get(lines.size() - 1).isEmpty()) {
                        lines.remove(lines.size() - 1);
                    }
                    // Long lines wrap at half the screen width.
                    List<String> wrapped = new ArrayList<>();
                    for (String l : lines) {
                        wrapped.addAll(fr.listFormattedStringToWidth(l, vw() / 2));
                    }
                    Ui.drawTooltip(fr, wrapped, mouseX, mouseY, vw(), vh());
                    break;
                }
            }
        }
        if (accept.contains(mouseX, mouseY)) {
            Ui.drawTooltip(fr, List.of("§7[⇧ + Enter]"), mouseX, mouseY, vw(), vh());
        } else if (cancel.contains(mouseX, mouseY)) {
            Ui.drawTooltip(fr, List.of("§7[ESC]"), mouseX, mouseY, vw(), vh());
        } else if (undo.contains(mouseX, mouseY)) {
            Ui.drawTooltip(fr, List.of("Undo", "§7[Ctrl + Z]"), mouseX, mouseY, vw(), vh());
        } else if (redo.contains(mouseX, mouseY)) {
            Ui.drawTooltip(fr, List.of("Redo", "§7[Ctrl + Y]"), mouseX, mouseY, vw(), vh());
        }
    }

    private static String formatDouble(String value) {
        try {
            double d = Double.parseDouble(value);
            if (d == Math.rint(d) && Math.abs(d) < 1e9) {
                return String.valueOf((long) d);
            }
            return String.format(java.util.Locale.getDefault(), "%.2f", d);
        } catch (NumberFormatException ex) {
            return value;
        }
    }

    private void scissor(Rect r) {
        double f = new ScaledResolution(mc).getScaleFactor() * uiScale();
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor((int) (r.x() * f), (int) (mc.displayHeight - (r.y() + r.height()) * f), (int) Math.max(0, r.width() * f), (int) Math.max(0, r.height() * f));
    }

    private void unscissor() {
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
    }

    private static String defaultOf(Entry e) {
        if (!e.def.isEmpty() || e.label.equals("Tags")) {
            return e.def;
        }
        switch (e.kind) {
            case BOOL:
                return "false";
            case NUMBER:
                return "0";
            case CHOICE:
                return e.options.contains("default") ? "default" : e.options.contains("Default") ? "Default" : e.options.contains("false") ? "false" : "";
            default:
                return "";
        }
    }

    private void activate(Entry e) {
        commitEdit();
        if (!e.enabled.get()) {
            return;
        }
        if (e.pick != null) {
            e.pick.accept(v -> change(e, v));
            return;
        }
        switch (e.kind) {
            case BOOL:
                change(e, String.valueOf(!Boolean.parseBoolean(e.get.get())));
                break;
            case CHOICE: {
                int i = e.options.indexOf(e.get.get());
                change(e, e.options.get((i + 1) % e.options.size()));
                break;
            }
            case NUMBER:
            case TEXT:
                editing = e;
                edit = new TextEditor(e.get.get(), 120);
                edit.selectAll();
                break;
            default:
                break;
        }
    }

    private void change(Entry e, String value) {
        String before = e.get.get();
        String auxBefore = e.aux == null ? null : e.aux.get();
        if (e.pendingAux != null && e.auxSet != null) {
            e.auxSet.accept(e.pendingAux);
        }
        e.pendingAux = null;
        e.set.accept(value);
        String after = e.get.get();
        String auxAfter = e.aux == null ? null : e.aux.get();
        if (!after.equals(before) || auxBefore != null && !auxBefore.equals(auxAfter)) {
            undoStack.push(new Change(e, before, after, auxBefore, auxAfter));
            redoStack.clear();
        }
    }

    private void undo() {
        if (undoStack.isEmpty()) {
            return;
        }
        Change c = undoStack.pop();
        c.entry().set.accept(c.before());
        if (c.auxBefore() != null && c.entry().auxSet != null) {
            c.entry().auxSet.accept(c.auxBefore());
        }
        redoStack.push(c);
    }

    private void redo() {
        if (redoStack.isEmpty()) {
            return;
        }
        Change c = redoStack.pop();
        c.entry().set.accept(c.after());
        if (c.auxAfter() != null && c.entry().auxSet != null) {
            c.entry().auxSet.accept(c.auxAfter());
        }
        undoStack.push(c);
    }

    /**
     * Moves the text editing to the next (or, with {@code back}, previous) editable row that is showing, wrapping around, and
     * scrolls it into view. With no row being edited, it starts on the first (or last) one.
     */
    private void tab(boolean back) {
        List<Entry> fields = new ArrayList<>();
        boolean open = true;
        for (Entry e : entries) {
            if (e.kind == Kind.SECTION) {
                open = e.open;
            } else if (open && (e.kind == Kind.NUMBER || e.kind == Kind.TEXT) && e.pick == null && e.enabled.get()) {
                fields.add(e);
            }
        }
        if (fields.isEmpty()) {
            return;
        }
        int at = fields.indexOf(editing);
        int next = at < 0 ? (back ? fields.size() - 1 : 0) : Math.floorMod(at + (back ? -1 : 1), fields.size());
        Entry target = fields.get(next);
        activate(target);
        reveal = target;
    }

    private void commitEdit() {
        if (editing == null) {
            return;
        }
        try {
            change(editing, edit.text().trim());
            editing.confirmed = true;
        } catch (RuntimeException ignored) {

        }
        editing = null;
    }

    private void accept() {
        commitEdit();
        accepted();
        mc.displayGuiScreen(parent);
    }

    private void cancel() {
        cancelled();
        mc.displayGuiScreen(parent);
    }

    @Override
    protected void mouseClicked(int screenX, int screenY, int mouseButton) throws IOException {
        clicked((int) (screenX / uiScale()), (int) (screenY / uiScale()), mouseButton);
    }

    private void clicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (mouseButton != 0) {
            return;
        }
        if (scrollTrack != null && scrollTrack.contains(mouseX, mouseY)) {
            commitEdit();
            draggingBar = true;
            dragBar(mouseY);
            return;
        }
        if (editing != null && fieldRect != null && fieldRect.contains(mouseX, mouseY)) {
            edit.setCaret(caretAt(mouseX), isShiftKeyDown());
            draggingField = true;
            return;
        }
        boolean inList = listView != null && listMax > 0 && listView.contains(mouseX, mouseY);
        for (int i = hit.size() - 1; i >= 0; i--) {
            Rect r = (Rect) hit.get(i)[0];
            if (r.contains(mouseX, mouseY)) {
                Runnable action = (Runnable) hit.get(i)[1];
                if (inList) {
                    // Dragging scrolls the list; the row only reacts if the button comes up without a drag.
                    listDrag.press(mouseY);
                    heldClick = action;
                } else {
                    action.run();
                }
                return;
            }
        }
        if (inList) {
            listDrag.press(mouseY);
            heldClick = null;
        }
        commitEdit();
    }

    private boolean draggingField;

    private int caretAt(int mouseX) {
        String text = edit.text();
        int caret = Math.min(edit.caret(), text.length());
        int room = fieldRect.width() - 8;
        int first = 0;
        while (first < caret && fontRenderer.getStringWidth(text.substring(first, caret)) > room) {
            first++;
        }
        int x = fieldRect.x() + 3;
        int i = first;
        while (i < text.length() && x + fontRenderer.getStringWidth(text.substring(first, i + 1)) - fontRenderer.getCharWidth(text.charAt(i)) / 2 < mouseX) {
            i++;
        }
        return i;
    }

    @Override
    protected void mouseClickMove(int screenX, int screenY, int button, long timeSinceLastClick) {
        dragged((int) (screenX / uiScale()), (int) (screenY / uiScale()));
    }

    private void dragged(int mouseX, int mouseY) {
        if (draggingBar) {
            dragBar(mouseY);
            return;
        }
        if (draggingField && editing != null && fieldRect != null) {
            edit.setCaret(caretAt(mouseX), true);
            return;
        }
        int moved = listDrag.drag(mouseY, 1);
        if (moved != 0) {
            scroll = Math.max(0, Math.min(listMax, scroll + moved));
        }
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        draggingField = false;
        draggingBar = false;
        if (listDrag.pressed()) {
            boolean dragged = listDrag.release();
            Runnable held = heldClick;
            heldClick = null;
            if (!dragged && held != null) {
                held.run();
            }
        }
    }

    @Override
    protected void keyTyped(char typed, int keyCode) throws IOException {
        if (editing != null) {
            if (keyCode == Keyboard.KEY_ESCAPE) {
                editing = null;
            } else if (keyCode == Keyboard.KEY_TAB) {
                tab(GuiScreen.isShiftKeyDown());
            } else if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
                commitEdit();
            } else {
                RewardTablesScreen.typeInto(edit, typed, keyCode, false);
            }
            return;
        }
        if (keyCode == Keyboard.KEY_TAB) {
            tab(GuiScreen.isShiftKeyDown());
        } else if (keyCode == Keyboard.KEY_Z && GuiScreen.isCtrlKeyDown()) {
            undo();
        } else if (keyCode == Keyboard.KEY_Y && GuiScreen.isCtrlKeyDown()) {
            redo();
        } else if (keyCode == Keyboard.KEY_ESCAPE) {
            cancel();
        } else if ((keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) && GuiScreen.isShiftKeyDown()) {
            accept();
        }
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            scroll -= Integer.signum(wheel) * 18;
        }
    }
}

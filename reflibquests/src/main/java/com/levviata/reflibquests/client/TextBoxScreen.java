/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;

import javax.annotation.Nullable;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ChatAllowedCharacters;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import com.levviata.reflib.gui.Rect;
import com.levviata.reflib.gui.ViewTransform;
import com.levviata.reflibquests.model.TextBox;

/**
 * Writing in a text object, in the manner of the classic paint programs: the box is typed in where it stands on the map,
 * its frame moves it, its handles resize it, and a panel at the right holds the font options. Ctrl+Enter or a click
 * outside confirms, Esc cancels. A rotated box is shown upright while it is written in.
 */
@SideOnly(Side.CLIENT)
final class TextBoxScreen extends GuiScreen {

    /** What was confirmed: the text, and the box's centre in grid units with its size in grid units. */
    record Result(TextBox box, double x, double y, double width, double height) {}

    @FunctionalInterface
    interface Confirm {
        void accept(Result result);
    }

    /** The picture being written in, which the map leaves out meanwhile. */
    static String editingId = "";

    private static final int PANEL_W = 150;
    private static final int PANEL_H = 180;
    private static final int HANDLE = 5;
    private static final double MIN_WIDTH = 16;
    private static final int LIST_ROWS = 8;
    private static final int[] COLORS = {
        0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
        0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF};

    private static final int SIZE = 0;
    private static final int OPACITY = 1;
    private static final int SPACING = 2;
    private static final int HEX = 3;
    private static final int BG_OPACITY = 4;

    private record Button(Rect rect, String label, boolean on, Runnable action) {}

    private final GuiScreen parent;
    private final ViewTransform view;
    private final double grid;
    private final double unit;
    private final double angle;
    private final boolean locked;
    private final TextBox box;
    private final Confirm confirmed;
    /** The box's centre in grid units, and its size in map pixels at 100% zoom. */
    private double cx;
    private double cy;
    private double boxW;
    private double boxH;

    private int focus = -1;
    private TextEditor field;
    private boolean colorsBackground;
    private boolean fontList;
    private int fontScroll;
    /** 0 nothing, 1 selecting text, 2 moving, 3 resizing. */
    private int drag;
    private int dragX;
    private int dragY;
    private double dragLeft;
    private double dragTop;
    private boolean fromLeft;
    private boolean fromRight;
    private boolean fromTop;
    private boolean fromBottom;

    /**
     * @param id the picture being edited, or "" for a new one
     * @param grid map pixels per grid unit of position
     * @param unit map pixels per unit of a picture's width and height
     */
    TextBoxScreen(GuiScreen parent, String id, ViewTransform view, double grid, double unit, TextBox box,
            double x, double y, double width, double height, double rotation, boolean locked, Confirm confirmed) {
        this.parent = parent;
        this.view = view;
        this.grid = grid;
        this.unit = unit;
        this.box = box;
        this.cx = x;
        this.cy = y;
        this.boxW = width * unit;
        this.boxH = height * unit;
        this.angle = Math.toRadians(rotation);
        this.locked = locked;
        this.confirmed = confirmed;
        editingId = id;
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
        editingId = "";
        super.onGuiClosed();
    }

    private double zoom() {
        return view.zoom();
    }

    private double left() {
        return view.screenX(cx * grid) - boxW * zoom() / 2;
    }

    private double top() {
        return view.screenY(cy * grid) - boxH * zoom() / 2;
    }

    /** Moves the centre by a distance in the box's own, unturned directions, so the opposite edge stays put. */
    private void shift(double dx, double dy) {
        cx += (Math.cos(angle) * dx - Math.sin(angle) * dy) / grid;
        cy += (Math.sin(angle) * dx + Math.cos(angle) * dy) / grid;
    }

    /** The box grows downward to hold its text. */
    private void grow() {
        double need = Math.min(200 * unit, TextBox.contentHeight(box.layout(TextBoxRenderer.MEASURE, boxW)));
        if (need > boxH) {
            shift(0, (need - boxH) / 2);
            boxH = need;
        }
    }

    private Rect panel() {
        return new Rect(Math.max(4, width - PANEL_W - 30), Math.max(4, (height - PANEL_H) / 2), PANEL_W, PANEL_H);
    }

    private Rect fieldRect(Rect p, int which) {
        return switch (which) {
            case SIZE -> new Rect(p.x() + 30, p.y() + 34, 30, 14);
            case OPACITY -> new Rect(p.x() + 112, p.y() + 34, 30, 14);
            case SPACING -> new Rect(p.x() + 112, p.y() + 70, 30, 14);
            case HEX -> new Rect(p.x() + 8, p.y() + 144, 60, 14);
            default -> new Rect(p.x() + 112, p.y() + 162, 30, 14);
        };
    }

    private Rect fontButton(Rect p) {
        return new Rect(p.x() + 8, p.y() + 16, PANEL_W - 16, 14);
    }

    private Rect infoRect(Rect p) {
        return new Rect(p.x() + PANEL_W - 18, p.y() + 3, 10, 10);
    }

    private Rect swatch(Rect p, int i) {
        return new Rect(p.x() + 11 + i % 8 * 16, p.y() + 108 + i / 8 * 16, 15, 15);
    }

    private String fieldValue(int which) {
        TextBox.Style s = box.current();
        return switch (which) {
            case SIZE -> String.valueOf(s.size());
            case OPACITY -> String.valueOf(Math.round(s.alpha() * 100 / 255f));
            case SPACING -> String.valueOf(box.spacing());
            case HEX -> {
                int c = colorsBackground ? box.background() : s.color();
                yield c < 0 ? "" : String.format(Locale.ROOT, "#%06X", c);
            }
            default -> String.valueOf(Math.round(box.backgroundAlpha() * 100 / 255f));
        };
    }

    private void focusField(int which) {
        commitField();
        focus = which;
        field = new TextEditor(fieldValue(which), 8);
        field.selectAll();
    }

    /** Applies what was typed in the focused field and gives the keys back to the text. */
    private void commitField() {
        if (focus < 0) {
            return;
        }
        int which = focus;
        String typed = field.text().strip();
        boolean changed = field.changed();
        focus = -1;
        field = null;
        if (!changed) {
            return;
        }
        try {
            if (which == HEX) {
                String hex = typed.startsWith("#") ? typed.substring(1) : typed;
                if (hex.length() == 6) {
                    setColor(Integer.parseInt(hex, 16));
                }
                return;
            }
            int n = Integer.parseInt(typed);
            switch (which) {
                case SIZE -> box.apply(s -> s.withSize(n));
                case OPACITY -> box.apply(s -> s.withAlpha(Math.round(Math.max(0, Math.min(100, n)) * 255 / 100f)));
                case SPACING -> box.setSpacing(n);
                default -> box.setBackground(box.background(), Math.round(Math.max(0, Math.min(100, n)) * 255 / 100f));
            }
            grow();
        } catch (NumberFormatException ex) {
            // What does not read as a number changes nothing.
        }
    }

    private void setColor(int color) {
        if (colorsBackground) {
            box.setBackground(color, box.backgroundAlpha());
        } else {
            box.apply(s -> s.withColor(color));
        }
    }

    private void style(UnaryOperator<TextBox.Style> change) {
        box.apply(change);
        grow();
    }

    private List<Button> buttons(Rect p) {
        List<Button> out = new ArrayList<>();
        TextBox.Style s = box.current();
        int x = p.x() + 9;
        int y = p.y() + 52;
        out.add(new Button(new Rect(x, y, 20, 14), "§lB", s.bold(), () -> style(v -> v.withBold(!s.bold()))));
        out.add(new Button(new Rect(x + 22, y, 20, 14), "§oI", s.italic(), () -> style(v -> v.withItalic(!s.italic()))));
        out.add(new Button(new Rect(x + 44, y, 20, 14), "§nU", s.underline(), () -> style(v -> v.withUnderline(!s.underline()))));
        out.add(new Button(new Rect(x + 66, y, 20, 14), "§mS", s.strikethrough(),
                () -> style(v -> v.withStrikethrough(!s.strikethrough()))));
        out.add(new Button(new Rect(x + 88, y, 20, 14), "§kO", s.obfuscated(), () -> style(v -> v.withObfuscated(!s.obfuscated()))));
        out.add(new Button(new Rect(x + 110, y, 22, 14), "Sh", s.shadow(), () -> style(v -> v.withShadow(!s.shadow()))));
        String[] aligns = {"left", "center", "right"};
        String[] letters = {"L", "C", "R"};
        for (int i = 0; i < 3; i++) {
            String a = aligns[i];
            out.add(new Button(new Rect(x + i * 20, p.y() + 70, 18, 14), letters[i], box.align().equals(a), () -> box.setAlign(a)));
        }
        out.add(new Button(new Rect(p.x() + 8, p.y() + 90, 66, 14), "Text color", !colorsBackground, () -> colorsBackground = false));
        out.add(new Button(new Rect(p.x() + 76, p.y() + 90, 66, 14), "Background", colorsBackground, () -> colorsBackground = true));
        if (colorsBackground) {
            out.add(new Button(new Rect(p.x() + 72, p.y() + 144, 36, 14), "None", box.background() < 0,
                    () -> box.setBackground(-1, box.backgroundAlpha())));
        }
        return out;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        Ui.drawBehind(parent, this, partialTicks);
        grow();
        drawBox();
        drawPanel(mouseX, mouseY);
    }

    private void drawBox() {
        double x = left();
        double y = top();
        double z = zoom();
        GlStateManager.pushMatrix();
        GlStateManager.translate(x, y, 0);
        GlStateManager.scale(z, z, 1);
        TextBoxRenderer.draw(box, boxW, boxH, 1f);
        List<TextBox.Row> rows = box.layout(TextBoxRenderer.MEASURE, boxW);
        if (box.hasSelection()) {
            for (TextBox.Row row : rows) {
                int from = Math.max(row.start(), box.selStart());
                int to = Math.min(row.end(), box.selEnd());
                if (from < to) {
                    TextBoxRenderer.fill(box.xOf(TextBoxRenderer.MEASURE, row, from), row.top(),
                            box.xOf(TextBoxRenderer.MEASURE, row, to), row.top() + row.height(), 0x663377FF);
                }
            }
        }
        if (focus < 0 && System.currentTimeMillis() / 500 % 2 == 0) {
            TextBox.Row row = rows.get(TextBox.rowOf(rows, box.caret()));
            double at = box.xOf(TextBoxRenderer.MEASURE, row, box.caret());
            TextBoxRenderer.fill(at, row.top(), at + 1 / z, row.top() + row.height(), 0xFFFFFFFF);
        }
        GlStateManager.popMatrix();
        double w = boxW * z;
        double h = boxH * z;
        TextBoxRenderer.fill(x - 1, y - 1, x + w + 1, y, 0xFFFFFFFF);
        TextBoxRenderer.fill(x - 1, y + h, x + w + 1, y + h + 1, 0xFFFFFFFF);
        TextBoxRenderer.fill(x - 1, y, x, y + h, 0xFFFFFFFF);
        TextBoxRenderer.fill(x + w, y, x + w + 1, y + h, 0xFFFFFFFF);
        if (!locked) {
            for (int i = 0; i <= 2; i++) {
                for (int j = 0; j <= 2; j++) {
                    if (i != 1 || j != 1) {
                        double hx = x + w * i / 2 + (i - 1) * HANDLE / 2.0;
                        double hy = y + h * j / 2 + (j - 1) * HANDLE / 2.0;
                        TextBoxRenderer.fill(hx - HANDLE / 2.0, hy - HANDLE / 2.0, hx + HANDLE / 2.0, hy + HANDLE / 2.0, 0xFFFFFFFF);
                    }
                }
            }
        }
    }

    private void drawPanel(int mouseX, int mouseY) {
        Rect p = panel();
        Ui.shadow(p);
        Ui.popup(p);
        fontRenderer.drawStringWithShadow("Text", p.x() + 8, p.y() + 4, 0xFFFFFF);
        Rect info = infoRect(p);
        Ui.infoBox(info, info.contains(mouseX, mouseY));
        Ui.questsGui("info", info.x() + 1, info.y() + 1, 8, 8, 0xFFFFFFFF);
        TextBox.Style s = box.current();
        Rect font = fontButton(p);
        Ui.vanillaButton(font, font.contains(mouseX, mouseY));
        fontRenderer.drawStringWithShadow(fontRenderer.trimStringToWidth(TextFonts.label(s.font()), font.width() - 8),
                font.x() + 4, font.y() + 3, 0xFFFFFF);
        label("Size", p.x() + 8, p.y() + 37);
        label("Opacity %", p.x() + 62, p.y() + 37);
        label("Line %", p.x() + 76, p.y() + 73);
        label("Bg opacity %", p.x() + 8, p.y() + 165);
        for (Button b : buttons(p)) {
            Ui.vanillaButton(b.rect(), b.rect().contains(mouseX, mouseY));
            if (b.on()) {
                Ui.outline(b.rect(), 0xFFFFFF55);
            }
            fontRenderer.drawStringWithShadow(b.label(), b.rect().x() + (b.rect().width() - fontRenderer.getStringWidth(b.label())) / 2,
                    b.rect().y() + 3, b.on() ? 0xFFFF55 : 0xFFFFFF);
        }
        int chosen = colorsBackground ? box.background() : s.color();
        for (int i = 0; i < COLORS.length; i++) {
            Rect r = swatch(p, i);
            Gui.drawRect(r.x(), r.y(), r.x() + r.width(), r.y() + r.height(), 0xFF000000 | COLORS[i]);
            if (COLORS[i] == chosen) {
                Ui.outline(r, COLORS[i] == 0xFFFFFF ? 0xFF000000 : 0xFFFFFFFF);
            }
        }
        for (int i = SIZE; i <= BG_OPACITY; i++) {
            Ui.field(fieldRect(p, i), focus == i ? field : new TextEditor(fieldValue(i), 8), focus == i, i == HEX ? "#RRGGBB" : null);
        }
        if (fontList) {
            drawFontList(p, mouseX, mouseY);
        } else if (info.contains(mouseX, mouseY)) {
            drawHoveringText(List.of("Ctrl+Enter or a click outside confirms.",
                    "§7Esc cancels. Enter starts a new line.",
                    "§7Options change the selected characters,",
                    "§7or all the text when nothing is selected.",
                    "§7A typed value applies on Enter or on leaving its field.",
                    "§7Drag the frame to move, a handle to resize.",
                    "§7More fonts: put .ttf or .otf files in a resource pack's",
                    "§7" + TextFonts.FOLDER), mouseX, mouseY);
        }
    }

    private void label(String text, int x, int y) {
        fontRenderer.drawStringWithShadow(text, x, y, 0xCCCCCC);
    }

    private Rect fontRow(Rect p, int row) {
        Rect f = fontButton(p);
        return new Rect(f.x(), f.y() + f.height() + row * 12, f.width(), 12);
    }

    private void drawFontList(Rect p, int mouseX, int mouseY) {
        List<String> names = TextFonts.names();
        fontScroll = Math.max(0, Math.min(fontScroll, names.size() - LIST_ROWS));
        for (int i = 0; i < Math.min(LIST_ROWS, names.size()); i++) {
            Rect r = fontRow(p, i);
            String name = names.get(fontScroll + i);
            Gui.drawRect(r.x(), r.y(), r.x() + r.width(), r.y() + r.height(), r.contains(mouseX, mouseY) ? 0xFF505050 : 0xFF202020);
            fontRenderer.drawStringWithShadow(fontRenderer.trimStringToWidth(TextFonts.label(name), r.width() - 8),
                    r.x() + 4, r.y() + 2, name.equals(box.current().font()) ? 0xFFFF55 : 0xFFFFFF);
        }
    }

    private void confirm() {
        commitField();
        grow();
        Result result = new Result(box, cx, cy, boxW / unit, boxH / unit);
        mc.displayGuiScreen(parent);
        confirmed.accept(result);
    }

    /** The character position under the point. */
    private int indexAt(int mouseX, int mouseY) {
        return box.indexAt(TextBoxRenderer.MEASURE, box.layout(TextBoxRenderer.MEASURE, boxW),
                (mouseX - left()) / zoom(), (mouseY - top()) / zoom());
    }

    @Nullable
    private boolean[] handleAt(int mouseX, int mouseY) {
        double x = left();
        double y = top();
        double w = boxW * zoom();
        double h = boxH * zoom();
        for (int i = 0; i <= 2; i++) {
            for (int j = 0; j <= 2; j++) {
                double hx = x + w * i / 2 + (i - 1) * HANDLE / 2.0;
                double hy = y + h * j / 2 + (j - 1) * HANDLE / 2.0;
                if ((i != 1 || j != 1) && Math.abs(mouseX - hx) <= HANDLE / 2.0 + 1 && Math.abs(mouseY - hy) <= HANDLE / 2.0 + 1) {
                    return new boolean[] {i == 0, i == 2, j == 0, j == 2};
                }
            }
        }
        return null;
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) throws IOException {
        if (button != 0) {
            return;
        }
        Rect p = panel();
        if (fontList) {
            List<String> names = TextFonts.names();
            fontList = false;
            for (int i = 0; i < Math.min(LIST_ROWS, names.size() - fontScroll); i++) {
                if (fontRow(p, i).contains(mouseX, mouseY)) {
                    String name = names.get(fontScroll + i);
                    style(s -> s.withFont(name));
                }
            }
            return;
        }
        if (p.contains(mouseX, mouseY)) {
            clickPanel(p, mouseX, mouseY);
            return;
        }
        double x = left();
        double y = top();
        double w = boxW * zoom();
        double h = boxH * zoom();
        boolean[] handle = locked ? null : handleAt(mouseX, mouseY);
        boolean inside = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
        boolean frame = mouseX >= x - 5 && mouseX <= x + w + 5 && mouseY >= y - 5 && mouseY <= y + h + 5;
        dragX = mouseX;
        dragY = mouseY;
        if (handle != null) {
            commitField();
            drag = 3;
            fromLeft = handle[0];
            fromRight = handle[1];
            fromTop = handle[2];
            fromBottom = handle[3];
        } else if (inside) {
            commitField();
            drag = 1;
            box.setCaret(indexAt(mouseX, mouseY), isShiftKeyDown());
        } else if (frame) {
            commitField();
            drag = locked ? 0 : 2;
        } else {
            confirm();
        }
    }

    private void clickPanel(Rect p, int mouseX, int mouseY) {
        for (int i = SIZE; i <= BG_OPACITY; i++) {
            if (fieldRect(p, i).contains(mouseX, mouseY)) {
                if (focus != i) {
                    focusField(i);
                }
                return;
            }
        }
        commitField();
        if (fontButton(p).contains(mouseX, mouseY)) {
            fontList = true;
            fontScroll = 0;
            return;
        }
        for (Button b : buttons(p)) {
            if (b.rect().contains(mouseX, mouseY)) {
                b.action().run();
                return;
            }
        }
        for (int i = 0; i < COLORS.length; i++) {
            if (swatch(p, i).contains(mouseX, mouseY)) {
                setColor(COLORS[i]);
            }
        }
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int button, long since) {
        double dx = (mouseX - dragX) / zoom();
        double dy = (mouseY - dragY) / zoom();
        if (drag == 1) {
            box.setCaret(indexAt(mouseX, mouseY), true);
        } else if (drag == 2) {
            cx += dx / grid;
            cy += dy / grid;
        } else if (drag == 3) {
            double w = fromLeft ? boxW - dx : fromRight ? boxW + dx : boxW;
            double h = fromTop ? boxH - dy : fromBottom ? boxH + dy : boxH;
            w = Math.max(MIN_WIDTH, Math.min(200 * unit, w));
            double least = TextBox.contentHeight(box.layout(TextBoxRenderer.MEASURE, w));
            h = Math.max(Math.min(200 * unit, least), Math.min(200 * unit, h));
            shift((fromLeft ? boxW - w : w - boxW) / 2, (fromTop ? boxH - h : h - boxH) / 2);
            boxW = w;
            boxH = h;
        } else {
            return;
        }
        dragX = mouseX;
        dragY = mouseY;
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        drag = 0;
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (fontList && wheel != 0) {
            fontScroll += wheel > 0 ? -1 : 1;
        }
    }

    @Override
    protected void keyTyped(char typed, int keyCode) throws IOException {
        boolean enter = keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER;
        if (keyCode == Keyboard.KEY_ESCAPE) {
            if (fontList) {
                fontList = false;
            } else {
                mc.displayGuiScreen(parent);
            }
            return;
        }
        if (enter && isCtrlKeyDown()) {
            confirm();
            return;
        }
        if (focus >= 0) {
            if (enter || keyCode == Keyboard.KEY_TAB) {
                commitField();
            } else {
                RewardTablesScreen.typeInto(field, typed, keyCode, focus != HEX);
            }
            return;
        }
        type(typed, keyCode, enter);
        grow();
    }

    private void type(char typed, int keyCode, boolean enter) {
        boolean shift = isShiftKeyDown();
        if (isKeyComboCtrlA(keyCode)) {
            box.selectAll();
        } else if (isKeyComboCtrlC(keyCode)) {
            if (box.hasSelection()) {
                setClipboardString(box.selected());
            }
        } else if (isKeyComboCtrlX(keyCode)) {
            if (box.hasSelection()) {
                setClipboardString(box.selected());
                box.deleteSelection();
            }
        } else if (isKeyComboCtrlV(keyCode)) {
            box.insert(getClipboardString());
        } else if (isCtrlKeyDown() && keyCode == Keyboard.KEY_Z) {
            box.undo();
        } else if (isCtrlKeyDown() && keyCode == Keyboard.KEY_Y) {
            box.redo();
        } else if (isCtrlKeyDown() && keyCode == Keyboard.KEY_B) {
            boolean on = box.current().bold();
            box.apply(s -> s.withBold(!on));
        } else if (isCtrlKeyDown() && keyCode == Keyboard.KEY_I) {
            boolean on = box.current().italic();
            box.apply(s -> s.withItalic(!on));
        } else if (isCtrlKeyDown() && keyCode == Keyboard.KEY_U) {
            boolean on = box.current().underline();
            box.apply(s -> s.withUnderline(!on));
        } else if (enter) {
            box.insert("\n");
        } else if (keyCode == Keyboard.KEY_BACK) {
            box.backspace();
        } else if (keyCode == Keyboard.KEY_DELETE) {
            box.delete();
        } else if (keyCode == Keyboard.KEY_LEFT) {
            box.setCaret(box.hasSelection() && !shift ? box.selStart() : box.caret() - 1, shift);
        } else if (keyCode == Keyboard.KEY_RIGHT) {
            box.setCaret(box.hasSelection() && !shift ? box.selEnd() : box.caret() + 1, shift);
        } else if (keyCode == Keyboard.KEY_UP || keyCode == Keyboard.KEY_DOWN || keyCode == Keyboard.KEY_HOME || keyCode == Keyboard.KEY_END) {
            List<TextBox.Row> rows = box.layout(TextBoxRenderer.MEASURE, boxW);
            int r = TextBox.rowOf(rows, box.caret());
            double x = box.xOf(TextBoxRenderer.MEASURE, rows.get(r), box.caret());
            if (keyCode == Keyboard.KEY_HOME) {
                box.setCaret(rows.get(r).start(), shift);
            } else if (keyCode == Keyboard.KEY_END) {
                box.setCaret(box.indexAt(TextBoxRenderer.MEASURE, rows, Double.MAX_VALUE, rows.get(r).top()), shift);
            } else {
                int to = r + (keyCode == Keyboard.KEY_UP ? -1 : 1);
                if (to >= 0 && to < rows.size()) {
                    box.setCaret(box.indexAt(TextBoxRenderer.MEASURE, rows, x, rows.get(to).top()), shift);
                }
            }
        } else if (ChatAllowedCharacters.isAllowedCharacter(typed)) {
            box.insert(String.valueOf(typed));
        }
    }
}

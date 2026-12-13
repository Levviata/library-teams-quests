/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;

import com.levviata.reflib.api.data.DataNode;

/**
 * A text object of the chapter map. It is stored with the chapter's pictures, under the {@link #KEY} compound, so it
 * moves, locks, copies and layers as a picture does.
 *
 * <p>Every character has its own {@link Style}. The whole text is one string with style tags in it, so that a
 * translation is one lang entry: <code>{{b=1;c=FF0000}}</code> starts a run that differs from the box's base style in
 * the fields it names, <code>{{}}</code> returns to the base style, and a backslash escapes <code>{</code> and itself.
 */
public final class TextBox {

    public static final String KEY = "text_box";
    public static final int MAX_LENGTH = 2000;
    public static final int MIN_SIZE = 1;
    public static final int MAX_SIZE = 500;
    public static final int MIN_SPACING = 50;
    public static final int MAX_SPACING = 500;
    /** Space between the box's edge and the text, in map pixels at 100% zoom. */
    public static final double PADDING = 2;
    private static final int MAX_UNDO = 200;

    /** How a character looks. The font is "" for Minecraft's, else a name the client knows. */
    public record Style(String font, int size, boolean bold, boolean italic, boolean underline, boolean strikethrough,
            boolean obfuscated, boolean shadow, int color, int alpha) {

        public static final Style DEFAULT = new Style("", 9, false, false, false, false, false, true, 0xFFFFFF, 255);

        public Style {
            font = font == null || !validFont(font) ? "" : font;
            size = clamp(size, MIN_SIZE, MAX_SIZE);
            color &= 0xFFFFFF;
            alpha = clamp(alpha, 0, 255);
        }

        public Style withFont(String v) {
            return new Style(v, size, bold, italic, underline, strikethrough, obfuscated, shadow, color, alpha);
        }

        public Style withSize(int v) {
            return new Style(font, v, bold, italic, underline, strikethrough, obfuscated, shadow, color, alpha);
        }

        public Style withBold(boolean v) {
            return new Style(font, size, v, italic, underline, strikethrough, obfuscated, shadow, color, alpha);
        }

        public Style withItalic(boolean v) {
            return new Style(font, size, bold, v, underline, strikethrough, obfuscated, shadow, color, alpha);
        }

        public Style withUnderline(boolean v) {
            return new Style(font, size, bold, italic, v, strikethrough, obfuscated, shadow, color, alpha);
        }

        public Style withStrikethrough(boolean v) {
            return new Style(font, size, bold, italic, underline, v, obfuscated, shadow, color, alpha);
        }

        public Style withObfuscated(boolean v) {
            return new Style(font, size, bold, italic, underline, strikethrough, v, shadow, color, alpha);
        }

        public Style withShadow(boolean v) {
            return new Style(font, size, bold, italic, underline, strikethrough, obfuscated, v, color, alpha);
        }

        public Style withColor(int v) {
            return new Style(font, size, bold, italic, underline, strikethrough, obfuscated, shadow, v, alpha);
        }

        public Style withAlpha(int v) {
            return new Style(font, size, bold, italic, underline, strikethrough, obfuscated, shadow, color, v);
        }
    }

    /** How wide a character is and how tall a line of it is, in map pixels at 100% zoom. */
    public interface Measure {
        double width(char c, Style style);

        double height(Style style);
    }

    /** One line on screen: the characters start..end (end excluded, the line break not among them). */
    public record Row(int start, int end, double top, double height, double x, double width) {}

    private record Snap(String text, List<Style> styles, Style base, String align, int spacing, int background,
            int backgroundAlpha, int caret, int anchor) {}

    private final StringBuilder text = new StringBuilder();
    private final List<Style> styles = new ArrayList<>();
    private Style base = Style.DEFAULT;
    private String align = "left";
    private int spacing = 100;
    /** The background colour, or -1 for none. */
    private int background = -1;
    private int backgroundAlpha = 255;
    private int caret;
    private int anchor;
    private final ArrayDeque<Snap> undo = new ArrayDeque<>();
    private final ArrayDeque<Snap> redo = new ArrayDeque<>();

    public static boolean is(DataNode.Compound image) {
        return image.get(KEY) instanceof DataNode.Compound;
    }

    public static boolean validFont(String name) {
        return name.length() <= 120 && name.indexOf(';') < 0 && name.indexOf('{') < 0 && name.indexOf('}') < 0
                && name.indexOf('\\') < 0;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    public String text() {
        return text.toString();
    }

    public boolean isBlank() {
        return text.toString().isBlank();
    }

    public Style base() {
        return base;
    }

    public Style styleAt(int i) {
        return styles.get(i);
    }

    public String align() {
        return align;
    }

    public int spacing() {
        return spacing;
    }

    public int background() {
        return background;
    }

    public int backgroundAlpha() {
        return backgroundAlpha;
    }

    public int caret() {
        return caret;
    }

    public boolean hasSelection() {
        return caret != anchor;
    }

    public int selStart() {
        return Math.min(caret, anchor);
    }

    public int selEnd() {
        return Math.max(caret, anchor);
    }

    public String selected() {
        return text.substring(selStart(), selEnd());
    }

    /** The style the options show: the first selected character's, else the one typing would take. */
    public Style current() {
        if (hasSelection()) {
            return styles.get(selStart());
        }
        if (text.length() == 0) {
            return base;
        }
        return styles.get(Math.max(0, caret - 1));
    }

    private Snap snap() {
        return new Snap(text.toString(), new ArrayList<>(styles), base, align, spacing, background, backgroundAlpha, caret, anchor);
    }

    private void restore(Snap s) {
        text.setLength(0);
        text.append(s.text());
        styles.clear();
        styles.addAll(s.styles());
        base = s.base();
        align = s.align();
        spacing = s.spacing();
        background = s.background();
        backgroundAlpha = s.backgroundAlpha();
        caret = s.caret();
        anchor = s.anchor();
    }

    private void remember() {
        undo.push(snap());
        while (undo.size() > MAX_UNDO) {
            undo.removeLast();
        }
        redo.clear();
    }

    public void undo() {
        if (!undo.isEmpty()) {
            redo.push(snap());
            restore(undo.pop());
        }
    }

    public void redo() {
        if (!redo.isEmpty()) {
            undo.push(snap());
            restore(redo.pop());
        }
    }

    /** Replaces the selection (or nothing) with the text, which takes the style in front of it. */
    public void insert(String s) {
        String clean = s.replace("\r", "").replace("\t", " ").replace("§", "");
        int room = MAX_LENGTH - (text.length() - (selEnd() - selStart()));
        if (clean.length() > room) {
            clean = clean.substring(0, Math.max(0, room));
        }
        if (clean.isEmpty() && !hasSelection()) {
            return;
        }
        Style style = current();
        remember();
        int from = selStart();
        cut(from, selEnd());
        text.insert(from, clean);
        for (int i = 0; i < clean.length(); i++) {
            styles.add(from + i, style);
        }
        caret = from + clean.length();
        anchor = caret;
    }

    private void cut(int from, int to) {
        text.delete(from, to);
        styles.subList(from, to).clear();
    }

    public void backspace() {
        if (hasSelection()) {
            deleteSelection();
        } else if (caret > 0) {
            remember();
            cut(caret - 1, caret);
            caret--;
            anchor = caret;
        }
    }

    public void delete() {
        if (hasSelection()) {
            deleteSelection();
        } else if (caret < text.length()) {
            remember();
            cut(caret, caret + 1);
        }
    }

    public void deleteSelection() {
        if (hasSelection()) {
            remember();
            int from = selStart();
            cut(from, selEnd());
            caret = from;
            anchor = from;
        }
    }

    public void setCaret(int index, boolean extend) {
        caret = clamp(index, 0, text.length());
        if (!extend) {
            anchor = caret;
        }
    }

    public void selectAll() {
        anchor = 0;
        caret = text.length();
    }

    /** Changes the style of the selected characters, or of the whole text when nothing is selected. */
    public void apply(UnaryOperator<Style> change) {
        int from = hasSelection() ? selStart() : 0;
        int to = hasSelection() ? selEnd() : text.length();
        boolean changes = !hasSelection() && !change.apply(base).equals(base);
        for (int i = from; i < to && !changes; i++) {
            changes = !change.apply(styles.get(i)).equals(styles.get(i));
        }
        if (!changes) {
            return;
        }
        remember();
        if (!hasSelection()) {
            base = change.apply(base);
        }
        for (int i = from; i < to; i++) {
            styles.set(i, change.apply(styles.get(i)));
        }
    }

    public void setAlign(String v) {
        String next = v.equals("center") || v.equals("right") ? v : "left";
        if (!next.equals(align)) {
            remember();
            align = next;
        }
    }

    public void setSpacing(int v) {
        int next = clamp(v, MIN_SPACING, MAX_SPACING);
        if (next != spacing) {
            remember();
            spacing = next;
        }
    }

    public void setBackground(int color, int alpha) {
        int c = color < 0 ? -1 : color & 0xFFFFFF;
        int a = clamp(alpha, 0, 255);
        if (c != background || a != backgroundAlpha) {
            remember();
            background = c;
            backgroundAlpha = a;
        }
    }

    /** Breaks the text into lines no wider than the box (which includes the padding), at spaces where it can. */
    public List<Row> layout(Measure m, double boxWidth) {
        double room = Math.max(1, boxWidth - 2 * PADDING);
        List<Row> rows = new ArrayList<>();
        double top = PADDING;
        int start = 0;
        while (true) {
            int nl = text.indexOf("\n", start);
            int paragraphEnd = nl < 0 ? text.length() : nl;
            int p = start;
            do {
                int end = p;
                double w = 0;
                int lastSpace = -1;
                while (end < paragraphEnd) {
                    char c = text.charAt(end);
                    double cw = m.width(c, styles.get(end));
                    // Spaces at the end of a line may hang past the edge.
                    if (c != ' ' && w + cw > room && end > p) {
                        break;
                    }
                    w += cw;
                    end++;
                    if (c == ' ') {
                        lastSpace = end;
                    }
                }
                if (end < paragraphEnd && lastSpace > p) {
                    end = lastSpace;
                }
                double width = 0;
                double visible = 0;
                double height = 0;
                for (int i = p; i < end; i++) {
                    width += m.width(text.charAt(i), styles.get(i));
                    if (text.charAt(i) != ' ') {
                        visible = width;
                    }
                    height = Math.max(height, m.height(styles.get(i)));
                }
                if (end == p) {
                    height = m.height(text.length() == 0 ? base : styles.get(Math.max(0, p - 1)));
                }
                height = height * spacing / 100.0;
                double x = PADDING + (align.equals("center") ? (room - visible) / 2 : align.equals("right") ? room - visible : 0);
                rows.add(new Row(p, end, top, height, x, width));
                top += height;
                p = end;
            } while (p < paragraphEnd);
            if (nl < 0) {
                return rows;
            }
            start = nl + 1;
        }
    }

    public static double contentHeight(List<Row> rows) {
        Row last = rows.get(rows.size() - 1);
        return last.top() + last.height() + PADDING;
    }

    /** The row the caret is drawn on. */
    public static int rowOf(List<Row> rows, int index) {
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            if (index < r.end() || index == r.end() && !(i + 1 < rows.size() && rows.get(i + 1).start() == index)) {
                return i;
            }
        }
        return rows.size() - 1;
    }

    /** Where the character at the index starts within its row. */
    public double xOf(Measure m, Row row, int index) {
        double x = row.x();
        for (int i = row.start(); i < Math.min(index, row.end()); i++) {
            x += m.width(text.charAt(i), styles.get(i));
        }
        return x;
    }

    /** The caret position nearest to the point, both measured from the box's top left corner. */
    public int indexAt(Measure m, List<Row> rows, double x, double y) {
        int r = 0;
        while (r < rows.size() - 1 && y >= rows.get(r).top() + rows.get(r).height()) {
            r++;
        }
        Row row = rows.get(r);
        double at = row.x();
        for (int i = row.start(); i < row.end(); i++) {
            double w = m.width(text.charAt(i), styles.get(i));
            if (x < at + w / 2) {
                return i;
            }
            at += w;
        }
        // Past the end of a wrapped line the caret stays on this line, in front of its last character.
        boolean wrapped = r + 1 < rows.size() && rows.get(r + 1).start() == row.end();
        return wrapped && row.end() > row.start() ? row.end() - 1 : row.end();
    }

    private static String markup(StringBuilder text, List<Style> styles, Style base) {
        StringBuilder out = new StringBuilder();
        Style now = base;
        for (int i = 0; i < text.length(); i++) {
            Style s = styles.get(i);
            if (!s.equals(now)) {
                out.append("{{").append(diff(s, base)).append("}}");
                now = s;
            }
            char c = text.charAt(i);
            if (c == '{' || c == '\\') {
                out.append('\\');
            }
            out.append(c);
        }
        return out.toString();
    }

    private static String diff(Style s, Style base) {
        List<String> parts = new ArrayList<>();
        if (!s.font().equals(base.font())) {
            parts.add("f=" + s.font());
        }
        if (s.size() != base.size()) {
            parts.add("s=" + s.size());
        }
        flag(parts, "b", s.bold(), base.bold());
        flag(parts, "i", s.italic(), base.italic());
        flag(parts, "u", s.underline(), base.underline());
        flag(parts, "t", s.strikethrough(), base.strikethrough());
        flag(parts, "o", s.obfuscated(), base.obfuscated());
        flag(parts, "h", s.shadow(), base.shadow());
        if (s.color() != base.color()) {
            parts.add(String.format(Locale.ROOT, "c=%06X", s.color()));
        }
        if (s.alpha() != base.alpha()) {
            parts.add("a=" + s.alpha());
        }
        return String.join(";", parts);
    }

    private static void flag(List<String> parts, String key, boolean value, boolean base) {
        if (value != base) {
            parts.add(key + "=" + (value ? 1 : 0));
        }
    }

    private static Style tagged(Style base, String tag) {
        Style s = base;
        for (String part : tag.split(";")) {
            int eq = part.indexOf('=');
            if (eq < 1) {
                continue;
            }
            String v = part.substring(eq + 1);
            boolean on = v.equals("1");
            try {
                switch (part.substring(0, eq)) {
                    case "f" -> s = s.withFont(v);
                    case "s" -> s = s.withSize(Integer.parseInt(v));
                    case "b" -> s = s.withBold(on);
                    case "i" -> s = s.withItalic(on);
                    case "u" -> s = s.withUnderline(on);
                    case "t" -> s = s.withStrikethrough(on);
                    case "o" -> s = s.withObfuscated(on);
                    case "h" -> s = s.withShadow(on);
                    case "c" -> s = s.withColor(Integer.parseInt(v, 16));
                    case "a" -> s = s.withAlpha(Integer.parseInt(v));
                    default -> { }
                }
            } catch (NumberFormatException ex) {
                // A field that does not read keeps the base style's value.
            }
        }
        return s;
    }

    private void parse(String markup) {
        text.setLength(0);
        styles.clear();
        Style now = base;
        for (int i = 0; i < markup.length() && text.length() < MAX_LENGTH; i++) {
            char c = markup.charAt(i);
            if (c == '{' && i + 1 < markup.length() && markup.charAt(i + 1) == '{') {
                int close = markup.indexOf("}}", i + 2);
                if (close >= 0) {
                    now = tagged(base, markup.substring(i + 2, close));
                    i = close + 1;
                    continue;
                }
            }
            if (c == '\\' && i + 1 < markup.length()) {
                c = markup.charAt(++i);
            }
            if (c != '\r' && c != '§') {
                text.append(c);
                styles.add(now);
            }
        }
    }

    public static TextBox read(DataNode.Compound d) {
        TextBox box = new TextBox();
        Style s = Style.DEFAULT;
        box.base = new Style(d.getString("font", ""), (int) d.getLong("size", s.size()), d.getBool("bold", false),
                d.getBool("italic", false), d.getBool("underline", false), d.getBool("strikethrough", false),
                d.getBool("obfuscated", false), d.getBool("shadow", true), (int) d.getLong("color", s.color()),
                (int) d.getLong("alpha", s.alpha()));
        String align = d.getString("align", "left");
        box.align = align.equals("center") || align.equals("right") ? align : "left";
        box.spacing = clamp((int) d.getLong("line_spacing", 100), MIN_SPACING, MAX_SPACING);
        box.background = d.has("bg_color") ? (int) d.getLong("bg_color", 0) & 0xFFFFFF : -1;
        box.backgroundAlpha = clamp((int) d.getLong("bg_alpha", 255), 0, 255);
        box.parse(d.getString("text", ""));
        box.caret = box.text.length();
        box.anchor = box.caret;
        return box;
    }

    /** The compound that stores this box. Values equal to the defaults are left out. */
    public DataNode.Compound write() {
        DataNode.Compound d = DataNode.Compound.empty().with("text", markup(text, styles, base))
                .with("size", base.size()).with("color", base.color());
        if (!base.font().isEmpty()) {
            d = d.with("font", base.font());
        }
        d = base.bold() ? d.with("bold", true) : d;
        d = base.italic() ? d.with("italic", true) : d;
        d = base.underline() ? d.with("underline", true) : d;
        d = base.strikethrough() ? d.with("strikethrough", true) : d;
        d = base.obfuscated() ? d.with("obfuscated", true) : d;
        d = base.shadow() ? d : d.with("shadow", false);
        d = base.alpha() == 255 ? d : d.with("alpha", base.alpha());
        d = align.equals("left") ? d : d.with("align", align);
        d = spacing == 100 ? d : d.with("line_spacing", spacing);
        if (background >= 0) {
            d = d.with("bg_color", background);
            d = backgroundAlpha == 255 ? d : d.with("bg_alpha", backgroundAlpha);
        }
        return d;
    }
}

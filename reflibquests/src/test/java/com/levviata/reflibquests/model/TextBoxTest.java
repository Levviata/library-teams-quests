/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import com.levviata.reflib.api.data.DataNode;

import org.junit.jupiter.api.Test;

class TextBoxTest {

    /** Every character is 6 wide, and a line is as tall as the text size. */
    private static final TextBox.Measure FIXED = new TextBox.Measure() {
        @Override
        public double width(char c, TextBox.Style style) {
            return 6;
        }

        @Override
        public double height(TextBox.Style style) {
            return style.size();
        }
    };

    private static TextBox typed(String text) {
        TextBox box = TextBox.read(DataNode.Compound.empty());
        box.insert(text);
        return box;
    }

    @Test
    void stylesOfTheSelectionAndBracesSurviveStoring() {
        TextBox box = typed("a {{b}} \\ c");
        box.setCaret(0, false);
        box.setCaret(1, true);
        box.apply(s -> s.withBold(true).withColor(0xFF0000));
        TextBox again = TextBox.read(box.write());
        assertEquals("a {{b}} \\ c", again.text());
        assertTrue(again.styleAt(0).bold());
        assertEquals(0xFF0000, again.styleAt(0).color());
        assertFalse(again.styleAt(1).bold());
    }

    @Test
    void withNothingSelectedTheWholeTextChanges() {
        TextBox box = typed("abc");
        box.apply(s -> s.withSize(20));
        assertEquals(20, box.base().size());
        assertEquals(20, box.styleAt(2).size());
        box.undo();
        assertEquals(9, box.styleAt(2).size());
    }

    @Test
    void linesWrapAtSpacesAndBreakAtNewLines() {
        TextBox box = typed("aaa bbb\nc");
        List<TextBox.Row> rows = box.layout(FIXED, 5 * 6 + 2 * TextBox.PADDING);
        assertEquals(3, rows.size());
        assertEquals(4, rows.get(1).start());
        assertEquals(8, rows.get(2).start());
        assertEquals(2 * TextBox.PADDING + 27, TextBox.contentHeight(rows));
    }

    @Test
    void aWordWiderThanTheBoxIsSplit() {
        assertEquals(3, typed("abcdefg").layout(FIXED, 3 * 6 + 2 * TextBox.PADDING).size());
    }

    @Test
    void aTextObjectIsCreatedEditedAndKeptAwayFromBlanks() {
        QuestBook book = new QuestBook();
        BookEditor editor = new BookEditor(book, new java.util.Random(1));
        String chapter = editor.createChapter("c").id;
        assertEquals(null, editor.createText(chapter, 0, 0, 7, 2, DataNode.Compound.empty()));
        String id = editor.createText(chapter, 1.3, 2, 7, 2, typed("hi").write());
        assertTrue(TextBox.is(book.chapter(chapter).images.get(0).raw()));
        assertEquals("hi", LangKeys.current(book, "image." + id + ".text"));
        DataNode.Compound blank = DataNode.Compound.empty().with(TextBox.KEY, DataNode.Compound.empty());
        assertEquals(BookEditor.Result.INVALID, editor.setImageProps(id, blank));
        DataNode.Compound change = DataNode.Compound.empty().with(TextBox.KEY, typed("bye").write()).with("x", "3.5");
        assertEquals(BookEditor.Result.OK, editor.setImageProps(id, change));
        assertEquals("bye", LangKeys.current(book, "image." + id + ".text"));
        assertEquals(3.5, book.chapter(chapter).images.get(0).raw().getDouble("x", 0), 1e-9);
    }
}

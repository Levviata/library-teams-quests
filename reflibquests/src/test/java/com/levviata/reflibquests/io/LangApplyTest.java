/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.io;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.Definitions.Chapter;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.LangKeys;
import com.levviata.reflibquests.model.QuestBook;

class LangApplyTest {

    private static Map<String, DataNode> table(String... pairs) {
        Map<String, DataNode> t = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            t.put(pairs[i], new DataNode.Str(pairs[i + 1]));
        }
        return t;
    }

    private static QuestBook book() {
        QuestBook b = new QuestBook();
        b.fallbackLocale = "en_us";
        Chapter c = new Chapter("c1");
        c.title = "inline";
        Quest q1 = new Quest("q1");
        Quest q2 = new Quest("q2");
        c.quests.add(q1);
        c.quests.add(q2);
        b.chapters().add(c);
        b.reindex();
        b.translations().put("en_us", table("chapter.c1.title", "Start", "quest.q1.title", "First", "quest.q2.title", "Second"));
        b.translations().put("de_de", table("chapter.c1.title", "Anfang", "quest.q1.title", "Erste"));
        return b;
    }

    @Test
    void editingTheFallbackLanguageFlagsNothing() {
        QuestBook b = book();
        LangApply.apply(b, false);
        assertEquals("Start", b.chapters().get(0).title);
        assertEquals("Second", b.quest("q2").title);
        assertTrue(b.untranslated.isEmpty());
    }

    @Test
    void loadingShowsTheFallbackTextForWhatIsMissingAndFlagsIt() {
        QuestBook b = book();
        b.settings = b.settings.with(QuestBook.EDITING_LOCALE_KEY, "de_de");
        LangApply.apply(b, false);
        assertEquals("Anfang", b.chapters().get(0).title);
        assertEquals("Erste", b.quest("q1").title);
        assertEquals("Second", b.quest("q2").title);
        assertEquals(List.of("quest.q2.title"), List.copyOf(b.untranslated.keySet()));
    }

    @Test
    void switchingKeepsTheTextOnScreenAndFlagsEverythingTheNewLanguageLacks() {
        QuestBook b = book();
        LangApply.apply(b, false);
        b.settings = b.settings.with(QuestBook.EDITING_LOCALE_KEY, "fr_fr");
        b.translations().put("fr_fr", table("quest.q1.title", "Premier"));
        LangApply.apply(b, true);
        assertEquals("Premier", b.quest("q1").title);
        assertEquals("Start", b.chapters().get(0).title);
        assertEquals("Second", b.quest("q2").title);
        assertEquals(List.of("chapter.c1.title", "quest.q2.title"), List.copyOf(b.untranslated.keySet()));
    }

    @Test
    void editedTextIsNoLongerFlagged() {
        QuestBook b = book();
        b.settings = b.settings.with(QuestBook.EDITING_LOCALE_KEY, "de_de");
        LangApply.apply(b, false);
        assertEquals(1, b.untranslated.size());
        assertEquals(0, LangKeys.prune(b));
        b.quest("q2").title = "Zweite";
        assertEquals(1, LangKeys.prune(b));
        assertTrue(b.untranslated.isEmpty());
    }

    @Test
    void anEditWithTheSameWordsStillMakesTheTextTheEditingLanguages() {
        QuestBook b = book();
        b.settings = b.settings.with(QuestBook.EDITING_LOCALE_KEY, "de_de");
        LangApply.apply(b, false);
        DataNode.Compound edit = DataNode.Compound.empty().with("id", "q2").with("text", "Second");
        assertEquals(List.of("quest.q2.title"), LangKeys.keysOf("set_title", edit));
        b.untranslated.keySet().removeAll(LangKeys.keysOf("set_title", edit));
        assertTrue(b.untranslated.isEmpty());
        assertEquals(List.of(), LangKeys.keysOf("set_prop", edit));
    }

    @Test
    void deletedTextIsNoLongerFlagged() {
        QuestBook b = book();
        b.settings = b.settings.with(QuestBook.EDITING_LOCALE_KEY, "de_de");
        LangApply.apply(b, false);
        b.chapters().get(0).quests.remove(1);
        b.reindex();
        assertEquals(1, LangKeys.prune(b));
    }

    @Test
    void theWireKeepsTheFlags() {
        QuestBook b = book();
        b.settings = b.settings.with(QuestBook.EDITING_LOCALE_KEY, "de_de");
        LangApply.apply(b, false);
        QuestBook read = BookCodec.read(BookCodec.write(b, DataNode.Compound.empty())).book();
        assertEquals("de_de", read.editingLocale());
        assertEquals(List.of("quest.q2.title"), List.copyOf(read.untranslated.keySet()));
    }
}

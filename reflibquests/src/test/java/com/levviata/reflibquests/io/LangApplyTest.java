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
        c.quests.add(new Quest("q1"));
        c.quests.add(new Quest("q2"));
        b.chapters().add(c);
        b.reindex();
        b.translations().put("en_us", table("chapter.c1.title", "Start", "quest.q1.title", "First", "quest.q2.title", "Second"));
        b.translations().put("de_de", table("chapter.c1.title", "Anfang", "quest.q1.title", "Erste"));
        LangApply.load(b);
        return b;
    }

    private static Map<String, DataNode> german(QuestBook b) {
        return b.translations().get("de_de");
    }

    @Test
    void theBookHoldsTheFallbackLanguage() {
        QuestBook b = book();
        assertEquals("Start", b.chapters().get(0).title);
        assertEquals("Second", b.quest("q2").title);
    }

    @Test
    void aViewShowsThePlayersLanguageAndFlagsWhatItLacks() {
        QuestBook b = book();
        Map<String, DataNode> de = german(b);
        LangApply.view(b, de, "de_de");
        assertEquals("Anfang", b.chapters().get(0).title);
        assertEquals("Second", b.quest("q2").title);
        assertEquals(List.of("quest.q2.title"), List.copyOf(b.untranslated));
    }

    @Test
    void aPlayerFallbackShowsItsWordsWhereThePlayersLanguageLacksThem() {
        QuestBook b = book();
        b.translations().put("fr_fr", table("quest.q2.title", "Deuxieme"));
        LangApply.view(b, german(b), "de_de", b.translations().get("fr_fr"), "fr_fr");
        assertEquals("Anfang", b.chapters().get(0).title);
        assertEquals("Deuxieme", b.quest("q2").title);
        assertEquals(List.of("quest.q2.title"), List.copyOf(b.untranslated));
    }

    @Test
    void aPlayerWhoseFallbackIsTheirOwnLanguageSeesNoRed() {
        QuestBook b = book();
        LangApply.view(b, german(b), "de_de", german(b), "de_de");
        assertEquals("Anfang", b.chapters().get(0).title);
        assertTrue(b.untranslated.isEmpty());
    }

    @Test
    void anEditIsSavedToThePlayersLanguageOnly() {
        QuestBook b = book();
        LangApply.Edit edit = LangApply.Edit.begin(b, "de_de");
        b.quest("q1").title = "Neu";
        edit.finish(List.of());
        assertEquals("First", b.quest("q1").title);
        assertEquals(new DataNode.Str("Neu"), german(b).get("quest.q1.title"));
        assertFalse(german(b).containsKey("quest.q2.title"));
    }

    @Test
    void newTextBecomesTheFallbackTextToo() {
        QuestBook b = book();
        LangApply.Edit edit = LangApply.Edit.begin(b, "fr_fr");
        b.quest("q1").subtitle = "Bonjour";
        edit.finish(List.of());
        assertEquals("Bonjour", b.quest("q1").subtitle);
        assertEquals(new DataNode.Str("Bonjour"), b.translations().get("fr_fr").get("quest.q1.quest_subtitle"));
    }

    @Test
    void aConfirmedTextIsSavedEvenUnchanged() {
        QuestBook b = book();
        LangApply.Edit.begin(b, "de_de").finish(List.of("quest.q2.title", "quest.q2.quest_desc"));
        assertEquals(new DataNode.Str("Second"), german(b).get("quest.q2.title"));
        assertFalse(german(b).containsKey("quest.q2.quest_desc"), "nothing to translate");
    }

    @Test
    void clearingATranslationKeepsTheFallbackText() {
        QuestBook b = book();
        LangApply.Edit edit = LangApply.Edit.begin(b, "de_de");
        b.quest("q1").title = "";
        edit.finish(List.of());
        assertEquals("First", b.quest("q1").title);
        assertEquals(new DataNode.Str(""), german(b).get("quest.q1.title"));
    }

    @Test
    void theWireKeepsTheFlags() {
        QuestBook b = book();
        LangApply.view(b, german(b), "de_de");
        QuestBook read = BookCodec.read(BookCodec.write(b, DataNode.Compound.empty())).book();
        assertEquals(List.of("quest.q2.title"), List.copyOf(read.untranslated));
    }

    @Test
    void onlyTheFieldsTheEditorWentIntoCount() {
        DataNode.Compound edit = DataNode.Compound.empty().with("id", "q2");
        assertEquals(3, LangKeys.confirmed("set_text", edit).size());
        DataNode.Lst fields = new DataNode.Lst(List.of(new DataNode.Str("quest_subtitle")));
        assertEquals(List.of("quest.q2.quest_subtitle"), LangKeys.confirmed("set_text", edit.with("confirmed", fields)));
    }
}

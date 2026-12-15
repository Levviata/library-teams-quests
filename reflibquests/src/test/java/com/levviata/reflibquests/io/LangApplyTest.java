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
import com.levviata.reflibquests.model.Definitions.ChapterImage;
import com.levviata.reflibquests.model.TextBox;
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

    /** What the server does when the fallback language is changed to de_de. */
    private static void switchFallbackToGerman(QuestBook b) {
        Map<String, String> before = LangApply.snapshot(b);
        b.fallbackLocale = "de_de";
        LangApply.load(b);
        LangApply.carry(b, before, "en_us");
    }

    @Test
    void textTheNewFallbackLanguageHasNoEntryForIsTintedAndKeepsTheOldWords() {
        QuestBook b = book();
        switchFallbackToGerman(b);
        assertEquals("Erste", b.quest("q1").title);
        assertEquals("Second", b.quest("q2").title);
        assertEquals(List.of("quest.q2.title"), List.copyOf(b.untranslated));
        assertEquals(List.of("quest.q2.title"), List.copyOf(b.carried.keySet()));
    }

    @Test
    void anEditInTheFallbackLanguageMakesTheTextItsOwnEvenWithTheSameWords() {
        QuestBook b = book();
        switchFallbackToGerman(b);
        LangApply.settleCarried(b, List.of("quest.q2.title"));
        assertTrue(b.untranslated.isEmpty());
        assertTrue(b.carried.isEmpty());
    }

    @Test
    void changedOrDeletedCarriedTextIsNoLongerTinted() {
        QuestBook b = book();
        switchFallbackToGerman(b);
        LangApply.settleCarried(b, List.of());
        assertEquals(List.of("quest.q2.title"), List.copyOf(b.untranslated));
        b.quest("q2").title = "Zweite";
        LangApply.settleCarried(b, List.of());
        assertTrue(b.untranslated.isEmpty());
    }

    @Test
    void switchingBackToALanguageThatHasTheEntryTintsNothing() {
        QuestBook b = book();
        switchFallbackToGerman(b);
        Map<String, String> before = LangApply.snapshot(b);
        b.fallbackLocale = "en_us";
        LangApply.load(b);
        LangApply.carry(b, before, "de_de");
        assertEquals("Second", b.quest("q2").title);
        assertEquals("Start", b.chapters().get(0).title);
        assertTrue(b.untranslated.isEmpty());
    }

    @Test
    void carriedTextCountsAsMissingInNoOtherLanguage() {
        QuestBook b = book();
        b.translations().put("fr_fr", table("quest.q1.title", "Premier"));
        switchFallbackToGerman(b);
        QuestBook copy = BookCodec.read(BookCodec.write(b, DataNode.Compound.empty())).book();
        assertEquals(List.of("quest.q2.title"), List.copyOf(copy.untranslated));
        LangApply.view(copy, b.translations().get("fr_fr"), "fr_fr");
        assertEquals("Premier", copy.quest("q1").title);
        assertEquals("Second", copy.quest("q2").title);
        // The chapter title is the German fallback's own text that French lacks; the carried quest title is nobody's.
        assertEquals(List.of("chapter.c1.title"), List.copyOf(copy.untranslated));
    }

    @Test
    void wordsChangedInTheLanguageTheyComeFromAreFollowed() {
        QuestBook b = book();
        switchFallbackToGerman(b);
        b.translations().get("en_us").put("quest.q2.title", new DataNode.Str("Second, reworded"));
        LangApply.settleCarried(b, List.of());
        assertEquals("Second, reworded", b.quest("q2").title);
        assertEquals(List.of("quest.q2.title"), List.copyOf(b.untranslated));
    }

    @Test
    void restoringTakesTheWordsFromTheLanguageTheyCameFrom() {
        QuestBook b = book();
        b.translations().clear();
        b.translations().put("aa_aa", table("quest.q2.title", "Other"));
        b.translations().put("en_us", table("quest.q2.title", "Second"));
        b.fallbackLocale = "de_de";
        b.quest("q2").title = "";
        LangApply.load(b);
        LangApply.restoreCarried(b, Map.of("quest.q2.title", "aa_aa"));
        assertEquals("Other", b.quest("q2").title);
        assertEquals(List.of("quest.q2.title"), List.copyOf(b.untranslated));
    }

    @Test
    void textTheFallbackFileLacksIsShownFromEnglishFirstAndTinted() {
        QuestBook b = book();
        b.translations().put("aa_aa", table("quest.q2.title", "Other", "quest.q2.quest_subtitle", "Sub"));
        b.fallbackLocale = "de_de";
        b.quest("q2").title = "";
        LangApply.load(b);
        assertEquals("Second", b.quest("q2").title);
        assertEquals("Sub", b.quest("q2").subtitle);
        assertEquals(List.of("quest.q2.title", "quest.q2.quest_subtitle"), List.copyOf(b.untranslated));
        assertEquals("en_us", b.carried.get("quest.q2.title").from());
        assertEquals("aa_aa", b.carried.get("quest.q2.quest_subtitle").from());
    }

    @Test
    void aTextBoxKeepsThePreviousFallbacksWordsOnASwitch() {
        QuestBook b = book();
        DataNode.Compound words = DataNode.Compound.empty().with("text", "Bonjour");
        b.chapters().get(0).images.add(new ChapterImage("i1", DataNode.Compound.empty().with(TextBox.KEY, words)));
        b.fallbackLocale = "fr_fr";
        b.translations().put("fr_fr", table("image.i1.text", "Bonjour"));
        b.translations().get("en_us").put("image.i1.text", new DataNode.Str("Hello"));
        Map<String, String> before = LangApply.snapshot(b);
        b.fallbackLocale = "de_de";
        LangApply.load(b);
        LangApply.carry(b, before, "fr_fr");
        assertEquals("Bonjour", LangKeys.current(b, "image.i1.text"));
        assertEquals("fr_fr", b.carried.get("image.i1.text").from());
    }
}

/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.io;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonParser;
import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.Definitions.Chapter;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.QuestBook;

class ExporterTest {

    @TempDir
    Path dir;

    private void write(Path root, String rel, String text) throws IOException {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private Path samplePack(String name) throws IOException {
        Path root = dir.resolve(name);
        write(root, "data.json5", "{ version: 13, progression_mode: \"flexible\", fallback_locale: \"en_us\", detection_delay: 7, default_consume_items: true, grid_scale: 0.75 }");
        write(root, "chapter_groups.json5", "{ chapter_groups: [ { id: \"00000000000000AA\" } ] }");
        write(root, "chapters/first.json5", """
                {
                  id: "0000000000000001", group: "", order_index: 0, filename: "first",
                  icon: { id: "minecraft:book" }, require_sequential_tasks: true, tags: ["intro"],
                  quests: [
                    { id: "00000000000000A1", x: 0.5, y: -1.0, shape: "square", size: 1.5, tags: ["t1"], hide_lock_icon: true,
                      tasks: [ { id: "00000000000000B1", type: "item", item: { id: "minecraft:stone" }, count: 8, consume_items: false } ],
                      rewards: [ { id: "00000000000000C1", type: "xp", xp: 20 }, { id: "00000000000000C2", item: { id: "minecraft:apple" }, count: 3 } ] },
                    { id: "00000000000000A2", x: 2, y: 1, dependencies: ["00000000000000A1"], dependency_requirement: "one_started",
                      min_required_dependencies: 1, can_repeat: true, repeat_cooldown: 100, hide_details_until_startable: true,
                      optional: true, invisible_until_tasks: 1,
                      tasks: [ { id: "00000000000000B2", type: "checkmark" }, { id: "00000000000000B3", type: "kill", entity: "minecraft:zombie", value: 10, optional_task: true } ] }
                  ],
                  quest_links: [ { id: "00000000000000D1", linked_quest: "00000000000000A1", x: 5, y: 5 } ],
                  images: [ { id: "00000000000000E1", x: 0, y: 0, width: 4, height: 4, rotation: 0, image: "minecraft:textures/gui/x.png" } ]
                }
                """);
        write(root, "chapters/second.json5", "{ id: \"0000000000000002\", group: \"00000000000000AA\", order_index: 0, filename: \"second\", quests: [] }");
        write(root, "reward_tables/loot.json5", """
                { id: "00000000000000F1", order_index: 0, empty_weight: 2.0, loot_size: 1, hide_tooltip: false,
                  rewards: [ { id: "00000000000000F2", item: { id: "minecraft:diamond" }, weight: 5 }, { id: "00000000000000F3", type: "xp", xp: 5 } ] }
                """);
        write(root, "lang/en_us/chapter.json5", "{ \"chapter.0000000000000001.title\": \"First\", \"chapter.0000000000000001.chapter_subtitle\": [\"a\", \"b\"], \"chapter.0000000000000002.title\": \"Second\" }");
        write(root, "lang/en_us/quest.json5", """
                { "quest.00000000000000A1.title": "Gather stone", "quest.00000000000000A1.quest_subtitle": "dig",
                  "quest.00000000000000A1.quest_desc": ["line 1", "line \\"2\\""], "quest.00000000000000A2.title": "Next" }
                """);
        write(root, "lang/en_us/reward_table.json5", "{ \"reward_table.00000000000000F1.title\": \"Loot\" }");
        write(root, "lang/de_de/quest.json5", "{ \"quest.00000000000000A1.title\": \"Stein\" }");
        return root;
    }

    @Test
    void textObjectsAreFiledApartFromPicturesAndLoadBack() throws IOException {
        QuestBook book = UpstreamImporter.load(samplePack("text")).book();
        DataNode.Compound box = DataNode.Compound.empty().with("text", "hello {{b=1}}there");
        String id = new com.levviata.reflibquests.model.BookEditor(book, new java.util.Random(1))
                .createText("0000000000000001", 1, 2, 7, 2, box);
        Path out = dir.resolve("text_out");
        UpstreamExporter.export(book, out);
        String chapter = Files.readString(out.resolve("chapters/first.json5"));
        assertTrue(chapter.contains("text_boxes"));
        assertTrue(Files.readString(out.resolve("lang/en_us/image.json5")).contains("hello"));
        QuestBook again = UpstreamImporter.load(out).book();
        var image = again.chapter("0000000000000001").images.stream().filter(i -> i.id().equals(id)).findFirst().orElseThrow();
        assertEquals("hello {{b=1}}there", image.raw().getCompound("text_box").getString("text", ""));
    }

    private static DataNode.Compound wire(QuestBook b) {
        return BookCodec.write(b, DataNode.Compound.empty());
    }

    @Test
    void questOptionsFtbSavedAreReadAndWrittenBack() throws IOException {
        Path src = dir.resolve("ftb");
        Files.createDirectories(src.resolve("chapters"));
        Files.writeString(src.resolve("data.json5"), "{ version: 13, presets: { normal: { shape: \"square\", size: 1.0 } } }");
        Files.writeString(src.resolve("chapter_groups.json5"), "{ chapter_groups: [] }");
        Files.writeString(src.resolve("chapters/quest_options.json5"), """
                {
                  id: "0D8CE2077115A03A", group: "", order_index: 4, filename: "quest_options",
                  default_quest_shape: "", default_hide_dependency_lines: false,
                  quests: [ {
                      x: 0.0, y: 0.0, guide_page: "guide_x", size: 1.0, icon_scale: 1.5,
                      hide_details_until_startable: false, max_completable_dependents: 3, preset: "normal",
                      id: "0DF76E3E8547FC1E",
                      tasks: [ { id: "6E52EBA1E7652518", type: "checkmark" } ],
                  } ],
                  quest_links: [], images: [],
                }
                """);
        UpstreamImporter.Result r = UpstreamImporter.load(src);
        assertEquals(List.of(), r.problems());
        var q = r.book().quest("0DF76E3E8547FC1E");
        assertEquals(1.5, q.iconScale);
        assertEquals(3, q.maxCompletableDependents);
        assertEquals("guide_x", q.guidePage);
        assertEquals("normal", q.preset);
        Path out = dir.resolve("ftb-out");
        UpstreamExporter.export(r.book(), out);
        String text = Files.readString(out.resolve("chapters/quest_options.json5")).replace("\"", "");
        text = text.replace("guide_page: guide_x", "guide_page: \"guide_x\"").replace("preset: normal", "preset: \"normal\"");
        for (String key : List.of("icon_scale: 1.5", "max_completable_dependents: 3", "guide_page: \"guide_x\"", "preset: \"normal\"")) {
            assertTrue(text.contains(key), "exported file keeps " + key + ": " + text);
        }
        var back = UpstreamImporter.load(out).book().quest("0DF76E3E8547FC1E");
        assertEquals(1.5, back.iconScale);
        assertEquals("normal", back.preset);
    }

    @Test
    void emergencyItemsAreExportedAsIdAndCountWithoutTimersOrOreEntries() throws IOException {
        Path src = dir.resolve("emergency-src");
        Files.createDirectories(src.resolve("chapters"));
        Files.writeString(src.resolve("data.json5"), "{ version: 13, emergency_items_cooldown: 300, emergency_items: ["
                + "{ id: \"minecraft:oak_planks\", count: 1 }, { id: \"minecraft:stripped_jungle_log\", count: 1 }, { id: \"minecraft:birch_fence\", count: 1 } ] }");
        Files.writeString(src.resolve("chapter_groups.json5"), "{ chapter_groups: [] }");
        QuestBook book = UpstreamImporter.load(src).book();
        assertEquals(3, book.settings.getList("emergency_items").size());

        var items = new java.util.ArrayList<DataNode>(book.settings.getList("emergency_items"));
        items.set(0, ((DataNode.Compound) items.get(0)).with("timer", 90L));
        items.add(DataNode.Compound.empty().with("id", "minecraft:log"));
        items.add(DataNode.Compound.empty().with("ore", "logWood"));
        book.settings = book.settings.with("emergency_items", new DataNode.Lst(items));

        Path out = dir.resolve("emergency-out");
        UpstreamExporter.export(book, out);
        var written = DataFilesRead.read(out.resolve("data.json5"));
        var list = written.getList("emergency_items");
        assertEquals(4, list.size(), "the ore entry is left out");
        for (DataNode n : list) {
            var c = (DataNode.Compound) n;
            assertTrue(c.has("count"), "the count is always written");
            assertTrue(c.has("id"));
        }
        assertEquals("minecraft:oak_planks", ((DataNode.Compound) list.get(0)).getString("id", ""));
        assertEquals(90, ((DataNode.Compound) list.get(0)).getLong("timer", -1), "the timer survives a save");
        assertEquals("minecraft:birch_fence", ((DataNode.Compound) list.get(2)).getString("id", ""));
        assertEquals(300, written.getInt("emergency_items_cooldown", 0));
    }

    @Test
    void tagsAndStageRewardFtbSavedAreKept() throws IOException {
        Path src = dir.resolve("ftb2");
        Files.createDirectories(src.resolve("chapters"));
        Files.writeString(src.resolve("data.json5"), "{ version: 13 }");
        Files.writeString(src.resolve("chapter_groups.json5"), "{ chapter_groups: [] }");
        Files.writeString(src.resolve("chapters/quest_options.json5"), """
                {
                  id: "0D8CE2077115A03A", group: "", order_index: 4, filename: "quest_options",
                  quests: [ {
                      tags: [ "showcase_tag" ], x: 0.0, y: 0.0, id: "0DF76E3E8547FC1E",
                      tasks: [ { id: "6E52EBA1E7652518", type: "checkmark" } ],
                      rewards: [ { id: "3B05F297232A94AA", type: "gamestage", team_reward: false, auto: "invisible",
                                   ignore_reward_blocking: true, stage: "rewardStage", remove: true } ],
                  } ],
                  quest_links: [], images: [],
                }
                """);
        UpstreamImporter.Result r = UpstreamImporter.load(src);
        assertEquals(List.of(), r.problems());
        var q = r.book().quest("0DF76E3E8547FC1E");
        assertEquals(List.of("showcase_tag"), q.tags);
        assertEquals("gamestage", q.rewards.get(0).type());
        Path out = dir.resolve("ftb2-out");
        UpstreamExporter.export(r.book(), out);
        var back = UpstreamImporter.load(out).book().quest("0DF76E3E8547FC1E");
        assertEquals(List.of("showcase_tag"), back.tags);
        assertEquals("rewardStage", back.rewards.get(0).params().getString("stage", ""));
        assertTrue(back.rewards.get(0).params().getBool("remove", false));
    }

    @Test
    void chapterPresetSizeAndWidthFtbSavedAreKept() throws IOException {
        Path src = dir.resolve("ftb3");
        Files.createDirectories(src.resolve("chapters"));
        Files.writeString(src.resolve("data.json5"), "{ version: 13, presets: { normal: { shape: \"square\", size: 1.0 }, goal: { shape: \"hexagon\", size: 2.0 } } }");
        Files.writeString(src.resolve("chapter_groups.json5"), "{ chapter_groups: [] }");
        Files.writeString(src.resolve("chapters/quest_options.json5"), """
                {
                  id: "0D8CE2077115A03A", group: "", order_index: 4, filename: "quest_options",
                  default_quest_shape: "", default_quest_size: 2.0, default_hide_dependency_lines: false,
                  default_min_width: 150, preset: "normal",
                  quests: [
                    { x: 0.0, y: 0.0, id: "0DF76E3E8547FC1E", tasks: [ { id: "6E52EBA1E7652518", type: "checkmark" } ] },
                    { x: 3.0, y: 0.0, preset: "goal", id: "0DF76E3E8547FC1F", tasks: [ { id: "6E52EBA1E7652519", type: "checkmark" } ] },
                  ],
                  quest_links: [], images: [],
                }
                """);
        var book = UpstreamImporter.load(src).book();
        var c = book.chapter("0D8CE2077115A03A");
        assertEquals(2.0, c.defaultQuestSize);
        assertEquals(150, c.minWindowWidth);
        assertEquals("normal", c.preset);

        assertEquals("square", com.levviata.reflibquests.model.Presets.shape(book, book.quest("0DF76E3E8547FC1E")));
        assertEquals("hexagon", com.levviata.reflibquests.model.Presets.shape(book, book.quest("0DF76E3E8547FC1F")));
        assertEquals(2.0, com.levviata.reflibquests.model.Presets.size(book, book.quest("0DF76E3E8547FC1F")));
        Path out = dir.resolve("ftb3-out");
        UpstreamExporter.export(book, out);
        var back = UpstreamImporter.load(out).book().chapter("0D8CE2077115A03A");
        assertEquals(2.0, back.defaultQuestSize);
        assertEquals(150, back.minWindowWidth);
        assertEquals("normal", back.preset);
    }

    @Test
    void importExportImportKeepsEverythingTheModelUnderstands() throws IOException {
        Path src = samplePack("src");
        UpstreamImporter.Result first = UpstreamImporter.load(src);
        assertEquals(List.of(), first.problems());
        Path out = dir.resolve("out");
        UpstreamExporter.export(first.book(), out);
        UpstreamImporter.Result second = UpstreamImporter.load(out);
        assertEquals(List.of(), second.problems());

        assertEquals(wire(first.book()).without("settings"), wire(second.book()).without("settings"), "book content is identical after a round trip");
        for (var e : first.book().settings.entries().entrySet()) {
            assertEquals(e.getValue(), second.book().settings.get(e.getKey()), "setting " + e.getKey() + " is kept");
        }
        assertEquals(first.book().translations(), second.book().translations(), "all locales survive");
        assertEquals(first.book().settings.getInt("detection_delay", 0), second.book().settings.getInt("detection_delay", 0));
        assertEquals(0.75, second.book().settings.getDouble("grid_scale", 0));

        Chapter c = second.book().chapter("0000000000000001");
        assertEquals(1, c.links.size());
        assertEquals(1, c.images.size());
        assertEquals("minecraft:textures/gui/x.png", c.images.get(0).raw().getString("image", null));
        assertEquals("t1", second.book().quest("00000000000000A1").raw.getList("tags").get(0) instanceof DataNode.Str s ? s.value() : null);
        assertTrue(second.book().quest("00000000000000A1").raw.getBool("hide_lock_icon", false));
    }

    @Test
    void writtenFilesAreStrictJsonAndNamedAsUpstreamExpects() throws IOException {
        UpstreamExporter.export(UpstreamImporter.load(samplePack("src")).book(), dir.resolve("out"));
        Path out = dir.resolve("out");
        assertTrue(Files.exists(out.resolve("data.json5")));
        assertTrue(Files.exists(out.resolve("chapter_groups.json5")));
        assertTrue(Files.exists(out.resolve("chapters/first.json5")));
        assertTrue(Files.exists(out.resolve("reward_tables/loot.json5")));
        assertTrue(Files.exists(out.resolve("lang/en_us/quest.json5")));
        try (Stream<Path> s = Files.walk(out)) {
            for (Path p : s.filter(f -> f.toString().endsWith(".json5")).toList()) {
                String text = Files.readString(p);
                assertDoesNotThrow(() -> JsonParser.parseString(text), p + " must be valid JSON (commas, quoted keys)");
            }
        }
        var data = DataFilesRead.read(out.resolve("data.json5"));
        assertEquals(13, data.getInt("version", 0));
        for (String required : List.of("default_reward_team", "default_consume_items", "default_autoclaim_rewards",
                "default_quest_shape", "default_quest_disable_jei", "drop_loot_crates")) {
            assertTrue(data.has(required), "required book setting " + required);
        }
    }

    @Test
    void titlesMoveToLanguageFilesAndInlineOnesAreNotDuplicated() throws IOException {
        Path root = dir.resolve("old");
        write(root, "data.snbt", "{ version: 11 }");
        write(root, "chapters/ch.snbt", "{ id: \"0000000000000010\" group: \"\" order_index: 0 filename: \"ch\" title: \"Old chapter\" quests: [{ id: \"0000000000000011\" x: 1.0d y: 2.0d title: \"Old quest\" description: [\"old text\"] tasks: [{ id: \"0000000000000012\", type: \"checkmark\" }] }] }");
        QuestBook book = UpstreamImporter.load(root).book();
        Path out = dir.resolve("migrated");
        UpstreamExporter.export(book, out);
        String chapter = Files.readString(out.resolve("chapters/ch.json5"));
        assertFalse(chapter.contains("Old quest"), "titles are not written inline");
        String lang = Files.readString(out.resolve("lang/en_us/quest.json5"));
        assertTrue(lang.contains("Old quest"));
        assertTrue(lang.contains("old text"));
        assertEquals("Old quest", UpstreamImporter.load(out).book().quest("0000000000000011").title);
    }

    @Test
    void removedObjectsAreRenamedNotDeletedAndDoNotComeBack() throws IOException {
        Path out = dir.resolve("out");
        QuestBook book = UpstreamImporter.load(samplePack("src")).book();
        UpstreamExporter.export(book, out);
        book.chapters().removeIf(c -> c.id.equals("0000000000000002"));
        book.chapter("0000000000000001").quests.removeIf(q -> q.id.equals("00000000000000A2"));
        book.reindex();
        UpstreamExporter.export(book, out);
        assertFalse(Files.exists(out.resolve("chapters/second.json5")));
        assertTrue(Files.exists(out.resolve("chapters/second.json5.removed")), "kept as a backup");
        QuestBook again = UpstreamImporter.load(out).book();
        assertNull(again.chapter("0000000000000002"));
        assertNull(again.quest("00000000000000A2"));
        assertFalse(again.translations().get("en_us").containsKey("quest.00000000000000A2.title"), "its texts are gone too");
        assertEquals("Stein", ((DataNode.Str) again.translations().get("de_de").get("quest.00000000000000A1.title")).value(), "other locales are kept");
    }

    @Test
    void newObjectsWithoutFileNamesGetSafeUniqueOnes() throws IOException {
        QuestBook book = new QuestBook();
        for (String title : List.of("My Chapter!", "my chapter?", "")) {
            Chapter c = new Chapter("ID" + book.chapters().size());
            c.title = title;
            Quest q = new Quest("Q" + book.chapters().size());
            c.quests.add(q);
            book.chapters().add(c);
        }
        book.reindex();
        UpstreamExporter.export(book, dir.resolve("out"));
        try (Stream<Path> s = Files.list(dir.resolve("out/chapters"))) {
            assertEquals(3, s.count(), "three distinct files");
        }
        assertEquals(3, UpstreamImporter.load(dir.resolve("out")).book().chapters().size());
    }

    @Test
    void settingsSavedByFtbQuests2612SurviveAnImportAndExport() throws IOException {

        Path root = dir.resolve("ftb");
        write(root, "data.json5", "{ version: 13, disable_toast: true, suppress_all_autoclaiming: true, default_reward_team: true, "
                + "default_consume_items: true, default_autoclaim_rewards: \"enabled\", default_quest_shape: \"diamond\", "
                + "default_quest_disable_jei: true, drop_loot_crates: false, progression_mode: \"flexible\", fallback_locale: \"en_us\" }");
        write(root, "chapters/ss.json5", """
                { id: "42F8156782BCB9C6", group: "", order_index: 0, disable_toast: true, filename: "ss", always_invisible: true,
                  default_quest_shape: "circle", default_hide_dependency_lines: true, progression_mode: "flexible", consume_items: true,
                  hide_quest_details_until_startable: true, hide_quest_until_deps_visible: true, hide_quest_until_deps_complete: true,
                  hide_text_until_complete: true, default_repeatable_quest: true, require_sequential_tasks: true, preset: "normal",
                  quests: [
                    { x: -3.0, y: -3.0, shape: "circle", hide_dependency_lines: true, hide_until_deps_visible: true,
                      dependency_requirement: "one_completed", hide_text_until_complete: false, size: 1.0, optional: true,
                      ignore_reward_blocking: true, hide_details_until_startable: false, hide_lock_icon: true, preset: "normal",
                      id: "0ACA4BA5FF854014",
                      tasks: [
                        { id: "6EDFEBE175009A74", type: "item", disable_toast: true, optional_task: true,
                          item: { id: "minecraft:stripped_oak_wood", count: 1 }, consume_items: false, only_from_crafting: false,
                          match_components: "fuzzy", task_screen_only: true } ],
                      rewards: [
                        { id: "08BF126A5CB1A59E", type: "item", team_reward: false, auto: "disabled", exclude_from_claim_all: true,
                          ignore_reward_blocking: true, disable_reward_screen_blur: true,
                          item: { id: "minecraft:spruce_trapdoor", count: 1 }, only_one: true } ] },
                    { x: -0.5, y: 0.0, dependencies: [ "0ACA4BA5FF854014" ],
                      dep_control_pts: { "0ACA4BA5FF854014": [ -15.98, -6.07, -0.43, -1.69 ] },
                      size: 1.0, id: "10422FA1A4944CAF",
                      tasks: [ { id: "69BB60E6B2F35F5A", type: "item", item: { id: "minecraft:birch_slab", count: 1 } } ] } ],
                  quest_links: [], images: [] }
                """);
        UpstreamImporter.Result r = UpstreamImporter.load(root);
        assertEquals(List.of(), r.problems());
        var chapter = r.book().chapters().get(0);
        assertTrue(chapter.disableToast);
        assertTrue(chapter.hideTextUntilComplete);
        assertEquals(com.levviata.reflibquests.model.Definitions.Tristate.TRUE, chapter.defaultConsumeItems);
        Path out = dir.resolve("ftb-out");
        UpstreamExporter.export(r.book(), out);
        String chapterText = Files.readString(out.resolve("chapters/ss.json5"));
        for (String key : List.of("disable_toast", "consume_items", "hide_text_until_complete",
                "only_from_crafting", "team_reward", "only_one", "disable_reward_screen_blur", "ignore_reward_blocking",
                "exclude_from_claim_all", "dep_control_pts", "preset", "hide_lock_icon", "dependency_requirement")) {
            assertTrue(chapterText.contains(key), "the exported chapter keeps " + key);
        }
        assertFalse(chapterText.contains("match_components"), "match_components is dropped on import and export");
        assertTrue(chapterText.contains("task_screen_only"), "task_screen_only survives import and export");
        String dataText = Files.readString(out.resolve("data.json5"));
        assertTrue(dataText.contains("suppress_all_autoclaiming") && dataText.contains("disable_toast"), "book settings keep their keys");
    }

    private static final class DataFilesRead {
        static DataNode.Compound read(Path p) throws IOException {
            return com.levviata.reflib.api.data.DataFiles.read(p);
        }
    }

    @Test
    void carriedTextStaysFlaggedAndOutOfTheFallbackFileAfterLoadingAgain(@TempDir Path root) throws IOException {
        QuestBook book = new QuestBook();
        Chapter chapter = new Chapter("c1");
        chapter.quests.add(new Quest("q1"));
        book.chapters().add(chapter);
        book.reindex();
        // Loading alone would take the text from en_us, not from the language it is carried from.
        book.fallbackLocale = "fr_fr";
        book.translations().put("en_us", new LinkedHashMap<>(Map.of("quest.q1.title", new DataNode.Str("Other"))));
        book.translations().put("fr_fr", new LinkedHashMap<>(Map.of("quest.q1.title", new DataNode.Str("Hello"))));
        LangApply.load(book);
        UpstreamExporter.export(book, root);

        // What the server does for a change of the fallback language.
        Map<String, String> before = LangApply.snapshot(book);
        book.fallbackLocale = "de_de";
        UpstreamImporter.reloadLanguage(root, book);
        LangApply.carry(book, before, "fr_fr");

        for (int restart = 0; restart < 2; restart++) {
            UpstreamExporter.export(book, root);
            book = UpstreamImporter.load(root).book();
            assertEquals("Hello", book.quest("q1").title);
            assertEquals(List.of("quest.q1.title"), List.copyOf(book.untranslated));
            assertNull(book.translations().getOrDefault("de_de", Map.of()).get("quest.q1.title"));
        }

        book.quest("q1").title = "Hallo";
        LangApply.settleCarried(book, List.of("quest.q1.title"));
        UpstreamExporter.export(book, root);
        assertFalse(Files.exists(root.resolve("carried_text.json5")));
        book = UpstreamImporter.load(root).book();
        assertEquals("Hallo", book.quest("q1").title);
        assertTrue(book.untranslated.isEmpty());
    }
}

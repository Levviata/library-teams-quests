/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.io;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.QuestBook;
import com.levviata.reflibquests.model.Definitions.Chapter;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.RewardTable;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.model.Definitions.WeightGroup;
import com.levviata.reflibquests.model.Definitions.WeightedReward;

/** The exported files are what the book is loaded from, so a save must lose nothing. */
class SaveKeepsAllTest {

    @Test
    void settingsFtbHasNoFieldForSurviveASave(@TempDir Path dir) throws Exception {
        QuestBook book = new QuestBook();
        Chapter chapter = new Chapter("00000000000000A1");
        chapter.tags = new ArrayList<>(List.of("tag"));
        Quest quest = new Quest("00000000000000B1");
        chapter.autofocusId = quest.id;
        DataNode.Compound params = DataNode.Compound.empty().with("item", "minecraft:stone").with("nbt_mode", "ignore")
                .with("ignore_damage", true).with("ignore_metadata", true).with("properties", "{a:1}");
        quest.tasks.add(new Task("00000000000000C1", "item", params));
        chapter.quests.add(quest);
        book.chapters().add(chapter);
        RewardTable table = new RewardTable("00000000000000D1");
        table.entries.add(new WeightedReward(5, new Reward("00000000000000E1", "xp", DataNode.Compound.empty().with("xp", 1))));
        WeightGroup group = new WeightGroup("00000000000000F1", "Rare", 3, 5, List.of("00000000000000E1"));
        table.groups.add(group);
        book.tables().put(table.id, table);
        book.reindex();

        UpstreamExporter.export(book, dir);
        QuestBook back = UpstreamImporter.load(dir).book();

        assertEquals(chapter.tags, back.chapters().get(0).tags);
        assertEquals(quest.id, back.chapters().get(0).autofocusId);
        assertEquals(params, back.chapters().get(0).quests.get(0).tasks.get(0).params());
        assertEquals(List.of(group), back.tables().get(table.id).groups);
    }
}

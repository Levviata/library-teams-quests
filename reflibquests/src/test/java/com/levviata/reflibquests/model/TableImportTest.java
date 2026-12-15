/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.io.BookCodec;
import com.levviata.reflibquests.io.TableChestCodec;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.RewardTable;
import com.levviata.reflibquests.model.Definitions.WeightGroup;
import com.levviata.reflibquests.model.Definitions.WeightedReward;

class TableImportTest {

    private static final String A = "00000000000000A1";
    private static final String B = "00000000000000A2";
    private static final String C = "00000000000000A3";

    private QuestBook book;
    private BookEditor ed;

    @BeforeEach
    void setUp() {
        book = new QuestBook();
        ed = new BookEditor(book, new Random(7));
    }

    private static RewardTable source() {
        RewardTable t = new RewardTable("0123456789ABCDEF");
        t.title = "Loot";
        t.emptyWeight = 2.5f;
        t.lootSize = 3;
        t.raw = DataNode.Compound.empty().with("hide_tooltip", true).with("loot_crate", DataNode.Compound.empty().with("string_id", "loot"));
        DataNode.Compound item = DataNode.Compound.empty().with("id", "minecraft:iron_sword").with("damage", 5);
        t.entries.add(new WeightedReward(10f, new Reward(A, "item", DataNode.Compound.empty().with("item", item).with("count", 200))));
        t.entries.add(new WeightedReward(2f, new Reward(B, "xp", DataNode.Compound.empty().with("xp", 40))));
        t.entries.add(new WeightedReward(2f, new Reward(C, "command", DataNode.Compound.empty().with("command", "/say hi"))));
        t.groups.add(new WeightGroup("g1", "Rare", 5, 2f, List.of(B, C)));
        return t;
    }

    /** What an import is given: the table as the chest codec hands it back. */
    private static RewardTable throughTheChest(RewardTable table) {
        return TableChestCodec.decode(TableChestCodec.encode(table)).table();
    }

    @Test
    void anImportedTableKeepsEverythingAndItsFreeIds() {
        assertNull(ed.importTable("Imported", throughTheChest(source())));
        RewardTable made = book.tables().get("0123456789ABCDEF");
        assertNotNull(made, "a free table id is kept");
        assertEquals("Imported", made.title, "the name given is the title");
        assertEquals(2.5f, made.emptyWeight);
        assertEquals(3, made.lootSize);
        assertEquals(List.of(A, B, C), made.entries.stream().map(w -> w.reward().id()).toList());
        assertEquals(List.of(10f, 2f, 2f), made.entries.stream().map(WeightedReward::weight).toList());
        assertEquals(source().entries.get(0).reward().params(), made.entries.get(0).reward().params());
        assertEquals(List.of(B, C), made.groups.get(0).members());
        assertEquals("loot", made.raw.getCompound("loot_crate").getString("string_id", ""));
        assertTrue(made.raw.getBool("hide_tooltip", false));
    }

    @Test
    void aSecondImportGetsNewIdsAndItsGroupsFollowThem() {
        assertNull(ed.importTable("First", throughTheChest(source())));
        assertNull(ed.importTable("Second", throughTheChest(source())));
        assertEquals(2, book.tables().size());
        RewardTable second = book.tables().values().stream().filter(t -> t.title.equals("Second")).findFirst().orElseThrow();
        assertNotEquals("0123456789ABCDEF", second.id);
        List<String> ids = second.entries.stream().map(w -> w.reward().id()).toList();
        assertTrue(ids.stream().noneMatch(List.of(A, B, C)::contains), "the ids the first import took are not used again");
        assertEquals(List.of(ids.get(1), ids.get(2)), second.groups.get(0).members(), "the group holds the new ids of its entries");
        assertEquals(List.of(A, B, C), book.tables().get("0123456789ABCDEF").entries.stream().map(w -> w.reward().id()).toList(), "the first is untouched");
    }

    @Test
    void whatCannotBeImportedAddsNothing() {
        RewardTable badType = source();
        badType.entries.add(new WeightedReward(1f, new Reward("00000000000000A4", "choice", DataNode.Compound.empty())));
        assertNotNull(ed.importTable("Bad", badType));
        assertEquals(0, book.tables().size(), "a table that fails half way is taken out again");

        RewardTable noItem = source();
        noItem.entries.add(new WeightedReward(1f, new Reward("00000000000000A4", "item", DataNode.Compound.empty())));
        assertNotNull(ed.importTable("Bad", noItem));

        RewardTable noWeight = source();
        noWeight.entries.add(new WeightedReward(0f, new Reward("00000000000000A4", "xp", DataNode.Compound.empty().with("xp", 1))));
        assertNotNull(ed.importTable("Bad", noWeight));

        RewardTable big = new RewardTable("");
        for (int i = 0; i <= BookEditor.MAX_TABLE_ENTRIES; i++) {
            big.entries.add(new WeightedReward(1f, new Reward("plain-" + i, "xp", DataNode.Compound.empty().with("xp", 1))));
        }
        assertNotNull(ed.importTable("Big", big));

        assertNotNull(ed.importTable("  ", source()));
        assertEquals(0, book.tables().size());
    }

    @Test
    void aPlainSetOfItemsGetsFreshIds() {
        RewardTable plain = new RewardTable("");
        for (int i = 1; i <= 3; i++) {
            DataNode.Compound item = DataNode.Compound.empty().with("id", "minecraft:apple");
            plain.entries.add(new WeightedReward(1f, new Reward("plain-" + i, "item", DataNode.Compound.empty().with("item", item).with("count", i))));
        }
        assertNull(ed.importTable("Apples", plain));
        RewardTable made = book.tables().values().iterator().next();
        assertEquals(3, made.entries.size());
        made.entries.forEach(w -> assertTrue(w.reward().id().matches("[0-9A-F]{16}")));
        assertEquals(List.of(1, 2, 3), made.entries.stream().map(w -> w.reward().params().getInt("count", 0)).toList());
        assertEquals(0f, made.emptyWeight);
        assertEquals(BookCodec.tableData(made).getList("entries").size(), 3);
    }
}

/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.io.TableChestCodec.Decoded;
import com.levviata.reflibquests.io.TableChestCodec.Role;
import com.levviata.reflibquests.io.TableChestCodec.Slot;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.RewardTable;
import com.levviata.reflibquests.model.Definitions.WeightGroup;
import com.levviata.reflibquests.model.Definitions.WeightedReward;

class TableChestCodecTest {

    private static final String A = "00000000000000A1";
    private static final String B = "00000000000000A2";
    private static final String C = "00000000000000A3";

    private static RewardTable sample() {
        RewardTable t = new RewardTable("0123456789ABCDEF");
        t.title = "Loot";
        t.emptyWeight = 2.5f;
        t.lootSize = 3;
        t.raw = DataNode.Compound.empty().with("hide_tooltip", true).with("id", "0123456789ABCDEF")
                .with("loot_crate", DataNode.Compound.empty().with("string_id", "loot").with("drops", DataNode.Compound.empty().with("passive", 100)))
                .with("tags", new DataNode.Lst(List.of(new DataNode.Str("a"), new DataNode.Str("b"))));
        DataNode.Compound item = DataNode.Compound.empty().with("id", "minecraft:iron_sword").with("damage", 5)
                .with("nbt", DataNode.Compound.empty().with("ench", new DataNode.Lst(List.of(DataNode.Compound.empty().with("id", 16).with("lvl", 3)))));
        t.entries.add(new WeightedReward(10f, new Reward(A, "item", DataNode.Compound.empty().with("item", item).with("count", 200))));
        t.entries.add(new WeightedReward(2f, new Reward(B, "xp", DataNode.Compound.empty().with("xp", 40))));
        t.entries.add(new WeightedReward(2f, new Reward(C, "command", DataNode.Compound.empty().with("command", "/say hi \"there\" §a").with("auto", "enabled"))));
        t.groups.add(new WeightGroup("g1", "Rare", 5, 2f, List.of(B, C)));
        return t;
    }

    @Test
    void aTableComesBackAsItWasWritten() {
        RewardTable t = sample();
        List<Slot> slots = TableChestCodec.encode(t);
        assertEquals(4, slots.size());
        assertEquals(Role.HEADER, slots.get(0).role());

        Decoded back = TableChestCodec.decode(slots);
        assertEquals(3, back.expected());
        assertEquals(3, back.found());
        assertEquals(BookCodec.tableData(t), BookCodec.tableData(back.table()));
        DataNode.Compound raw = back.table().raw;
        assertEquals(t.raw.get("loot_crate"), raw.get("loot_crate"));
        assertEquals(t.raw.get("tags"), raw.get("tags"));
        assertTrue(raw.getBool("hide_tooltip", false));
        assertTrue(!raw.has("id"), "the table's own id is not part of raw");
    }

    @Test
    void slotOrderDoesNotMatterButEntryOrderDoes() {
        List<Slot> slots = new ArrayList<>(TableChestCodec.encode(sample()));
        Collections.reverse(slots);
        RewardTable back = TableChestCodec.decode(slots).table();
        assertEquals(A, back.entries.get(0).reward().id());
        assertEquals(B, back.entries.get(1).reward().id());
        assertEquals(C, back.entries.get(2).reward().id());
    }

    @Test
    void anInventoryThatWasNeverExportedHasNoHeader() {
        List<Slot> onlyEntries = TableChestCodec.encode(sample()).subList(1, 4);
        assertNull(TableChestCodec.decode(onlyEntries));
        assertNull(TableChestCodec.decode(List.of()));
    }

    @Test
    void entriesThatWereTakenOutAreCounted() {
        List<Slot> slots = new ArrayList<>(TableChestCodec.encode(sample()));
        slots.remove(2);
        Decoded back = TableChestCodec.decode(slots);
        assertEquals(3, back.expected());
        assertEquals(2, back.found());
    }

    @Test
    void twoTablesInOneInventoryAreRefused() {
        List<Slot> slots = new ArrayList<>(TableChestCodec.encode(sample()));
        RewardTable other = new RewardTable("FEDCBA9876543210");
        other.title = "Other";
        slots.addAll(TableChestCodec.encode(other));
        assertThrows(IllegalArgumentException.class, () -> TableChestCodec.decode(slots));
    }

    @Test
    void anEntryTooBigForASlotRefusesTheWholeTable() {
        RewardTable t = sample();
        t.entries.add(new WeightedReward(1f, new Reward("00000000000000A4", "command", DataNode.Compound.empty().with("command", "x".repeat(TableChestCodec.MAX_DATA)))));
        assertThrows(IllegalArgumentException.class, () -> TableChestCodec.encode(t));
    }

    @Test
    void damagedDataIsRefused() {
        List<Slot> slots = new ArrayList<>(TableChestCodec.encode(sample()));
        Slot bad = slots.get(1);
        slots.set(1, new Slot(bad.role(), bad.table(), bad.index(), "{this is not snbt"));
        assertThrows(IllegalArgumentException.class, () -> TableChestCodec.decode(slots));
    }
}

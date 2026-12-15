/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.io;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflib.api.data.Snbt;
import com.levviata.reflibquests.model.Definitions.RewardTable;

/**
 * Maps one reward table to the slots of an inventory and back without losing anything the book keeps.
 *
 * <p>A table becomes one header slot and one slot per entry, in table order. A slot's data is the text of an SNBT compound,
 * written with the same code that sends tables to clients ({@link BookCodec#tableData}), so whatever that code keeps is kept
 * here: the title, empty weight, loot size, weight groups, the two flags, and for each entry its weight, id, type and every
 * parameter. The rest of the table (loot crate, tags and any other key the table file had) travels in the header's
 * {@code raw}. Placing the data in the slots' item tags is up to the caller; this class only knows about the data.
 *
 * <p>Table and entry ids are written too, so a table put back keeps them while they are free.
 */
public final class TableChestCodec {

    /** The most text one slot holds. An NBT string stops at 65535 bytes of UTF-8, and this keeps well clear of that. */
    public static final int MAX_DATA = 20000;

    /** Table file keys the book models itself; they are never part of {@code raw}. */
    private static final Set<String> MODELED = Set.of("id", "title", "order_index", "empty_weight", "loot_size", "rewards", "empty", "loot",
            "entries", "groups", "count");

    public enum Role {
        HEADER,
        ENTRY
    }

    /** One slot's worth of a table: {@code index} is the position among the entries (0 for the header). */
    public record Slot(Role role, String table, int index, String data) {}

    /**
     * A table read back. {@code expected} is the number of entries the header says were written and {@code found} the number
     * that were there.
     */
    public record Decoded(RewardTable table, int expected, int found) {}

    /** @throws IllegalArgumentException when a slot would need more than {@link #MAX_DATA}; nothing is returned then */
    public static List<Slot> encode(RewardTable table) {
        DataNode.Compound full = BookCodec.tableData(table);
        List<DataNode> entries = full.getList("entries");
        DataNode.Compound header = full.without("entries").with("count", entries.size()).with("raw", table.raw);
        List<Slot> out = new ArrayList<>();
        out.add(slot(Role.HEADER, table.id, 0, header, "the table's own settings"));
        for (int i = 0; i < entries.size(); i++) {
            if (!(entries.get(i) instanceof DataNode.Compound entry)) {
                throw new IllegalArgumentException("Entry " + (i + 1) + " can't be written.");
            }
            out.add(slot(Role.ENTRY, table.id, i, entry, "entry " + (i + 1)));
        }
        return out;
    }

    private static Slot slot(Role role, String table, int index, DataNode.Compound data, String what) {
        String text = Snbt.printCompact(data);
        if (text.length() > MAX_DATA) {
            throw new IllegalArgumentException("Too much data in " + what + " to fit in one slot, so nothing was exported.");
        }
        return new Slot(role, table, index, text);
    }

    /**
     * Reads a table back from the slots that {@link #encode} made.
     *
     * @return null when there is no header at all, which is how an inventory that was never exported to looks
     * @throws IllegalArgumentException when the slots are damaged or belong to more than one table
     */
    public static Decoded decode(List<Slot> slots) {
        List<Slot> headers = slots.stream().filter(s -> s.role() == Role.HEADER).toList();
        if (headers.isEmpty()) {
            return null;
        }
        Set<String> tables = new java.util.LinkedHashSet<>();
        headers.forEach(h -> tables.add(h.table()));
        if (tables.size() > 1) {
            throw new IllegalArgumentException("This inventory holds " + tables.size() + " exported tables. Use one inventory per table.");
        }
        DataNode.Compound header = parse(headers.get(0));
        List<Slot> entrySlots = slots.stream().filter(s -> s.role() == Role.ENTRY && s.table().equals(headers.get(0).table()))
                .sorted(Comparator.comparingInt(Slot::index)).toList();
        List<DataNode> entries = new ArrayList<>();
        for (Slot s : entrySlots) {
            entries.add(parse(s));
        }
        DataNode.Compound spec = header.without("raw").without("count").with("entries", new DataNode.Lst(entries));
        RewardTable table = BookCodec.tableFrom(spec);
        table.raw = rawOf(header.getCompound("raw"), table.raw);
        return new Decoded(table, header.getInt("count", entries.size()), entries.size());
    }

    /** The table's {@code raw}: what was kept, minus what the book models itself, plus the flags the table codec read. */
    private static DataNode.Compound rawOf(DataNode.Compound kept, DataNode.Compound flags) {
        DataNode.Compound out = kept;
        for (String key : kept.entries().keySet()) {
            if (MODELED.contains(key)) {
                out = out.without(key);
            }
        }
        for (var e : flags.entries().entrySet()) {
            out = out.with(e.getKey(), e.getValue());
        }
        return out;
    }

    private static DataNode.Compound parse(Slot slot) {
        try {
            return Snbt.parse(slot.data());
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("The data in one slot is damaged.");
        }
    }

    private TableChestCodec() {}
}

/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.util.Locale;

import javax.annotation.Nullable;

import com.levviata.reflib.api.data.DataNode;

/**
 * The five rarity presets of loot crates, from FTB's public documentation ("Presets to accelerate development"): a reward table
 * named like one of them gets its color, drop weights and glow when it is converted to a loot crate.
 */
public record LootPreset(int color, int passive, int monster, int boss, boolean glow) {

    @Nullable
    public static LootPreset of(@Nullable String tableTitle) {
        if (tableTitle == null) {
            return null;
        }
        return switch (tableTitle.strip().toLowerCase(Locale.ROOT)) {
            case "common" -> new LootPreset(0x92999A, 350, 10, 0, false);
            case "uncommon" -> new LootPreset(0x37AA69, 200, 90, 0, false);
            case "rare" -> new LootPreset(0x0094FF, 50, 200, 0, false);
            case "epic" -> new LootPreset(0x8000FF, 9, 10, 10, false);
            case "legendary" -> new LootPreset(0xFFC147, 1, 1, 190, true);
            default -> null;
        };
    }

    /** The {@code loot_crate} data of a new crate for a table: the preset's values, or a white crate that never drops. */
    public static DataNode.Compound crateFor(String tableId, String tableTitle) {
        LootPreset p = of(tableTitle);
        DataNode.Compound crate = DataNode.Compound.empty().with("string_id", tableId).with("color", p == null ? 0xFFFFFF : p.color)
                .with("drops", DataNode.Compound.empty().with("passive", p == null ? 0 : p.passive)
                        .with("monster", p == null ? 0 : p.monster).with("boss", p == null ? 0 : p.boss));
        return p != null && p.glow ? crate.with("glow", true) : crate;
    }
}

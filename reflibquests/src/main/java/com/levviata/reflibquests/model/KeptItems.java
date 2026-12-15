/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.levviata.reflib.api.data.DataNode;

/**
 * Items a player keeps through a death (the Quest Book), written to their {@link PlayerTags} at the moment they die.
 * They used to wait in memory until the player respawned, so a player who left on the death screen, or a server that
 * stopped there, lost them. Here they are on disk before the drops are cleared, and stay until they have been given back.
 * Each item is kept as the text of its NBT, so this class needs nothing from Minecraft. Server thread only.
 */
public final class KeptItems {

    static final String KEY = "kept_books";
    /** Most items kept for one player; a player can only die with so many of them, so more is not a real case. */
    public static final int MAX_PER_PLAYER = 64;

    private final PlayerTags tags;

    public KeptItems(PlayerTags tags) {
        this.tags = tags;
    }

    /**
     * Writes the items down, after those already kept.
     *
     * @return whether they reached the disk; when false the caller keeps them where they are (they stay in the drops)
     */
    public boolean add(UUID player, List<String> items) {
        List<String> all = of(player);
        for (String item : items) {
            if (all.size() < MAX_PER_PLAYER) {
                all.add(item);
            }
        }
        return store(player, all);
    }

    public List<String> of(UUID player) {
        List<String> out = new ArrayList<>();
        for (DataNode n : tags.all(player).getList(KEY)) {
            if (n instanceof DataNode.Str s) {
                out.add(s.value());
            }
        }
        return out;
    }

    public boolean has(UUID player) {
        return !tags.all(player).getList(KEY).isEmpty();
    }

    /** Forgets what was kept, once it has been given back. */
    public boolean clear(UUID player) {
        return tags.remove(player, KEY);
    }

    private boolean store(UUID player, List<String> all) {
        if (all.isEmpty()) {
            return tags.remove(player, KEY);
        }
        List<DataNode> list = new ArrayList<>();
        for (String item : all) {
            list.add(new DataNode.Str(item));
        }
        return tags.set(player, KEY, new DataNode.Lst(list));
    }
}

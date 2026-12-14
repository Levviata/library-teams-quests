/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.levviata.reflib.api.data.DataNode;

/**
 * Rewards a paused player has earned but not received yet, kept in their {@link PlayerTags}. Each remembers the team
 * it was earned in and is only handed out while the player is in that team.
 */
public final class RewardQueue {

    static final String KEY = "reward_queue";

    public record Held(UUID team, String reward, int choice) {}

    private final PlayerTags tags;

    public RewardQueue(PlayerTags tags) {
        this.tags = tags;
    }

    public List<Held> of(UUID player) {
        List<Held> out = new ArrayList<>();
        for (DataNode n : tags.all(player).getList(KEY)) {
            if (n instanceof DataNode.Compound c) {
                try {
                    out.add(new Held(UUID.fromString(c.getString("team", "")), c.getString("reward", ""), c.getInt("choice", -1)));
                } catch (IllegalArgumentException ignored) {
                    // A damaged entry has no team to be given in.
                }
            }
        }
        return out;
    }

    public List<Held> of(UUID player, UUID team) {
        List<Held> out = of(player);
        out.removeIf(h -> !h.team().equals(team));
        return out;
    }

    public void add(UUID player, Held held) {
        List<Held> all = of(player);
        all.add(held);
        store(player, all);
    }

    /** Removes one copy of the entry; a repeated quest can hold the same reward more than once. */
    public boolean remove(UUID player, Held held) {
        List<Held> all = of(player);
        if (!all.remove(held)) {
            return false;
        }
        store(player, all);
        return true;
    }

    /** Forgets what any player is owed of these rewards in this team, for when its progress is reset. */
    public void cancel(UUID team, Set<String> rewards) {
        if (rewards.isEmpty()) {
            return;
        }
        for (UUID player : tags.players()) {
            List<Held> all = of(player);
            if (all.removeIf(h -> h.team().equals(team) && rewards.contains(h.reward()))) {
                store(player, all);
            }
        }
    }

    private void store(UUID player, List<Held> all) {
        if (all.isEmpty()) {
            tags.remove(player, KEY);
            return;
        }
        List<DataNode> list = new ArrayList<>();
        for (Held h : all) {
            list.add(DataNode.Compound.empty().with("team", h.team().toString()).with("reward", h.reward()).with("choice", h.choice()));
        }
        tags.set(player, KEY, new DataNode.Lst(list));
    }
}

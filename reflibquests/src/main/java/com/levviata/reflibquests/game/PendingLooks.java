/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.game;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Ticks of looking at something that have been counted but not stored yet, per player and task. They only live for as long
 * as the player is on: {@link #forget} drops a player's share when they leave, so half a look from one session does not
 * finish in the next, and the map holds at most what the players now online have under way.
 */
final class PendingLooks {

    private final Map<UUID, Map<String, Integer>> byPlayer = new HashMap<>();

    int get(UUID player, String task) {
        Map<String, Integer> m = byPlayer.get(player);
        return m == null ? 0 : m.getOrDefault(task, 0);
    }

    void put(UUID player, String task, int ticks) {
        if (ticks <= 0) {
            remove(player, task);
            return;
        }
        byPlayer.computeIfAbsent(player, k -> new HashMap<>()).put(task, ticks);
    }

    void remove(UUID player, String task) {
        Map<String, Integer> m = byPlayer.get(player);
        if (m != null) {
            m.remove(task);
            if (m.isEmpty()) {
                byPlayer.remove(player);
            }
        }
    }

    /** Keeps only these tasks of the player's, for when some are no longer being watched. */
    void retainOnly(UUID player, Set<String> tasks) {
        Map<String, Integer> m = byPlayer.get(player);
        if (m != null) {
            m.keySet().retainAll(tasks);
            if (m.isEmpty()) {
                byPlayer.remove(player);
            }
        }
    }

    void forget(UUID player) {
        byPlayer.remove(player);
    }

    void clear() {
        byPlayer.clear();
    }

    int players() {
        return byPlayer.size();
    }

    int total() {
        int n = 0;
        for (Map<String, Integer> m : byPlayer.values()) {
            n += m.size();
        }
        return n;
    }
}

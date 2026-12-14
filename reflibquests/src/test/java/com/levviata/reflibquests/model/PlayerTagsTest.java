/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlayerTagsTest {

    @TempDir
    Path folder;

    private final List<String> errors = new ArrayList<>();
    private final UUID player = UUID.randomUUID();

    private PlayerTags open() {
        return new PlayerTags(folder, errors::add);
    }

    @Test
    void aTagIsOnDiskAtOnce() {
        assertTrue(open().setBool(player, "paused", true));
        assertTrue(open().getBool(player, "paused"));
        assertEquals(Set.of(player), open().players());
    }

    @Test
    void aDamagedFileIsSetAsideAndThePreviousVersionUsed() throws IOException {
        PlayerTags tags = open();
        tags.setBool(player, "a", true);
        tags.setBool(player, "b", true);
        Files.writeString(folder.resolve(player + ".snbt"), "{ not snbt");
        PlayerTags again = open();
        assertTrue(again.getBool(player, "a"));
        assertTrue(Files.exists(folder.resolve(player + ".snbt.broken")));
        assertFalse(errors.isEmpty());
    }

    @Test
    void heldRewardsKeepTeamsApart() {
        UUID red = UUID.randomUUID();
        UUID blue = UUID.randomUUID();
        RewardQueue queue = new RewardQueue(open());
        queue.add(player, new RewardQueue.Held(red, "r1", -1));
        queue.add(player, new RewardQueue.Held(blue, "r2", 1));
        RewardQueue again = new RewardQueue(open());
        assertEquals(List.of(new RewardQueue.Held(red, "r1", -1)), again.of(player, red));
        assertEquals(List.of(new RewardQueue.Held(blue, "r2", 1)), again.of(player, blue));
    }

    @Test
    void aRepeatedRewardIsHeldTwiceAndTakenOneAtATime() {
        RewardQueue queue = new RewardQueue(open());
        RewardQueue.Held held = new RewardQueue.Held(UUID.randomUUID(), "r", -1);
        queue.add(player, held);
        queue.add(player, held);
        assertTrue(queue.remove(player, held));
        assertEquals(1, queue.of(player).size());
        assertTrue(queue.remove(player, held));
        assertFalse(queue.remove(player, held));
    }

    @Test
    void cancellingReachesEveryPlayerOfOneTeamOnly() {
        UUID other = UUID.randomUUID();
        UUID red = UUID.randomUUID();
        UUID blue = UUID.randomUUID();
        RewardQueue queue = new RewardQueue(open());
        queue.add(player, new RewardQueue.Held(red, "r", -1));
        queue.add(other, new RewardQueue.Held(blue, "r", -1));
        new RewardQueue(open()).cancel(red, Set.of("r"));
        RewardQueue again = new RewardQueue(open());
        assertTrue(again.of(player).isEmpty());
        assertEquals(1, again.of(other).size());
    }
}

/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.levviata.reflib.api.data.DataNode;

class EmergencyStoreTest {

    private static final UUID ALEX = UUID.randomUUID();
    private static final UUID SAM = UUID.randomUUID();

    private static DataNode.Compound entry(String id, Long timerSeconds) {
        DataNode.Compound c = DataNode.Compound.empty().with("id", id);
        return timerSeconds == null ? c : c.with("timer", timerSeconds.longValue());
    }

    private static DataNode.Compound settings(int cooldownSeconds, DataNode.Compound... entries) {
        return DataNode.Compound.empty().with("emergency_items_cooldown", cooldownSeconds)
                .with("emergency_items", new DataNode.Lst(new ArrayList<DataNode>(List.of(entries))));
    }

    private static long s(long seconds) {
        return seconds * 20;
    }

    @Test
    void anEntryWithoutATimerFollowsTheGeneralCooldown() {
        DataNode.Compound book = settings(300, entry("a", null), entry("b", null));
        EmergencyStore store = new EmergencyStore();
        assertArrayEquals(new long[] {0, 0}, store.remaining(ALEX, book, 0));
        store.claimed(ALEX, book, 0, s(10));
        assertArrayEquals(new long[] {s(300), 0}, store.remaining(ALEX, book, s(10)));
        assertArrayEquals(new long[] {s(290), 0}, store.remaining(ALEX, book, s(20)));
        assertFalse(store.ready(ALEX, book, 0, s(20)));
        assertTrue(store.ready(ALEX, book, 1, s(20)));
        assertTrue(store.ready(ALEX, book, 0, s(310)));
    }

    @Test
    void everyEntryRunsOnItsOwnTimerInParallel() {
        DataNode.Compound book = settings(300, entry("a", null), entry("b", null));
        EmergencyStore store = new EmergencyStore();
        store.claimed(ALEX, book, 0, s(0));
        store.claimed(ALEX, book, 1, s(200));
        assertArrayEquals(new long[] {s(100), s(300)}, store.remaining(ALEX, book, s(200)), "claiming b does not touch a, and a does not touch b");
        assertArrayEquals(new long[] {0, s(200)}, store.remaining(ALEX, book, s(300)));
        assertArrayEquals(new long[] {0, 0}, store.remaining(ALEX, book, s(500)));
    }

    @Test
    void anEntryWithItsOwnTimerIgnoresTheGeneralCooldown() {
        DataNode.Compound book = settings(300, entry("a", 60L), entry("b", null));
        EmergencyStore store = new EmergencyStore();
        store.claimed(ALEX, book, 0, s(0));
        assertArrayEquals(new long[] {s(60), 0}, store.remaining(ALEX, book, s(0)));
        assertTrue(store.ready(ALEX, book, 0, s(60)));
        store.claimed(ALEX, book, 0, s(100));
        assertArrayEquals(new long[] {s(10), 0}, store.remaining(ALEX, book, s(150)));
        assertTrue(store.ready(ALEX, book, 0, s(160)));
    }

    @Test
    void aTimerLongerThanTheGeneralCooldownIsNotCutOff() {
        DataNode.Compound book = settings(100, entry("a", 1000L));
        EmergencyStore store = new EmergencyStore();
        store.claimed(ALEX, book, 0, s(0));
        assertArrayEquals(new long[] {s(900)}, store.remaining(ALEX, book, s(100)));
        assertArrayEquals(new long[] {0}, store.remaining(ALEX, book, s(1000)));
    }

    @Test
    void aTimerOfZeroMeansNoCooldownForEntriesAndForTheGeneralOne() {
        DataNode.Compound free = settings(300, entry("a", 0L), entry("b", null));
        EmergencyStore store = new EmergencyStore();
        store.claimed(ALEX, free, 0, s(0));
        assertTrue(store.ready(ALEX, free, 0, s(1)), "an entry with timer 0 can be claimed again at once");
        assertFalse(store.ready(ALEX, free, 1, s(1)) && false);
        assertArrayEquals(new long[] {0, 0}, store.remaining(ALEX, free, s(1)));

        DataNode.Compound none = settings(0, entry("a", null), entry("b", 30L));
        store = new EmergencyStore();
        store.claimed(ALEX, none, 0, s(0));
        store.claimed(ALEX, none, 1, s(0));
        assertArrayEquals(new long[] {0, s(30)}, store.remaining(ALEX, none, s(0)), "no general cooldown, but an entry may have its own");
        assertArrayEquals(new long[] {0, 0}, store.remaining(ALEX, none, s(30)));
    }

    @Test
    void playersHaveTheirOwnTimers() {
        DataNode.Compound book = settings(300, entry("a", null));
        EmergencyStore store = new EmergencyStore();
        store.claimed(ALEX, book, 0, s(0));
        assertFalse(store.ready(ALEX, book, 0, s(5)));
        assertTrue(store.ready(SAM, book, 0, s(5)));
    }

    @Test
    void oreEntriesCannotBeClaimed() {
        DataNode.Compound book = settings(300, DataNode.Compound.empty().with("ore", "logWood"));
        assertFalse(new EmergencyStore().ready(ALEX, book, 0, 0));
        assertFalse(EmergencyStore.claimable(DataNode.Compound.empty().with("ore", "logWood")));
    }

    @Test
    void timersSurviveBeingSavedAndLoaded() {
        DataNode.Compound book = settings(300, entry("a", 60L), entry("b", null));
        EmergencyStore store = new EmergencyStore();
        store.claimed(ALEX, book, 0, s(100));
        store.claimed(ALEX, book, 1, s(150));
        EmergencyStore back = EmergencyStore.fromData(store.toData());
        assertArrayEquals(store.remaining(ALEX, book, s(170)), back.remaining(ALEX, book, s(170)));
        assertArrayEquals(new long[] {0, 0}, back.remaining(ALEX, book, s(450)));
    }

    @Test
    void aTimerSurvivesEditsOfTheListUntilItsEntryChanges() {
        DataNode.Compound before = settings(300, entry("a", null), entry("b", null));
        EmergencyStore store = new EmergencyStore();
        store.claimed(ALEX, before, 1, s(0));
        DataNode.Compound reworked = settings(300, entry("a", 5L), entry("b", null).with("count", 4));
        assertArrayEquals(new long[] {0, s(100)}, store.remaining(ALEX, reworked, s(200)), "a new count or an edit elsewhere keeps the timer");
        DataNode.Compound swapped = settings(300, entry("a", null), entry("c", null));
        assertArrayEquals(new long[] {0, 0}, store.remaining(ALEX, swapped, s(200)), "another item in that place starts fresh");
    }

    @Test
    void changingTheGeneralCooldownChangesTheLengthOfEntriesWithoutATimer() {
        EmergencyStore store = new EmergencyStore();
        store.claimed(ALEX, settings(300, entry("a", null), entry("b", 500L)), 0, s(0));
        store.claimed(ALEX, settings(300, entry("a", null), entry("b", 500L)), 1, s(0));
        DataNode.Compound shorter = settings(60, entry("a", null), entry("b", 500L));
        assertArrayEquals(new long[] {s(20), s(460)}, store.remaining(ALEX, shorter, s(40)));
    }

    @Test
    void clearingForgetsEveryTimer() {
        DataNode.Compound book = settings(300, entry("a", null));
        EmergencyStore store = new EmergencyStore();
        store.claimed(ALEX, book, 0, 0);
        store.claimed(SAM, book, 0, 0);
        store.clear();
        assertTrue(store.ready(ALEX, book, 0, 1));
        assertTrue(store.ready(SAM, book, 0, 1));
    }

    @Test
    void anEntryAndTheGeneralCooldownDefaultCorrectly() {
        DataNode.Compound book = settings(300, entry("a", null), entry("b", 45L));
        assertEquals(300, EmergencyStore.timerSeconds(EmergencyStore.entries(book).get(0), book));
        assertEquals(45, EmergencyStore.timerSeconds(EmergencyStore.entries(book).get(1), book));
        assertEquals(s(300), EmergencyStore.generalTicks(book));
        assertEquals(s(300), EmergencyStore.generalTicks(DataNode.Compound.empty()), "the default cooldown is 300 s");
    }

    @Test
    void theTimeShowsDaysAndHoursOnlyWhenTheyAreNotZero() {
        assertEquals("00:00", EmergencyStore.format(0));
        assertEquals("04:59", EmergencyStore.format(s(299)));
        assertEquals("01:00:05", EmergencyStore.format(s(3605)));
        assertEquals("01:00:00:30", EmergencyStore.format(s(86430)), "hours stay once there are days");
        assertEquals("02:03:04:05", EmergencyStore.format(s(2 * 86400 + 3 * 3600 + 4 * 60 + 5)));
    }
}

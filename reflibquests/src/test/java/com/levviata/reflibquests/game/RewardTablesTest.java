/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.game;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.game.RewardTables.Outcome;
import com.levviata.reflibquests.game.RewardTables.Report;
import com.levviata.reflibquests.game.RewardTables.Status;
import com.levviata.reflibquests.game.RewardTables.Why;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.RewardTable;
import com.levviata.reflibquests.model.Definitions.WeightedReward;

class RewardTablesTest {

    /** A backend that gives what it is told to and writes down every grant, so duplicates show. */
    private static final class Fake implements RewardTables.Backend {
        final Map<String, RewardTable> tables = new HashMap<>();
        final Set<String> failing = new HashSet<>();
        final Set<String> unsupported = new HashSet<>();
        final List<String> given = new ArrayList<>();

        @Override
        public RewardTable table(Reward r) {
            return tables.get(r.params().getString("table", ""));
        }

        @Override
        public Outcome grantLeaf(Reward leaf) {
            if (failing.contains(leaf.id())) {
                return Outcome.FAILED;
            }
            if (unsupported.contains(leaf.id())) {
                return Outcome.UNSUPPORTED;
            }
            if (leaf.type().equals("choice_leaf")) {
                return Outcome.NEEDS_CHOICE;
            }
            given.add(leaf.id());
            return Outcome.GRANTED;
        }
    }

    private static Reward xp(String id) {
        return new Reward(id, "xp", DataNode.Compound.empty().with("xp", 1));
    }

    private static Reward ref(String id, String type, String table) {
        return new Reward(id, type, DataNode.Compound.empty().with("table", table));
    }

    private static RewardTable table(Fake f, String id, Reward... rewards) {
        RewardTable t = new RewardTable(id);
        for (Reward r : rewards) {
            t.entries.add(new WeightedReward(1, r));
        }
        f.tables.put(id, t);
        return t;
    }

    private static List<String> ids(Report r) {
        return r.failures().stream().map(x -> x.leaf().id()).toList();
    }

    @Test
    void allTableWithPartialSuccessReportsExactlyTheFailures() {
        Fake f = new Fake();
        table(f, "t", xp("a"), xp("b"), xp("c"), xp("d"), xp("e"));
        f.failing.addAll(Set.of("b", "d"));
        Report r = RewardTables.grant(f, ref("R", "all_table", "t"), -1, new Random(1));
        assertEquals(Status.PARTIAL, r.status());
        assertEquals(3, r.granted());
        assertEquals(List.of("b", "d"), ids(r));
        assertEquals(List.of("a", "c", "e"), f.given);
        // trying again with only what failed gives each missing part once, and the three that were given never again
        f.failing.clear();
        for (var failure : r.retryable()) {
            assertEquals(Status.GRANTED, RewardTables.grant(f, failure.leaf(), -1, new Random(2)).status());
        }
        assertEquals(List.of("a", "c", "e", "b", "d"), f.given);
    }

    @Test
    void everythingFailingIsFailedNotPartial() {
        Fake f = new Fake();
        table(f, "t", xp("a"), xp("b"));
        f.failing.addAll(Set.of("a", "b"));
        Report r = RewardTables.grant(f, ref("R", "all_table", "t"), -1, new Random());
        assertEquals(Status.FAILED, r.status());
        assertEquals(0, r.granted());
        assertEquals(2, r.retryable().size());
    }

    @Test
    void unsupportedLeafIsReportedAndKeptRetryable() {
        Fake f = new Fake();
        table(f, "t", xp("ok"), new Reward("mod", "from_removed_mod", DataNode.Compound.empty()));
        f.unsupported.add("mod");
        Report r = RewardTables.grant(f, ref("R", "all_table", "t"), -1, new Random());
        assertEquals(Status.PARTIAL, r.status());
        assertEquals(Why.UNSUPPORTED, r.failures().get(0).why());
        assertTrue(r.failures().get(0).retryable());
    }

    @Test
    void missingTableIsAFailureNotACrash() {
        Fake f = new Fake();
        Report r = RewardTables.grant(f, ref("R", "loot", "gone"), -1, new Random());
        assertEquals(Status.FAILED, r.status());
        assertEquals(Why.MISSING_TABLE, r.failures().get(0).why());
        // and inside another table
        table(f, "outer", xp("a"), ref("inner", "random", "gone"));
        Report nested = RewardTables.grant(f, ref("R", "all_table", "outer"), -1, new Random());
        assertEquals(Status.PARTIAL, nested.status());
        assertEquals(Why.MISSING_TABLE, nested.failures().get(0).why());
    }

    @Test
    void nestedTablesAreFlattenedToTheirLeaves() {
        Fake f = new Fake();
        table(f, "inner", xp("i1"), xp("i2"), xp("i3"));
        table(f, "outer", xp("o1"), ref("in", "all_table", "inner"));
        f.failing.add("i2");
        Report r = RewardTables.grant(f, ref("R", "all_table", "outer"), -1, new Random());
        assertEquals(Status.PARTIAL, r.status());
        assertEquals(3, r.granted());
        assertEquals(List.of("i2"), ids(r), "the failed leaf, not the table it was inside");
    }

    @Test
    void aTableThatContainsItselfIsStoppedNotRecursedForever() {
        Fake f = new Fake();
        table(f, "loop", xp("a"), ref("again", "all_table", "loop"));
        Report r = RewardTables.grant(f, ref("R", "all_table", "loop"), -1, new Random());
        assertEquals(1, r.granted(), "the real reward is still given");
        assertEquals(Why.CYCLE, r.failures().get(0).why());
        assertFalse(r.failures().get(0).retryable());
    }

    @Test
    void cycleThroughTwoTablesIsStopped() {
        Fake f = new Fake();
        table(f, "A", xp("a"), ref("toB", "all_table", "B"));
        table(f, "B", xp("b"), ref("toA", "all_table", "A"));
        Report r = RewardTables.grant(f, ref("R", "all_table", "A"), -1, new Random());
        assertTrue(r.failures().stream().anyMatch(x -> x.why() == Why.CYCLE));
        assertEquals(2, r.granted());
    }

    @Test
    void tablesNestedTooDeepAreStopped() {
        Fake f = new Fake();
        for (int i = 0; i < 20; i++) {
            table(f, "t" + i, xp("x" + i), ref("n" + i, "all_table", "t" + (i + 1)));
        }
        table(f, "t20", xp("end"));
        Report r = RewardTables.grant(f, ref("R", "all_table", "t0"), -1, new Random());
        assertTrue(r.failures().stream().anyMatch(x -> x.why() == Why.TOO_DEEP));
        assertTrue(r.granted() <= RewardTables.MAX_DEPTH);
    }

    @Test
    void choiceAtTheTopNeedsAChoiceAndGivesNothing() {
        Fake f = new Fake();
        table(f, "t", xp("a"), xp("b"));
        assertEquals(Status.NEEDS_CHOICE, RewardTables.grant(f, ref("R", "choice", "t"), -1, new Random()).status());
        assertEquals(Status.NEEDS_CHOICE, RewardTables.grant(f, ref("R", "choice", "t"), 2, new Random()).status());
        assertTrue(f.given.isEmpty());
        Report picked = RewardTables.grant(f, ref("R", "choice", "t"), 1, new Random());
        assertEquals(Status.GRANTED, picked.status());
        assertEquals(List.of("b"), f.given);
    }

    @Test
    void choiceInsideATableCannotBeAnsweredAndIsNotRetried() {
        Fake f = new Fake();
        table(f, "pick", xp("p1"));
        table(f, "t", xp("a"), ref("c", "choice", "pick"));
        Report r = RewardTables.grant(f, ref("R", "all_table", "t"), -1, new Random());
        assertEquals(Status.PARTIAL, r.status());
        assertEquals(Why.NESTED_CHOICE, r.failures().get(0).why());
        assertTrue(r.retryable().isEmpty());
        assertEquals(1, r.permanent().size());
    }

    @Test
    void aLeafThatNeedsAChoiceInsideATableIsAPermanentFailure() {
        Fake f = new Fake();
        table(f, "t", new Reward("c", "choice_leaf", DataNode.Compound.empty()), xp("a"));
        Report r = RewardTables.grant(f, ref("R", "all_table", "t"), -1, new Random());
        assertEquals(Why.NESTED_CHOICE, r.failures().get(0).why());
        assertEquals(Status.PARTIAL, r.status());
    }

    @Test
    void emptyTableAndEmptyRollsGrantNothingAndSucceed() {
        Fake f = new Fake();
        table(f, "none");
        for (String type : List.of("random", "loot", "all_table")) {
            Report r = RewardTables.grant(f, ref("R", type, "none"), -1, new Random());
            assertEquals(Status.GRANTED, r.status(), type);
            assertEquals(0, r.granted());
        }
        RewardTable onlyEmpty = table(f, "empty", xp("a"));
        onlyEmpty.entries.set(0, new WeightedReward(0, xp("a")));
        onlyEmpty.emptyWeight = 5;
        for (int i = 0; i < 100; i++) {
            assertEquals(0, RewardTables.grant(f, ref("R", "random", "empty"), -1, new Random(i)).granted());
        }
        assertTrue(f.given.isEmpty());
    }

    @Test
    void lootCrateRollsEachTimeAndReportsEveryFailure() {
        Fake f = new Fake();
        RewardTable t = table(f, "crate", xp("a"), xp("b"));
        t.lootSize = 50;
        f.failing.add("a");
        Report r = RewardTables.openCrate(f, t, new Random(7));
        assertEquals(50, r.granted() + r.failures().size(), "every roll has an outcome");
        assertTrue(r.granted() > 0 && !r.failures().isEmpty());
        assertTrue(r.failures().stream().allMatch(x -> x.leaf().id().equals("a")));
        assertEquals(Status.PARTIAL, r.status());
    }

    @Test
    void lootSizeBelowOneStillRollsOnce() {
        Fake f = new Fake();
        RewardTable t = table(f, "crate", xp("a"));
        t.lootSize = 0;
        assertEquals(1, RewardTables.openCrate(f, t, new Random()).granted());
        t.lootSize = -5;
        assertEquals(1, RewardTables.openCrate(f, t, new Random()).granted());
    }

    @Test
    void weightsAreStillRespected() {
        RewardTable t = new RewardTable("w");
        t.entries.add(new WeightedReward(1, xp("one")));
        t.entries.add(new WeightedReward(3, xp("three")));
        t.entries.add(new WeightedReward(0, xp("never")));
        Random rnd = new Random(42);
        int[] n = new int[3];
        for (int i = 0; i < 40_000; i++) {
            String id = RewardTables.pick(t.entries, 0, rnd).reward().id();
            n[id.equals("one") ? 0 : id.equals("three") ? 1 : 2]++;
        }
        assertEquals(0, n[2]);
        assertEquals(3.0, (double) n[1] / n[0], 0.15);
        t.emptyWeight = 4;
        int empty = 0;
        for (int i = 0; i < 40_000; i++) {
            if (RewardTables.pick(t.entries, 4, rnd) == null) {
                empty++;
            }
        }
        assertEquals(0.5, empty / 40_000.0, 0.02);
        assertNull(RewardTables.pick(List.of(), 0, rnd));
    }

    @Test
    void aFailedLeafSurvivesBeingKeptAndRestored() {
        Reward leaf = new Reward("leaf-1", "item", DataNode.Compound.empty().with("item", "minecraft:stone").with("count", 5));
        Reward back = RewardTables.thaw(RewardTables.freeze(leaf));
        assertEquals(leaf, back);
        assertNull(RewardTables.thaw(DataNode.Compound.empty()));
        assertEquals("leaf", RewardTables.thaw(DataNode.Compound.empty().with("type", "xp")).id());
    }

    @Test
    void sideEffectsAreFoundThroughTablesWithoutLoopingOnCycles() {
        Fake f = new Fake();
        table(f, "safe", xp("a"));
        table(f, "loopy", ref("again", "loot", "loopy"), xp("b"));
        table(f, "cmd", xp("a"), new Reward("c", "command", DataNode.Compound.empty()));
        table(f, "deep", ref("in", "all_table", "cmd"));
        assertFalse(RewardTables.hasSideEffects(xp("x"), f::table));
        assertTrue(RewardTables.hasSideEffects(new Reward("c", "custom", DataNode.Compound.empty()), f::table));
        assertFalse(RewardTables.hasSideEffects(ref("R", "loot", "safe"), f::table));
        assertFalse(RewardTables.hasSideEffects(ref("R", "loot", "loopy"), f::table));
        assertTrue(RewardTables.hasSideEffects(ref("R", "loot", "cmd"), f::table));
        assertTrue(RewardTables.hasSideEffects(ref("R", "loot", "deep"), f::table));
    }

    // ---- item counts

    private static int count(long base, long bonus, int cap, int stack) {
        return RewardMath.itemCount(base, bonus, cap, stack, new Random(3));
    }

    @Test
    void zeroBonusGivesTheBaseCount() {
        assertEquals(5, count(5, 0, 65_536, 64));
    }

    @Test
    void normalBonusStaysInRange() {
        Random rnd = new Random(5);
        int min = Integer.MAX_VALUE, max = 0;
        for (int i = 0; i < 5000; i++) {
            int n = RewardMath.itemCount(4, 3, 65_536, 64, rnd);
            min = Math.min(min, n);
            max = Math.max(max, n);
        }
        assertEquals(4, min);
        assertEquals(7, max);
    }

    @Test
    void maximumAllowedBonusDoesNotOverflow() {
        assertTrue(count(1, Integer.MAX_VALUE, 65_536, 64) <= 65_536);
        assertTrue(count(Long.MAX_VALUE, Long.MAX_VALUE, 65_536, 64) == 65_536);
        assertEquals(65_536, count(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, 64));
    }

    @Test
    void integerMaxValueCountIsCapped() {
        assertEquals(65_536, count(Integer.MAX_VALUE, 0, 65_536, 64));
        assertEquals(1000, count(Integer.MAX_VALUE, 0, 1000, 64));
    }

    @Test
    void negativeValuesNeverMakeANegativeStack() {
        assertEquals(1, count(-5, 0, 65_536, 64));
        assertEquals(1, count(Long.MIN_VALUE, 0, 65_536, 64));
        assertEquals(3, count(3, -10, 65_536, 64));
        assertEquals(3, count(3, Long.MIN_VALUE, 65_536, 64));
        assertEquals(1, count(0, 0, 65_536, 64));
    }

    @Test
    void sumAtTheCapBoundaryCannotOverflowAnInt() {
        for (long base : new long[] {Integer.MAX_VALUE - 1L, Integer.MAX_VALUE, Integer.MAX_VALUE + 1L}) {
            for (long bonus : new long[] {Integer.MAX_VALUE - 1L, Integer.MAX_VALUE, Integer.MAX_VALUE + 1L}) {
                int n = count(base, bonus, Integer.MAX_VALUE, 64);
                assertTrue(n >= 1 && n <= 64 * RewardMath.MAX_STACKS, "got " + n);
            }
        }
    }

    @Test
    void theStackLimitOfTheItemBoundsTheStackCount() {
        assertEquals(RewardMath.MAX_STACKS, count(1_000_000, 0, Integer.MAX_VALUE, 1), "unstackable items");
        assertEquals(16 * RewardMath.MAX_STACKS, count(1_000_000, 0, Integer.MAX_VALUE, 16));
        assertEquals(1, count(1, 0, 65_536, 0), "a stack size below 1 is treated as 1");
    }
}

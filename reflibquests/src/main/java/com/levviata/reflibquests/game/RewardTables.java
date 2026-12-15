/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.game;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.RewardTable;
import com.levviata.reflibquests.model.Definitions.WeightedReward;

/**
 * Gives a reward that may be a table of rewards, and says what happened to each part of it.
 *
 * <p>A table is walked down to its single rewards (the leaves). Every leaf ends in one of three ways: it was given, it
 * failed and trying again might work ({@code retryable}), or it can never work as it stands. What was given is counted and
 * not remembered again; what failed is returned with its reason, so a caller can keep exactly that and nothing else.
 * Tables inside tables are followed, with a depth limit and a check that no table contains itself. Nothing here touches
 * Minecraft: the actual giving is the {@link Backend}'s.
 */
public final class RewardTables {

    /** What the backend says about one single reward. */
    public enum Outcome { GRANTED, FAILED, UNSUPPORTED, NEEDS_CHOICE }

    /** Why a leaf was not given. */
    public enum Why {
        /** The backend could not give it now. Trying again later can work. */
        FAILED(true),
        /** The backend does not know this kind of reward (a mod that added it is gone, say). It may be back. */
        UNSUPPORTED(true),
        /** The table it points to does not exist. The book may be fixed. */
        MISSING_TABLE(true),
        /** A choice inside a table: there is nobody to choose. Retrying cannot change that. */
        NESTED_CHOICE(false),
        /** A table that contains itself, directly or through others. */
        CYCLE(false),
        /** Tables inside tables deeper than {@link RewardTables#MAX_DEPTH}. */
        TOO_DEEP(false);

        public final boolean retryable;

        Why(boolean retryable) {
            this.retryable = retryable;
        }
    }

    public record Failure(Reward leaf, Why why) {
        public boolean retryable() {
            return why.retryable;
        }
    }

    public enum Status { GRANTED, PARTIAL, FAILED, NEEDS_CHOICE }

    /** The result of giving one reward: how many leaves were given, and the ones that were not. */
    public static final class Report {
        private int granted;
        private boolean needsChoice;
        private final List<Failure> failures = new ArrayList<>();

        public int granted() {
            return granted;
        }

        public List<Failure> failures() {
            return failures;
        }

        public List<Failure> retryable() {
            return failures.stream().filter(Failure::retryable).toList();
        }

        public List<Failure> permanent() {
            return failures.stream().filter(f -> !f.retryable()).toList();
        }

        public Status status() {
            if (needsChoice && granted == 0) {
                return Status.NEEDS_CHOICE;
            }
            if (failures.isEmpty()) {
                return Status.GRANTED;
            }
            return granted == 0 ? Status.FAILED : Status.PARTIAL;
        }
    }

    public interface Backend {
        /** The table a table-type reward points to, or null when there is none. */
        RewardTable table(Reward tableReward);

        /** Gives one reward that is not a table. */
        Outcome grantLeaf(Reward leaf);
    }

    public static final int MAX_DEPTH = 8;

    private RewardTables() {}

    public static boolean isTable(String type) {
        return switch (type) {
            case "random", "loot", "all_table", "choice" -> true;
            default -> false;
        };
    }

    /** Gives a reward, whatever kind it is. {@code choice} is the entry picked for a {@code choice} reward at the top. */
    public static Report grant(Backend backend, Reward reward, int choice, Random random) {
        Report report = new Report();
        give(backend, reward, choice, random, new ArrayList<>(), report);
        return report;
    }

    /** Opens a loot table the way a crate does: {@code lootSize} rolls, each of which may come up empty. */
    public static Report openCrate(Backend backend, RewardTable table, Random random) {
        Report report = new Report();
        List<String> path = new ArrayList<>();
        path.add(table.id);
        roll(backend, table, random, path, report);
        return report;
    }

    private static void give(Backend backend, Reward reward, int choice, Random random, List<String> path, Report report) {
        if (!isTable(reward.type())) {
            Outcome o = backend.grantLeaf(reward);
            switch (o) {
                case GRANTED -> report.granted++;
                case NEEDS_CHOICE -> {
                    if (path.isEmpty()) {
                        report.needsChoice = true;
                    } else {
                        report.failures.add(new Failure(reward, Why.NESTED_CHOICE));
                    }
                }
                case UNSUPPORTED -> report.failures.add(new Failure(reward, Why.UNSUPPORTED));
                default -> report.failures.add(new Failure(reward, Why.FAILED));
            }
            return;
        }
        RewardTable table = backend.table(reward);
        if (table == null) {
            report.failures.add(new Failure(reward, Why.MISSING_TABLE));
            return;
        }
        if (path.size() >= MAX_DEPTH) {
            report.failures.add(new Failure(reward, Why.TOO_DEEP));
            return;
        }
        if (path.contains(table.id)) {
            report.failures.add(new Failure(reward, Why.CYCLE));
            return;
        }
        List<String> inside = new ArrayList<>(path);
        inside.add(table.id);
        switch (reward.type()) {
            case "random" -> {
                WeightedReward w = pick(table.entries, table.emptyWeight, random);
                if (w != null) {
                    give(backend, w.reward(), -1, random, inside, report);
                }
            }
            case "loot" -> roll(backend, table, random, inside, report);
            case "all_table" -> {
                for (WeightedReward w : table.entries) {
                    give(backend, w.reward(), -1, random, inside, report);
                }
            }
            default -> {
                if (choice < 0 || choice >= table.entries.size()) {
                    if (path.isEmpty()) {
                        report.needsChoice = true;
                    } else {
                        report.failures.add(new Failure(reward, Why.NESTED_CHOICE));
                    }
                } else {
                    give(backend, table.entries.get(choice).reward(), -1, random, inside, report);
                }
            }
        }
    }

    private static void roll(Backend backend, RewardTable table, Random random, List<String> path, Report report) {
        int rolls = Math.max(1, table.lootSize);
        for (int i = 0; i < rolls; i++) {
            WeightedReward w = pick(table.entries, table.emptyWeight, random);
            if (w != null) {
                give(backend, w.reward(), -1, random, path, report);
            }
        }
    }

    /**
     * Whether giving this reward again after an interruption could do harm because it has effects beyond its recipient's
     * inventory: a command or a custom reward, or a table with one among its entries.
     */
    public static boolean hasSideEffects(Reward reward, java.util.function.Function<Reward, RewardTable> tables) {
        return hasSideEffects(reward, tables, new HashSet<>(), 0);
    }

    private static boolean hasSideEffects(Reward reward, java.util.function.Function<Reward, RewardTable> tables, Set<String> seen,
                                          int depth) {
        if (reward.type().equals("command") || reward.type().equals("custom")) {
            return true;
        }
        if (!isTable(reward.type()) || depth > MAX_DEPTH) {
            return false;
        }
        RewardTable t = tables.apply(reward);
        if (t == null || !seen.add(t.id)) {
            return false;
        }
        for (WeightedReward w : t.entries) {
            if (hasSideEffects(w.reward(), tables, seen, depth + 1)) {
                return true;
            }
        }
        return false;
    }

    // ---- a leaf, as it is kept in the queue

    /** A reward written down as it is, so that it can be given later exactly as it was rolled. */
    public static DataNode.Compound freeze(Reward leaf) {
        return DataNode.Compound.empty().with("id", leaf.id()).with("type", leaf.type()).with("params", leaf.params());
    }

    /** The reward a frozen leaf describes, or null when it does not describe one. */
    public static Reward thaw(DataNode.Compound frozen) {
        String type = frozen.getString("type", "");
        if (type.isEmpty()) {
            return null;
        }
        String id = frozen.getString("id", "");
        return new Reward(id.isBlank() ? "leaf" : id, type, frozen.getCompound("params"));
    }

    /** One entry chosen by weight, or null for an empty roll. */
    public static WeightedReward pick(List<WeightedReward> entries, float emptyWeight, Random random) {
        double total = Math.max(0, emptyWeight);
        for (WeightedReward w : entries) {
            total += Math.max(0, w.weight());
        }
        if (total <= 0) {
            return null;
        }
        double roll = random.nextDouble() * total;
        for (WeightedReward w : entries) {
            double weight = Math.max(0, w.weight());
            if (roll < weight) {
                return w;
            }
            roll -= weight;
        }
        return null;
    }
}

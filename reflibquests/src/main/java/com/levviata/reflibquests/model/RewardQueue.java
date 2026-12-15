/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

import com.levviata.reflib.api.data.DataNode;

/**
 * Rewards a player has earned but not received yet, kept in their {@link PlayerTags}. Each remembers the team it was
 * earned in and is only handed out while the player is in that team.
 *
 * <p>The queue is also the delivery journal. An entry is {@code QUEUED}; before it is given it is written to disk as
 * {@code DELIVERING}, and removed when the grant is done. So a crash at any point leaves it on disk, and the next start
 * knows which entries were interrupted ({@link #recover}). Giving a reward is not something a file can make atomic: an
 * interrupted entry may or may not have been given, so a reward that is safe to give again is queued again, and one that
 * is not (a command, a custom reward) is kept as {@code IN_DOUBT} for an operator rather than run a second time or dropped.
 *
 * <p>An entry that cannot be read is never dropped when the list is written again: it stays as it was, and is reported.
 * Server thread only.
 */
public final class RewardQueue {

    static final String KEY = "reward_queue";

    /** Entries one player's list may hold when nothing says otherwise. */
    public static final int DEFAULT_MAX_PER_PLAYER = 4096;

    public enum State { QUEUED, DELIVERING, IN_DOUBT }

    /**
     * @param team     the team the reward was earned in
     * @param reward   the quest reward's id; for a {@code leaf} the id of the reward whose table it came from
     * @param choice   the option picked for a choice reward
     * @param id       what tells two entries apart; empty for an entry that has not been stored yet
     * @param leaf     for the part of a table reward that failed: its type and params, frozen as they were rolled, so that a
     *                 later try neither rolls again nor repeats the parts that were given; null for a whole reward
     */
    public record Held(UUID team, String reward, int choice, String id, State state, int attempts, DataNode.Compound leaf) {

        public Held(UUID team, String reward, int choice) {
            this(team, reward, choice, "", State.QUEUED, 0, null);
        }

        public static Held leaf(UUID team, String parentReward, DataNode.Compound frozen) {
            return new Held(team, parentReward, -1, "", State.QUEUED, 0, frozen);
        }

        /** What an entry is, not where it is in its delivery: the id, state and attempts are left out. */
        @Override
        public boolean equals(Object o) {
            return o instanceof Held h && team.equals(h.team) && reward.equals(h.reward) && choice == h.choice
                    && java.util.Objects.equals(leaf, h.leaf);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(team, reward, choice, leaf);
        }
    }

    private record Loaded(List<Held> good, List<DataNode> kept) {}

    private final PlayerTags tags;
    private final int maxPerPlayer;
    private final Consumer<String> errors;
    private final Set<UUID> reported = new HashSet<>();

    public RewardQueue(PlayerTags tags) {
        this(tags, DEFAULT_MAX_PER_PLAYER, m -> {});
    }

    public RewardQueue(PlayerTags tags, int maxPerPlayer, Consumer<String> errors) {
        this.tags = tags;
        this.maxPerPlayer = maxPerPlayer;
        this.errors = errors;
    }

    // ---- reading

    private Loaded load(UUID player) {
        List<DataNode> raw = tags.all(player).getList(KEY);
        List<Held> good = new ArrayList<>();
        List<DataNode> kept = new ArrayList<>();
        Map<String, Integer> sameContent = new HashMap<>();
        Set<String> ids = new HashSet<>();
        int bad = 0;
        int limit = (int) Math.min(Integer.MAX_VALUE, 4L * maxPerPlayer);
        for (int i = 0; i < raw.size(); i++) {
            DataNode n = raw.get(i);
            Held h = i < limit ? parse(n) : null;
            if (h == null) {
                kept.add(n);
                bad++;
                continue;
            }
            if (h.id().isEmpty() || !ids.add(h.id())) {
                // An entry from before ids, or a repeated id: the id comes from what the entry says, so it is the same
                // every time the list is read, whether or not it was written back.
                String base = "L" + Integer.toHexString(h.hashCode());
                int k = sameContent.merge(base, 1, Integer::sum) - 1;
                String id = base + "-" + k;
                while (!ids.add(id)) {
                    id = base + "-" + (++k);
                }
                h = new Held(h.team(), h.reward(), h.choice(), id, h.state(), h.attempts(), h.leaf());
            }
            good.add(h);
        }
        if (bad > 0 && reported.add(player)) {
            errors.accept("Player " + player + " has " + bad + " held reward entr" + (bad == 1 ? "y" : "ies")
                    + " that cannot be read; they are kept in the file untouched");
        }
        return new Loaded(good, kept);
    }

    private static Held parse(DataNode n) {
        if (!(n instanceof DataNode.Compound c)) {
            return null;
        }
        try {
            UUID team = UUID.fromString(c.getString("team", ""));
            String reward = c.getString("reward", "");
            if (reward.isEmpty()) {
                return null;
            }
            State state;
            try {
                state = State.valueOf(c.getString("state", "QUEUED"));
            } catch (IllegalArgumentException ex) {
                return null;
            }
            DataNode.Compound leaf = c.get("leaf") instanceof DataNode.Compound l ? l : null;
            if (c.has("leaf") && leaf == null) {
                return null;
            }
            return new Held(team, reward, c.getInt("choice", -1), c.getString("id", ""), state,
                    Math.max(0, c.getInt("attempts", 0)), leaf);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /** Everything waiting for the player, in whatever state. */
    public List<Held> of(UUID player) {
        return load(player).good();
    }

    public List<Held> of(UUID player, UUID team) {
        List<Held> out = of(player);
        out.removeIf(h -> !h.team().equals(team));
        return out;
    }

    /** What can be given now in this team: entries that are not mid-delivery or waiting on an operator. */
    public List<Held> queued(UUID player, UUID team) {
        List<Held> out = of(player, team);
        out.removeIf(h -> h.state() != State.QUEUED);
        return out;
    }

    public int size(UUID player) {
        Loaded l = load(player);
        return l.good().size() + l.kept().size();
    }

    // ---- changing

    /** @return false when the player's list is full or the entry did not reach the disk; nothing was queued then */
    public boolean add(UUID player, Held held) {
        Loaded l = load(player);
        if (l.good().size() + l.kept().size() >= maxPerPlayer) {
            return false;
        }
        List<Held> all = l.good();
        all.add(fresh(held, all));
        return store(player, all, l.kept());
    }

    private static Held fresh(Held h, List<Held> existing) {
        Set<String> used = new HashSet<>();
        for (Held e : existing) {
            used.add(e.id());
        }
        String id = UUID.randomUUID().toString();
        while (!used.add(id)) {
            id = UUID.randomUUID().toString();
        }
        return new Held(h.team(), h.reward(), h.choice(), id, State.QUEUED, 0, h.leaf());
    }

    private int indexOf(List<Held> all, Held held) {
        if (!held.id().isEmpty()) {
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i).id().equals(held.id())) {
                    return i;
                }
            }
        }
        return all.indexOf(held);
    }

    /**
     * First step of a delivery: writes the entry to disk as being delivered. Only when that has reached the disk may the
     * reward be given, which is what makes an interrupted delivery findable afterwards.
     *
     * @return the entry as stored, or null when it is gone, is not waiting any more, or the write failed
     */
    public Held begin(UUID player, Held held) {
        Loaded l = load(player);
        List<Held> all = l.good();
        int i = indexOf(all, held);
        if (i < 0 || all.get(i).state() != State.QUEUED) {
            return null;
        }
        Held now = all.get(i);
        Held doing = new Held(now.team(), now.reward(), now.choice(), now.id(), State.DELIVERING, now.attempts() + 1, now.leaf());
        all.set(i, doing);
        return store(player, all, l.kept()) ? doing : null;
    }

    /** The reward was given (or is not owed any more): takes the entry out. */
    public boolean finish(UUID player, Held held) {
        return replace(player, held, List.of());
    }

    /** The reward was not given: the entry goes back to waiting, to be tried again. */
    public boolean release(UUID player, Held held) {
        Loaded l = load(player);
        List<Held> all = l.good();
        int i = indexOf(all, held);
        if (i < 0) {
            return true;
        }
        Held now = all.get(i);
        all.set(i, new Held(now.team(), now.reward(), now.choice(), now.id(), State.QUEUED, now.attempts(), now.leaf()));
        return store(player, all, l.kept());
    }

    /**
     * Takes an entry out and puts others in its place in one write: for a table reward of which some parts were given and
     * some not, the parts that were not given. The ones that were given are not in the list, so they cannot be given twice.
     */
    public boolean replace(UUID player, Held held, List<Held> with) {
        Loaded l = load(player);
        List<Held> all = l.good();
        int i = indexOf(all, held);
        if (i >= 0) {
            all.remove(i);
        }
        for (Held h : with) {
            all.add(fresh(h, all));
        }
        return store(player, all, l.kept());
    }

    /**
     * After a restart: entries found {@code DELIVERING} were interrupted. For each, {@code safeToRepeat} says whether
     * giving it again is acceptable (it goes back to {@code QUEUED}) or not (it becomes {@code IN_DOUBT} and is kept, not
     * given and not dropped).
     *
     * @return what was found, for the log
     */
    public List<Held> recover(UUID player, Predicate<Held> safeToRepeat) {
        Loaded l = load(player);
        List<Held> all = l.good();
        List<Held> found = new ArrayList<>();
        boolean changed = false;
        for (int i = 0; i < all.size(); i++) {
            Held h = all.get(i);
            if (h.state() == State.DELIVERING) {
                found.add(h);
                State next = safeToRepeat.test(h) ? State.QUEUED : State.IN_DOUBT;
                all.set(i, new Held(h.team(), h.reward(), h.choice(), h.id(), next, h.attempts(), h.leaf()));
                changed = true;
            }
        }
        if (changed) {
            store(player, all, l.kept());
        }
        return found;
    }

    /** An operator's decision about entries left in doubt: give them again ({@code true}) or let them go ({@code false}). */
    public int resolveInDoubt(UUID player, boolean giveAgain) {
        Loaded l = load(player);
        List<Held> all = l.good();
        int n = 0;
        for (int i = all.size() - 1; i >= 0; i--) {
            Held h = all.get(i);
            if (h.state() == State.IN_DOUBT) {
                n++;
                if (giveAgain) {
                    all.set(i, new Held(h.team(), h.reward(), h.choice(), h.id(), State.QUEUED, h.attempts(), h.leaf()));
                } else {
                    all.remove(i);
                }
            }
        }
        if (n > 0) {
            store(player, all, l.kept());
        }
        return n;
    }

    /** Removes one copy of the entry; a repeated quest can hold the same reward more than once. */
    public boolean remove(UUID player, Held held) {
        Loaded l = load(player);
        List<Held> all = l.good();
        int i = indexOf(all, held);
        if (i < 0) {
            return false;
        }
        all.remove(i);
        store(player, all, l.kept());
        return true;
    }

    /** Forgets what any player is owed of these rewards in this team, for when its progress is reset. */
    public void cancel(UUID team, Set<String> rewards) {
        if (rewards.isEmpty()) {
            return;
        }
        for (UUID player : tags.players()) {
            boolean wasLoaded = tags.isLoaded(player);
            Loaded l = load(player);
            if (l.good().removeIf(h -> h.team().equals(team) && rewards.contains(h.reward()))) {
                store(player, l.good(), l.kept());
            }
            if (!wasLoaded) {
                // Looking at every player's file must not leave every player's file in memory.
                tags.unload(player);
            }
        }
    }

    /** Players that have anything queued, for a look at the whole save. */
    public List<UUID> playersWithEntries() {
        List<UUID> out = new ArrayList<>();
        for (UUID player : tags.players()) {
            boolean wasLoaded = tags.isLoaded(player);
            if (!tags.all(player).getList(KEY).isEmpty()) {
                out.add(player);
            }
            if (!wasLoaded) {
                tags.unload(player);
            }
        }
        return out;
    }

    private boolean store(UUID player, List<Held> all, List<DataNode> kept) {
        if (all.isEmpty() && kept.isEmpty()) {
            return tags.remove(player, KEY);
        }
        List<DataNode> list = new ArrayList<>();
        for (Held h : all) {
            DataNode.Compound c = DataNode.Compound.empty().with("team", h.team().toString()).with("reward", h.reward())
                    .with("choice", h.choice()).with("id", h.id()).with("state", h.state().name()).with("attempts", h.attempts());
            if (h.leaf() != null) {
                c = c.with("leaf", h.leaf());
            }
            list.add(c);
        }
        // What could not be read goes back exactly as it was.
        list.addAll(kept);
        return tags.set(player, KEY, new DataNode.Lst(list));
    }
}

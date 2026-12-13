/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.levviata.reflib.api.data.DataNode;

/**
 * The emergency item timers of every player, in game ticks of the server world.
 *
 * <p>Every entry runs on its own, in parallel with the others: claiming an entry starts that entry's timer and nothing
 * else. An entry's timer is the {@code timer} (in seconds) set on it, or the book's general cooldown
 * ({@code emergency_items_cooldown}) when it has none; the general cooldown is only that default length and does not
 * run by itself. A timer of 0 means the entry has no cooldown.
 */
public final class EmergencyStore {

    public static final String ITEMS_KEY = "emergency_items";
    public static final String COOLDOWN_KEY = "emergency_items_cooldown";
    public static final String TIMER_KEY = "timer";
    public static final int DEFAULT_COOLDOWN = 300;
    public static final int MAX_ENTRIES = 256;
    /** The longest timer, in seconds: 10 million, as the general cooldown. */
    public static final long MAX_SECONDS = 10_000_000L;

    /** When an entry was claimed, and which item it was then, so a timer is dropped if the entry at its place changes. */
    private record Claim(long at, String item) {}

    private static final class State {
        final Map<Integer, Claim> claimed = new LinkedHashMap<>();
    }

    /** What makes an entry the same entry: its item, not its count or timer. */
    private static String itemOf(DataNode.Compound entry) {
        return com.levviata.reflib.api.data.Snbt.printCompact(entry.without(TIMER_KEY).without("count"));
    }

    private final Map<UUID, State> players = new LinkedHashMap<>();
    private boolean dirty;

    /** The general cooldown of the book, in ticks. */
    public static long generalTicks(DataNode.Compound settings) {
        return Math.max(0, Math.min(MAX_SECONDS, settings.getLong(COOLDOWN_KEY, DEFAULT_COOLDOWN))) * 20L;
    }

    /** The entries of the book's emergency list, in order. Entries that are not compounds are left out. */
    public static List<DataNode.Compound> entries(DataNode.Compound settings) {
        List<DataNode.Compound> out = new ArrayList<>();
        for (DataNode n : settings.getList(ITEMS_KEY)) {
            if (n instanceof DataNode.Compound c) {
                out.add(c);
            }
        }
        return out;
    }

    /** Whether the entry's timer is its own (set on the entry) and not the general cooldown. */
    public static boolean hasOwnTimer(DataNode.Compound entry) {
        return entry.has(TIMER_KEY);
    }

    /** The entry's timer in seconds, or the general cooldown's when it has none of its own. */
    public static long timerSeconds(DataNode.Compound entry, DataNode.Compound settings) {
        if (hasOwnTimer(entry)) {
            return Math.max(0, Math.min(MAX_SECONDS, entry.getLong(TIMER_KEY, 0)));
        }
        return generalTicks(settings) / 20L;
    }

    /** Ore entries stand for several items, so they cannot be given. */
    public static boolean claimable(DataNode.Compound entry) {
        return !entry.has("ore");
    }

    private static long entryTicks(DataNode.Compound entry, DataNode.Compound settings) {
        return timerSeconds(entry, settings) * 20L;
    }

    /** Drops the claims whose timer has run out or whose entry is no longer the same item. */
    private void refresh(State s, DataNode.Compound settings, List<DataNode.Compound> list, long now) {
        for (var it = s.claimed.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (e.getKey() < 0 || e.getKey() >= list.size() || now < e.getValue().at()
                    || !e.getValue().item().equals(itemOf(list.get(e.getKey())))
                    || now >= e.getValue().at() + entryTicks(list.get(e.getKey()), settings)) {
                it.remove();
                dirty = true;
            }
        }
    }

    /** Ticks until each entry can be claimed again, 0 for an entry that is ready. */
    public long[] remaining(UUID player, DataNode.Compound settings, long now) {
        List<DataNode.Compound> list = entries(settings);
        long[] out = new long[list.size()];
        State s = players.get(player);
        if (s == null) {
            return out;
        }
        refresh(s, settings, list, now);
        for (int i = 0; i < out.length; i++) {
            Claim at = s.claimed.get(i);
            if (at != null) {
                out[i] = Math.max(0, at.at() + entryTicks(list.get(i), settings) - now);
            }
        }
        return out;
    }

    /** Whether the entry can be claimed now. */
    public boolean ready(UUID player, DataNode.Compound settings, int index, long now) {
        long[] r = remaining(player, settings, now);
        return index >= 0 && index < r.length && r[index] == 0 && claimable(entries(settings).get(index));
    }

    /** Records a claim of the entry, which starts that entry's timer and no other. */
    public void claimed(UUID player, DataNode.Compound settings, int index, long now) {
        List<DataNode.Compound> list = entries(settings);
        if (index < 0 || index >= list.size()) {
            return;
        }
        State s = players.computeIfAbsent(player, p -> new State());
        refresh(s, settings, list, now);
        if (entryTicks(list.get(index), settings) > 0) {
            s.claimed.put(index, new Claim(now, itemOf(list.get(index))));
        }
        dirty = true;
    }

    /** Forgets every timer. */
    public void clear() {
        if (!players.isEmpty()) {
            players.clear();
            dirty = true;
        }
    }

    public boolean isDirty() {
        return dirty;
    }

    public void clearDirty() {
        dirty = false;
    }

    public DataNode.Compound toData() {
        DataNode.Compound byPlayer = DataNode.Compound.empty();
        for (Map.Entry<UUID, State> e : players.entrySet()) {
            State s = e.getValue();
            if (s.claimed.isEmpty()) {
                continue;
            }
            DataNode.Compound claimed = DataNode.Compound.empty();
            for (Map.Entry<Integer, Claim> c : s.claimed.entrySet()) {
                claimed = claimed.with(String.valueOf(c.getKey()),
                        DataNode.Compound.empty().with("at", c.getValue().at()).with("item", c.getValue().item()));
            }
            byPlayer = byPlayer.with(e.getKey().toString(),
                    DataNode.Compound.empty().with("claimed", claimed));
        }
        return DataNode.Compound.empty().with("dataVersion", 1).with("players", byPlayer);
    }

    public static EmergencyStore fromData(DataNode.Compound c) {
        if (c.getInt("dataVersion", 1) > 1) {
            throw new IllegalArgumentException("emergency data version " + c.getInt("dataVersion", 1) + " is newer than supported 1");
        }
        EmergencyStore store = new EmergencyStore();
        for (Map.Entry<String, DataNode> e : c.getCompound("players").entries().entrySet()) {
            try {
                UUID player = UUID.fromString(e.getKey());
                if (!(e.getValue() instanceof DataNode.Compound pc)) {
                    continue;
                }
                State s = new State();
                for (Map.Entry<String, DataNode> k : pc.getCompound("claimed").entries().entrySet()) {
                    if (k.getValue() instanceof DataNode.Compound cc) {
                        s.claimed.put(Integer.parseInt(k.getKey()), new Claim(cc.getLong("at", 0), cc.getString("item", "")));
                    }
                }
                store.players.put(player, s);
            } catch (IllegalArgumentException ex) {
                // A player or entry that does not read is skipped; the rest stays.
            }
        }
        return store;
    }

    /**
     * The time as the entry's tooltip shows it: days only when there are some, hours when there are days or hours,
     * minutes and seconds always, each field with two digits.
     */
    public static String format(long ticks) {
        long total = (Math.max(0, ticks) + 19) / 20;
        long days = total / 86400;
        long hours = total / 3600 % 24;
        long minutes = total / 60 % 60;
        long seconds = total % 60;
        if (days > 0) {
            return String.format(java.util.Locale.ROOT, "%02d:%02d:%02d:%02d", days, hours, minutes, seconds);
        }
        if (hours > 0) {
            return String.format(java.util.Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(java.util.Locale.ROOT, "%02d:%02d", minutes, seconds);
    }
}

/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.levviata.reflib.api.data.DataNode;

public final class ProgressCodec {

    public static final int VERSION = 1;

    private ProgressCodec() {}

    public static DataNode.Compound write(TeamProgress p) {
        return DataNode.Compound.empty()
                .with("dataVersion", VERSION)
                .with("team", p.teamId().toString())
                .with("locked", p.isLocked())
                .with("rewardsBlocked", p.areRewardsBlocked())
                .with("tasks", longs(p.taskProgress))
                .with("started", longs(p.started))
                .with("completed", longs(p.completed))
                .with("repeatReadyAt", longs(p.repeatReadyAt))
                .with("claimed", longs(p.claimed))
                .with("entries", longs(p.entryProgress))
                .with("count", ints(p.completionCount));
    }

    /** Most entries any one table of a progress file may hold; a file with more is damaged or hostile. */
    public static final int MAX_ENTRIES = 500_000;
    private static final int MAX_KEY_LENGTH = 512;

    /** What was read, and what in the file could not be used. The progress holds everything that could. */
    public record Result(TeamProgress progress, List<String> problems) {}

    public static TeamProgress read(UUID teamId, DataNode.Compound c) {
        return readChecked(teamId, c).progress();
    }

    /**
     * Reads a progress file, skipping what is not a usable entry (a value that is not a number, a negative amount, a key
     * that is absurdly long) and listing each such entry, so the caller can say what was wrong and keep the file.
     *
     * @throws IllegalArgumentException when the file is of a newer version or holds more entries than any real one can
     */
    public static Result readChecked(UUID teamId, DataNode.Compound c) {
        int version = c.getInt("dataVersion", 1);
        if (version > VERSION) {
            throw new IllegalArgumentException("progress data version " + version + " is newer than supported " + VERSION);
        }
        List<String> problems = new ArrayList<>();
        String named = c.getString("team", teamId.toString());
        if (!named.equals(teamId.toString())) {
            problems.add("the file says it is for team " + named);
        }
        TeamProgress p = new TeamProgress(teamId);
        p.setLocked(c.getBool("locked", false));
        p.setRewardsBlocked(c.getBool("rewardsBlocked", false));
        readLongs("tasks", c.getCompound("tasks"), p.taskProgress, problems);
        readLongs("started", c.getCompound("started"), p.started, problems);
        readLongs("completed", c.getCompound("completed"), p.completed, problems);
        readLongs("repeatReadyAt", c.getCompound("repeatReadyAt"), p.repeatReadyAt, problems);
        readLongs("claimed", c.getCompound("claimed"), p.claimed, problems);
        readLongs("entries", c.getCompound("entries"), p.entryProgress, problems);
        DataNode.Compound counts = c.getCompound("count");
        checkSize("count", counts);
        for (Map.Entry<String, DataNode> e : counts.entries().entrySet()) {
            long value;
            if (e.getValue() instanceof DataNode.Int i) {
                value = i.value();
            } else if (e.getValue() instanceof DataNode.Lng l) {
                value = l.value();
            } else {
                problems.add("count." + shown(e.getKey()) + " is not a number");
                continue;
            }
            if (value < 0 || e.getKey().length() > MAX_KEY_LENGTH) {
                problems.add("count." + shown(e.getKey()) + " is not usable");
                continue;
            }
            p.completionCount.put(e.getKey(), (int) Math.min(value, Integer.MAX_VALUE));
        }
        return new Result(p, problems);
    }

    private static DataNode.Compound longs(Map<String, Long> map) {
        DataNode.Compound c = DataNode.Compound.empty();
        for (Map.Entry<String, Long> e : map.entrySet()) {
            c = c.with(e.getKey(), e.getValue());
        }
        return c;
    }

    private static DataNode.Compound ints(Map<String, Integer> map) {
        DataNode.Compound c = DataNode.Compound.empty();
        for (Map.Entry<String, Integer> e : map.entrySet()) {
            c = c.with(e.getKey(), e.getValue());
        }
        return c;
    }

    private static void checkSize(String table, DataNode.Compound c) {
        if (c.entries().size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("'" + table + "' holds " + c.entries().size() + " entries, more than " + MAX_ENTRIES);
        }
    }

    private static String shown(String key) {
        return key.length() > 40 ? key.substring(0, 40) + "..." : key;
    }

    private static void readLongs(String table, DataNode.Compound c, Map<String, Long> into, List<String> problems) {
        checkSize(table, c);
        for (Map.Entry<String, DataNode> e : c.entries().entrySet()) {
            DataNode v = e.getValue();
            long value;
            if (v instanceof DataNode.Lng l) {
                value = l.value();
            } else if (v instanceof DataNode.Int i) {
                value = i.value();
            } else {
                problems.add(table + "." + shown(e.getKey()) + " is not a number");
                continue;
            }
            if (value < 0 || e.getKey().length() > MAX_KEY_LENGTH) {
                problems.add(table + "." + shown(e.getKey()) + " is not usable");
                continue;
            }
            into.put(e.getKey(), value);
        }
    }
}

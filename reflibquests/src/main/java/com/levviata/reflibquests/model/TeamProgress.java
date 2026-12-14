/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public final class TeamProgress {

    private final UUID teamId;
    final Map<String, Long> taskProgress = new LinkedHashMap<>();
    final Map<String, Long> started = new LinkedHashMap<>();
    final Map<String, Long> completed = new LinkedHashMap<>();
    final Map<String, Integer> completionCount = new LinkedHashMap<>();
    final Map<String, Long> repeatReadyAt = new LinkedHashMap<>();

    final Map<String, Long> claimed = new LinkedHashMap<>();
    /** Items handed in per Item List entry, as {@code taskId#index}, and the list they belong to, as {@code taskId#sig}. */
    final Map<String, Long> entryProgress = new LinkedHashMap<>();
    private boolean locked;
    private boolean rewardsBlocked;

    public TeamProgress(UUID teamId) {
        this.teamId = teamId;
    }

    public UUID teamId() {
        return teamId;
    }

    public long taskProgress(String taskId) {
        return taskProgress.getOrDefault(taskId, 0L);
    }

    /** What one Item List entry has so far. It is 0 once the list has changed since. */
    public long entryProgress(String taskId, int index, long signature) {
        Long sig = entryProgress.get(taskId + "#sig");
        return sig != null && sig == signature ? entryProgress.getOrDefault(taskId + "#" + index, 0L) : 0L;
    }

    /** Remembers an entry's progress. Progress remembered for another list is dropped first. */
    public boolean setEntryProgress(String taskId, int index, long value, long signature) {
        Long sig = entryProgress.get(taskId + "#sig");
        boolean changed = false;
        if (sig == null || sig != signature) {
            changed = clearEntries(taskId) || sig == null;
            entryProgress.put(taskId + "#sig", signature);
        }
        Long old = entryProgress.put(taskId + "#" + index, value);
        boolean differs = old == null ? value != 0 : old.longValue() != value;
        return changed || differs;
    }

    public boolean clearEntries(String taskId) {
        return entryProgress.keySet().removeIf(k -> k.startsWith(taskId + "#"));
    }

    public boolean isStarted(String questId) {
        return started.containsKey(questId);
    }

    /** The ids of the completed quests, read only. */
    public java.util.Set<String> completedQuests() {
        return java.util.Collections.unmodifiableSet(completed.keySet());
    }

    public boolean isCompleted(String questId) {
        return completed.containsKey(questId);
    }

    public Long startedAt(String questId) {
        return started.get(questId);
    }

    public Long completedAt(String questId) {
        return completed.get(questId);
    }

    public int completionCount(String questId) {
        return completionCount.getOrDefault(questId, 0);
    }

    public boolean isClaimed(String rewardId, UUID player) {
        return claimed.containsKey(claimKey(rewardId, player)) || claimed.containsKey(claimKey(rewardId, teamId));
    }

    public boolean isLocked() {
        return locked;
    }

    public void setLocked(boolean locked) {
        this.locked = locked;
    }

    public boolean areRewardsBlocked() {
        return rewardsBlocked;
    }

    public void setRewardsBlocked(boolean rewardsBlocked) {
        this.rewardsBlocked = rewardsBlocked;
    }

    static String claimKey(String rewardId, UUID player) {
        return rewardId + "@" + player;
    }
}

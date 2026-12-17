/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.levviata.reflibquests.model.Definitions.Chapter;
import com.levviata.reflibquests.model.Definitions.ProgressionMode;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.Task;

public final class ProgressEngine {

    /** Who is in a team right now, offline members included. */
    @FunctionalInterface
    public interface Roster {
        java.util.Collection<UUID> membersOf(UUID teamId);
    }

    private final QuestBook book;
    private Roster roster = team -> List.of();

    public ProgressEngine(QuestBook book) {
        this.book = book;
    }

    /**
     * Keeps a reward that a repeat would otherwise destroy. Used when a quest repeats while a teammate still has a reward of
     * the finished run to claim: the reward goes to somewhere that survives the repeat (the member's held rewards).
     */
    public interface Carrier {
        /** @return whether the reward is now kept for {@code member}; false leaves everything as it was */
        boolean carry(UUID teamId, UUID member, Reward reward);
    }

    private Carrier carrier = (team, member, reward) -> false;

    /**
     * Tells the engine who is in a team. A repeatable quest's tasks belong to the whole team, but a repeat is per player:
     * each member's cooldown starts when that member has what they are owed, and runs on their own. When one runs out the
     * quest repeats, and what a teammate had not claimed by then is carried over to them (see {@link #withCarrier}) instead
     * of being lost or of holding the repeat back. Without a roster only the player who claims is known.
     */
    public ProgressEngine withRoster(Roster roster) {
        this.roster = roster == null ? team -> List.of() : roster;
        return this;
    }

    /** Sets where a reward goes when a repeat has to keep it for a teammate. Without one, such a repeat waits. */
    public ProgressEngine withCarrier(Carrier carrier) {
        this.carrier = carrier == null ? (team, member, reward) -> false : carrier;
        return this;
    }

    private java.util.Set<UUID> eligible(TeamProgress p, UUID alsoThis) {
        java.util.Set<UUID> out = new java.util.LinkedHashSet<>(roster.membersOf(p.teamId()));
        if (alsoThis != null) {
            out.add(alsoThis);
        }
        return out;
    }

    /** Whether this member has claimed every reward of the quest (a team reward claimed by anyone counts). */
    private static boolean claimedAll(TeamProgress p, Quest q, UUID member) {
        for (Reward r : q.rewards) {
            if (!p.isClaimed(r.id(), member)) {
                return false;
            }
        }
        return true;
    }

    /** The key of one player's cooldown for a repeatable quest in {@code repeatReadyAt}. A key without a player is the team's. */
    static String repeatKey(String questId, UUID player) {
        return questId + "@" + player;
    }

    private static String questOfRepeatKey(String key) {
        int at = key.indexOf('@');
        return at < 0 ? key : key.substring(0, at);
    }

    /** Forgets every cooldown of the quest: the team's and each player's. */
    private void clearRepeat(TeamProgress p, String questId) {
        p.repeatReadyAt.keySet().removeIf(k -> questOfRepeatKey(k).equals(questId));
    }

    /** A choice reward needs its owner to pick, so it cannot wait in a queue for them. */
    private static boolean needsChoice(Reward r) {
        return r.type().equals("choice");
    }

    /** Lowers a task's progress when a Task Screen hands something back. */
    public List<ProgressEvent> withdrawTaskProgress(TeamProgress p, String taskId, long amount) {
        List<ProgressEvent> events = new ArrayList<>();
        long old = p.taskProgress(taskId);
        long now = Math.max(0, old - amount);
        if (now != old) {
            p.taskProgress.put(taskId, now);
            events.add(new ProgressEvent.TaskProgressed(taskId, old, now));
        }
        return events;
    }

    public List<ProgressEvent> setTaskProgress(TeamProgress p, String taskId, long value, long now) {
        List<ProgressEvent> events = new ArrayList<>();
        Task task = book.task(taskId);
        Quest quest = book.questOfTask(taskId);
        if (task == null || quest == null) {
            return events;
        }
        if (p.isCompleted(quest.id)) {
            return events;
        }
        if (!QuestRules.canProgress(book, p, quest)) {
            return events;
        }
        Task next = QuestRules.requiredNextTask(book, p, quest);
        if (next != null && !next.id().equals(taskId)) {
            return events;
        }
        long old = p.taskProgress(taskId);
        long clamped = Math.max(old, Math.min(value, task.maxProgress()));
        if (clamped == old) {
            return events;
        }
        p.taskProgress.put(taskId, clamped);
        events.add(new ProgressEvent.TaskProgressed(taskId, old, clamped));
        if (!p.isStarted(quest.id)) {
            p.started.put(quest.id, now);
            events.add(new ProgressEvent.QuestStarted(quest.id));
        }
        settle(p, now, events);
        return events;
    }

    public List<ProgressEvent> addTaskProgress(TeamProgress p, String taskId, long delta, long now) {
        return setTaskProgress(p, taskId, p.taskProgress(taskId) + delta, now);
    }

    /**
     * Completes every quest that is already satisfied without any task progress, which is what a quest with no tasks
     * is: it completes as soon as its dependencies are met. Called periodically and after edits.
     */
    public List<ProgressEvent> settleAll(TeamProgress p, long now) {
        List<ProgressEvent> events = new ArrayList<>();
        settle(p, now, events);
        return events;
    }

    private void settle(TeamProgress p, long now, List<ProgressEvent> events) {
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Quest q : book.allQuests()) {
                if (p.isCompleted(q.id) || !QuestRules.allRequiredTasksDone(p, q)) {
                    continue;
                }
                if (!QuestRules.dependenciesMet(book, p, q)) {
                    continue;
                }
                complete(p, q, now, events);
                changed = true;
            }
        }
    }

    private void complete(TeamProgress p, Quest q, long now, List<ProgressEvent> events) {
        if (!p.isStarted(q.id)) {
            p.started.put(q.id, now);
            events.add(new ProgressEvent.QuestStarted(q.id));
        }
        Chapter c = book.chapterOf(q.id);
        boolean chapterWasDone = c != null && QuestRules.chapterCompleted(p, c);
        p.completed.put(q.id, now);
        p.completionCount.merge(q.id, 1, (a, b) -> a == Integer.MAX_VALUE ? a : a + b);
        if (QuestRules.repeatable(book, q) && q.rewards.isEmpty()) {
            p.repeatReadyAt.put(q.id, now + q.repeatCooldown * 1000L);
        }
        events.add(new ProgressEvent.QuestCompleted(q.id));
        // Only the quest that finishes the chapter reports it, not an optional one done afterwards.
        if (c != null && !chapterWasDone && QuestRules.chapterCompleted(p, c)) {
            events.add(new ProgressEvent.ChapterCompleted(c.id));
        }
    }

    public List<ProgressEvent> forceComplete(TeamProgress p, String questId, long now) {
        return forceComplete(p, questId, now, false);
    }

    public List<ProgressEvent> forceComplete(TeamProgress p, String questId, long now, boolean withDependencies) {
        List<ProgressEvent> events = new ArrayList<>();
        Quest q = book.quest(questId);
        if (q == null) {
            return events;
        }
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        collect(q, withDependencies, seen);
        for (String id : seen) {
            Quest target = book.quest(id);
            if (target == null || p.isCompleted(id)) {
                continue;
            }
            for (Task t : target.tasks) {
                long old = p.taskProgress(t.id());
                if (old < t.maxProgress()) {
                    p.taskProgress.put(t.id(), t.maxProgress());
                    events.add(new ProgressEvent.TaskProgressed(t.id(), old, t.maxProgress()));
                }
            }
            if (!p.isStarted(id)) {
                p.started.put(id, now);
                events.add(new ProgressEvent.QuestStarted(id));
            }
        }
        // Completed whatever its dependencies say: asked for by an editor or a command.
        for (String id : seen) {
            Quest target = book.quest(id);
            if (target != null && !p.isCompleted(id)) {
                complete(p, target, now, events);
            }
        }
        settle(p, now, events);
        return events;
    }

    public List<ProgressEvent> completeTask(TeamProgress p, String taskId, long now) {
        List<ProgressEvent> events = new ArrayList<>();
        Task t = book.task(taskId);
        Quest q = book.questOfTask(taskId);
        if (t == null || q == null || p.isCompleted(q.id)) {
            return events;
        }
        long old = p.taskProgress(taskId);
        if (old < t.maxProgress()) {
            p.taskProgress.put(taskId, t.maxProgress());
            events.add(new ProgressEvent.TaskProgressed(taskId, old, t.maxProgress()));
        }
        if (!p.isStarted(q.id)) {
            p.started.put(q.id, now);
            events.add(new ProgressEvent.QuestStarted(q.id));
        }
        settle(p, now, events);
        return events;
    }

    public List<ProgressEvent> resetTask(TeamProgress p, String taskId) {
        List<ProgressEvent> events = new ArrayList<>();
        Task t = book.task(taskId);
        Quest q = book.questOfTask(taskId);
        if (t == null || q == null) {
            return events;
        }
        long old = p.taskProgress(taskId);
        p.clearEntries(taskId);
        if (p.taskProgress.remove(taskId) != null) {
            events.add(new ProgressEvent.TaskProgressed(taskId, old, 0));
        }
        if (p.completed.remove(q.id) != null) {
            clearRepeat(p, q.id);
            events.add(new ProgressEvent.QuestReset(q.id));
        }
        return events;
    }

    private void collect(Quest q, boolean withDependencies, java.util.Set<String> out) {
        if (!out.add(q.id) || !withDependencies) {
            return;
        }
        for (String d : q.dependencies) {
            Quest dep = book.quest(d);
            if (dep != null) {
                collect(dep, true, out);
            }
        }
    }

    public List<ProgressEvent> resetQuest(TeamProgress p, String questId) {
        List<ProgressEvent> events = new ArrayList<>();
        Quest q = book.quest(questId);
        if (q == null) {
            return events;
        }
        boolean had = p.started.remove(questId) != null | p.completed.remove(questId) != null;
        clearRepeat(p, questId);
        for (Task t : q.tasks) {
            had |= p.taskProgress.remove(t.id()) != null;
            p.clearEntries(t.id());
        }
        for (Reward r : q.rewards) {
            p.claimed.keySet().removeIf(k -> k.startsWith(r.id() + "@"));
        }
        if (had) {
            events.add(new ProgressEvent.QuestReset(questId));
        }
        return events;
    }

    /**
     * Starts the cooldown of every member who has what the finished run owes them and has none running. A claim starts the
     * claimer's own; this covers a team reward that a teammate claimed, which completes the others' sets without a claim of
     * theirs.
     */
    private void startCooldowns(TeamProgress p, long now) {
        for (String id : new ArrayList<>(p.completed.keySet())) {
            Quest q = book.quest(id);
            if (q == null || q.rewards.isEmpty() || !QuestRules.repeatable(book, q)) {
                continue;
            }
            for (UUID member : eligible(p, null)) {
                String key = repeatKey(id, member);
                if (!p.repeatReadyAt.containsKey(key) && claimedAll(p, q, member)) {
                    p.repeatReadyAt.put(key, now + q.repeatCooldown * 1000L);
                }
            }
        }
    }

    /**
     * Repeats the quests whose cooldown (the team's, or any one member's) has run out. A repeat is per player: it does not
     * wait for a teammate, and it does not destroy what a teammate has not claimed. That is carried over to them first (see
     * {@link Carrier}); only a reward that cannot be carried (one the player has to choose) or a carrier that refuses makes
     * the repeat wait, and what was carried before that stays carried, claimed once.
     */
    public List<ProgressEvent> tickRepeats(TeamProgress p, long now) {
        List<ProgressEvent> events = new ArrayList<>();
        startCooldowns(p, now);
        for (String key : new ArrayList<>(p.repeatReadyAt.keySet())) {
            Long due = p.repeatReadyAt.get(key);
            String id = questOfRepeatKey(key);
            if (due == null || due > now || !p.isCompleted(id)) {
                continue;
            }
            Quest q = book.quest(id);
            if (q == null) {
                p.repeatReadyAt.remove(key);
                continue;
            }
            if (!carryOutstanding(p, q, now)) {
                continue;
            }
            int count = p.completionCount(id);
            events.addAll(resetQuest(p, id));
            p.completionCount.put(id, count);
        }
        return events;
    }

    /**
     * Keeps, for each member, the rewards of the finished run they have not claimed. A team reward nobody claimed is kept
     * once, for the first member.
     *
     * @return whether everything owed is kept, so the repeat may go ahead
     */
    private boolean carryOutstanding(TeamProgress p, Quest q, long now) {
        List<UUID> members = new ArrayList<>(eligible(p, null));
        List<Object[]> owed = new ArrayList<>();
        for (Reward r : q.rewards) {
            if (isTeamReward(r)) {
                if (!members.isEmpty() && !p.claimed.containsKey(TeamProgress.claimKey(r.id(), p.teamId()))) {
                    owed.add(new Object[] {members.get(0), r});
                }
                continue;
            }
            for (UUID m : members) {
                if (!p.isClaimed(r.id(), m)) {
                    owed.add(new Object[] {m, r});
                }
            }
        }
        for (Object[] o : owed) {
            if (needsChoice((Reward) o[1])) {
                return false;
            }
        }
        for (Object[] o : owed) {
            UUID member = (UUID) o[0];
            Reward r = (Reward) o[1];
            if (!carrier.carry(p.teamId(), member, r)) {
                return false;
            }
            // Marked as claimed at once, so that a repeat that waits after this does not carry the same reward twice.
            p.claimed.put(TeamProgress.claimKey(r.id(), isTeamReward(r) ? p.teamId() : member), now);
        }
        return true;
    }

    public boolean canClaim(TeamProgress p, UUID player, Reward reward) {
        Quest q = questOf(reward);
        if (q == null || !p.isCompleted(q.id) || p.isClaimed(reward.id(), player)) {
            return false;
        }
        return !isBlocked(p, reward);
    }

    /** Whether the team's rewards are blocked and this reward does not ignore that. */
    public boolean isBlocked(TeamProgress p, Reward reward) {
        Quest q = questOf(reward);
        return p.areRewardsBlocked() && (q == null || !q.ignoreRewardBlocking) && !reward.params().getBool("ignore_reward_blocking", false);
    }

    /** Takes back one claim, so the reward can be claimed again. */
    public void unclaim(TeamProgress p, UUID player, Reward reward) {
        p.claimed.remove(TeamProgress.claimKey(reward.id(), isTeamReward(reward) ? p.teamId() : player));
        Quest q = questOf(reward);
        if (q != null) {
            p.repeatReadyAt.remove(q.id);
            p.repeatReadyAt.remove(repeatKey(q.id, player));
        }
    }

    /** What a change did; {@code unclaimed} are the rewards a reset made claimable again. */
    public record Changed(List<ProgressEvent> events, java.util.Set<String> unclaimed) {}

    /**
     * Completes or resets the whole book (empty id), a chapter, a quest, a task or a reward. Dependencies are followed
     * for chapters and quests. Completing a reward does nothing, as in FTB Quests 1.12.
     *
     * @return null when nothing has that id
     */
    public Changed change(TeamProgress p, ChangeProgress type, String id, long now) {
        List<ProgressEvent> events = new ArrayList<>();
        java.util.Set<String> unclaimed = new java.util.LinkedHashSet<>();
        List<Quest> roots = new ArrayList<>();
        if (id.isEmpty()) {
            roots.addAll(book.allQuests());
        } else if (book.quest(id) != null) {
            roots.add(book.quest(id));
        } else if (book.chapter(id) != null) {
            roots.addAll(book.chapter(id).quests);
        } else if (book.task(id) != null) {
            events.addAll(type.resets() ? resetTask(p, id) : completeTask(p, id, now));
            return new Changed(events, unclaimed);
        } else {
            for (Quest q : book.allQuests()) {
                for (Reward r : q.rewards) {
                    if (r.id().equals(id)) {
                        if (type.resets() && resetReward(p, id)) {
                            unclaimed.add(id);
                        }
                        return new Changed(events, unclaimed);
                    }
                }
            }
            return null;
        }
        java.util.Set<String> quests = new java.util.LinkedHashSet<>();
        for (Quest q : roots) {
            collect(q, type.withDependencies(), quests);
        }
        for (String quest : quests) {
            if (type.resets()) {
                events.addAll(resetQuest(p, quest));
                for (Reward r : book.quest(quest).rewards) {
                    unclaimed.add(r.id());
                }
            } else {
                events.addAll(forceComplete(p, quest, now));
            }
        }
        return new Changed(events, unclaimed);
    }

    public boolean isTeamReward(Reward reward) {
        if (reward.params().has("team_reward")) {
            return reward.params().getBool("team_reward", false);
        }
        var byType = book.settings.getCompound("default_reward_team_by_type");
        String key = "ftbquests:" + reward.type();
        if (byType.has(key)) {
            return byType.getBool(key, false);
        }
        return book.settings.getBool("default_reward_team", false);
    }

    public boolean claim(TeamProgress p, UUID player, Reward reward, long now) {
        if (!canClaim(p, player, reward)) {
            return false;
        }

        p.claimed.put(TeamProgress.claimKey(reward.id(), isTeamReward(reward) ? p.teamId() : player), now);
        Quest owner = questOf(reward);
        if (owner != null && QuestRules.repeatable(book, owner)) {
            // The claimer's own cooldown starts when they have everything they are owed; nobody else's matters to it.
            if (claimedAll(p, owner, player)) {
                p.repeatReadyAt.put(repeatKey(owner.id, player), now + owner.repeatCooldown * 1000L);
            }
        }
        return true;
    }

    public boolean resetReward(TeamProgress p, String rewardId) {
        boolean had = p.claimed.keySet().removeIf(k -> k.startsWith(rewardId + "@"));
        if (had) {
            for (Quest q : book.allQuests()) {
                for (Reward r : q.rewards) {
                    if (r.id().equals(rewardId)) {
                        clearRepeat(p, q.id);
                    }
                }
            }
        }
        return had;
    }

    public List<Reward> unclaimedRewards(TeamProgress p, UUID player, Quest q) {
        List<Reward> out = new ArrayList<>();
        for (Reward r : q.rewards) {
            if (canClaim(p, player, r)) {
                out.add(r);
            }
        }
        return out;
    }

    private Quest questOf(Reward reward) {
        for (Quest q : book.allQuests()) {
            if (q.rewards.contains(reward)) {
                return q;
            }
        }
        return null;
    }

    public boolean isLocked(TeamProgress p, Quest q) {
        return book.effectiveMode(q) != ProgressionMode.FLEXIBLE && !QuestRules.dependenciesMet(book, p, q);
    }
}

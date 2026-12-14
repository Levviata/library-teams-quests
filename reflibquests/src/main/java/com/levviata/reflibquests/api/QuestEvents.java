/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.api;

import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fml.common.eventhandler.Cancelable;
import net.minecraftforge.fml.common.eventhandler.Event;

import com.levviata.reflibquests.LootCrates;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.RewardTable;

public final class QuestEvents {

    private QuestEvents() {}

    public abstract static class Base extends Event {
        private final UUID teamId;

        protected Base(UUID teamId) {
            this.teamId = teamId;
        }

        public UUID getTeamId() {
            return teamId;
        }

        @Override
        public boolean isCancelable() {
            return false;
        }
    }

    public static class TaskProgress extends Base {
        private final String taskId;
        private final long oldValue;
        private final long newValue;

        public TaskProgress(UUID teamId, String taskId, long oldValue, long newValue) {
            super(teamId);
            this.taskId = taskId;
            this.oldValue = oldValue;
            this.newValue = newValue;
        }

        public String getTaskId() {
            return taskId;
        }

        public long getOldValue() {
            return oldValue;
        }

        public long getNewValue() {
            return newValue;
        }
    }

    public static class QuestStarted extends Base {
        private final String questId;

        public QuestStarted(UUID teamId, String questId) {
            super(teamId);
            this.questId = questId;
        }

        public String getQuestId() {
            return questId;
        }
    }

    public static class QuestCompleted extends Base {
        private final String questId;

        public QuestCompleted(UUID teamId, String questId) {
            super(teamId);
            this.questId = questId;
        }

        public String getQuestId() {
            return questId;
        }
    }

    public static class ChapterCompleted extends Base {
        private final String chapterId;

        public ChapterCompleted(UUID teamId, String chapterId) {
            super(teamId);
            this.chapterId = chapterId;
        }

        public String getChapterId() {
            return chapterId;
        }
    }

    /**
     * Posted on the server, on the main Forge event bus, every detection delay for each online player and each custom task
     * they can progress. A listener recognizes its own task by {@link #getTaskId()} and reports with {@link #setProgress}.
     */
    public static class CustomTaskCheck extends Base {
        private final EntityPlayerMP player;
        private final String taskId;
        private final long maxProgress;
        private long progress;

        public CustomTaskCheck(UUID teamId, EntityPlayerMP player, String taskId, long progress, long maxProgress) {
            super(teamId);
            this.player = player;
            this.taskId = taskId;
            this.progress = progress;
            this.maxProgress = maxProgress;
        }

        public EntityPlayerMP getPlayer() {
            return player;
        }

        public String getTaskId() {
            return taskId;
        }

        public long getProgress() {
            return progress;
        }

        public long getMaxProgress() {
            return maxProgress;
        }

        /** Sets the progress, kept between 0 and the task's Max Progress. */
        public void setProgress(long value) {
            progress = Math.max(0, Math.min(maxProgress, value));
        }
    }

    /** Posted on the server, on the main Forge event bus, when a player claims a custom reward. */
    public static class CustomReward extends Base {
        private final EntityPlayerMP player;
        private final String rewardId;

        public CustomReward(UUID teamId, EntityPlayerMP player, String rewardId) {
            super(teamId);
            this.player = player;
            this.rewardId = rewardId;
        }

        public EntityPlayerMP getPlayer() {
            return player;
        }

        public String getRewardId() {
            return rewardId;
        }
    }

    /**
     * Posted on the server, on the main Forge event bus, when a reward is about to be claimed and it is certain that it can be
     * claimed (it is ready, not claimed yet, and a choice reward already has its choice). It covers the claim button, claim all,
     * choice rewards, auto-claiming and the claim command, and it is posted once per claim. Rewards rolled out of a loot crate or
     * a reward table are not claims of their own and do not post it. Cancelling it refuses the claim and leaves the reward
     * unclaimed.
     */
    @Cancelable
    public static class RewardClaimPre extends Base {
        private final EntityPlayerMP player;
        private final Reward reward;

        public RewardClaimPre(UUID teamId, EntityPlayerMP player, Reward reward) {
            super(teamId);
            this.player = player;
            this.reward = reward;
        }

        public EntityPlayerMP getPlayer() {
            return player;
        }

        public Reward getReward() {
            return reward;
        }
    }

    /**
     * Posted on the server, on the main Forge event bus, when an item reward is about to give its item, for every item given,
     * including items rolled out of a loot crate or a reward table. The count already includes the random bonus. Listeners can
     * change what is given with {@link #setStack}, where an empty stack gives nothing. When the item type of the stack changes,
     * an {@code only_one} reward is checked again against the new stack. Cancelling it gives nothing and the claim fails, so the
     * reward stays unclaimed.
     */
    @Cancelable
    public static class RewardItemGrant extends Base {
        private final EntityPlayerMP player;
        private final Reward reward;
        private ItemStack stack;

        public RewardItemGrant(UUID teamId, EntityPlayerMP player, Reward reward, ItemStack stack) {
            super(teamId);
            this.player = player;
            this.reward = reward;
            this.stack = stack;
        }

        public EntityPlayerMP getPlayer() {
            return player;
        }

        public Reward getReward() {
            return reward;
        }

        /** The stack that is about to be given. */
        public ItemStack getStack() {
            return stack;
        }

        /** Replaces the stack that is given. A null or empty stack gives nothing. */
        public void setStack(ItemStack stack) {
            this.stack = stack == null ? ItemStack.EMPTY : stack;
        }
    }

    /**
     * Posted on the server, on the main Forge event bus, when a player right-clicks a loot crate, before it is used up and before
     * anything is rolled. Cancelling it keeps the crate closed and unspent.
     */
    @Cancelable
    public static class LootCrateOpen extends Base {
        private final EntityPlayerMP player;
        private final RewardTable table;

        public LootCrateOpen(UUID teamId, EntityPlayerMP player, RewardTable table) {
            super(teamId);
            this.player = player;
            this.table = table;
        }

        public EntityPlayerMP getPlayer() {
            return player;
        }

        public RewardTable getTable() {
            return table;
        }

        /** The loot crate type, as stored on the crate item. */
        public String getCrateType() {
            return LootCrates.typeOf(table);
        }
    }
}

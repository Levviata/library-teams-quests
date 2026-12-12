/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.api;

import java.util.UUID;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fml.common.eventhandler.Event;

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
}

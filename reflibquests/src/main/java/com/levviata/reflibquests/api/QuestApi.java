/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.api;

import net.minecraft.entity.player.EntityPlayerMP;

import com.levviata.reflibquests.game.QuestServer;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.model.QuestRules;

/**
 * Lets other mods and scripts push the progress of custom tasks at any moment. Call it on the server thread. The methods that
 * change progress return false when there is no custom task with that id or the player's team cannot progress it right now.
 */
public final class QuestApi {

    private QuestApi() {}

    public static boolean setProgress(EntityPlayerMP player, String taskId, long value) {
        QuestServer server = QuestServer.get();
        Task task = task(server, taskId);
        if (task == null || server.isProgressionPaused(player.getUniqueID())) {
            return false;
        }
        Quest quest = server.book().questOfTask(taskId);
        if (server.progressOf(player).isCompleted(quest.id) || QuestRules.taskDone(server.progressOf(player), task)
                || !QuestRules.canProgress(server.book(), server.progressOf(player), quest)) {
            return false;
        }
        server.setTaskProgress(player, task, Math.max(0, Math.min(task.maxProgress(), value)));
        return true;
    }

    public static boolean addProgress(EntityPlayerMP player, String taskId, long delta) {
        return setProgress(player, taskId, getProgress(player, taskId) + delta);
    }

    /** The team's progress on a custom task, or 0 when there is no custom task with that id. */
    public static long getProgress(EntityPlayerMP player, String taskId) {
        QuestServer server = QuestServer.get();
        return task(server, taskId) == null ? 0 : server.progressOf(player).taskProgress(taskId);
    }

    private static Task task(QuestServer server, String taskId) {
        Quest quest = server == null || taskId == null ? null : server.book().questOfTask(taskId);
        if (quest == null) {
            return null;
        }
        for (Task t : quest.tasks) {
            if (t.id().equals(taskId) && t.type().equals("custom")) {
                return t;
            }
        }
        return null;
    }
}

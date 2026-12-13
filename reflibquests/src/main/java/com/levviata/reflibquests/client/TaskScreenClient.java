/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.client;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.screen.TileTaskScreen;

/** What the common Task Screen code calls on the client. */
@SideOnly(Side.CLIENT)
public final class TaskScreenClient {

    private TaskScreenClient() {}

    public static void openConfig(long pos) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world != null && mc.world.getTileEntity(BlockPos.fromLong(pos)) instanceof TileTaskScreen tile) {
            mc.displayGuiScreen(new TaskScreenConfigScreen(tile));
        }
    }

    public static void tooltip(String taskId, List<String> out) {
        if (ClientQuests.book() == null) {
            return;
        }
        Task t = ClientQuests.book().task(taskId);
        Quest q = t == null ? null : ClientQuests.book().questOfTask(taskId);
        if (q != null) {
            out.add("Quest: §e" + QuestText.title(q));
            out.add("Task: §e" + QuestText.task(t));
        }
    }
}

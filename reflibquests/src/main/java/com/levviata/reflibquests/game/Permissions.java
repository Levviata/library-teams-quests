/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.game;

import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.server.permission.DefaultPermissionLevel;
import net.minecraftforge.server.permission.PermissionAPI;

/**
 * Who counts as a quest editor: anyone with permission level 2, or anyone a permission mod gives the
 * {@value #EDITOR_NODE} node. The same two ways FTB Quests decides it ({@code ftbquests.editor}).
 */
public final class Permissions {

    public static final String EDITOR_NODE = "reflibquests.editor";

    private Permissions() {}

    /** Declares the node so permission mods list it. Op level 2 stays enough on its own, so the default grants nothing extra. */
    public static void register() {
        PermissionAPI.registerNode(EDITOR_NODE, DefaultPermissionLevel.NONE, "Edit the quest book and use the admin /rquests commands");
    }

    public static boolean isEditor(ICommandSender sender) {
        if (sender.canUseCommand(2, "rquests")) {
            return true;
        }
        return sender instanceof EntityPlayer player && PermissionAPI.hasPermission(player, EDITOR_NODE);
    }
}

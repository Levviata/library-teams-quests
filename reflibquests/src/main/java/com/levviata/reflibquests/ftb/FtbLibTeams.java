/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.ftb;

import java.util.Set;
import java.util.UUID;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import com.feed_the_beast.ftblib.events.team.ForgeTeamDeletedEvent;
import com.feed_the_beast.ftblib.events.team.ForgeTeamPlayerJoinedEvent;
import com.feed_the_beast.ftblib.events.team.ForgeTeamPlayerLeftEvent;
import com.levviata.reflib.api.team.Teams;

/**
 * Hooks Reflib's team API up to FTB Library's teams. Only loaded when FTB Library is
 * installed, in which case Reflib Teams does nothing.
 */
public final class FtbLibTeams {

    private FtbLibTeams() {}

    /**
     * @throws IllegalStateException if another mod already provides teams
     */
    public static void install() {
        Teams.install(new FtbLibTeamProvider());
        MinecraftForge.EVENT_BUS.register(new FtbLibTeams.Changes());
    }

    /** Tells Reflib when somebody's team changes, so quest progress is sent again. */
    public static final class Changes {

        @SubscribeEvent
        public void joined(ForgeTeamPlayerJoinedEvent event) {
            Teams.notifyChanged(event.getPlayer().getId());
        }

        @SubscribeEvent
        public void left(ForgeTeamPlayerLeftEvent event) {
            Teams.notifyChanged(event.getPlayer().getId());
        }

        @SubscribeEvent
        public void deleted(ForgeTeamDeletedEvent event) {
            // FTB Library posts this before it removes the team, so the members can still be read
            Set<UUID> members = FtbLibTeamProvider.membersOf(event.getTeam());
            for (UUID member : members) {
                Teams.notifyChanged(member);
            }
        }
    }
}

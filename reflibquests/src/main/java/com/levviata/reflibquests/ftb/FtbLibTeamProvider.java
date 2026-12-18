/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.ftb;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import com.feed_the_beast.ftblib.lib.data.ForgePlayer;
import com.feed_the_beast.ftblib.lib.data.ForgeTeam;
import com.feed_the_beast.ftblib.lib.data.Universe;
import com.levviata.reflib.api.team.TeamProvider;

/**
 * Teams as FTB Library has them, the team system the FTB mods for 1.12.2 use. A player
 * without an FTB team is alone, as with Reflib's own solo provider.
 */
public final class FtbLibTeamProvider implements TeamProvider {

    @Override
    public UUID teamOf(UUID player) {
        if (!Universe.loaded()) {
            return player;
        }
        ForgePlayer forgePlayer = Universe.get().getPlayer(player);
        if (forgePlayer == null || !forgePlayer.hasTeam()) {
            return player;
        }
        return FtbTeamIds.of(forgePlayer.team.getId());
    }

    @Override
    public Set<UUID> membersOf(UUID team) {
        if (Universe.loaded()) {
            for (ForgeTeam candidate : Universe.get().getTeams()) {
                if (candidate.isValid() && FtbTeamIds.of(candidate.getId()).equals(team)) {
                    return membersOf(candidate);
                }
            }
        }
        return Set.of(team);
    }

    static Set<UUID> membersOf(ForgeTeam team) {
        Set<UUID> members = new LinkedHashSet<>();
        ForgePlayer owner = team.getOwner();
        if (owner != null) {
            members.add(owner.getId());
        }
        for (ForgePlayer member : team.getMembers()) {
            members.add(member.getId());
        }
        return members;
    }
}

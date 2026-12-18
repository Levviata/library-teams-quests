/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.ftb;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Reflib names a team by a UUID, FTB Library by a text id, so one is made from the other. The same text id always
 * gives the same UUID, which is what keeps a team's quest progress attached to it across restarts.
 */
final class FtbTeamIds {

    private FtbTeamIds() {}

    static UUID of(String ftbTeamId) {
        return UUID.nameUUIDFromBytes(("ftblib-team:" + ftbTeamId).getBytes(StandardCharsets.UTF_8));
    }
}

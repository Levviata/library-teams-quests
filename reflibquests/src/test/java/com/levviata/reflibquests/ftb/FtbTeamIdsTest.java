/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.ftb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class FtbTeamIdsTest {

    @Test
    void theSameTeamIdAlwaysGivesTheSameUuid() {
        assertEquals(FtbTeamIds.of("fire_team"), FtbTeamIds.of("fire_team"));
    }

    @Test
    void differentTeamIdsGiveDifferentUuids() {
        assertNotEquals(FtbTeamIds.of("fire_team"), FtbTeamIds.of("ice_team"));
    }

    @Test
    void theUuidIsFixedForAGivenId() {
        // Quest progress is saved under this value, so it must never change between versions
        assertEquals(UUID.fromString("2e46449c-3904-35a3-81bb-a12c462d1dfb"), FtbTeamIds.of("fire_team"));
    }
}

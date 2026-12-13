/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.game;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Properties;

import org.junit.jupiter.api.Test;

class DetectionCadenceTest {

    @Test
    void defaultsAreFtbQuestsValues() {
        DetectionCadence c = DetectionCadence.defaults();
        assertEquals(3, c.every("location", 20));
        assertEquals(3, c.every("stat", 20));
        assertEquals(5, c.every("advancement", 20));
        assertEquals(20, c.every("biome", 7));
        assertEquals(100, c.every("dimension", 20));
    }

    @Test
    void kindsWithoutAValueFollowTheBook() {
        assertEquals(7, DetectionCadence.defaults().every("item", 7));
        assertEquals(7, DetectionCadence.defaults().every("custom", 7));
    }

    @Test
    void fileValuesOverrideAndBadOnesKeepTheDefault() {
        Properties p = new Properties();
        p.setProperty("location", "10");
        p.setProperty("stat", "0");
        p.setProperty("biome", "abc");
        p.setProperty("dimension", "5000");
        DetectionCadence c = DetectionCadence.parse(p);
        assertEquals(10, c.every("location", 20));
        assertEquals(3, c.every("stat", 20));
        assertEquals(20, c.every("biome", 20));
        assertEquals(100, c.every("dimension", 20));
    }
}

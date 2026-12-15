/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The book a dying player keeps must survive leaving on the death screen and a server restart. */
class KeptItemsTest {

    @TempDir
    Path dir;

    private KeptItems open() {
        return new KeptItems(new PlayerTags(dir, m -> { }));
    }

    @Test
    void keptItemsSurviveARestart() {
        UUID p = UUID.randomUUID();
        assertTrue(open().add(p, List.of("{id:\"reflibquests:book\"}")));
        KeptItems after = open();
        assertTrue(after.has(p));
        assertEquals(List.of("{id:\"reflibquests:book\"}"), after.of(p));
    }

    @Test
    void clearingAfterTheGiveBackForgetsThem() {
        UUID p = UUID.randomUUID();
        KeptItems k = open();
        k.add(p, List.of("a"));
        assertTrue(k.clear(p));
        assertFalse(open().has(p));
    }

    @Test
    void dyingTwiceBeforeRespawningKeepsBoth() {
        UUID p = UUID.randomUUID();
        KeptItems k = open();
        k.add(p, List.of("a"));
        k.add(p, List.of("b"));
        assertEquals(List.of("a", "b"), open().of(p));
    }

    @Test
    void theListIsBounded() {
        UUID p = UUID.randomUUID();
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            many.add("x" + i);
        }
        open().add(p, many);
        assertEquals(KeptItems.MAX_PER_PLAYER, open().of(p).size());
    }

    @Test
    void playersAreKeptApart() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        KeptItems k = open();
        k.add(a, List.of("a"));
        assertFalse(k.has(b));
    }
}

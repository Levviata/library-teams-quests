/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflib.impl.assets;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

class LangJsonTest {

    @Test
    void langJsonConvertsStringsOnly() {
        String json = "{\"a.b\": \"Hello %s\", \"multi\": \"one\\ntwo\", \"n\": 5, \"obj\": {\"x\": \"y\"}, \"uni\": \"caf\\u00e9\"}";
        String lang = new String(LangJson.toLang(json.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
        assertTrue(lang.contains("a.b=Hello %s\n"));
        assertTrue(lang.contains("multi=one two\n"));
        assertTrue(lang.contains("uni=café\n"));
        assertFalse(lang.contains("n="));
        assertFalse(lang.contains("obj"));
    }
}

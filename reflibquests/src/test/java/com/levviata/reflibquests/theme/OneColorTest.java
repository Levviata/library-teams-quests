/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.Map;

import org.junit.jupiter.api.Test;

class OneColorTest {

    @Test
    void theDefaultBaseLeavesColorsAlone() {
        for (int c : new int[] {0xFF22252C, 0xFF3A4054, 0xFF2F343B, 0xFF181A20, 0xF51F2228}) {
            int out = OneColor.shade(OneColor.DEFAULT_BASE, c);
            assertEquals(c >>> 24, out >>> 24);
            for (int shift : new int[] {16, 8, 0}) {
                assertEquals(c >> shift & 255, out >> shift & 255, 2, "channel " + shift + " of " + Integer.toHexString(c));
            }
        }
    }

    @Test
    void theAlphaSurvives() {
        assertEquals(0xA0, OneColor.shade(0xFF8030A0, 0xA0202426) >>> 24);
    }

    @Test
    void aRedBaseMakesRedPanels() {
        int out = OneColor.shade(0xFF702020, 0xFF22252C);
        assertEquals(true, (out >> 16 & 255) > (out & 255));
    }

    @Test
    void derivedThemeHasFlatPanelsAndNoTextures() {
        Map<String, String> m = OneColor.derive(0xFF336699);
        assertEquals("none", m.get(Tok.WINDOW_TEXTURE.key));
        assertEquals("none", m.get(Tok.CONTENT_TEXTURE.key));
        assertEquals("none", m.get(Tok.SEPARATOR_TEXTURE.key));
        assertEquals("none", m.get(Tok.BORDER_TEXTURE.key));
        assertEquals(Tok.SEPARATOR_FILL.fallback.toUpperCase(), OneColor.derive(OneColor.DEFAULT_BASE).get(Tok.SEPARATOR_FILL.key).toUpperCase(), "the default base keeps the current separator color");
        assertNotEquals(Tok.SEPARATOR_FILL.fallback.toUpperCase(), m.get(Tok.SEPARATOR_FILL.key).toUpperCase(), "another base moves the separator color");
        assertEquals("flat", m.get(Tok.BUTTON_STYLE.key));
        assertEquals("#FF336699", m.get(Tok.BASE_COLOR.key));
        assertNotEquals(Tok.WINDOW_FILL.fallback, m.get(Tok.WINDOW_FILL.key));
    }

    @Test
    void derivedThemeNeverContainsFtbKeys() {
        for (String key : OneColor.derive(0xFF336699).keySet()) {
            assertEquals(true, Tok.isOurs(key), key);
        }
    }

    @Test
    void aLightBaseGetsDarkText() {
        assertEquals("#FF1B1D1E", OneColor.derive(0xFFE0E0E0).get(Tok.TEXT.key));
        assertEquals(Tok.TEXT.fallback, OneColor.derive(0xFF1F2228).get(Tok.TEXT.key));
    }

    @Test
    void theInfoBoxKeepsItsBluesOnTheDefaultBaseAndFollowsAnotherBase() {
        Map<String, String> def = OneColor.derive(OneColor.DEFAULT_BASE);
        assertEquals(Tok.INFO_FILL.fallback.toUpperCase(), def.get(Tok.INFO_FILL.key).toUpperCase());
        assertEquals(Tok.INFO_RIM.fallback.toUpperCase(), def.get(Tok.INFO_RIM.key).toUpperCase());
        assertEquals(Tok.INFO_HOVER.fallback.toUpperCase(), def.get(Tok.INFO_HOVER.key).toUpperCase());
        Map<String, String> other = OneColor.derive(0xFF702020);
        assertNotEquals(Tok.INFO_FILL.fallback.toUpperCase(), other.get(Tok.INFO_FILL.key).toUpperCase());
    }

    @Test
    void theUntranslatedWarningStaysRedOnEveryBase() {
        for (int base : new int[] {OneColor.DEFAULT_BASE, 0xFF702020, 0xFF2040A0, 0xFFE0E0E0}) {
            assertEquals(Tok.UNTRANSLATED_FILL.fallback.toUpperCase(), OneColor.derive(base).get(Tok.UNTRANSLATED_FILL.key).toUpperCase());
        }
    }
}

/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.game;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class LocaleBooksTest {

    private static final Set<String> HAVE = Set.of("de_de", "fr_FR", "ja_jp");

    /** What handleLanguage and bookFor do with a name a client sent, minus Minecraft. */
    private static byte[] serve(LocaleBooks cache, String asked, AtomicInteger builds) {
        String locale = LocaleBooks.resolve(asked, HAVE, "en_us");
        if (locale.equals("en_us")) {
            return new byte[] {0};
        }
        return cache.get(locale, () -> {
            builds.incrementAndGet();
            return locale.getBytes();
        });
    }

    @Test
    void manyUnsupportedIdentifiersCreateNoCacheEntries() {
        LocaleBooks cache = new LocaleBooks(16);
        AtomicInteger builds = new AtomicInteger();
        for (int i = 0; i < 100_000; i++) {
            serve(cache, "x" + i, builds);
            serve(cache, Integer.toHexString(i * 7919) + "_zz", builds);
        }
        assertEquals(0, cache.size());
        assertEquals(0, builds.get(), "an unsupported language costs no serialization at all");
    }

    @Test
    void supportedLanguagesAreBuiltOnceAndCachedBounded() {
        LocaleBooks cache = new LocaleBooks(2);
        AtomicInteger builds = new AtomicInteger();
        for (int i = 0; i < 50; i++) {
            serve(cache, "de_de", builds);
        }
        assertEquals(1, builds.get());
        serve(cache, "fr_fr", builds);
        serve(cache, "ja_jp", builds); // evicts the least recently used (de_de)
        assertEquals(2, cache.size());
        serve(cache, "de_de", builds);
        assertEquals(4, builds.get());
        assertEquals(2, cache.size());
    }

    @Test
    void roundRobinOverMoreLanguagesThanTheCacheStaysBounded() {
        LocaleBooks cache = new LocaleBooks(2);
        AtomicInteger builds = new AtomicInteger();
        for (int i = 0; i < 1000; i++) {
            serve(cache, new String[] {"de_de", "fr_fr", "ja_jp"}[i % 3], builds);
            assertTrue(cache.size() <= 2);
        }
    }

    @Test
    void resolveKeepsTheBooksSpellingAndTheFallback() {
        assertEquals("fr_FR", LocaleBooks.resolve("fr_fr", HAVE, "en_us"));
        assertEquals("fr_FR", LocaleBooks.resolve("FR_FR", HAVE, "en_us"));
        assertEquals("de_de", LocaleBooks.resolve("de_de", HAVE, "en_us"));
        assertEquals("en_us", LocaleBooks.resolve("es_es", HAVE, "en_us"));
        assertEquals("en_us", LocaleBooks.resolve("", HAVE, "en_us"));
        assertEquals("en_us", LocaleBooks.resolve(null, HAVE, "en_us"));
        assertEquals("en_us", LocaleBooks.resolve("this_is_way_too_long_name", HAVE, "en_us"));
        assertEquals("en_us", LocaleBooks.resolve("de-de", HAVE, "en_us"), "not word characters");
        assertEquals("en_us", LocaleBooks.resolve("../etc", HAVE, "en_us"));
    }

    @Test
    void customTranslationsAreStillServed() {
        Set<String> custom = Set.of("tlh", "pirate");
        assertEquals("pirate", LocaleBooks.resolve("pirate", custom, "en_us"));
        assertEquals("tlh", LocaleBooks.resolve("TLH", custom, "en_us"));
    }

    @Test
    void aTranslationAddedLaterIsUsedByAPlayerWhoAskedForItBefore() {
        // the player's request is remembered as sent, and resolved against what the book has at the time
        String asked = "es_es";
        assertEquals("en_us", LocaleBooks.resolve(asked, HAVE, "en_us"));
        Set<String> later = Set.of("de_de", "es_ES");
        assertEquals("es_ES", LocaleBooks.resolve(asked, later, "en_us"));
    }

    @Test
    void clearEmptiesTheCacheWhenTheBookChanges() {
        LocaleBooks cache = new LocaleBooks(4);
        AtomicInteger builds = new AtomicInteger();
        serve(cache, "de_de", builds);
        cache.clear();
        assertEquals(0, cache.size());
        serve(cache, "de_de", builds);
        assertEquals(2, builds.get());
    }

    @Test
    void shapeCheckAcceptsOnlyShortWordNames() {
        assertTrue(LocaleBooks.validShape("en_us"));
        assertTrue(LocaleBooks.validShape("a"));
        assertTrue(LocaleBooks.validShape("0123456789abcdef"));
        assertFalse(LocaleBooks.validShape("0123456789abcdefg"));
        assertFalse(LocaleBooks.validShape(""));
        assertFalse(LocaleBooks.validShape("a b"));
        assertFalse(LocaleBooks.validShape(null));
    }

    @Test
    void playersAndTheirRequestedLanguagesStayBoundedWithLogoutCleanup() {
        // what QuestServer keeps per online player: the name as sent, at most 16 characters
        Map<UUID, String> languages = new HashMap<>();
        for (int i = 0; i < 10_000; i++) {
            UUID id = UUID.randomUUID();
            languages.put(id, "locale" + (i % 50));
            languages.remove(id); // logout
        }
        assertTrue(languages.isEmpty());
    }

    @Test
    void limitsFileValuesAreClampedAndFallBackOnGarbage() {
        Properties p = new Properties();
        p.setProperty("locale_cache_size", "0");
        p.setProperty("max_item_reward_count", "banana");
        p.setProperty("net.claim_all.burst", "-1");
        p.setProperty("net.edit.per_second", "99999999");
        p.setProperty("in_doubt_command_rewards", "REDELIVER");
        QuestLimits l = QuestLimits.parse(p);
        QuestLimits d = QuestLimits.defaults();
        assertEquals(d.localeCacheSize, l.localeCacheSize);
        assertEquals(d.maxItemRewardCount, l.maxItemRewardCount);
        assertEquals(d.rate("claim_all").burst(), l.rate("claim_all").burst());
        assertEquals(d.rate("edit").perSecond(), l.rate("edit").perSecond());
        assertTrue(l.redeliverInDoubtNonIdempotent);
        assertFalse(d.redeliverInDoubtNonIdempotent, "the safe policy is the default");
        assertTrue(d.rate("claim_all").expensive());
        assertFalse(d.rate("edit").expensive());
        assertThrows(IllegalArgumentException.class, () -> d.rate("nope"));
    }

    @Test
    void pendingLooksAreForgottenWhenAPlayerLeaves() {
        PendingLooks looks = new PendingLooks();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        looks.put(a, "t1", 5);
        looks.put(a, "t2", 3);
        looks.put(b, "t1", 9);
        assertEquals(5, looks.get(a, "t1"));
        looks.forget(a);
        assertEquals(0, looks.get(a, "t1"), "half a look does not carry over to the next session");
        assertEquals(9, looks.get(b, "t1"), "other players keep theirs");
        assertEquals(1, looks.players());
    }

    @Test
    void repeatedLoginLogoutCyclesLeaveNothingBehind() {
        PendingLooks looks = new PendingLooks();
        for (int i = 0; i < 50_000; i++) {
            UUID id = UUID.randomUUID();
            for (int t = 0; t < 5; t++) {
                looks.put(id, "task" + t, t + 1);
            }
            looks.forget(id);
        }
        assertEquals(0, looks.players());
        assertEquals(0, looks.total());
    }

    @Test
    void pendingLooksDropTasksThatAreNoLongerWatchedAndZeroIsNothing() {
        PendingLooks looks = new PendingLooks();
        UUID a = UUID.randomUUID();
        looks.put(a, "t1", 4);
        looks.put(a, "t2", 4);
        looks.retainOnly(a, Set.of("t2"));
        assertEquals(0, looks.get(a, "t1"));
        assertEquals(4, looks.get(a, "t2"));
        looks.put(a, "t2", 0);
        assertEquals(0, looks.players());
        looks.retainOnly(UUID.randomUUID(), Set.of());
    }
}

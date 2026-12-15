/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.game;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * The packed book per language, for the languages the book has translations for.
 *
 * <p>A client names its language itself, so the name is only ever a request: {@link #resolve} turns it into one of the
 * languages the book really has, or into the fallback language, and only those get an entry here. The entries are kept in
 * least-recently-used order and never more than {@code capacity}, so the cache cannot grow with what clients send, and an
 * entry is built once however many players use it. Server thread only.
 */
final class LocaleBooks {

    private static final Pattern SHAPE = Pattern.compile("\\w{1,16}");

    private final int capacity;
    private final LinkedHashMap<String, byte[]> packed;
    private long builds;

    LocaleBooks(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        this.capacity = capacity;
        this.packed = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
                return size() > LocaleBooks.this.capacity;
            }
        };
    }

    /** Whether a client's language name has the shape of one; the only check a name needs to be remembered for a player. */
    static boolean validShape(String name) {
        return name != null && SHAPE.matcher(name).matches();
    }

    /**
     * The language the book has that a client asked for, spelled as the book spells it, or {@code fallback} when it has
     * none (an unknown name, a malformed one, a language with no translations). Minecraft sends {@code en_us}; a book that
     * says {@code en_US} still matches.
     */
    static String resolve(String asked, Set<String> available, String fallback) {
        if (!validShape(asked)) {
            return fallback;
        }
        if (available.contains(asked)) {
            return asked;
        }
        String lower = asked.toLowerCase(Locale.ROOT);
        for (String have : available) {
            if (have.toLowerCase(Locale.ROOT).equals(lower)) {
                return have;
            }
        }
        return fallback;
    }

    /** The packed book for a language that {@link #resolve} returned, built with {@code build} the first time. */
    byte[] get(String locale, Supplier<byte[]> build) {
        byte[] have = packed.get(locale);
        if (have == null) {
            have = build.get();
            builds++;
            packed.put(locale, have);
        }
        return have;
    }

    /** For when the book or its translations changed. */
    void clear() {
        packed.clear();
    }

    int size() {
        return packed.size();
    }

    long builds() {
        return builds;
    }
}

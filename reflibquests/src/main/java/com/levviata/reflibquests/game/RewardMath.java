/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.game;

import java.util.Random;

/** The arithmetic of item rewards, kept apart so that bad numbers in a book cannot wrap around or make a huge stack. */
public final class RewardMath {

    /** Stacks one reward may make, however small the item's stack size. */
    public static final int MAX_STACKS = 1024;

    private RewardMath() {}

    /**
     * How many items an item reward gives: its count plus a random amount from 0 up to {@code bonus}, at least 1 and at
     * most {@code configuredCap} and {@code maxStackSize * MAX_STACKS} items. All of it in {@code long}, so no value can
     * overflow, and a negative or zero count or bonus cannot give a negative stack.
     *
     * @param base            the configured count; whatever the book holds, including negative values
     * @param bonus           the configured random bonus; ignored when not positive
     * @param configuredCap   the most items any one reward may give
     * @param maxStackSize    the item's stack size, at least 1
     */
    public static int itemCount(long base, long bonus, int configuredCap, int maxStackSize, Random random) {
        long stack = Math.max(1, maxStackSize);
        long cap = Math.max(1, Math.min((long) configuredCap, stack * MAX_STACKS));
        long count = Math.max(1, Math.min(base, cap));
        if (bonus > 0) {
            long span = Math.min(bonus, cap) + 1; // a bonus beyond the cap cannot matter, and + 1 cannot overflow
            count += (long) (random.nextDouble() * span);
        }
        return (int) Math.min(count, cap);
    }
}

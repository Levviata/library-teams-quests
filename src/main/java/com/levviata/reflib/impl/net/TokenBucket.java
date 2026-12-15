/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflib.impl.net;

/**
 * A token bucket: {@code capacity} tokens at most, {@code perSecond} added every second. Taking more than is there
 * takes nothing. Time is passed in, in nanoseconds, so that it can be tested and so that one clock read serves several
 * buckets. Not thread safe by itself; its owner synchronizes.
 */
final class TokenBucket {

    private final double capacity;
    private final double perNano;
    private double tokens;
    private long lastNanos;

    TokenBucket(double capacity, double perSecond, long nowNanos) {
        this.capacity = capacity;
        this.perNano = perSecond / 1_000_000_000.0;
        this.tokens = capacity;
        this.lastNanos = nowNanos;
    }

    private void refill(long nowNanos) {
        long elapsed = nowNanos - lastNanos;
        if (elapsed > 0) {
            tokens = Math.min(capacity, tokens + elapsed * perNano);
            lastNanos = nowNanos;
        } else if (elapsed < 0) {
            // A clock that went back must not hand out tokens later; start counting from here.
            lastNanos = nowNanos;
        }
    }

    boolean tryTake(double cost, long nowNanos) {
        refill(nowNanos);
        if (cost > tokens) {
            return false;
        }
        tokens -= cost;
        return true;
    }

    /** Whether {@code cost} could be taken now, without taking it. */
    boolean canTake(double cost, long nowNanos) {
        refill(nowNanos);
        return cost <= tokens;
    }

    boolean isFull(long nowNanos) {
        refill(nowNanos);
        return tokens >= capacity;
    }

    double tokens(long nowNanos) {
        refill(nowNanos);
        return tokens;
    }
}

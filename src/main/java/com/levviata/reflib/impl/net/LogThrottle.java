/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflib.impl.net;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Lets a message through at most once per interval and counts what it held back, so a flood of refused packets produces
 * one line with a number in it instead of one line per packet.
 */
public final class LogThrottle {

    private final long intervalNanos;
    private final AtomicLong nextAt = new AtomicLong();
    private final AtomicLong suppressed = new AtomicLong();
    private volatile boolean first = true;

    public LogThrottle(long intervalSeconds) {
        this.intervalNanos = intervalSeconds * 1_000_000_000L;
    }

    /** @return how many were held back since the last one let through, or -1 when this one is held back too */
    public long admit(long nowNanos) {
        if (first) {
            synchronized (this) {
                if (first) {
                    first = false;
                    nextAt.set(nowNanos + intervalNanos);
                    return 0;
                }
            }
        }
        long due = nextAt.get();
        if (nowNanos - due >= 0 && nextAt.compareAndSet(due, nowNanos + intervalNanos)) {
            return suppressed.getAndSet(0);
        }
        suppressed.incrementAndGet();
        return -1;
    }
}

/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflib.api.net;

/**
 * How much a message type may cost the receiver. It only matters for messages a client sends to the server; what the
 * server sends is never limited by it.
 *
 * <ul>
 *   <li>{@code expensive}: the message is paid for from a smaller budget than ordinary ones, for handlers that walk a
 *       whole book, serialize a lot or write files;</li>
 *   <li>{@code maxBytes}: the largest the message may be once put together. A message announcing more is dropped on its
 *       first fragment, before anything is kept for it;</li>
 *   <li>{@code burst} and {@code perSecond}: a bucket of this type's own, on top of the shared one. With a
 *       {@code burst} of 0 the type has none.</li>
 * </ul>
 */
public record MessageLimit(boolean expensive, int maxBytes, int burst, double perSecond) {

    public static final int NO_BYTE_LIMIT = Integer.MAX_VALUE;

    public MessageLimit {
        if (maxBytes < 1) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        if (burst < 0 || perSecond < 0 || burst > 0 && perSecond <= 0) {
            throw new IllegalArgumentException("a bucket needs a burst and a positive refill rate");
        }
    }

    public static MessageLimit ordinary() {
        return new MessageLimit(false, NO_BYTE_LIMIT, 0, 0);
    }

    public static MessageLimit costly() {
        return new MessageLimit(true, NO_BYTE_LIMIT, 0, 0);
    }

    public MessageLimit maxBytes(int bytes) {
        return new MessageLimit(expensive, bytes, burst, perSecond);
    }

    public MessageLimit rate(int burst, double perSecond) {
        return new MessageLimit(expensive, maxBytes, burst, perSecond);
    }
}

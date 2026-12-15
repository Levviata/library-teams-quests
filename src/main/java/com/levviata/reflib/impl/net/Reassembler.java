/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflib.impl.net;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Puts the fragments of a message back together.
 *
 * <p>Everything an unfinished transfer holds is bounded, because the sender of the fragments is not trusted:
 * <ul>
 *   <li>one fragment is at most {@code maxFragmentBytes} (what the sending side splits at);</li>
 *   <li>one message is at most {@code maxMessageBytes}, or the smaller limit the caller gives for its type;</li>
 *   <li>one sender holds at most {@link #MAX_PENDING_PER_SENDER} unfinished transfers and {@code maxBytesPerSender}
 *       bytes in them;</li>
 *   <li>all senders together hold at most {@code maxPendingTotal} transfers and {@code maxBytesTotal} bytes.</li>
 * </ul>
 * A transfer that goes {@link #TIMEOUT_MILLIS} without finishing is dropped. Transfers are kept in the order they
 * started, so every call drops the expired ones from the front of that list, whoever they belong to, and
 * {@link #sweep(long)} does the same from a timer for when no traffic arrives. Byte counts are {@code long}.
 *
 * <p>Thread safe; every public method is synchronized.
 */
public final class Reassembler<K> {

    public static final int MAX_PENDING_PER_SENDER = 4;
    public static final long TIMEOUT_MILLIS = 30_000;

    /** Defaults for the budgets that were not there before; see {@link NetLimits} for how they are set. */
    public static final int DEFAULT_MAX_PENDING_TOTAL = 256;
    public static final long DEFAULT_MAX_BYTES_PER_SENDER = 16L * 1024 * 1024;
    public static final long DEFAULT_MAX_BYTES_TOTAL = 64L * 1024 * 1024;

    private static final class Pending<K> {
        final K sender;
        final int transfer;
        final int tag;
        final int count;
        final int maxBytes;
        final byte[][] parts;
        int received;
        long bytes;
        final long startedAt;

        Pending(K sender, int transfer, int tag, int count, int maxBytes, long startedAt) {
            this.sender = sender;
            this.transfer = transfer;
            this.tag = tag;
            this.count = count;
            this.maxBytes = maxBytes;
            this.parts = new byte[count][];
            this.startedAt = startedAt;
        }
    }

    private record TransferKey<K>(K sender, int transfer) {}

    private static final class Sender {
        int transfers;
        long bytes;
    }

    private final int maxFragments;
    private final int maxMessageBytes;
    private final int maxFragmentBytes;
    private final int maxPendingTotal;
    private final long maxBytesPerSender;
    private final long maxBytesTotal;

    /** Oldest first, which is what lets expiry stop at the first transfer that is not old enough. */
    private final LinkedHashMap<TransferKey<K>, Pending<K>> pending = new LinkedHashMap<>();
    private final Map<K, Sender> senders = new HashMap<>();
    private long totalBytes;

    private long expiredTransfers;
    private long rejectedFragments;

    /** The limits {@code MessageRegistry} sends with, and the budgets above at their defaults. */
    public Reassembler(int maxFragments, int maxMessageBytes) {
        this(maxFragments, maxMessageBytes, NetLimits.MAX_FRAGMENT_BYTES, DEFAULT_MAX_PENDING_TOTAL,
                DEFAULT_MAX_BYTES_PER_SENDER, DEFAULT_MAX_BYTES_TOTAL);
    }

    public Reassembler(int maxFragments, int maxMessageBytes, int maxFragmentBytes, int maxPendingTotal,
                       long maxBytesPerSender, long maxBytesTotal) {
        if (maxFragments < 1 || maxMessageBytes < 1 || maxFragmentBytes < 1 || maxPendingTotal < 1
                || maxBytesPerSender < 1 || maxBytesTotal < 1) {
            throw new IllegalArgumentException("Reassembler limits must be positive");
        }
        this.maxFragments = maxFragments;
        this.maxMessageBytes = maxMessageBytes;
        this.maxFragmentBytes = maxFragmentBytes;
        this.maxPendingTotal = maxPendingTotal;
        this.maxBytesPerSender = maxBytesPerSender;
        this.maxBytesTotal = maxBytesTotal;
    }

    public byte[] accept(K sender, int transfer, int index, int count, byte[] fragment, long nowMillis) {
        return accept(sender, transfer, 0, maxMessageBytes, index, count, fragment, nowMillis);
    }

    /**
     * @param tag      what the first fragment said the message is (its id); a later fragment that says otherwise is
     *                 refused, so a message cannot start as a cheap type and finish as an expensive one
     * @param maxBytes the most this type of message may be, at most the reassembler's own limit
     * @return the whole message when this fragment completed it, else null
     * @throws IllegalArgumentException when the fragment is not acceptable; the transfer it belongs to is dropped
     */
    public synchronized byte[] accept(K sender, int transfer, int tag, int maxBytes, int index, int count, byte[] fragment,
                                      long nowMillis) {
        expire(nowMillis);
        int limit = Math.min(maxBytes, maxMessageBytes);
        if (fragment.length > maxFragmentBytes) {
            reject(sender, transfer);
            throw new IllegalArgumentException("Fragment of " + fragment.length + " bytes exceeds " + maxFragmentBytes);
        }
        // A type with a smaller limit than the channel's cannot need as many fragments as the channel allows.
        int allowedFragments = limit >= maxMessageBytes ? maxFragments
                : (int) Math.max(1, Math.min(maxFragments, ((long) limit + maxFragmentBytes - 1) / maxFragmentBytes));
        if (count < 1 || count > allowedFragments) {
            reject(sender, transfer);
            throw new IllegalArgumentException("Fragment count " + count + " outside 1.." + allowedFragments);
        }
        if (index < 0 || index >= count) {
            reject(sender, transfer);
            throw new IllegalArgumentException("Fragment index " + index + " outside 0.." + (count - 1));
        }
        if (count == 1) {
            if (fragment.length > limit) {
                throw new IllegalArgumentException("Message of " + fragment.length + " bytes exceeds " + limit);
            }
            return fragment;
        }
        TransferKey<K> key = new TransferKey<>(sender, transfer);
        Pending<K> p = pending.get(key);
        Sender s = senders.get(sender);
        if (p == null) {
            if (s != null && s.transfers >= MAX_PENDING_PER_SENDER) {
                rejectedFragments++;
                throw new IllegalArgumentException("Too many unfinished transfers from one sender");
            }
            if (pending.size() >= maxPendingTotal) {
                rejectedFragments++;
                throw new IllegalArgumentException("Too many unfinished transfers in total");
            }
            p = new Pending<>(sender, transfer, tag, count, limit, nowMillis);
            if (s == null) {
                s = new Sender();
                senders.put(sender, s);
            }
            pending.put(key, p);
            s.transfers++;
        } else if (p.count != count) {
            drop(key);
            rejectedFragments++;
            throw new IllegalArgumentException("Fragment count changed within transfer " + transfer);
        } else if (p.tag != tag) {
            drop(key);
            rejectedFragments++;
            throw new IllegalArgumentException("Message type changed within transfer " + transfer);
        }
        if (p.parts[index] != null) {
            drop(key);
            rejectedFragments++;
            throw new IllegalArgumentException("Duplicate fragment " + index + " in transfer " + transfer);
        }
        if (p.bytes + fragment.length > p.maxBytes) {
            drop(key);
            rejectedFragments++;
            throw new IllegalArgumentException("Transfer " + transfer + " exceeds " + p.maxBytes + " bytes");
        }
        if (s.bytes + fragment.length > maxBytesPerSender) {
            drop(key);
            rejectedFragments++;
            throw new IllegalArgumentException("Sender exceeds " + maxBytesPerSender + " bytes of unfinished transfers");
        }
        if (totalBytes + fragment.length > maxBytesTotal) {
            // Old transfers have already been dropped above, so what is left is live; refuse this one.
            drop(key);
            rejectedFragments++;
            throw new IllegalArgumentException("Unfinished transfers exceed " + maxBytesTotal + " bytes in total");
        }
        p.parts[index] = fragment;
        p.bytes += fragment.length;
        p.received++;
        s.bytes += fragment.length;
        totalBytes += fragment.length;
        if (p.received < p.count) {
            return null;
        }
        byte[] whole = new byte[(int) p.bytes];
        int offset = 0;
        for (byte[] part : p.parts) {
            System.arraycopy(part, 0, whole, offset, part.length);
            offset += part.length;
        }
        drop(key);
        return whole;
    }

    /** Whether a transfer with this id is unfinished, so that a caller can tell a first fragment from a later one. */
    public synchronized boolean isPending(K sender, int transfer) {
        return pending.containsKey(new TransferKey<>(sender, transfer));
    }

    /** Forgets one unfinished transfer, for when a fragment of it was dropped before it got here. */
    public synchronized void abandon(K sender, int transfer) {
        drop(new TransferKey<>(sender, transfer));
    }

    /** Forgets everything one sender has unfinished, when it disconnects. */
    public synchronized void clear(K sender) {
        Sender s = senders.remove(sender);
        if (s == null) {
            return;
        }
        for (Iterator<Pending<K>> it = pending.values().iterator(); it.hasNext(); ) {
            Pending<K> p = it.next();
            if (p.sender.equals(sender)) {
                totalBytes -= p.bytes;
                it.remove();
            }
        }
    }

    /** Drops what has been unfinished too long. The channel calls this from a timer. */
    public synchronized int sweep(long nowMillis) {
        return expire(nowMillis);
    }

    public synchronized int pendingTransfers() {
        return pending.size();
    }

    public synchronized long pendingBytes() {
        return totalBytes;
    }

    public synchronized int pendingTransfers(K sender) {
        Sender s = senders.get(sender);
        return s == null ? 0 : s.transfers;
    }

    public synchronized int trackedSenders() {
        return senders.size();
    }

    public synchronized long expiredTransfers() {
        return expiredTransfers;
    }

    public synchronized long rejectedFragments() {
        return rejectedFragments;
    }

    private void reject(K sender, int transfer) {
        rejectedFragments++;
        drop(new TransferKey<>(sender, transfer));
    }

    private void drop(TransferKey<K> key) {
        Pending<K> p = pending.remove(key);
        if (p == null) {
            return;
        }
        totalBytes -= p.bytes;
        Sender s = senders.get(p.sender);
        if (s != null) {
            s.bytes -= p.bytes;
            if (--s.transfers <= 0) {
                senders.remove(p.sender);
            }
        }
    }

    private int expire(long now) {
        int dropped = 0;
        for (Iterator<Pending<K>> it = pending.values().iterator(); it.hasNext(); ) {
            Pending<K> p = it.next();
            // A clock that moved backwards never expires anything early; the list is in start order.
            if (now - p.startedAt <= TIMEOUT_MILLIS) {
                break;
            }
            it.remove();
            totalBytes -= p.bytes;
            Sender s = senders.get(p.sender);
            if (s != null) {
                s.bytes -= p.bytes;
                if (--s.transfers <= 0) {
                    senders.remove(p.sender);
                }
            }
            expiredTransfers++;
            dropped++;
        }
        return dropped;
    }
}

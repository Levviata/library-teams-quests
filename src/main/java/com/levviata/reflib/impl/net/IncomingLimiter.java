/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflib.impl.net;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Decides what the server does with traffic a client sends it, before anything is put together, decoded or scheduled.
 *
 * <p>Three things are limited, each per player, keyed by whatever identifies the player (their UUID):
 * <ol>
 *   <li><b>Frames</b>, by count and by bytes. Every fragment of a fragmented message is a frame, so splitting a message
 *       into pieces does not get around anything.</li>
 *   <li><b>Whole messages</b>, from a bucket for ordinary ones and a separate, smaller one for expensive ones. A message
 *       type may also have a bucket of its own on top of that, for an operation that is costlier or rarer still.</li>
 *   <li><b>Work waiting to run on the server thread</b>, per player and in all. This is a count, not a queue: the tasks
 *       themselves stay where the server keeps them, and a message that would push the count past its limit is refused,
 *       which is what stops a client from making the server's task list grow.</li>
 * </ol>
 *
 * <p>Nothing here limits what the server sends. State for a player is dropped by {@link #clear} when they leave, and
 * {@link #sweep} drops what has gone back to its starting state, so the map is never larger than the players online.
 * Thread safe: frames arrive on network threads, tasks finish on the server thread.
 */
public final class IncomingLimiter<K> {

    public enum Verdict { OK, RATE_LIMITED, QUEUE_FULL }

    /** A slot in the bounded work count; release it when the work has run, or was never scheduled. */
    public static final class Ticket {
        private final AtomicInteger player;
        private final AtomicInteger total;
        private boolean released;

        private Ticket(AtomicInteger player, AtomicInteger total) {
            this.player = player;
            this.total = total;
        }

        public synchronized void release() {
            if (!released) {
                released = true;
                player.decrementAndGet();
                total.decrementAndGet();
            }
        }
    }

    private static final class PlayerState {
        final TokenBucket frames;
        final TokenBucket bytes;
        final TokenBucket ordinary;
        final TokenBucket expensive;
        final Map<Integer, TokenBucket> perType = new HashMap<>();
        final AtomicInteger queued = new AtomicInteger();
        long windowStart;
        int refused;

        PlayerState(NetLimits l, long now) {
            frames = new TokenBucket(l.frameBurst, l.framesPerSecond, now);
            bytes = new TokenBucket(l.byteBurst, l.bytesPerSecond, now);
            ordinary = new TokenBucket(l.ordinaryBurst, l.ordinaryPerSecond, now);
            expensive = new TokenBucket(l.expensiveBurst, l.expensivePerSecond, now);
            windowStart = now;
        }

        boolean idle(long now) {
            return queued.get() == 0 && frames.isFull(now) && bytes.isFull(now) && ordinary.isFull(now)
                    && expensive.isFull(now) && perType.values().stream().allMatch(b -> b.isFull(now));
        }
    }

    private final NetLimits limits;
    private final Map<K, PlayerState> players = new ConcurrentHashMap<>();
    private volatile AtomicInteger queuedTotal = new AtomicInteger();

    private final AtomicInteger refusedRate = new AtomicInteger();
    private final AtomicInteger refusedQueue = new AtomicInteger();

    public IncomingLimiter(NetLimits limits) {
        this.limits = limits;
    }

    private PlayerState state(K player, long now) {
        return players.computeIfAbsent(player, k -> new PlayerState(limits, now));
    }

    /**
     * Called for every frame, first thing. A frame costs one frame token and its payload's worth of byte tokens; it is
     * taken only when both are there, so a refused frame does not also eat the budget of the next ones.
     */
    public Verdict admitFrame(K player, int payloadBytes, long now) {
        PlayerState s = state(player, now);
        synchronized (s) {
            double cost = Math.max(1, payloadBytes);
            if (!s.frames.canTake(1, now) || !s.bytes.canTake(cost, now)) {
                refuse(s, now, true);
                return Verdict.RATE_LIMITED;
            }
            s.frames.tryTake(1, now);
            s.bytes.tryTake(cost, now);
            return Verdict.OK;
        }
    }

    /**
     * Called once per message, when its first frame arrives (so a fragmented message is judged before any memory is
     * kept for it). {@code perTypeBurst <= 0} means the type has no bucket of its own.
     *
     * @param type an id for the message type, for its own bucket
     */
    public Verdict admitMessage(K player, int type, boolean expensive, int perTypeBurst, double perTypePerSecond, long now) {
        PlayerState s = state(player, now);
        synchronized (s) {
            TokenBucket own = null;
            if (perTypeBurst > 0) {
                own = s.perType.computeIfAbsent(type, t -> new TokenBucket(perTypeBurst, perTypePerSecond, now));
            }
            TokenBucket kind = expensive ? s.expensive : s.ordinary;
            if (!kind.canTake(1, now) || own != null && !own.canTake(1, now)) {
                refuse(s, now, true);
                return Verdict.RATE_LIMITED;
            }
            kind.tryTake(1, now);
            if (own != null) {
                own.tryTake(1, now);
            }
            return Verdict.OK;
        }
    }

    /** @return a ticket when there is room for one more piece of work for this player, null when there is not */
    public Ticket tryBeginTask(K player, long now) {
        PlayerState s = state(player, now);
        AtomicInteger total = queuedTotal;
        if (s.queued.incrementAndGet() > limits.maxQueuedPerPlayer) {
            s.queued.decrementAndGet();
            refusedQueue.incrementAndGet();
            synchronized (s) {
                refuse(s, now, false);
            }
            return null;
        }
        if (total.incrementAndGet() > limits.maxQueuedTotal) {
            total.decrementAndGet();
            s.queued.decrementAndGet();
            refusedQueue.incrementAndGet();
            return null;
        }
        return new Ticket(s.queued, total);
    }

    private void refuse(PlayerState s, long now, boolean rate) {
        if (rate) {
            refusedRate.incrementAndGet();
        }
        long window = limits.violationWindowSeconds * 1_000_000_000L;
        if (now - s.windowStart > window) {
            s.windowStart = now;
            s.refused = 0;
        }
        if (s.refused < Integer.MAX_VALUE) {
            s.refused++;
        }
    }

    /**
     * Whether this player has been refused so often within the window that they should be disconnected. Reports it once,
     * then starts counting again.
     */
    public boolean shouldDisconnect(K player, long now) {
        if (limits.disconnectAfterRefused <= 0) {
            return false;
        }
        PlayerState s = players.get(player);
        if (s == null) {
            return false;
        }
        synchronized (s) {
            if (now - s.windowStart <= limits.violationWindowSeconds * 1_000_000_000L
                    && s.refused >= limits.disconnectAfterRefused) {
                s.refused = 0;
                s.windowStart = now;
                return true;
            }
            return false;
        }
    }

    /** Forgets a player, when they disconnect. Work they still have waiting keeps counting until it has run. */
    public void clear(K player) {
        players.remove(player);
    }

    /**
     * Forgets everything, for when the server these tickets belonged to is gone (an integrated server that was closed)
     * and the work they stood for will never run. Tickets handed out before keep counting on the old counter.
     */
    public void reset() {
        players.clear();
        queuedTotal = new AtomicInteger();
    }

    /** Drops the state of players that are back to their starting state. Called from a timer. */
    public void sweep(long now) {
        for (Iterator<Map.Entry<K, PlayerState>> it = players.entrySet().iterator(); it.hasNext(); ) {
            PlayerState s = it.next().getValue();
            synchronized (s) {
                if (s.idle(now)) {
                    it.remove();
                }
            }
        }
    }

    public int trackedPlayers() {
        return players.size();
    }

    public int queuedTotal() {
        return queuedTotal.get();
    }

    public int queued(K player) {
        PlayerState s = players.get(player);
        return s == null ? 0 : s.queued.get();
    }

    public int refusedByRate() {
        return refusedRate.get();
    }

    public int refusedByQueue() {
        return refusedQueue.get();
    }
}

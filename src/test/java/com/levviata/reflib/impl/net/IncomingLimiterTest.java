/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflib.impl.net;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.levviata.reflib.impl.net.IncomingLimiter.Verdict;

class IncomingLimiterTest {

    private static final long SEC = 1_000_000_000L;

    private static NetLimits limits(String... kv) {
        Properties p = new Properties();
        for (int i = 0; i < kv.length; i += 2) {
            p.setProperty(kv[i], kv[i + 1]);
        }
        return NetLimits.parse(p);
    }

    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    @Test
    void burstIsAllowedThenFloodIsRefused() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits("frame_burst", "10", "frames_per_second", "5"));
        int ok = 0;
        for (int i = 0; i < 1000; i++) {
            if (l.admitFrame(alice, 10, 0) == Verdict.OK) {
                ok++;
            }
        }
        assertEquals(10, ok, "exactly the burst gets through at one instant");
        assertEquals(990, l.refusedByRate());
    }

    @Test
    void bucketRefillsAtTheConfiguredRate() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits("frame_burst", "10", "frames_per_second", "5"));
        for (int i = 0; i < 10; i++) {
            l.admitFrame(alice, 1, 0);
        }
        assertEquals(Verdict.RATE_LIMITED, l.admitFrame(alice, 1, 0));
        assertEquals(Verdict.RATE_LIMITED, l.admitFrame(alice, 1, SEC / 10), "0.5 token is not enough");
        assertEquals(Verdict.OK, l.admitFrame(alice, 1, SEC / 5 + 1), "one token after 0.2 s");
        // after a long pause the bucket is full again but never beyond its capacity
        long later = 3600 * SEC;
        int ok = 0;
        for (int i = 0; i < 100; i++) {
            if (l.admitFrame(alice, 1, later) == Verdict.OK) {
                ok++;
            }
        }
        assertEquals(10, ok);
    }

    @Test
    void sustainedRateIsHeldOverTime() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits("frame_burst", "10", "frames_per_second", "20"));
        int ok = 0;
        // 1000 attempts per second for 10 s
        for (int i = 0; i < 10_000; i++) {
            if (l.admitFrame(alice, 1, i * (SEC / 1000)) == Verdict.OK) {
                ok++;
            }
        }
        assertTrue(ok <= 10 + 20 * 10 + 1, "no more than burst + rate*time, got " + ok);
        assertTrue(ok >= 20 * 10, "and a flooder still gets its fair rate, got " + ok);
    }

    @Test
    void bytesAreLimitedIndependentlyOfFrameCount() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits("byte_burst", "100000", "bytes_per_second", "1024"));
        int ok = 0;
        for (int i = 0; i < 20; i++) {
            if (l.admitFrame(alice, 28_000, 0) == Verdict.OK) {
                ok++;
            }
        }
        assertEquals(3, ok, "100 000 bytes of burst is three 28 000-byte frames");
    }

    @Test
    void refusedFrameDoesNotConsumeBudgetOfTheOtherBucket() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits("frame_burst", "5", "byte_burst", "28000", "bytes_per_second", "1024"));
        assertEquals(Verdict.OK, l.admitFrame(alice, 20_000, 0)); // 8 000 bytes and 4 frames left
        for (int i = 0; i < 99; i++) {
            assertEquals(Verdict.RATE_LIMITED, l.admitFrame(alice, 20_000, 0));
        }
        // had the refused frames eaten frame tokens, these four would not get through
        for (int i = 0; i < 4; i++) {
            assertEquals(Verdict.OK, l.admitFrame(alice, 2_000, 0));
        }
    }

    @Test
    void fragmentedTrafficCountsEveryFragment() {
        // a 5 MB message is ~180 fragments; it cannot be sent through a 120-frame burst in one go
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits());
        int ok = 0;
        for (int i = 0; i < 180; i++) {
            if (l.admitFrame(alice, 28_000, 0) == Verdict.OK) {
                ok++;
            }
        }
        assertTrue(ok < 180, "fragments are not free");
        assertTrue(ok <= 37, "and the byte budget (1 MiB) bites first: " + ok);
    }

    @Test
    void playersAreIsolated() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits("frame_burst", "5", "frames_per_second", "1"));
        for (int i = 0; i < 100; i++) {
            l.admitFrame(alice, 1, 0);
        }
        assertEquals(Verdict.RATE_LIMITED, l.admitFrame(alice, 1, 0));
        for (int i = 0; i < 5; i++) {
            assertEquals(Verdict.OK, l.admitFrame(bob, 1, 0), "bob is untouched by alice's flood");
        }
    }

    @Test
    void ordinaryAndExpensiveHaveSeparateBudgets() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits("ordinary_burst", "5", "expensive_burst", "2"));
        for (int i = 0; i < 2; i++) {
            assertEquals(Verdict.OK, l.admitMessage(alice, 1, true, 0, 0, 0));
        }
        assertEquals(Verdict.RATE_LIMITED, l.admitMessage(alice, 1, true, 0, 0, 0));
        for (int i = 0; i < 5; i++) {
            assertEquals(Verdict.OK, l.admitMessage(alice, 2, false, 0, 0, 0), "ordinary still has its own budget");
        }
        assertEquals(Verdict.RATE_LIMITED, l.admitMessage(alice, 2, false, 0, 0, 0));
    }

    @Test
    void perTypeBucketIsTighterThanTheClassBucket() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits("ordinary_burst", "50"));
        assertEquals(Verdict.OK, l.admitMessage(alice, 9, false, 2, 0.1, 0));
        assertEquals(Verdict.OK, l.admitMessage(alice, 9, false, 2, 0.1, 0));
        assertEquals(Verdict.RATE_LIMITED, l.admitMessage(alice, 9, false, 2, 0.1, 0));
        // a refusal by the type's bucket did not spend the shared one
        for (int i = 0; i < 48; i++) {
            assertEquals(Verdict.OK, l.admitMessage(alice, 3, false, 0, 0, 0));
        }
        assertEquals(Verdict.OK, l.admitMessage(alice, 9, false, 2, 0.1, 11 * SEC), "the type's bucket refills");
    }

    @Test
    void queueIsBoundedPerPlayerAndInAll() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits("max_queued_per_player", "3", "max_queued_total", "5"));
        List<IncomingLimiter.Ticket> held = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            held.add(l.tryBeginTask(alice, 0));
            assertNotNull(held.get(i));
        }
        assertNull(l.tryBeginTask(alice, 0), "alice is at her limit");
        held.add(l.tryBeginTask(bob, 0));
        held.add(l.tryBeginTask(bob, 0));
        assertEquals(5, l.queuedTotal());
        assertNull(l.tryBeginTask(bob, 0), "bob has room of his own, but the global queue is full");
        assertEquals(2, l.queued(bob), "a refusal does not leave a slot taken");
        assertEquals(5, l.queuedTotal());
    }

    @Test
    void queueRecoversWhenWorkRuns() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits("max_queued_per_player", "2", "max_queued_total", "2"));
        IncomingLimiter.Ticket a = l.tryBeginTask(alice, 0);
        IncomingLimiter.Ticket b = l.tryBeginTask(alice, 0);
        assertNull(l.tryBeginTask(alice, 0));
        a.release();
        a.release(); // releasing twice must not give back two slots
        assertEquals(1, l.queuedTotal());
        assertNotNull(l.tryBeginTask(alice, 0));
        assertNull(l.tryBeginTask(alice, 0));
        b.release();
        assertEquals(1, l.queuedTotal());
    }

    @Test
    void workFinishingAfterDisconnectDoesNotCorruptTheNextSession() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits("max_queued_per_player", "2"));
        IncomingLimiter.Ticket old = l.tryBeginTask(alice, 0);
        l.clear(alice);
        IncomingLimiter.Ticket fresh = l.tryBeginTask(alice, 0);
        old.release();
        assertEquals(1, l.queued(alice), "the new session's count is its own");
        assertEquals(1, l.queuedTotal());
        fresh.release();
        assertEquals(0, l.queuedTotal());
    }

    @Test
    void resetForgetsLostWork() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits("max_queued_total", "2"));
        l.tryBeginTask(alice, 0);
        l.tryBeginTask(bob, 0);
        assertNull(l.tryBeginTask(UUID.randomUUID(), 0));
        l.reset();
        assertNotNull(l.tryBeginTask(alice, 0), "a closed integrated server cannot leave the queue full forever");
        assertEquals(0, l.trackedPlayers() - 1);
    }

    @Test
    void clearAndSweepBoundTheTrackedState() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits());
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            UUID id = UUID.randomUUID();
            ids.add(id);
            l.admitFrame(id, 1, 0);
        }
        assertEquals(5000, l.trackedPlayers());
        for (int i = 0; i < 2500; i++) {
            l.clear(ids.get(i));
        }
        assertEquals(2500, l.trackedPlayers());
        l.sweep(3600 * SEC); // everyone's buckets are full again
        assertEquals(0, l.trackedPlayers());
    }

    @Test
    void sweepKeepsPlayersWithWorkWaiting() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits());
        IncomingLimiter.Ticket t = l.tryBeginTask(alice, 0);
        l.sweep(3600 * SEC);
        assertEquals(1, l.trackedPlayers());
        t.release();
        l.sweep(3600 * SEC);
        assertEquals(0, l.trackedPlayers());
    }

    @Test
    void repeatedConnectDisconnectCyclesLeaveNothingBehind() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits());
        for (int i = 0; i < 20_000; i++) {
            UUID id = UUID.randomUUID();
            l.admitFrame(id, 100, i);
            l.admitMessage(id, 1, true, 3, 1, i);
            IncomingLimiter.Ticket t = l.tryBeginTask(id, i);
            t.release();
            l.clear(id);
        }
        assertEquals(0, l.trackedPlayers());
        assertEquals(0, l.queuedTotal());
    }

    @Test
    void persistentFlooderIsFlaggedForDisconnectOnce() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits("frame_burst", "1", "frames_per_second", "0.1",
                "disconnect_after_refused", "100", "violation_window_seconds", "10"));
        l.admitFrame(alice, 1, 0);
        for (int i = 0; i < 99; i++) {
            l.admitFrame(alice, 1, 0);
        }
        assertFalse(l.shouldDisconnect(alice, 0));
        l.admitFrame(alice, 1, 0);
        assertTrue(l.shouldDisconnect(alice, 0));
        assertFalse(l.shouldDisconnect(alice, 0), "reported once, then counting starts over");
    }

    @Test
    void slowRefusalsOutsideTheWindowNeverDisconnect() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits("frame_burst", "1", "frames_per_second", "0.01",
                "disconnect_after_refused", "5", "violation_window_seconds", "10"));
        l.admitFrame(alice, 1, 0);
        for (int i = 1; i <= 50; i++) {
            l.admitFrame(alice, 1, i * 20 * SEC); // one refusal per 20 s
            assertFalse(l.shouldDisconnect(alice, i * 20 * SEC));
        }
    }

    @Test
    void disconnectCanBeSwitchedOff() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits("frame_burst", "1", "disconnect_after_refused", "0"));
        for (int i = 0; i < 10_000; i++) {
            l.admitFrame(alice, 1, 0);
        }
        assertFalse(l.shouldDisconnect(alice, 0));
    }

    @Test
    void floodThenRecoveryRestoresNormalService() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits("frame_burst", "10", "frames_per_second", "10"));
        for (int i = 0; i < 5000; i++) {
            l.admitFrame(alice, 1, 0);
        }
        assertEquals(Verdict.RATE_LIMITED, l.admitFrame(alice, 1, 0));
        assertEquals(Verdict.OK, l.admitFrame(alice, 1, 2 * SEC), "a quiet player is served again");
    }

    @Test
    void clockGoingBackwardsNeverGrantsExtraTokens() {
        IncomingLimiter<UUID> l = new IncomingLimiter<>(limits("frame_burst", "3", "frames_per_second", "1"));
        for (int i = 0; i < 3; i++) {
            l.admitFrame(alice, 1, 100 * SEC);
        }
        assertEquals(Verdict.RATE_LIMITED, l.admitFrame(alice, 1, 50 * SEC));
        assertEquals(Verdict.RATE_LIMITED, l.admitFrame(alice, 1, 50 * SEC));
    }

    @Test
    void settingsOutOfRangeKeepTheirDefaults() {
        NetLimits d = NetLimits.defaults();
        NetLimits bad = limits("frame_burst", "-5", "frames_per_second", "abc", "max_queued_total", "0",
                "byte_burst", "1", "expensive_per_second", "NaN");
        assertEquals(d.frameBurst, bad.frameBurst);
        assertEquals(d.framesPerSecond, bad.framesPerSecond);
        assertEquals(d.maxQueuedTotal, bad.maxQueuedTotal);
        assertEquals(d.byteBurst, bad.byteBurst);
        assertEquals(d.expensivePerSecond, bad.expensivePerSecond);
        assertEquals(1024L * 16 * 1024, d.maxBytesPerSender);
    }

    @Test
    void logThrottleLetsOneThroughPerIntervalAndCountsTheRest() {
        LogThrottle t = new LogThrottle(30);
        assertEquals(0, t.admit(0));
        for (int i = 0; i < 1000; i++) {
            assertEquals(-1, t.admit(SEC));
        }
        assertEquals(1000, t.admit(31 * SEC));
        assertEquals(-1, t.admit(32 * SEC));
    }
}

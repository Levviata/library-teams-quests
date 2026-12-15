/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflib.impl.net;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** The memory a sender can make the reassembler hold, and how it is given back. */
class ReassemblerLimitsTest {

    private static final int FRAG = NetLimits.MAX_FRAGMENT_BYTES;

    /** 40 fragments of up to 28 000 bytes per message, 100 000 bytes per sender, 300 000 in all, 6 transfers in all. */
    private Reassembler<String> small() {
        return new Reassembler<>(40, FRAG * 40, FRAG, 6, 100_000, 300_000);
    }

    private static byte[] bytes(int n) {
        return new byte[n];
    }

    @Test
    void maximumSizeFragmentsAreAcceptedAndReassemble() {
        Reassembler<String> r = small();
        assertNull(r.accept("a", 1, 0, 2, bytes(FRAG), 0));
        byte[] whole = r.accept("a", 1, 1, 2, bytes(FRAG), 0);
        assertEquals(2 * FRAG, whole.length);
        assertEquals(0, r.pendingTransfers());
        assertEquals(0, r.pendingBytes());
        assertEquals(0, r.trackedSenders());
    }

    @Test
    void fragmentOneByteOverTheFragmentLimitIsRefusedAndNothingStaysBehind() {
        Reassembler<String> r = small();
        assertNull(r.accept("a", 1, 0, 3, bytes(10), 0));
        assertThrows(IllegalArgumentException.class, () -> r.accept("a", 1, 1, 3, bytes(FRAG + 1), 0));
        assertEquals(0, r.pendingTransfers(), "the transfer the oversized fragment belonged to is dropped");
        assertEquals(0, r.pendingBytes());
        // also when it is the only fragment of its message
        assertThrows(IllegalArgumentException.class, () -> r.accept("a", 2, 0, 1, bytes(FRAG + 1), 0));
    }

    @Test
    void reconstructedMessageOverTheLimitIsRefused() {
        Reassembler<String> r = new Reassembler<>(10, FRAG + 10, FRAG, 6, 1_000_000, 1_000_000);
        assertNull(r.accept("a", 1, 0, 2, bytes(FRAG), 0));
        assertThrows(IllegalArgumentException.class, () -> r.accept("a", 1, 1, 2, bytes(11), 0));
        assertEquals(0, r.pendingBytes());
    }

    @Test
    void aTypeWithSmallerLimitIsHeldToIt() {
        Reassembler<String> r = small();
        // a message type that may be 100 bytes cannot announce 3 fragments, nor send 101 bytes in one
        assertThrows(IllegalArgumentException.class, () -> r.accept("a", 1, 7, 100, 0, 3, bytes(10), 0));
        assertThrows(IllegalArgumentException.class, () -> r.accept("a", 2, 7, 100, 0, 1, bytes(101), 0));
        assertNotNull(r.accept("a", 3, 7, 100, 0, 1, bytes(100), 0));
        assertEquals(0, r.pendingTransfers());
    }

    @Test
    void messageTypeCannotChangeMidTransfer() {
        Reassembler<String> r = small();
        assertNull(r.accept("a", 1, 3, FRAG * 40, 0, 2, bytes(5), 0));
        assertThrows(IllegalArgumentException.class, () -> r.accept("a", 1, 4, FRAG * 40, 1, 2, bytes(5), 0));
        assertEquals(0, r.pendingTransfers());
    }

    @Test
    void duplicateFragmentDropsTheTransfer() {
        Reassembler<String> r = small();
        r.accept("a", 1, 0, 3, bytes(10), 0);
        assertThrows(IllegalArgumentException.class, () -> r.accept("a", 1, 0, 3, bytes(10), 0));
        assertEquals(0, r.pendingTransfers());
        assertEquals(0, r.pendingBytes());
    }

    @Test
    void changedFragmentCountDropsTheTransfer() {
        Reassembler<String> r = small();
        r.accept("a", 1, 0, 3, bytes(10), 0);
        assertThrows(IllegalArgumentException.class, () -> r.accept("a", 1, 1, 4, bytes(10), 0));
        assertEquals(0, r.pendingTransfers());
        assertEquals(0, r.pendingBytes());
    }

    @Test
    void malformedSequencesNeverLeaveAccountingBehind() {
        Reassembler<String> r = small();
        for (int i = 0; i < 50; i++) {
            final int t = i;
            r.accept("a", t, 0, 3, bytes(10), 0);
            assertThrows(IllegalArgumentException.class, () -> r.accept("a", t, 5, 3, bytes(1), 0)); // index outside
            assertThrows(IllegalArgumentException.class, () -> r.accept("a", t, -1, 3, bytes(1), 0));
            assertThrows(IllegalArgumentException.class, () -> r.accept("a", t, 0, 0, bytes(1), 0));  // zero count
            assertEquals(0, r.pendingTransfers());
            assertEquals(0, r.pendingBytes());
        }
        assertEquals(0, r.trackedSenders());
    }

    @Test
    void outOfOrderFragmentsStillCompleteTheSameTransfer() {
        Reassembler<String> r = small();
        assertNull(r.accept("a", 9, 2, 3, new byte[] {5}, 0));
        assertNull(r.accept("a", 9, 0, 3, new byte[] {1, 2}, 0));
        assertArrayEquals(new byte[] {1, 2, 3, 4, 5}, r.accept("a", 9, 1, 3, new byte[] {3, 4}, 0));
    }

    @Test
    void perSenderPendingTransferLimit() {
        Reassembler<String> r = small();
        for (int t = 0; t < Reassembler.MAX_PENDING_PER_SENDER; t++) {
            r.accept("a", t, 0, 2, bytes(1), 0);
        }
        assertThrows(IllegalArgumentException.class, () -> r.accept("a", 99, 0, 2, bytes(1), 0));
        // another sender is not affected
        assertDoesNotThrow(() -> r.accept("b", 99, 0, 2, bytes(1), 0));
    }

    @Test
    void perSenderByteBudgetHoldsAcrossTransfers() {
        Reassembler<String> r = small();
        // 3 transfers x 28 000 = 84 000 held; a fourth would take the sender past 100 000
        for (int t = 0; t < 3; t++) {
            r.accept("a", t, 0, 3, bytes(FRAG), 0);
        }
        assertEquals(3 * FRAG, r.pendingBytes());
        assertThrows(IllegalArgumentException.class, () -> r.accept("a", 3, 0, 3, bytes(FRAG), 0));
        assertEquals(3 * FRAG, r.pendingBytes(), "the refused transfer holds nothing");
        // the same sender can still finish what it started
        assertNull(r.accept("a", 0, 1, 3, bytes(10), 0));
    }

    @Test
    void globalPendingTransferLimitAcrossSenders() {
        Reassembler<String> r = small();
        // 6 transfers in all, 3 senders x 2 transfers
        for (int s = 0; s < 3; s++) {
            for (int t = 0; t < 2; t++) {
                r.accept("s" + s, t, 0, 2, bytes(1), 0);
            }
        }
        assertEquals(6, r.pendingTransfers());
        assertThrows(IllegalArgumentException.class, () -> r.accept("late", 1, 0, 2, bytes(1), 0));
        assertEquals(6, r.pendingTransfers());
    }

    @Test
    void globalMemoryBudgetIsEnforcedAcrossSenders() {
        // 300 000 in all: ten senders of 28 000 fit (280 000), the eleventh would not
        Reassembler<String> r = new Reassembler<>(40, FRAG * 40, FRAG, 100, 100_000, 300_000);
        for (int s = 0; s < 10; s++) {
            r.accept("s" + s, 1, 0, 2, bytes(FRAG), 0);
        }
        assertEquals(10L * FRAG, r.pendingBytes());
        assertThrows(IllegalArgumentException.class, () -> r.accept("s10", 1, 0, 2, bytes(FRAG), 0));
        assertEquals(10L * FRAG, r.pendingBytes());
        // memory comes back when a sender leaves
        r.clear("s0");
        assertDoesNotThrow(() -> r.accept("s10", 1, 0, 2, bytes(FRAG), 0));
    }

    @Test
    void multipleSimultaneousSendersFinishIndependently() {
        Reassembler<String> r = small();
        for (int s = 0; s < 5; s++) {
            r.accept("s" + s, 1, 0, 2, new byte[] {(byte) s}, 0);
        }
        for (int s = 4; s >= 0; s--) {
            byte[] whole = r.accept("s" + s, 1, 1, 2, new byte[] {(byte) (s + 10)}, 0);
            assertArrayEquals(new byte[] {(byte) s, (byte) (s + 10)}, whole);
        }
        assertEquals(0, r.pendingTransfers());
        assertEquals(0, r.trackedSenders());
    }

    @Test
    void expiredTransfersAreDroppedByAnotherSendersTraffic() {
        Reassembler<String> r = small();
        r.accept("victim", 1, 0, 2, bytes(FRAG), 0);
        assertEquals(FRAG, r.pendingBytes());
        // nothing from "victim" arrives again, but "other" does
        r.accept("other", 1, 0, 1, bytes(1), Reassembler.TIMEOUT_MILLIS + 1);
        assertEquals(0, r.pendingBytes());
        assertEquals(1, r.expiredTransfers());
        assertEquals(0, r.trackedSenders());
    }

    @Test
    void sweepExpiresWithoutAnyTraffic() {
        Reassembler<String> r = small();
        r.accept("a", 1, 0, 2, bytes(10), 1000);
        r.accept("a", 2, 0, 2, bytes(10), 2000);
        assertEquals(0, r.sweep(1000 + Reassembler.TIMEOUT_MILLIS), "not yet: the limit is exclusive");
        assertEquals(1, r.sweep(1000 + Reassembler.TIMEOUT_MILLIS + 1));
        assertEquals(1, r.pendingTransfers());
        assertEquals(1, r.sweep(2000 + Reassembler.TIMEOUT_MILLIS + 1));
        assertEquals(0, r.pendingTransfers());
        assertEquals(0, r.pendingBytes());
    }

    @Test
    void expiredTransfersFreeTheirSlotsForNewOnes() {
        Reassembler<String> r = small();
        for (int t = 0; t < Reassembler.MAX_PENDING_PER_SENDER; t++) {
            r.accept("a", t, 0, 2, bytes(1), 0);
        }
        assertDoesNotThrow(() -> r.accept("a", 100, 0, 2, bytes(1), Reassembler.TIMEOUT_MILLIS + 1));
        assertEquals(1, r.pendingTransfers("a"));
    }

    @Test
    void lateFragmentOfExpiredTransferStartsFreshAndCannotComplete() {
        Reassembler<String> r = small();
        r.accept("a", 1, 0, 2, bytes(5), 0);
        assertNull(r.accept("a", 1, 1, 2, bytes(5), Reassembler.TIMEOUT_MILLIS + 1),
                "the first half expired, so this one starts a new transfer instead of completing the old one");
        assertEquals(1, r.pendingTransfers());
    }

    @Test
    void disconnectCleanupReleasesEverythingOfThatSender() {
        Reassembler<String> r = small();
        r.accept("a", 1, 0, 2, bytes(1000), 0);
        r.accept("a", 2, 0, 2, bytes(1000), 0);
        r.accept("b", 1, 0, 2, bytes(500), 0);
        r.clear("a");
        assertEquals(500, r.pendingBytes());
        assertEquals(1, r.pendingTransfers());
        assertEquals(0, r.pendingTransfers("a"));
        assertEquals(1, r.trackedSenders());
        r.clear("never-seen"); // harmless
    }

    @Test
    void abandonReleasesOneTransfer() {
        Reassembler<String> r = small();
        r.accept("a", 1, 0, 2, bytes(1000), 0);
        r.accept("a", 2, 0, 2, bytes(1000), 0);
        assertTrue(r.isPending("a", 1));
        r.abandon("a", 1);
        assertFalse(r.isPending("a", 1));
        assertEquals(1000, r.pendingBytes());
        r.abandon("a", 1); // twice is harmless
    }

    @Test
    void byteCountsDoNotOverflowWithHugeConfiguredBudgets() {
        // limits above Integer.MAX_VALUE bytes in total must not wrap around
        Reassembler<String> r = new Reassembler<>(100_000, Integer.MAX_VALUE, FRAG, 100_000, Long.MAX_VALUE / 2, Long.MAX_VALUE / 2);
        for (int t = 0; t < 4; t++) {
            r.accept("a", t, 0, 2, bytes(FRAG), 0);
        }
        assertEquals(4L * FRAG, r.pendingBytes());
        assertTrue(r.pendingBytes() > 0);
    }

    @Test
    void floodOfAbandonedTransfersStaysWithinTheBudgets() {
        Reassembler<String> r = small();
        long now = 0;
        for (int i = 0; i < 20_000; i++) {
            try {
                r.accept("flooder" + (i % 50), i, 0, 4, bytes(FRAG), now);
            } catch (IllegalArgumentException expected) {
                // refused: over a budget
            }
            now += 10; // 20 000 attempts over 200 s
            assertTrue(r.pendingBytes() <= 300_000, "global budget held at attempt " + i);
            assertTrue(r.pendingTransfers() <= 6, "transfer budget held at attempt " + i);
        }
        assertTrue(r.rejectedFragments() > 0);
        r.sweep(now + Reassembler.TIMEOUT_MILLIS + 1);
        assertEquals(0, r.pendingBytes());
        assertEquals(0, r.trackedSenders());
    }
}

/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.RewardQueue.Held;
import com.levviata.reflibquests.model.RewardQueue.State;

/** The held-reward queue as a delivery journal: what a crash at each step leaves, and that nothing is dropped or doubled. */
class RewardJournalTest {

    @TempDir
    Path folder;

    private final List<String> errors = new ArrayList<>();
    private final UUID player = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private final UUID red = UUID.randomUUID();
    private final UUID blue = UUID.randomUUID();

    /** A server start: everything in memory is new, only the files remain. */
    private RewardQueue restart() {
        return new RewardQueue(new PlayerTags(folder, errors::add), 100, errors::add);
    }

    private static DataNode.Compound leaf(String id) {
        return DataNode.Compound.empty().with("id", id).with("type", "xp").with("params", DataNode.Compound.empty().with("xp", 1));
    }

    @Test
    void entryStaysOnDiskUntilItIsFinished() {
        RewardQueue q = restart();
        assertTrue(q.add(player, new Held(red, "r1", -1)));
        Held doing = restart().begin(player, restart().of(player).get(0));
        assertNotNull(doing);
        assertEquals(State.DELIVERING, doing.state());
        assertEquals(1, doing.attempts());
        // the grant happens here; the process dies before finish()
        assertEquals(1, restart().of(player).size(), "an interrupted delivery is still on disk");
        assertEquals(State.DELIVERING, restart().of(player).get(0).state());
    }

    @Test
    void crashBeforeTheGrantIsRecoveredAndGivenAgain() {
        restart().add(player, new Held(red, "r1", -1));
        RewardQueue q = restart();
        q.begin(player, q.of(player).get(0));
        // crash, restart
        RewardQueue after = restart();
        List<Held> found = after.recover(player, h -> true);
        assertEquals(1, found.size());
        assertEquals(State.QUEUED, after.of(player).get(0).state());
        assertEquals(1, after.queued(player, red).size(), "it is offered for delivery again");
        assertEquals(1, after.of(player).get(0).attempts(), "and remembers it was tried");
    }

    @Test
    void crashAfterTheGrantAndFinishLeavesNothingToRepeat() {
        restart().add(player, new Held(red, "r1", -1));
        RewardQueue q = restart();
        Held doing = q.begin(player, q.of(player).get(0));
        assertTrue(q.finish(player, doing));
        RewardQueue after = restart();
        assertTrue(after.of(player).isEmpty());
        assertTrue(after.recover(player, h -> true).isEmpty(), "nothing was in flight, so nothing is redelivered");
        assertTrue(after.queued(player, red).isEmpty());
    }

    @Test
    void aRewardWithSideEffectsIsKeptInDoubtNotRunAgainAndNotDropped() {
        restart().add(player, new Held(red, "cmd", -1));
        RewardQueue q = restart();
        q.begin(player, q.of(player).get(0));
        RewardQueue after = restart();
        after.recover(player, h -> false);
        assertEquals(State.IN_DOUBT, after.of(player).get(0).state());
        assertTrue(after.queued(player, red).isEmpty(), "never offered for delivery on its own");
        assertEquals(1, restart().of(player).size(), "and not dropped either");
        // an operator decides
        assertEquals(1, restart().resolveInDoubt(player, true));
        assertEquals(State.QUEUED, restart().of(player).get(0).state());
    }

    @Test
    void anOperatorCanLetAnInDoubtRewardGo() {
        restart().add(player, new Held(red, "cmd", -1));
        RewardQueue q = restart();
        q.begin(player, q.of(player).get(0));
        restart().recover(player, h -> false);
        assertEquals(1, restart().resolveInDoubt(player, false));
        assertTrue(restart().of(player).isEmpty());
        assertEquals(0, restart().resolveInDoubt(player, false));
    }

    @Test
    void aFailedGrantReturnsTheEntryToTheQueueWithItsAttempts() {
        restart().add(player, new Held(red, "r1", -1));
        RewardQueue q = restart();
        Held doing = q.begin(player, q.of(player).get(0));
        assertTrue(q.release(player, doing));
        Held again = restart().of(player).get(0);
        assertEquals(State.QUEUED, again.state());
        assertEquals(1, again.attempts());
        Held second = restart().begin(player, again);
        assertEquals(2, second.attempts());
    }

    @Test
    void anEntryAlreadyBeingDeliveredCannotBeBegunTwice() {
        RewardQueue q = restart();
        q.add(player, new Held(red, "r1", -1));
        Held first = q.begin(player, q.of(player).get(0));
        assertNotNull(first);
        assertNull(q.begin(player, first), "a second delivery of the same entry cannot start");
    }

    @Test
    void begunEntryThatIsGoneCannotBeBegun() {
        RewardQueue q = restart();
        q.add(player, new Held(red, "r1", -1));
        Held entry = q.of(player).get(0);
        q.cancel(red, Set.of("r1"));
        assertNull(q.begin(player, entry));
    }

    @Test
    void partialDeliveryKeepsOnlyTheFailedPartsInOneStep() {
        RewardQueue q = restart();
        q.add(player, new Held(red, "table", -1));
        Held doing = q.begin(player, q.of(player).get(0));
        // three parts were given; two were not
        assertTrue(q.replace(player, doing, List.of(Held.leaf(red, "table", leaf("b")), Held.leaf(red, "table", leaf("d")))));
        List<Held> left = restart().of(player);
        assertEquals(2, left.size());
        assertTrue(left.stream().allMatch(h -> h.state() == State.QUEUED && h.leaf() != null));
        assertEquals(List.of("b", "d"), left.stream().map(h -> h.leaf().getString("id", "")).toList());
        assertTrue(left.stream().noneMatch(h -> h.leaf() == null), "the whole table is not queued again");
    }

    @Test
    void leavesKeepTheirTeamAndTheParentRewardForCancelling() {
        RewardQueue q = restart();
        q.add(player, Held.leaf(red, "table", leaf("a")));
        q.add(player, Held.leaf(blue, "table", leaf("b")));
        assertEquals(1, restart().queued(player, red).size());
        restart().cancel(red, Set.of("table"));
        assertTrue(restart().of(player, red).isEmpty());
        assertEquals(1, restart().of(player, blue).size(), "another team's entry is untouched");
    }

    @Test
    void cancelAlsoRemovesAnInterruptedEntry() {
        RewardQueue q = restart();
        q.add(player, new Held(red, "r1", -1));
        q.begin(player, q.of(player).get(0));
        restart().cancel(red, Set.of("r1"));
        assertTrue(restart().of(player).isEmpty());
    }

    @Test
    void cancelDoesNotKeepEveryPlayersFileInMemory() {
        PlayerTags tags = new PlayerTags(folder, errors::add);
        RewardQueue q = new RewardQueue(tags, 100, errors::add);
        List<UUID> many = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            UUID id = UUID.randomUUID();
            many.add(id);
            q.add(id, new Held(red, "r", -1));
        }
        for (UUID id : many) {
            tags.unload(id);
        }
        PlayerTags fresh = new PlayerTags(folder, errors::add);
        new RewardQueue(fresh, 100, errors::add).cancel(red, Set.of("r"));
        assertTrue(many.stream().noneMatch(fresh::isLoaded), "players that were not online are not left loaded");
        assertTrue(new RewardQueue(new PlayerTags(folder, errors::add), 100, errors::add).of(many.get(0)).isEmpty());
    }

    @Test
    void sameRewardHeldTwiceForARepeatedQuestKeepsBothAndRemovesOneAtATime() {
        RewardQueue q = restart();
        q.add(player, new Held(red, "r1", -1));
        q.add(player, new Held(red, "r1", -1));
        List<Held> two = restart().of(player);
        assertEquals(2, two.size());
        assertNotEquals(two.get(0).id(), two.get(1).id());
        assertTrue(restart().remove(player, two.get(0)));
        assertEquals(1, restart().of(player).size());
        assertEquals(two.get(1).id(), restart().of(player).get(0).id());
    }

    @Test
    void entriesFromBeforeJournalsGetTheSameIdEveryTimeTheyAreRead() throws Exception {
        PlayerTags tags = new PlayerTags(folder, errors::add);
        DataNode.Compound old = DataNode.Compound.empty().with("team", red.toString()).with("reward", "r1").with("choice", -1);
        tags.set(player, RewardQueue.KEY, new DataNode.Lst(List.of(old, old)));
        List<Held> a = restart().of(player);
        List<Held> b = restart().of(player);
        assertEquals(2, a.size());
        assertEquals(a.stream().map(Held::id).toList(), b.stream().map(Held::id).toList());
        assertNotEquals(a.get(0).id(), a.get(1).id());
        assertTrue(a.stream().allMatch(h -> h.state() == State.QUEUED && h.leaf() == null));
        assertTrue(restart().begin(player, a.get(1)) != null, "and they can be delivered like any other");
    }

    @Test
    void repeatedIdsInAFileAreMadeUniqueNotMerged() {
        PlayerTags tags = new PlayerTags(folder, errors::add);
        DataNode.Compound c = DataNode.Compound.empty().with("team", red.toString()).with("reward", "r1").with("choice", -1)
                .with("id", "same").with("state", "QUEUED").with("attempts", 0);
        tags.set(player, RewardQueue.KEY, new DataNode.Lst(List.of(c, c)));
        List<Held> loaded = restart().of(player);
        assertEquals(2, loaded.size());
        assertNotEquals(loaded.get(0).id(), loaded.get(1).id());
    }

    @Test
    void damagedEntriesAreKeptWhenTheListIsWrittenAgain() {
        PlayerTags tags = new PlayerTags(folder, errors::add);
        DataNode.Compound good = DataNode.Compound.empty().with("team", red.toString()).with("reward", "r1").with("choice", -1);
        DataNode.Compound badTeam = DataNode.Compound.empty().with("team", "not-a-uuid").with("reward", "r2").with("choice", -1);
        DataNode.Compound badState = DataNode.Compound.empty().with("team", red.toString()).with("reward", "r3").with("state", "???");
        tags.set(player, RewardQueue.KEY, new DataNode.Lst(List.of(badTeam, good, badState, new DataNode.Str("junk"))));
        RewardQueue q = restart();
        assertEquals(1, q.of(player).size());
        assertTrue(q.add(player, new Held(blue, "r9", -1)));
        Held first = q.of(player).get(0);
        q.finish(player, q.begin(player, first));
        List<DataNode> raw = new PlayerTags(folder, errors::add).all(player).getList(RewardQueue.KEY);
        assertTrue(raw.contains(badTeam) && raw.contains(badState) && raw.contains(new DataNode.Str("junk")),
                "what could not be read was written back exactly as it was");
        assertEquals(1, errors.stream().filter(e -> e.contains("cannot be read")).count(), "reported once, not on every read");
    }

    @Test
    void aFullQueueRefusesNewEntriesInsteadOfDroppingOldOnes() {
        RewardQueue q = new RewardQueue(new PlayerTags(folder, errors::add), 3, errors::add);
        for (int i = 0; i < 3; i++) {
            assertTrue(q.add(player, new Held(red, "r" + i, -1)));
        }
        assertFalse(q.add(player, new Held(red, "extra", -1)));
        assertEquals(List.of("r0", "r1", "r2"), q.of(player).stream().map(Held::reward).toList());
        // damaged entries take room too: they are kept, so they count
        q.finish(player, q.of(player).get(0));
        assertTrue(q.add(player, new Held(red, "extra", -1)));
    }

    @Test
    void anAbsurdlyLongListIsKeptNotParsedAwayOrExpanded() {
        PlayerTags tags = new PlayerTags(folder, errors::add);
        List<DataNode> many = new ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            many.add(DataNode.Compound.empty().with("team", red.toString()).with("reward", "r" + i).with("choice", -1));
        }
        tags.set(player, RewardQueue.KEY, new DataNode.Lst(many));
        RewardQueue q = new RewardQueue(new PlayerTags(folder, errors::add), 10, errors::add); // reads at most 40
        assertEquals(40, q.of(player).size());
        assertFalse(q.add(player, new Held(red, "x", -1)));
        assertEquals(1000, q.size(player));
        q.finish(player, q.of(player).get(0));
        assertEquals(999, new PlayerTags(folder, errors::add).all(player).getList(RewardQueue.KEY).size(), "nothing else was lost");
    }

    @Test
    void aCorruptPlayerFileDoesNotStopOthersFromLoading() throws Exception {
        restart().add(player, new Held(red, "r1", -1));
        restart().add(other, new Held(red, "r2", -1));
        restart().add(player, new Held(red, "r1b", -1)); // a second write, so that the first version becomes the .bak
        Files.writeString(folder.resolve(player + ".snbt"), "{ broken");
        RewardQueue q = restart();
        assertEquals(1, q.of(other).size());
        assertEquals(List.of("r2"), q.of(other).stream().map(Held::reward).toList());
        // player's file is moved aside, and the previous version (still holding the entry) is used
        assertEquals(List.of("r1"), q.of(player).stream().map(Held::reward).toList(), "the previous version is used");
        assertTrue(Files.exists(folder.resolve(player + ".snbt.broken")));
    }

    @Test
    void repeatedBreakageKeepsEveryDamagedFile() throws Exception {
        for (int i = 0; i < 3; i++) {
            restart().add(player, new Held(red, "r" + i, -1));
            Files.writeString(folder.resolve(player + ".snbt"), "{ broken " + i);
            restart().of(player);
        }
        long broken;
        try (var s = Files.list(folder)) {
            broken = s.filter(p -> p.getFileName().toString().contains(".broken")).count();
        }
        assertEquals(3, broken, "an earlier damaged file is never written over");
    }

    @Test
    void reconnectingPlayerStillHasTheirQueue() {
        PlayerTags tags = new PlayerTags(folder, errors::add);
        RewardQueue q = new RewardQueue(tags, 100, errors::add);
        q.add(player, new Held(red, "r1", 2));
        tags.unload(player); // logout
        assertEquals(List.of(new Held(red, "r1", 2)), q.of(player));
    }

    @Test
    void manyRestartsInTheMiddleOfDeliveryNeverLoseOrDoubleAnEntry() {
        restart().add(player, new Held(red, "r1", -1));
        int delivered = 0;
        for (int cycle = 0; cycle < 30; cycle++) {
            RewardQueue q = restart();
            q.recover(player, h -> true);
            List<Held> waiting = q.queued(player, red);
            assertTrue(waiting.size() <= 1, "never more than the one entry, cycle " + cycle);
            if (waiting.isEmpty()) {
                break;
            }
            Held doing = q.begin(player, waiting.get(0));
            if (cycle % 3 == 2) {
                q.finish(player, doing); // this attempt completed
                delivered++;
            } // else: killed in the middle
        }
        assertEquals(1, delivered);
        assertTrue(restart().of(player).isEmpty());
    }

    @Test
    void stateAndFlagsDoNotChangeWhatTwoEntriesAreEqualTo() {
        Held a = new Held(red, "r", 1);
        Held b = new Held(red, "r", 1, "id", State.DELIVERING, 5, null);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, Held.leaf(red, "r", leaf("x")));
    }
}

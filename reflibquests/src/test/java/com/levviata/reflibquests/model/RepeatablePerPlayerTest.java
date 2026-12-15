/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.levviata.reflib.api.data.DataNode;
import com.levviata.reflibquests.model.Definitions.Chapter;
import com.levviata.reflibquests.model.Definitions.Quest;
import com.levviata.reflibquests.model.Definitions.Reward;
import com.levviata.reflibquests.model.Definitions.Task;
import com.levviata.reflibquests.model.Definitions.Tristate;

/** A repeat is per player: each member's cooldown is their own, and a reset never destroys or waits for a teammate's reward. */
class RepeatablePerPlayerTest {

    private QuestBook book;
    private Chapter chapter;
    private ProgressEngine engine;
    private TeamProgress team;
    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();
    private final Set<UUID> members = new HashSet<>();
    private final List<String> carried = new ArrayList<>();
    private boolean carrierWorks = true;

    private Quest quest;
    private Reward individual;
    private Reward shared;
    private Reward choice;

    @BeforeEach
    void setUp() {
        book = new QuestBook();
        chapter = new Chapter("C1");
        book.chapters().add(chapter);
        team = new TeamProgress(UUID.randomUUID());
        members.clear();
        members.addAll(List.of(a, b));
        carried.clear();
        carrierWorks = true;
        quest = new Quest("Q");
        quest.tasks.add(new Task("T", "checkmark", DataNode.Compound.empty()));
        quest.canRepeat = Tristate.TRUE;
        quest.repeatCooldown = 60;
        individual = new Reward("RI", "xp", DataNode.Compound.empty().with("xp", 1).with("team_reward", false));
        shared = new Reward("RT", "xp", DataNode.Compound.empty().with("xp", 3).with("team_reward", true));
        choice = new Reward("RC", "choice", DataNode.Compound.empty().with("team_reward", false));
        chapter.quests.add(quest);
    }

    private void ready(Reward... rewards) {
        quest.rewards.addAll(List.of(rewards));
        book.reindex();
        engine = new ProgressEngine(book).withRoster(t -> Set.copyOf(members)).withCarrier((t, m, r) -> {
            if (carrierWorks) {
                carried.add(m + ":" + r.id());
            }
            return carrierWorks;
        });
        engine.setTaskProgress(team, "T", 1, 1000);
        assertTrue(team.isCompleted("Q"));
    }

    @Test
    void aClaimStartsOnlyTheClaimersOwnCooldown() {
        ready(individual);
        engine.claim(team, a, individual, 2000);
        assertTrue(team.repeatReadyAt.containsKey(ProgressEngine.repeatKey("Q", a)));
        assertFalse(team.repeatReadyAt.containsKey(ProgressEngine.repeatKey("Q", b)));
    }

    @Test
    void anAbsentTeammateDoesNotHoldTheRepeatBack() {
        ready(individual);
        engine.claim(team, a, individual, 2000);
        engine.tickRepeats(team, 2000 + 61_000);
        assertFalse(team.isCompleted("Q"), "a's cooldown ran out, the quest repeats");
    }

    @Test
    void whatATeammateHadNotClaimedIsCarriedNotLost() {
        ready(individual);
        engine.claim(team, a, individual, 2000);
        engine.tickRepeats(team, 2000 + 61_000);
        assertEquals(List.of(b + ":RI"), carried);
    }

    @Test
    void aTeammateWhoClaimedIsNotCarriedAgain() {
        ready(individual);
        engine.claim(team, a, individual, 2000);
        engine.claim(team, b, individual, 3000);
        engine.tickRepeats(team, 2000 + 61_000);
        assertTrue(carried.isEmpty());
        assertFalse(team.isCompleted("Q"));
    }

    @Test
    void aRefusingCarrierMakesTheRepeatWaitAndNothingIsLost() {
        ready(individual);
        engine.claim(team, a, individual, 2000);
        carrierWorks = false;
        engine.tickRepeats(team, 2000 + 61_000);
        assertTrue(team.isCompleted("Q"), "nothing could be kept, so nothing is reset");
        carrierWorks = true;
        engine.tickRepeats(team, 2000 + 62_000);
        assertFalse(team.isCompleted("Q"));
        assertEquals(1, carried.size());
    }

    @Test
    void aChoiceRewardCannotBeCarriedSoTheRepeatWaitsForIt() {
        ready(individual, choice);
        engine.claim(team, a, individual, 2000);
        engine.claim(team, a, choice, 2100);
        engine.tickRepeats(team, 2100 + 61_000);
        assertTrue(team.isCompleted("Q"));
        assertTrue(carried.isEmpty(), "nothing is carried when the repeat cannot go ahead");
        engine.claim(team, b, individual, 70_000);
        engine.claim(team, b, choice, 70_100);
        engine.tickRepeats(team, 70_100 + 61_000);
        assertFalse(team.isCompleted("Q"));
    }

    @Test
    void anUnclaimedTeamRewardIsCarriedOnce() {
        ready(shared);
        engine.tickRepeats(team, 1000);
        team.repeatReadyAt.put("Q", 0L);
        engine.tickRepeats(team, 5000);
        assertEquals(1, carried.size());
    }

    @Test
    void aTeamRewardClaimedByOneStartsTheCooldownOfTheRest() {
        ready(shared);
        engine.claim(team, a, shared, 2000);
        engine.tickRepeats(team, 2100);
        assertTrue(team.repeatReadyAt.containsKey(ProgressEngine.repeatKey("Q", b)));
    }

    @Test
    void aMemberWhoLeftIsNotOwedAnything() {
        ready(individual);
        engine.claim(team, a, individual, 2000);
        members.remove(b);
        engine.tickRepeats(team, 2000 + 61_000);
        assertTrue(carried.isEmpty());
        assertFalse(team.isCompleted("Q"));
    }

    @Test
    void aQuestWithNoRewardsRepeatsOnTheTeamCooldown() {
        ready();
        assertTrue(team.repeatReadyAt.containsKey("Q"));
        engine.tickRepeats(team, 1000 + 61_000);
        assertFalse(team.isCompleted("Q"));
        assertEquals(1, team.completionCount("Q"), "the count survives the repeat");
    }

    @Test
    void aSavedTeamCooldownFromBeforeStillWorks() {
        ready(individual);
        team.repeatReadyAt.put("Q", 5000L);
        engine.tickRepeats(team, 6000);
        assertFalse(team.isCompleted("Q"));
        assertEquals(List.of(a + ":RI", b + ":RI").size(), carried.size());
    }

    @Test
    void resettingTheQuestClearsEveryCooldown() {
        ready(individual);
        engine.claim(team, a, individual, 2000);
        engine.resetQuest(team, "Q");
        assertTrue(team.repeatReadyAt.isEmpty());
    }
}

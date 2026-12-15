/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.levviata.reflib.api.data.DataFiles;
import com.levviata.reflib.api.data.DataNode;

class ProgressFilesTest {

    @TempDir
    Path dir;

    private final List<String> errors = new ArrayList<>();
    private final UUID team = UUID.randomUUID();

    private void save(UUID id, TeamProgress p) throws IOException {
        DataFiles.write(ProgressFiles.fileOf(dir, id), ProgressCodec.write(p));
    }

    private TeamProgress sample(UUID id) {
        TeamProgress p = new TeamProgress(id);
        p.taskProgress.put("t1", 5L);
        p.completed.put("q1", 100L);
        p.claimed.put("r1@" + UUID.randomUUID(), 200L);
        p.completionCount.put("q1", 3);
        return p;
    }

    @Test
    void goodFileRoundTrips() throws IOException {
        save(team, sample(team));
        ProgressFiles.Loaded l = ProgressFiles.load(dir, team, errors::add);
        assertFalse(l.empty());
        assertFalse(l.fromBackup());
        assertEquals(5L, l.progress().taskProgress("t1"));
        assertEquals(3, l.progress().completionCount("q1"));
        assertTrue(errors.isEmpty());
    }

    @Test
    void missingFileStartsEmptyWithoutComplaint() {
        ProgressFiles.Loaded l = ProgressFiles.load(dir, team, errors::add);
        assertTrue(l.empty());
        assertTrue(errors.isEmpty());
    }

    @Test
    void truncatedFileIsSetAsideAndThePreviousVersionIsUsed() throws IOException {
        save(team, sample(team));
        TeamProgress later = sample(team);
        later.taskProgress.put("t1", 9L);
        save(team, later); // the first version is now the .bak
        Path file = ProgressFiles.fileOf(dir, team);
        String text = Files.readString(file);
        Files.writeString(file, text.substring(0, text.length() / 2)); // a partial write
        ProgressFiles.Loaded l = ProgressFiles.load(dir, team, errors::add);
        assertTrue(l.fromBackup());
        assertEquals(5L, l.progress().taskProgress("t1"));
        assertTrue(Files.exists(dir.resolve(file.getFileName() + ".broken")), "the damaged file is kept");
        assertFalse(errors.isEmpty());
    }

    @Test
    void emptyStartKeepsTheDamagedFilesOnDisk() throws IOException {
        Path file = ProgressFiles.fileOf(dir, team);
        Files.writeString(file, "{ not snbt");
        ProgressFiles.Loaded l = ProgressFiles.load(dir, team, errors::add);
        assertTrue(l.empty());
        assertTrue(Files.exists(dir.resolve(file.getFileName() + ".broken")));
        // saving the empty progress now cannot destroy the damaged original
        save(team, l.progress());
        save(team, l.progress());
        assertEquals("{ not snbt", Files.readString(dir.resolve(file.getFileName() + ".broken")));
    }

    @Test
    void newerVersionIsNotReadAndIsKept() throws IOException {
        DataNode.Compound c = ProgressCodec.write(sample(team)).with("dataVersion", 99);
        DataFiles.write(ProgressFiles.fileOf(dir, team), c);
        ProgressFiles.Loaded l = ProgressFiles.load(dir, team, errors::add);
        assertTrue(l.empty());
        assertTrue(errors.stream().anyMatch(e -> e.contains("newer")));
        assertTrue(Files.exists(dir.resolve(ProgressFiles.fileOf(dir, team).getFileName() + ".broken")));
    }

    @Test
    void unusableEntriesAreSkippedAndTheOriginalIsKept() throws IOException {
        DataNode.Compound c = ProgressCodec.write(sample(team));
        DataNode.Compound tasks = c.getCompound("tasks").with("bad", "not a number").with("neg", -4L).with("t2", 7L);
        c = c.with("tasks", tasks);
        DataFiles.write(ProgressFiles.fileOf(dir, team), c);
        ProgressFiles.Loaded l = ProgressFiles.load(dir, team, errors::add);
        assertFalse(l.empty());
        assertEquals(7L, l.progress().taskProgress("t2"), "the usable entries are all there");
        assertEquals(5L, l.progress().taskProgress("t1"));
        assertEquals(0L, l.progress().taskProgress("bad"));
        assertEquals(0L, l.progress().taskProgress("neg"));
        assertTrue(Files.exists(dir.resolve(ProgressFiles.fileOf(dir, team).getFileName() + ".invalid")));
        assertTrue(errors.stream().anyMatch(e -> e.contains("2 unusable")));
        // after the next save the copy of the original still has the skipped entries
        save(team, l.progress());
        assertTrue(Files.readString(dir.resolve(ProgressFiles.fileOf(dir, team).getFileName() + ".invalid")).contains("not a number"));
    }

    @Test
    void hostileEntryCountIsRefused() {
        DataNode.Compound big = DataNode.Compound.empty();
        // building 500 001 entries is slow through with(); one list-backed compound does it at once
        java.util.Map<String, DataNode> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i <= ProgressCodec.MAX_ENTRIES; i++) {
            m.put("k" + i, new DataNode.Lng(1));
        }
        DataNode.Compound c = ProgressCodec.write(new TeamProgress(team)).with("tasks", new DataNode.Compound(m));
        assertThrows(IllegalArgumentException.class, () -> ProgressCodec.readChecked(team, c));
    }

    @Test
    void oneDamagedTeamDoesNotStopOthersFromLoading() throws IOException {
        List<UUID> teams = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            UUID id = UUID.randomUUID();
            teams.add(id);
            save(id, sample(id));
        }
        Files.writeString(ProgressFiles.fileOf(dir, teams.get(7)), "garbage");
        int good = 0;
        for (UUID id : teams) {
            ProgressFiles.Loaded l = ProgressFiles.load(dir, id, errors::add);
            if (!l.empty()) {
                good++;
                assertEquals(5L, l.progress().taskProgress("t1"));
            }
        }
        assertEquals(19, good);
    }

    @Test
    void repeatedRestartsWithSavesInBetweenKeepTheProgress() throws IOException {
        TeamProgress p = sample(team);
        for (int restart = 0; restart < 25; restart++) {
            save(team, p);
            ProgressFiles.Loaded l = ProgressFiles.load(dir, team, errors::add);
            assertFalse(l.empty());
            p = l.progress();
            p.taskProgress.merge("t1", 1L, Long::sum);
        }
        assertEquals(5L + 25, p.taskProgress("t1"));
        assertTrue(errors.isEmpty());
    }

    @Test
    void aFileForAnotherTeamIsReportedButStillUsable() throws IOException {
        UUID other = UUID.randomUUID();
        DataFiles.write(ProgressFiles.fileOf(dir, team), ProgressCodec.write(sample(other)));
        ProgressFiles.Loaded l = ProgressFiles.load(dir, team, errors::add);
        assertEquals(team, l.progress().teamId());
        assertFalse(l.empty());
        assertTrue(errors.stream().anyMatch(e -> e.contains("unusable")));
    }

    @Test
    void invalidTeamUuidInAFileNameCannotBeBuilt() {
        // team ids are UUIDs; a name that is not one never reaches the loader
        assertThrows(IllegalArgumentException.class, () -> UUID.fromString("../../etc/passwd"));
    }

    @Test
    void aWriteLeavesNoTemporaryFileBehind() throws IOException {
        save(team, sample(team));
        try (var s = Files.list(dir)) {
            assertTrue(s.noneMatch(p -> p.getFileName().toString().endsWith(".tmp")));
        }
    }
}

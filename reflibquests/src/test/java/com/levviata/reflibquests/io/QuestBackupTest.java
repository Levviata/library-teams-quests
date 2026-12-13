/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QuestBackupTest {

    @TempDir
    Path dir;

    @Test
    void zipsTheFolderWithoutTheBackups() throws IOException {
        Path backups = dir.resolve("backups");
        Files.createDirectories(dir.resolve("chapters"));
        Files.createDirectories(backups);
        Files.writeString(dir.resolve("chapters/a.json5"), "{}");
        Files.writeString(backups.resolve("old.txt"), "x");

        Path target = backups.resolve("quests-20260101-000000.zip");
        QuestBackup.zip(dir, backups, target);

        try (ZipFile zip = new ZipFile(target.toFile())) {
            assertNotNull(zip.getEntry("chapters/a.json5"));
            assertNull(zip.getEntry("backups/old.txt"));
        }
    }

    @Test
    void keepsOnlyTheNewest() throws IOException {
        for (int i = 10; i < 22; i++) {
            Files.writeString(dir.resolve("quests-20260101-0000" + i + ".zip"), "");
        }
        Files.createDirectories(dir.resolve("quests-20250101-000000"));

        QuestBackup.prune(dir);

        assertFalse(Files.exists(dir.resolve("quests-20260101-000010.zip")));
        assertFalse(Files.exists(dir.resolve("quests-20260101-000011.zip")));
        assertTrue(Files.exists(dir.resolve("quests-20260101-000012.zip")));
        assertTrue(Files.exists(dir.resolve("quests-20250101-000000")), "folder backups are left alone");
        try (var list = Files.list(dir)) {
            assertEquals(QuestBackup.KEEP + 1, list.count());
        }
    }
}

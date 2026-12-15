/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Consumer;

import com.levviata.reflib.api.data.DataFiles;

/**
 * Reads one team's progress file so that a damaged file costs as little as possible and nothing is erased:
 * <ol>
 *   <li>a file that cannot be read is moved aside, never over an earlier such file, and the previous version ({@code .bak})
 *       is tried;</li>
 *   <li>a file that reads but has entries that cannot be used is read without them, and the file as it was is copied to
 *       {@code .invalid} before the next save writes over it;</li>
 *   <li>only when nothing can be read does the team start empty, and the damaged files are all still on disk.</li>
 * </ol>
 * One team's file never affects another's: each team is read on its own, by its own call.
 */
public final class ProgressFiles {

    /** @param fromBackup the previous version was used, so progress made since the last good save is lost */
    public record Loaded(TeamProgress progress, boolean fromBackup, boolean empty) {}

    private ProgressFiles() {}

    public static Path fileOf(Path dir, UUID team) {
        return dir.resolve("team-" + team + ".snbt");
    }

    public static Loaded load(Path dir, UUID team, Consumer<String> errors) {
        Path file = fileOf(dir, team);
        if (Files.exists(file)) {
            try {
                ProgressCodec.Result read = ProgressCodec.readChecked(team, DataFiles.read(file));
                if (!read.problems().isEmpty()) {
                    Path copy = file.resolveSibling(file.getFileName() + ".invalid");
                    try {
                        if (!Files.exists(copy)) {
                            Files.copy(file, copy);
                        }
                    } catch (IOException copyFailed) {
                        errors.accept("Cannot keep a copy of " + file + ": " + copyFailed.getMessage());
                    }
                    errors.accept("Progress " + file + " had " + read.problems().size() + " unusable entr"
                            + (read.problems().size() == 1 ? "y" : "ies") + ", skipped (a copy is kept as " + copy.getFileName()
                            + "): " + String.join("; ", read.problems().subList(0, Math.min(5, read.problems().size()))));
                }
                return new Loaded(read.progress(), false, false);
            } catch (IOException | RuntimeException ex) {
                String kept = "";
                try {
                    kept = " and kept as " + DataFiles.setAside(file).getFileName();
                } catch (IOException moveFailed) {
                    errors.accept("Cannot move " + file + " aside: " + moveFailed.getMessage());
                }
                errors.accept("Cannot read progress " + file + kept + ": " + ex.getMessage());
            }
        }
        Path backup = file.resolveSibling(file.getFileName() + ".bak");
        if (Files.exists(backup)) {
            try {
                TeamProgress p = ProgressCodec.read(team, DataFiles.read(backup));
                errors.accept("Using the previous version of the progress of team " + team + "; progress made since is lost");
                return new Loaded(p, true, false);
            } catch (IOException | RuntimeException ex) {
                errors.accept("Cannot read " + backup + " either: " + ex.getMessage());
            }
        }
        return new Loaded(new TeamProgress(team), false, true);
    }
}

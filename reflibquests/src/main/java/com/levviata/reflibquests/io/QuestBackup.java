/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.io;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Zipped copies of the quest folder, of which only the newest are kept. */
public final class QuestBackup {

    public static final int KEEP = 10;

    private static final Pattern NAME = Pattern.compile("quests-\\d{8}-\\d{6}\\.zip");

    private QuestBackup() {}

    /** Zips {@code source} into {@code target}, leaving out {@code backups} in case it lies inside the source. */
    public static void zip(Path source, Path backups, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        // Written under another name first, so that a failed backup is never counted as one.
        Path part = target.resolveSibling(target.getFileName() + ".part");
        try {
            try (OutputStream out = Files.newOutputStream(part);
                    ZipOutputStream zip = new ZipOutputStream(out);
                    Stream<Path> walk = Files.walk(source)) {
                for (Path p : (Iterable<Path>) walk::iterator) {
                    if (p.startsWith(backups) || !Files.isRegularFile(p)) {
                        continue;
                    }
                    zip.putNextEntry(new ZipEntry(source.relativize(p).toString().replace('\\', '/')));
                    Files.copy(p, zip);
                    zip.closeEntry();
                }
            }
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    /** Deletes the oldest zipped backups beyond {@link #KEEP}; anything else in the folder is left alone. */
    public static void prune(Path backups) throws IOException {
        List<Path> found;
        try (Stream<Path> list = Files.list(backups)) {
            // The names carry the time, so sorting them sorts by age.
            found = list.filter(p -> NAME.matcher(p.getFileName().toString()).matches()).sorted().toList();
        }
        for (int i = 0; i < found.size() - KEEP; i++) {
            Files.delete(found.get(i));
        }
    }
}

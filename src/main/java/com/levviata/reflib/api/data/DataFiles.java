/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflib.api.data;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

public final class DataFiles {

    public static final class DataFileException extends IOException {
        public DataFileException(Path file, String message, Throwable cause) {
            super(file + ": " + message, cause);
        }
    }

    private DataFiles() {}

    public static void write(Path file, DataNode.Compound data) throws IOException {
        writeText(file, Snbt.print(data) + "\n");
    }

    public static void writeJson5(Path file, DataNode.Compound data) throws IOException {
        writeText(file, Json5.print(data) + "\n");
    }

    private static void writeText(Path file, String text) throws IOException {
        Path dir = file.toAbsolutePath().getParent();
        Files.createDirectories(dir);
        Path tmp = dir.resolve(file.getFileName() + ".tmp");
        // Forced to the disk before the move, so that a crash or power cut leaves the old file or the whole new one,
        // and never a renamed file whose contents had not been written yet.
        try (java.nio.channels.FileChannel out = java.nio.channels.FileChannel.open(tmp, StandardOpenOption.CREATE,
                StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            java.nio.ByteBuffer bytes = java.nio.ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8));
            while (bytes.hasRemaining()) {
                out.write(bytes);
            }
            out.force(true);
        }
        if (Files.exists(file)) {
            Files.copy(file, dir.resolve(file.getFileName() + ".bak"), StandardCopyOption.REPLACE_EXISTING);
        }
        try {
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Moves a file that cannot be read out of the way, so that nothing writes over it, and says where it went. An earlier
     * file set aside is never replaced: the name gets a number instead.
     */
    public static Path setAside(Path file) throws IOException {
        Path dir = file.toAbsolutePath().getParent();
        Path target = dir.resolve(file.getFileName() + ".broken");
        for (int n = 1; Files.exists(target); n++) {
            target = dir.resolve(file.getFileName() + ".broken-" + n);
        }
        Files.move(file, target);
        return target;
    }

    public static DataNode.Compound readLenient(Path file) throws IOException {
        String text = Files.readString(file, StandardCharsets.UTF_8);
        try {
            return Snbt.parseLenient(text);
        } catch (SnbtException ex) {
            throw new DataFileException(file, ex.getMessage(), ex);
        }
    }

    public static DataNode.Compound read(Path file) throws IOException {
        String text = Files.readString(file, StandardCharsets.UTF_8);
        try {
            return Snbt.parse(text);
        } catch (SnbtException ex) {
            throw new DataFileException(file, ex.getMessage(), ex);
        }
    }
}

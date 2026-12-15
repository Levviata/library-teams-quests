/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.model;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import com.levviata.reflib.api.data.DataFiles;
import com.levviata.reflib.api.data.DataNode;

/**
 * Persistent per-player tags. Every player has one file in the world save, named by their id, and every change is
 * written at once. Nothing lives on the player entity or in a capability, so relogging, respawning, dying, changing
 * dimension and restarting the server cannot lose a tag, and offline players can be read and changed too.
 *
 * <p>Anything about a player that has to last belongs here. Server thread only.
 */
public final class PlayerTags {

    private static final String SUFFIX = ".snbt";

    private final Path folder;
    private final Consumer<String> errors;
    private final Map<UUID, DataNode.Compound> loaded = new HashMap<>();
    /** Players whose last write failed; {@link #saveUnsaved} tries them again. */
    private final Set<UUID> unsaved = new LinkedHashSet<>();

    public PlayerTags(Path folder, Consumer<String> errors) {
        this.folder = folder;
        this.errors = errors;
    }

    public DataNode.Compound all(UUID player) {
        return loaded.computeIfAbsent(player, this::load);
    }

    public boolean has(UUID player, String key) {
        return all(player).has(key);
    }

    public boolean getBool(UUID player, String key) {
        return all(player).getBool(key, false);
    }

    /** @return whether the change reached the disk */
    public boolean setBool(UUID player, String key, boolean value) {
        return set(player, key, new DataNode.Bool(value));
    }

    /** @return whether the change reached the disk; if not it is kept in memory and written later */
    public boolean set(UUID player, String key, DataNode value) {
        if (value.equals(all(player).get(key))) {
            return !unsaved.contains(player) || save(player);
        }
        loaded.put(player, all(player).with(key, value));
        return save(player);
    }

    public boolean remove(UUID player, String key) {
        if (!has(player, key)) {
            return true;
        }
        loaded.put(player, all(player).without(key));
        return save(player);
    }

    public boolean isLoaded(UUID player) {
        return loaded.containsKey(player);
    }

    /**
     * Drops a player's tags from memory, for when they are not needed for now. Tags still waiting to be written are kept:
     * they exist nowhere else. They are read again from disk the next time anything asks for them.
     */
    public void unload(UUID player) {
        if (!unsaved.contains(player)) {
            loaded.remove(player);
        }
    }

    /** Every player that has tags, on disk or waiting to be written. */
    public Set<UUID> players() {
        Set<UUID> out = new LinkedHashSet<>(loaded.keySet());
        if (Files.isDirectory(folder)) {
            try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*" + SUFFIX)) {
                for (Path file : files) {
                    String name = file.getFileName().toString();
                    try {
                        out.add(UUID.fromString(name.substring(0, name.length() - SUFFIX.length())));
                    } catch (IllegalArgumentException ignored) {
                        // Not a player file.
                    }
                }
            } catch (IOException ex) {
                errors.accept("Cannot list player tags in " + folder + ": " + ex.getMessage());
            }
        }
        return out;
    }

    public void saveUnsaved() {
        for (UUID player : new LinkedHashSet<>(unsaved)) {
            save(player);
        }
    }

    private boolean save(UUID player) {
        try {
            DataFiles.write(folder.resolve(player + SUFFIX), all(player));
            unsaved.remove(player);
            return true;
        } catch (IOException ex) {
            unsaved.add(player);
            errors.accept("Cannot save tags of player " + player + ": " + ex.getMessage());
            return false;
        }
    }

    /** A file that cannot be read is moved aside, never overwritten, and the previous version is used instead. */
    private DataNode.Compound load(UUID player) {
        Path file = folder.resolve(player + SUFFIX);
        if (Files.exists(file)) {
            try {
                return DataFiles.read(file);
            } catch (IOException | RuntimeException ex) {
                errors.accept("Cannot read " + file + ", keeping it as .broken: " + ex.getMessage());
                try {
                    DataFiles.setAside(file);
                } catch (IOException moveFailed) {
                    errors.accept("Cannot move " + file + " aside: " + moveFailed.getMessage());
                }
            }
        }
        Path backup = folder.resolve(player + SUFFIX + ".bak");
        if (Files.exists(backup)) {
            try {
                return DataFiles.read(backup);
            } catch (IOException | RuntimeException ex) {
                errors.accept("Cannot read " + backup + ": " + ex.getMessage());
            }
        }
        return DataNode.Compound.empty();
    }
}

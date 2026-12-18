/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StandaloneJarsTest {

    @TempDir
    Path game;

    private void jar(String dir, String name) throws IOException {
        Path folder = game.resolve(dir);
        Files.createDirectories(folder);
        Files.write(folder.resolve(name), new byte[] {1});
    }

    @Test
    void nothingFoundWithoutAModsFolder() {
        assertEquals(List.of(), StandaloneJars.find(game.toFile(), null));
    }

    @Test
    void findsBothJarsInMods() throws IOException {
        jar("mods", "reflib-1.0.0.jar");
        jar("mods", "reflibteams-1.0.0.jar");
        assertEquals(List.of("reflib-1.0.0.jar", "reflibteams-1.0.0.jar"), StandaloneJars.find(game.toFile(), null));
    }

    @Test
    void findsAJarInTheVersionFolder() throws IOException {
        jar("mods/1.12.2", "reflibteams-1.0.0.jar");
        assertEquals(List.of("reflibteams-1.0.0.jar"), StandaloneJars.find(game.toFile(), null));
    }

    @Test
    void anyVersionIsStandalone() throws IOException {
        jar("mods", "reflib-1.0.1.jar");
        jar("mods", "reflibteams-2.3.4-beta.jar");
        jar("mods", "Reflib-0.9.0.JAR");
        assertEquals(List.of("Reflib-0.9.0.JAR", "reflib-1.0.1.jar", "reflibteams-2.3.4-beta.jar"),
                StandaloneJars.find(game.toFile(), null));
    }

    @Test
    void otherJarsAreNotStandalone() throws IOException {
        jar("mods", "reflibquests-1.2.0.jar");
        jar("mods", "reflibdebug-0.1.0.jar");
        jar("mods", "reflib.jar");
        jar("mods", "myreflib-1.0.0.jar");
        jar("mods", "reflib-1.0.0.jar.disabled");
        assertEquals(List.of(), StandaloneJars.find(game.toFile(), null));
    }

    @Test
    void aFolderWithTheNameIsNotAJar() throws IOException {
        Files.createDirectories(game.resolve("mods/reflib-1.0.0.jar"));
        assertEquals(List.of(), StandaloneJars.find(game.toFile(), null));
    }

    @Test
    void ownJarIsNeverReported() throws IOException {
        jar("mods", "reflib-1.0.0.jar");
        File own = game.resolve("mods/reflib-1.0.0.jar").toFile();
        assertEquals(List.of(), StandaloneJars.find(game.toFile(), own));
    }
}

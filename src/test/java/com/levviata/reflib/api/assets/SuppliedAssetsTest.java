/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflib.api.assets;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SuppliedAssetsTest {

    @TempDir
    Path pack;

    @BeforeEach
    void reset() {
        SuppliedAssets.resetForTests();
    }

    @AfterEach
    void cleanup() {
        SuppliedAssets.resetForTests();
    }

    private void file(String path, String content) throws IOException {
        Path p = pack.resolve(path);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content);
    }

    @Test
    void notPresentUntilTheFilesAreInThePack() throws IOException {
        SuppliedAssets.Requirement r = SuppliedAssets.declareCurseForge("proj", "Original 1.0", "1", "2",
                List.of("assets/original/a.txt", "assets/original/b.txt"));
        assertFalse(r.isPresent());
        SuppliedAssets.refresh(pack);
        assertFalse(SuppliedAssets.isPresent("proj"));
        assertEquals(1, SuppliedAssets.missing().size());

        file("assets/original/a.txt", "a");
        SuppliedAssets.refresh(pack);
        assertFalse(SuppliedAssets.isPresent("proj"), "one file of two is still missing");

        file("assets/original/b.txt", "b");
        SuppliedAssets.refresh(pack);
        assertTrue(SuppliedAssets.isPresent("proj"));
        assertTrue(SuppliedAssets.missing().isEmpty());
    }

    @Test
    void withoutAPackNothingIsPresent() {
        SuppliedAssets.declareCurseForge("p", "X", "1", "2", List.of("assets/mod/a.txt"));
        SuppliedAssets.refresh(null);
        assertFalse(SuppliedAssets.isPresent("p"));
        assertNull(SuppliedAssets.read("mod", "a.txt"));
    }

    @Test
    void readsCaseInsensitivelyAndThroughAliases() throws IOException {
        file("assets/mod/Textures/Icon.png", "from-icon");
        file("assets/mod/textures/other.png", "from-other");
        SuppliedAssets.declareCurseForge("p", "X", "1", "2",
                List.of("assets/mod/Textures/Icon.png", "assets/mod/textures/other.png"));
        SuppliedAssets.refresh(pack);
        assertEquals("from-icon", new String(SuppliedAssets.read("mod", "textures/icon.png"), StandardCharsets.UTF_8));
        assertNull(SuppliedAssets.read("mod", "textures/new_name.png"));
        SuppliedAssets.alias("mod", "textures/new_name.png", "textures/other.png");
        assertEquals("from-other", new String(SuppliedAssets.read("mod", "textures/new_name.png"), StandardCharsets.UTF_8));
    }

    @Test
    void onlyDeclaredPathsAreExposed() throws IOException {
        file("assets/mod/declared.txt", "yes");
        file("assets/mod/stray.txt", "no");
        SuppliedAssets.declareCurseForge("p", "X", "1", "2", List.of("assets/mod/declared.txt"));
        SuppliedAssets.refresh(pack);
        assertNotNull(SuppliedAssets.read("mod", "declared.txt"));
        assertNull(SuppliedAssets.read("mod", "stray.txt"));
        assertTrue(SuppliedAssets.has("mod", "declared.txt"));
        assertFalse(SuppliedAssets.has("mod", "stray.txt"));
    }

    @Test
    void minecraftDomainAndEscapingPathsAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> SuppliedAssets.declareCurseForge("p", "X", "1", "2",
                List.of("assets/minecraft/textures/block/stone.png")));
        assertThrows(IllegalArgumentException.class, () -> SuppliedAssets.declareCurseForge("p", "X", "1", "2",
                List.of("assets/mod/../../secret.txt")));
        assertThrows(IllegalArgumentException.class, () -> SuppliedAssets.declareCurseForge("p", "X", "1", "2",
                List.of("com/example/A.class")));
        assertThrows(IllegalArgumentException.class, () -> SuppliedAssets.declareCurseForge("p", "X", "1", "2", List.of()));
        assertNull(SuppliedAssets.read("minecraft", "textures/block/stone.png"));
    }

    @Test
    void optionalRequirementsAreListedSeparately() {
        SuppliedAssets.declareCurseForgeOptional("p", "Art", "1", "2", List.of("assets/art/a.png"));
        SuppliedAssets.refresh(pack);
        assertTrue(SuppliedAssets.missing().isEmpty());
        assertEquals(1, SuppliedAssets.missingOptional().size());
        assertTrue(SuppliedAssets.missingOptional().get(0).optional());
    }

    @Test
    void keysFollowWhatArrivedAndDomainsFollowDeclarations() throws IOException {
        file("assets/one/A.png", "1");
        SuppliedAssets.declareCurseForge("p", "X", "1", "2", List.of("assets/one/A.png"));
        SuppliedAssets.declareCurseForge("q", "Y", "3", "4", List.of("assets/two/b.png"));
        SuppliedAssets.refresh(pack);
        assertEquals(List.of("assets/one/a.png"), SuppliedAssets.keys());
        assertEquals(Set.of("one", "two"), SuppliedAssets.domains());
    }
}

/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.core;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * Finds the standalone Reference Library and Referred Teams jars, whose mods the Referred Quests jar already holds.
 * Only the file name is looked at, never the version. Plain Java on purpose: it runs before Minecraft is loaded.
 */
final class StandaloneJars {

    private static final String MC_VERSION = "1.12.2";

    private StandaloneJars() {}

    /**
     * @param name a file name
     * @return whether it is named like the standalone jars: {@code reflib-<anything>.jar} or
     *         {@code reflibteams-<anything>.jar}, in any letter case
     */
    static boolean isStandalone(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".jar") && (lower.startsWith("reflib-") || lower.startsWith("reflibteams-"));
    }

    /**
     * @param gameDir the game directory, the parent of {@code mods}
     * @param own the jar this coremod was loaded from, never reported
     * @return the names of the standalone jars found in {@code mods} or {@code mods/1.12.2}, sorted
     */
    static List<String> find(File gameDir, File own) {
        TreeSet<String> found = new TreeSet<>();
        File mods = new File(gameDir, "mods");
        for (File dir : new File[] {mods, new File(mods, MC_VERSION)}) {
            File[] files = dir.listFiles();
            if (files == null) {
                continue;
            }
            for (File file : files) {
                String name = file.getName();
                if (file.isFile() && isStandalone(name) && (own == null || !own.getName().equals(name))) {
                    found.add(name);
                }
            }
        }
        return new ArrayList<>(found);
    }
}

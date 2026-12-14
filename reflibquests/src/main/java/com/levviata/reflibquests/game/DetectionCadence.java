/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.game;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

/**
 * How often the server polls each kind of task that has no event to hook into, in ticks.
 * Every other task kind (item, custom) follows the book's Item Check Delay.
 * The values live in {@code config/reflibquests/detection_cadence.properties} and are read again when the book is loaded or reloaded.
 */
public final class DetectionCadence {

    public static final String FILE_NAME = "detection_cadence.properties";

    /** Task type as stored in the book then the defaults */
    private static final Map<String, Integer> DEFAULTS = new LinkedHashMap<>();

    static {
        DEFAULTS.put("location", 3);
        DEFAULTS.put("stat", 3);
        DEFAULTS.put("advancement", 5);
        DEFAULTS.put("biome", 20);
        DEFAULTS.put("structure", 20);
        DEFAULTS.put("gamestage", 20);
        DEFAULTS.put("dimension", 100);
    }

    public static final int MAX_TICKS = 1200;

    private final Map<String, Integer> every = new LinkedHashMap<>(DEFAULTS);

    public static DetectionCadence defaults() {
        return new DetectionCadence();
    }

    /** Reads the file in {@code dir}, writing it with the defaults first when it is missing. A bad value keeps the default. */
    public static DetectionCadence load(File dir) {
        File file = new File(dir, FILE_NAME);
        if (!file.isFile()) {
            writeDefaults(file);
            return defaults();
        }
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(file.toPath())) {
            props.load(in);
        } catch (IOException ex) {
            return defaults();
        }
        return parse(props);
    }

    static DetectionCadence parse(Properties props) {
        DetectionCadence out = new DetectionCadence();
        for (String type : DEFAULTS.keySet()) {
            String raw = props.getProperty(type);
            if (raw == null) {
                continue;
            }
            try {
                int n = Integer.parseInt(raw.strip());
                if (n >= 1 && n <= MAX_TICKS) {
                    out.every.put(type, n);
                }
            } catch (NumberFormatException ex) {
                // keeps the default
            }
        }
        return out;
    }

    private static void writeDefaults(File file) {
        Properties props = new Properties();
        DEFAULTS.forEach((type, ticks) -> props.setProperty(type, String.valueOf(ticks)));
        try {
            Files.createDirectories(file.getParentFile().toPath());
            try (OutputStream out = Files.newOutputStream(file.toPath())) {
                props.store(out, "Ticks between server checks per task kind (1 to " + MAX_TICKS + "). Defaults are FTB Quests'."
                        + " Item and custom tasks follow the book's Item Check Delay.");
            }
        } catch (IOException ex) {
            // the defaults still apply without the file
        }
    }

    /** Ticks between checks of a task of this type; {@code bookDelay} for kinds that have no value of their own. */
    public int every(String type, int bookDelay) {
        Integer own = every.get(type);
        return own == null ? bookDelay : own;
    }
}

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
 * The limits that protect the server from what clients ask of it, and from data that grows without end. The values live
 * in {@code config/reflibquests/limits.properties}, which is written with the defaults when it is missing. A value that is
 * not a number or is out of its range keeps the default, so a typo cannot switch a protection off.
 *
 * <p>The request budgets are per player and per message type, on top of the shared budgets in reflib's
 * {@code reflib_net.properties}. A budget is a bucket of {@code burst} requests that refills {@code per second}.
 */
public final class QuestLimits {

    public static final String FILE_NAME = "limits.properties";

    /** What one kind of request may cost; see the class comment. */
    public record Rate(int burst, double perSecond, int maxBytes, boolean expensive) {}

    private static final Map<String, Rate> RATE_DEFAULTS = new LinkedHashMap<>();

    static {
        RATE_DEFAULTS.put("claim_reward", new Rate(10, 5, 4096, false));
        RATE_DEFAULTS.put("check_task", new Rate(20, 10, 4096, false));
        RATE_DEFAULTS.put("submit_task", new Rate(20, 10, 4096, false));
        RATE_DEFAULTS.put("toggle_pin", new Rate(10, 5, 4096, false));
        RATE_DEFAULTS.put("claim_emergency", new Rate(5, 1, 8192, false));
        // Edits come in a stream while an editor drags things around.
        RATE_DEFAULTS.put("edit", new Rate(40, 20, 262_144, false));
        // Each of these walks the whole book, serializes a lot, or writes a file.
        RATE_DEFAULTS.put("claim_all", new Rate(3, 0.5, 1024, true));
        RATE_DEFAULTS.put("language", new Rate(3, 0.05, 1024, true));
        RATE_DEFAULTS.put("advancements", new Rate(3, 0.2, 1024, true));
        RATE_DEFAULTS.put("save_screen_config", new Rate(5, 0.5, 262_144, true));
    }

    private final Map<String, Rate> rates = new LinkedHashMap<>(RATE_DEFAULTS);

    /** Packed books kept for languages other than the fallback one. */
    public final int localeCacheSize;
    /** Rewards one player may have waiting; past that a claim is refused instead of dropping anything. */
    public final int maxHeldPerPlayer;
    /** Edits and claims waiting for a book save, in all and from one player. */
    public final int maxDeferred;
    public final int maxDeferredPerPlayer;
    /** The most items one item reward gives, however its count and random bonus are set. */
    public final int maxItemRewardCount;
    /** What to do with a held command or custom reward found mid-delivery after a crash: {@code hold} or {@code redeliver}. */
    public final boolean redeliverInDoubtNonIdempotent;
    /** How often, in ticks, the observation tasks that are open for a player are worked out again. */
    public final int observationRefreshTicks;

    private QuestLimits(Properties p) {
        localeCacheSize = integer(p, "locale_cache_size", 16, 1, 1024);
        maxHeldPerPlayer = integer(p, "max_held_rewards_per_player", 4096, 1, 1_000_000);
        maxDeferred = integer(p, "max_deferred_requests", 256, 1, 100_000);
        maxDeferredPerPlayer = integer(p, "max_deferred_requests_per_player", 32, 1, 100_000);
        maxItemRewardCount = integer(p, "max_item_reward_count", 65_536, 1, 1_000_000);
        redeliverInDoubtNonIdempotent = "redeliver".equalsIgnoreCase(p.getProperty("in_doubt_command_rewards", "hold").strip());
        observationRefreshTicks = integer(p, "observation_refresh_ticks", 10, 1, 200);
        for (Map.Entry<String, Rate> e : RATE_DEFAULTS.entrySet()) {
            String k = "net." + e.getKey() + ".";
            Rate d = e.getValue();
            rates.put(e.getKey(), new Rate(integer(p, k + "burst", d.burst, 1, 100_000),
                    decimal(p, k + "per_second", d.perSecond, 0.001, 100_000),
                    integer(p, k + "max_bytes", d.maxBytes, 16, 8 * 1024 * 1024), d.expensive));
        }
    }

    private static volatile QuestLimits current = new QuestLimits(new Properties());

    /** The limits in force; replaced when the config is read. */
    public static QuestLimits current() {
        return current;
    }

    public static void use(QuestLimits limits) {
        current = limits;
    }

    public static QuestLimits defaults() {
        return new QuestLimits(new Properties());
    }

    static QuestLimits parse(Properties p) {
        return new QuestLimits(p);
    }

    public Rate rate(String kind) {
        Rate r = rates.get(kind);
        if (r == null) {
            throw new IllegalArgumentException("No request kind '" + kind + "'");
        }
        return r;
    }

    public static QuestLimits load(File dir) {
        File file = new File(dir, FILE_NAME);
        if (!file.isFile()) {
            QuestLimits d = defaults();
            d.writeDefaults(file);
            return d;
        }
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(file.toPath())) {
            props.load(in);
        } catch (IOException | IllegalArgumentException ex) {
            return defaults();
        }
        return parse(props);
    }

    private void writeDefaults(File file) {
        Properties out = new Properties();
        out.setProperty("locale_cache_size", String.valueOf(localeCacheSize));
        out.setProperty("max_held_rewards_per_player", String.valueOf(maxHeldPerPlayer));
        out.setProperty("max_deferred_requests", String.valueOf(maxDeferred));
        out.setProperty("max_deferred_requests_per_player", String.valueOf(maxDeferredPerPlayer));
        out.setProperty("max_item_reward_count", String.valueOf(maxItemRewardCount));
        out.setProperty("in_doubt_command_rewards", redeliverInDoubtNonIdempotent ? "redeliver" : "hold");
        out.setProperty("observation_refresh_ticks", String.valueOf(observationRefreshTicks));
        for (Map.Entry<String, Rate> e : rates.entrySet()) {
            String k = "net." + e.getKey() + ".";
            out.setProperty(k + "burst", String.valueOf(e.getValue().burst));
            out.setProperty(k + "per_second", String.valueOf(e.getValue().perSecond));
            out.setProperty(k + "max_bytes", String.valueOf(e.getValue().maxBytes));
        }
        try {
            Files.createDirectories(file.getAbsoluteFile().getParentFile().toPath());
            try (OutputStream o = Files.newOutputStream(file.toPath())) {
                out.store(o, "Limits on what clients may ask of the server and on data that could grow without end."
                        + " in_doubt_command_rewards: hold keeps a command/custom reward that a crash interrupted in the"
                        + " queue without running it again; redeliver runs it again.");
            }
        } catch (IOException ex) {
            // The defaults still apply without the file.
        }
    }

    private static int integer(Properties p, String key, int fallback, int min, int max) {
        String raw = p.getProperty(key);
        if (raw == null) {
            return fallback;
        }
        try {
            long n = Long.parseLong(raw.strip());
            return n >= min && n <= max ? (int) n : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static double decimal(Properties p, String key, double fallback, double min, double max) {
        String raw = p.getProperty(key);
        if (raw == null) {
            return fallback;
        }
        try {
            double n = Double.parseDouble(raw.strip());
            return n >= min && n <= max ? n : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}

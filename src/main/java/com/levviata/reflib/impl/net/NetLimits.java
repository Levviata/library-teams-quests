/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflib.impl.net;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.Properties;

/**
 * What a connected client may ask of the server per second, and how much unfinished network work the server keeps for
 * it. Every value is checked and clamped, so a typo in the file cannot switch a protection off by accident: a value that
 * is not a number, or is outside its range, keeps the default. The file is
 * {@code config/reflib_net.properties}; it is written with the defaults when it is missing.
 *
 * <p>These limits only apply to what arrives <em>at the server from a client</em>. What the server sends is not limited
 * by them.
 */
public final class NetLimits {

    public static final String FILE_NAME = "reflib_net.properties";

    /** What a message is split at. Part of the protocol, so not a setting. */
    public static final int MAX_FRAGMENT_BYTES = 28_000;

    /** Frames a client may send: a bucket of {@code frameBurst}, refilled {@code framesPerSecond} a second. */
    public final int frameBurst;
    public final double framesPerSecond;
    /** Bytes of frames, the same way. Counted before anything is put together or decoded. */
    public final int byteBurst;
    public final double bytesPerSecond;
    /** Whole messages that cost little, and messages that cost a lot (a message type says which it is). */
    public final int ordinaryBurst;
    public final double ordinaryPerSecond;
    public final int expensiveBurst;
    public final double expensivePerSecond;
    /** Messages accepted but not run yet, per player and in all. Past that, new ones are refused. */
    public final int maxQueuedPerPlayer;
    public final int maxQueuedTotal;
    /** What unfinished fragmented messages may hold. */
    public final int maxPendingTransfers;
    public final long maxBytesPerSender;
    public final long maxBytesTotal;
    /** Refused frames within {@link #violationWindowSeconds} after which the player is disconnected; 0 never does. */
    public final int disconnectAfterRefused;
    public final int violationWindowSeconds;
    /** At most one warning about refused traffic per this many seconds. */
    public final int warnIntervalSeconds;

    private NetLimits(Properties p) {
        frameBurst = integer(p, "frame_burst", 120, 1, 100_000);
        framesPerSecond = decimal(p, "frames_per_second", 100, 0.1, 100_000);
        byteBurst = integer(p, "byte_burst", 1_048_576, MAX_FRAGMENT_BYTES, 256 * 1024 * 1024);
        bytesPerSecond = decimal(p, "bytes_per_second", 262_144, 1024, 1e9);
        ordinaryBurst = integer(p, "ordinary_burst", 40, 1, 100_000);
        ordinaryPerSecond = decimal(p, "ordinary_per_second", 20, 0.1, 100_000);
        expensiveBurst = integer(p, "expensive_burst", 6, 1, 100_000);
        expensivePerSecond = decimal(p, "expensive_per_second", 1, 0.01, 100_000);
        maxQueuedPerPlayer = integer(p, "max_queued_per_player", 64, 1, 100_000);
        maxQueuedTotal = integer(p, "max_queued_total", 2048, 1, 10_000_000);
        maxPendingTransfers = integer(p, "max_pending_transfers", Reassembler.DEFAULT_MAX_PENDING_TOTAL, 1, 1_000_000);
        maxBytesPerSender = (long) integer(p, "max_pending_bytes_per_sender_kib",
                (int) (Reassembler.DEFAULT_MAX_BYTES_PER_SENDER / 1024), 28, 1_048_576) * 1024L;
        maxBytesTotal = (long) integer(p, "max_pending_bytes_total_kib",
                (int) (Reassembler.DEFAULT_MAX_BYTES_TOTAL / 1024), 28, 4_194_304) * 1024L;
        disconnectAfterRefused = integer(p, "disconnect_after_refused", 2000, 0, 10_000_000);
        violationWindowSeconds = integer(p, "violation_window_seconds", 10, 1, 3600);
        warnIntervalSeconds = integer(p, "warn_interval_seconds", 30, 1, 86_400);
    }

    public static NetLimits defaults() {
        return new NetLimits(new Properties());
    }

    public static NetLimits parse(Properties props) {
        return new NetLimits(props);
    }

    /** Reads the file in {@code dir}, writing it with the defaults first when it is missing. */
    public static NetLimits load(File dir) {
        File file = new File(dir, FILE_NAME);
        if (!file.isFile()) {
            NetLimits d = defaults();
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
        out.setProperty("frame_burst", String.valueOf(frameBurst));
        out.setProperty("frames_per_second", String.valueOf(framesPerSecond));
        out.setProperty("byte_burst", String.valueOf(byteBurst));
        out.setProperty("bytes_per_second", String.valueOf(bytesPerSecond));
        out.setProperty("ordinary_burst", String.valueOf(ordinaryBurst));
        out.setProperty("ordinary_per_second", String.valueOf(ordinaryPerSecond));
        out.setProperty("expensive_burst", String.valueOf(expensiveBurst));
        out.setProperty("expensive_per_second", String.valueOf(expensivePerSecond));
        out.setProperty("max_queued_per_player", String.valueOf(maxQueuedPerPlayer));
        out.setProperty("max_queued_total", String.valueOf(maxQueuedTotal));
        out.setProperty("max_pending_transfers", String.valueOf(maxPendingTransfers));
        out.setProperty("max_pending_bytes_per_sender_kib", String.valueOf(maxBytesPerSender / 1024));
        out.setProperty("max_pending_bytes_total_kib", String.valueOf(maxBytesTotal / 1024));
        out.setProperty("disconnect_after_refused", String.valueOf(disconnectAfterRefused));
        out.setProperty("violation_window_seconds", String.valueOf(violationWindowSeconds));
        out.setProperty("warn_interval_seconds", String.valueOf(warnIntervalSeconds));
        try {
            Files.createDirectories(file.getAbsoluteFile().getParentFile().toPath());
            try (OutputStream o = Files.newOutputStream(file.toPath())) {
                out.store(o, "Limits on what clients may send to the server. A value that is out of range keeps its default."
                        + " disconnect_after_refused=0 never disconnects a flooding player, it only refuses the traffic.");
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

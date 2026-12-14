/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.game;

/**
 * A block named by an Observation or Interaction task: {@code namespace:name}, or {@code namespace:name@meta} for one
 * metadata value (0 to 15). Without {@code @meta} every metadata value matches.
 */
public final class BlockSpec {

    public record Parsed(String id, int meta) {

        public boolean hasMeta() {
            return meta >= 0;
        }
    }

    private BlockSpec() {}

    public static Parsed parse(String spec) {
        String s = spec == null ? "" : spec.strip();
        int at = s.lastIndexOf('@');
        if (at > 0) {
            try {
                int meta = Integer.parseInt(s.substring(at + 1));
                if (meta >= 0 && meta <= 15) {
                    return new Parsed(s.substring(0, at), meta);
                }
            } catch (NumberFormatException ex) {
                return new Parsed(s, -1);
            }
        }
        return new Parsed(s, -1);
    }

    public static String idOf(String spec) {
        return parse(spec).id();
    }

    /**
     * The one id a liquid goes by. In 1.12.2 water and lava have a second block ({@code flowing_water},
     * {@code flowing_lava}) that the game swaps in while the liquid is moving, so both names mean the same liquid.
     */
    public static String liquidId(String id) {
        return switch (id) {
            case "minecraft:flowing_water" -> "minecraft:water";
            case "minecraft:flowing_lava" -> "minecraft:lava";
            default -> id;
        };
    }

    /** {@link #matches} for a liquid block the player looks at: either of a liquid's two ids matches both blocks. */
    public static boolean matchesLiquid(String seenId, int seenMeta, String spec, boolean ignoreMetadata) {
        Parsed wanted = parse(spec);
        return liquidId(wanted.id()).equals(liquidId(seenId)) && (ignoreMetadata || !wanted.hasMeta() || wanted.meta() == seenMeta);
    }

    public static boolean matches(String seenId, int seenMeta, String spec, boolean ignoreMetadata) {
        Parsed wanted = parse(spec);
        return wanted.id().equals(seenId) && (ignoreMetadata || !wanted.hasMeta() || wanted.meta() == seenMeta);
    }
}

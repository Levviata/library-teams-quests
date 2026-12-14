/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.game;

import javax.annotation.Nullable;

/**
 * Finds the first liquid along a line of sight. The game's own ray trace only stops at source blocks, so this walks
 * the block cells the line crosses, in order, and tests the part of each cell the liquid in it fills.
 */
public final class FluidRay {

    /** The part of a cell's height that liquid fills, as {@code {bottom, top}} from 0 to 1, or null when the cell has none. */
    public interface Cells {
        @Nullable
        double[] filled(int x, int y, int z);
    }

    private FluidRay() {}

    /**
     * The cell {@code {x, y, z}} of the first liquid the line reaches, or null. {@code (dx, dy, dz)} is a unit vector
     * and {@code max} the distance to look, which the caller cuts short at the first solid block.
     */
    @Nullable
    public static int[] first(double x, double y, double z, double dx, double dy, double dz, double max, Cells cells) {
        double[] from = {x, y, z};
        double[] dir = {dx, dy, dz};
        int[] cell = new int[3];
        int[] step = new int[3];
        double[] next = new double[3];
        double[] per = new double[3];
        for (int i = 0; i < 3; i++) {
            cell[i] = (int) Math.floor(from[i]);
            step[i] = dir[i] > 0 ? 1 : -1;
            per[i] = dir[i] == 0 ? Double.POSITIVE_INFINITY : Math.abs(1 / dir[i]);
            double toEdge = dir[i] > 0 ? cell[i] + 1 - from[i] : from[i] - cell[i];
            next[i] = dir[i] == 0 ? Double.POSITIVE_INFINITY : toEdge * per[i];
        }
        double in = 0;
        while (in <= max) {
            int axis = next[0] <= next[1] && next[0] <= next[2] ? 0 : next[1] <= next[2] ? 1 : 2;
            double out = Math.min(next[axis], max);
            double[] fill = cells.filled(cell[0], cell[1], cell[2]);
            if (fill != null && fill[1] > fill[0]) {
                // The line crosses the whole cell sideways here, so only the heights have to overlap.
                double a = y + dy * in;
                double b = y + dy * out;
                if (Math.max(a, b) >= cell[1] + fill[0] && Math.min(a, b) <= cell[1] + fill[1]) {
                    return cell;
                }
            }
            if (next[axis] >= max) {
                return null;
            }
            in = next[axis];
            next[axis] += per[axis];
            cell[axis] += step[axis];
        }
        return null;
    }
}

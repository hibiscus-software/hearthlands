/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import software.hibiscus.hearthlands.terrain.noise.Hashing;

/**
 * Small rock clusters: the plane is cut into cells, and a cell holds at most
 * one 2x2, 2x3 or 3x2 cluster. Clusters never shrink to a single block and
 * never grow into sheets. A pure function of the seed and position.
 */
public final class Clusters {
    /** Salt for the granite clusters, shared by the sampler's beds and ramps and the palette's cut banks. */
    public static final long GRANITE_SALT = 0x6A2A11EL;
    /** Cell size in blocks. */
    private static final int CELL = 5;

    private Clusters() {
    }

    /** Whether a column is in a cluster; {@code chance} is the share of cells that hold one. */
    public static boolean at(long seed, int x, int z, double chance) {
        int cx = Math.floorDiv(x, CELL);
        int cz = Math.floorDiv(z, CELL);
        long h = Hashing.hash(seed, cx, cz);
        if (Hashing.unit(h) >= chance) {
            return false;
        }
        long bits = Hashing.mix(h);
        int w = 2 + (int) (bits & 1L);
        int d = w == 2 ? 2 + (int) ((bits >>> 1) & 1L) : 2;
        int ox = (int) Long.remainderUnsigned(bits >>> 8, CELL - w + 1);
        int oz = (int) Long.remainderUnsigned(bits >>> 24, CELL - d + 1);
        int lx = x - cx * CELL - ox;
        int lz = z - cz * CELL - oz;
        return lx >= 0 && lx < w && lz >= 0 && lz < d;
    }
}

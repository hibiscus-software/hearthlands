/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/**
 * Surface material of a column, from open land down to the water bed. Plain
 * dirt is never a top block: vanilla grass would spread onto it.
 */
public enum SurfaceKind {
    /** Grass over dirt: open land. */
    GRASS,
    /** Thin grass that does not spread: a few blocks back from the water. */
    SPARSE_GRASS,
    /** Damp turf right beside the water. */
    WET_TURF,
    /** Mud at the waterline and on pond beds. */
    MUD,
    /** A little coarse dirt at the waterline. */
    COARSE_DIRT,
    /** Steep outer bank of one of the tightest bends: rooted and coarse dirt and bits of granite. */
    CUT_BANK,
    /** A small cluster of granite in a fast bed or a step sill. */
    GRANITE,
    /** Gravel bed: narrow, fast water. */
    GRAVEL,
    /** Pebble bed: fast water and shallow edges. */
    RIVER_PEBBLES,
    /** Sand bed: wide, slow water. */
    SAND,
    /** Wet sand: the shallow edge of flowing water. */
    WET_SAND,
    /** Silt: slow water and still water. */
    SILT,
    /** Clay patches in the slowest water and ponds. */
    CLAY,
    /** Sand point bar on the inside of a bend, flush with the water. */
    SAND_BAR,
    /** Gravel point bar on the inside of a bend, flush with the water. */
    GRAVEL_BAR;

    /** Grass-like land cover, which turns into the waterline strip where it touches water. */
    public boolean isTurf() {
        return this == GRASS || this == SPARSE_GRASS || this == WET_TURF;
    }
}

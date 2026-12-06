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
    /** A small cluster of granite in a fast bed or under a step's ramp. */
    GRANITE,
    /** Gravel bed: narrow, fast water. */
    GRAVEL,
    /** Pebble bed: fast water and shallow edges. */
    RIVER_PEBBLES,
    /** Sand bed: wide, slow water. */
    SAND,
    /** Wet sand: the shallow edge of flowing water. */
    WET_SAND,
    /** Sand with pebbles: the band between pebbles or gravel and sand, and small patches on bars and beds. */
    PEBBLY_SAND,
    /** Mud with grass growing through: the band between wet turf and mud. */
    GRASSY_MUD,
    /** Silt: slow water and still water. */
    SILT,
    /** Clay patches in the slowest water and ponds. */
    CLAY,
    /** Sand point bar on the inside of a bend, flush with the water. */
    SAND_BAR,
    /** Gravel point bar on the inside of a bend, flush with the water. */
    GRAVEL_BAR;

    /** The material a column shows under water: land-only cover turns into a bed. */
    public SurfaceKind underWater() {
        return switch (this) {
            case GRASS, SPARSE_GRASS, WET_TURF, COARSE_DIRT, CUT_BANK -> GRAVEL;
            case SAND_BAR -> WET_SAND;
            case GRAVEL_BAR -> RIVER_PEBBLES;
            case GRASSY_MUD -> MUD;
            default -> this;
        };
    }

    /** Sand or wet sand on top. */
    public boolean isSandy() {
        return this == SAND || this == WET_SAND || this == SAND_BAR;
    }

    /** River pebbles or gravel on top. */
    public boolean isGravelly() {
        return this == GRAVEL || this == RIVER_PEBBLES || this == GRAVEL_BAR;
    }

    /** Grass-like land cover, which turns into the waterline strip where it touches water. */
    public boolean isTurf() {
        return this == GRASS || this == SPARSE_GRASS || this == WET_TURF;
    }
}

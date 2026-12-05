/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/**
 * Which surface material a column gets. Going from open land to the middle
 * of a river the usual order is grass, grass with coarse dirt and mud
 * patches, mud or dirt at the waterline, then sand, gravel and clay under
 * water. Boundaries between them are dithered, never fixed rings.
 */
public enum SurfaceKind {
    /** Grass over dirt. */
    GRASS,
    /** Coarse dirt patches in the grass near water. */
    COARSE_DIRT,
    /** Bare dirt at the waterline. */
    DIRT,
    /** Mud at the waterline and on pond beds. */
    MUD,
    /** Gravel bed: narrow, fast water. */
    GRAVEL,
    /** Sand bed: wide, slow water. */
    SAND,
    /** Clay bed: the slowest water and ponds. */
    CLAY,
    /** Sand point bar on the inside of a bend, flush with the water. */
    SAND_BAR,
    /** Gravel point bar on the inside of a bend, flush with the water. */
    GRAVEL_BAR,
    /** Steep outer bank of one of the tightest bends, exposing dirt and clay. */
    CUT_BANK
}

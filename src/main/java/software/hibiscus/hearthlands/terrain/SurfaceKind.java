/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/** Which surface material a column gets. Bed kinds are used under water. */
public enum SurfaceKind {
    /** Grass over dirt. */
    GRASS,
    /** Gravel river or creek bed. */
    RIVERBED_GRAVEL,
    /** Sand river bed in slow, wide stretches. */
    RIVERBED_SAND,
    /** Sand point bar on the inside of a bend. */
    SAND_BAR,
    /** Gravel point bar on the inside of a bend. */
    GRAVEL_BAR,
    /** Steep outer bank of a bend, exposing dirt and clay. */
    CUT_BANK,
    /** Marshy mud, on pond and oxbow edges and beds. */
    MUD,
    /** Clay patches. */
    CLAY,
    /** Sand patches on pond shores. */
    SAND
}

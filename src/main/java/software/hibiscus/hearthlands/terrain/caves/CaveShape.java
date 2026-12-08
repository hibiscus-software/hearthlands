/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.caves;

/**
 * One piece of the cave system: a cavern, a tunnel, a shaft or part of an
 * entrance. Every shape is convex enough that a vertical line meets it in at
 * most a few spans, so the sampler asks it column by column. Shapes are
 * immutable and pure functions of the seed.
 */
public interface CaveShape {
    /** Bounding box, inclusive. */
    int minX();

    int maxX();

    int minZ();

    int maxZ();

    /** Adds this shape's open spans in the column at {@code (x, z)}. */
    void spans(int x, int z, Spans out);

    /** Height of the breakdown pile at a column, 0 for none. */
    default double rubble(int x, int z) {
        return 0.0;
    }

    /** Floor Y the breakdown pile rests on (the pile starts on the first floor at or above this). */
    default int rubbleBase() {
        return Integer.MIN_VALUE;
    }

    default boolean overlaps(int minX, int minZ, int maxX, int maxZ) {
        return this.minX() <= maxX && this.maxX() >= minX && this.minZ() <= maxZ && this.maxZ() >= minZ;
    }
}

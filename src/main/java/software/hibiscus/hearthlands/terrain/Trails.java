/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.List;

/**
 * Animal trails (handoff 08, part E). Stub: no trails yet.
 */
public final class Trails {
    /**
     * A trail's centre line as points, for the preview and tests.
     *
     * @param xs          x of each point
     * @param zs          z of each point
     * @param endsAtWater whether the trail ends at a shore
     */
    public record Trail(int[] xs, int[] zs, boolean endsAtWater) {
    }

    private final TerrainSampler sampler;

    Trails(TerrainSampler sampler) {
        this.sampler = sampler;
    }

    /**
     * The trail surface of a column (centre material or edge), or null off
     * trails. {@code current} is the column's own turf (grass, sparse grass or wet turf).
     */
    public SurfaceKind surfaceAt(int x, int z, SurfaceKind current) {
        return null;
    }

    /** Whether any part of a trail is within {@code margin} blocks of a column. */
    public boolean near(int x, int z, double margin) {
        return false;
    }

    /** Trails that pass through a rectangle. */
    public List<Trail> trailsIn(int minX, int minZ, int maxX, int maxZ) {
        return List.of();
    }
}

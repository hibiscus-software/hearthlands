/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/**
 * Rock patches (handoff 08, part D). Stub: no patches yet.
 */
public final class RockPatches {
    private final TerrainSampler sampler;
    private final Trails trails;
    private final Erratics erratics;

    RockPatches(TerrainSampler sampler, Trails trails, Erratics erratics) {
        this.sampler = sampler;
        this.trails = trails;
        this.erratics = erratics;
    }

    /** The rock patch surface of a turf column, or null outside patches. */
    public SurfaceKind surfaceAt(int x, int z, SurfaceKind current) {
        return null;
    }
}

/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/**
 * Features on open land that come before the plants: animal trails and
 * rock patches (top-block surfaces, flush with the ground) and glacial
 * erratics (boulders). Pure functions of the seed and position.
 *
 * <p>None of these may call {@link TerrainSampler#sampleArea} or
 * {@link TerrainSampler#sample}: the sampler calls {@link #overlay} from
 * inside {@code sampleArea}. They may use the sampler's height layers and
 * {@link TerrainSampler#waterDistance}.
 */
public final class GroundFeatures {
    private final Trails trails;
    private final Erratics erratics;
    private final RockPatches rockPatches;

    GroundFeatures(TerrainSampler sampler) {
        this.trails = new Trails(sampler);
        this.erratics = new Erratics(sampler, this.trails);
        this.rockPatches = new RockPatches(sampler, this.trails, this.erratics);
    }

    public Trails trails() {
        return this.trails;
    }

    public Erratics erratics() {
        return this.erratics;
    }

    public RockPatches rockPatches() {
        return this.rockPatches;
    }

    /**
     * Puts trails and rock patches on the open land columns of a sampled
     * area (row by row), in place. Trails win over rock patches. Only grass,
     * sparse grass and wet turf columns without water change; heights never do.
     */
    void overlay(int x0, int z0, int width, int depth, ColumnSample[] columns) {
        for (int dz = 0; dz < depth; dz++) {
            for (int dx = 0; dx < width; dx++) {
                int i = dz * width + dx;
                ColumnSample c = columns[i];
                if (c.hasWater() || !c.surface().isTurf()) {
                    continue;
                }
                int x = x0 + dx;
                int z = z0 + dz;
                SurfaceKind s = this.trails.surfaceAt(x, z, c.surface());
                if (s == null) {
                    s = this.rockPatches.surfaceAt(x, z, c.surface());
                }
                if (s != null && s != c.surface()) {
                    columns[i] = new ColumnSample(c.height(), c.waterLevel(), c.waterType(), s, c.step(), c.flow());
                }
            }
        }
    }
}

/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import software.hibiscus.hearthlands.terrain.noise.CellCache;
import software.hibiscus.hearthlands.terrain.noise.Hashing;
import software.hibiscus.hearthlands.terrain.noise.SimplexNoise;

/**
 * Round kettle ponds on a jittered grid, biased toward wet hollows and kept
 * away from rivers and creeks. Each pond, including its rim and the slope
 * back to the open land, stays inside its own cell, so a column only ever
 * looks at one candidate.
 */
final class PondField {
    static final double TRANSITION = 16.0;

    record Pond(
        double x,
        double z,
        double radius,
        double wobble,
        double shapeOffset,
        int depth,
        int waterLevel,
        double rimHeight,
        double sandAngle
    ) {
    }

    private final long seed;
    private final TerrainSettings.Ponds settings;
    private final HeightLayers layers;
    private final ChannelField rivers;
    private final ChannelField creeks;
    private final SimplexNoise edgeNoise;
    private final CellCache<Pond> cache;

    PondField(long seed, TerrainSettings.Ponds settings, HeightLayers layers, ChannelField rivers, ChannelField creeks) {
        this.seed = Hashing.derive(seed, "ponds");
        this.settings = settings;
        this.layers = layers;
        this.rivers = rivers;
        this.creeks = creeks;
        this.edgeNoise = new SimplexNoise(Hashing.derive(seed, "ponds/edge"));
        this.cache = new CellCache<>(1024, this::candidate);
    }

    private double margin() {
        TerrainSettings.Ponds s = this.settings;
        double extent = s.maxRadius() * (1.0 + s.wobble()) + s.rimWidth() + TRANSITION + 1.0;
        return Math.min(extent, s.cellSize() * 0.5);
    }

    private Pond candidate(int cellX, int cellZ) {
        TerrainSettings.Ponds s = this.settings;
        if (s.occupancy() <= 0.0) {
            return null;
        }
        long h = Hashing.hash(this.seed, cellX, cellZ);
        double cell = s.cellSize();
        double margin = this.margin();
        double px = cellX * cell + margin + Hashing.unit(Hashing.mix(h + 1)) * (cell - 2.0 * margin);
        double pz = cellZ * cell + margin + Hashing.unit(Hashing.mix(h + 2)) * (cell - 2.0 * margin);

        double shape = this.layers.swellShape(px, pz);
        double wetness = this.layers.wetness(px, pz, shape);
        double chance = TerrainMath.clamp(s.occupancy() * (0.8 + 2.2 * wetness), 0.0, 0.95);
        if (Hashing.unit(h) >= chance) {
            return null;
        }

        double radius = TerrainMath.lerp(s.minRadius(), s.maxRadius(), Hashing.unit(Hashing.mix(h + 3)));
        double outer = radius * (1.0 + s.wobble()) + s.rimWidth();

        // Clearances use the robust channel distance: a meander can stray far from its belt.
        ChannelField.Probe river = this.rivers.probe(px, pz);
        if (river.width() > 0.0) {
            double toRiver = this.rivers.robustDistance(px, pz, river.distance()) - river.halfWidth();
            if (toRiver - outer < s.riverClearance()
                || toRiver - outer - TRANSITION < OxbowField.RIVER_GAP + 2.0 * OxbowField.RIM + 8.0 + OxbowField.TRANSITION
                || river.absBeltDistance() - this.rivers.floorHalfWidth(river.width()) - outer < 0.0) {
                return null;
            }
        }
        ChannelField.Probe creek = this.creeks.probe(px, pz);
        if (creek.strength() > 0.0 && creek.width() > 0.0) {
            double toCreek = this.creeks.robustDistance(px, pz, creek.distance()) - creek.halfWidth();
            if (toCreek - outer - TRANSITION < 1.0 + 30.0
                || creek.absBeltDistance() - this.creeks.valleyHalfWidth(creek.width()) - outer - TRANSITION < 0.0) {
                return null;
            }
        }

        double rimHeight = this.layers.base(px, pz) + this.layers.swells(px, pz, shape) + this.layers.hollow(wetness);
        int waterLevel = TerrainMath.floor(rimHeight) - 1;
        int depthRange = Math.max(0, s.maxDepth() - s.minDepth());
        int depth = Math.max(1, s.minDepth() + (int) (Hashing.unit(Hashing.mix(h + 4)) * (depthRange + 1)));
        double sandAngle = Hashing.unit(Hashing.mix(h + 5)) < 0.3 ? Hashing.unit(Hashing.mix(h + 6)) * Math.PI * 2.0 : Double.NaN;
        return new Pond(px, pz, radius, s.wobble(), Hashing.unit(Hashing.mix(h + 7)) * 1000.0, depth, waterLevel, rimHeight, sandAngle);
    }

    Pond at(double x, double z) {
        double cell = this.settings.cellSize();
        return this.cache.get(TerrainMath.floor(x / cell), TerrainMath.floor(z / cell));
    }

    Pond candidateAt(int cellX, int cellZ) {
        return this.cache.get(cellX, cellZ);
    }

    /** Radius of a pond's wobbly edge in the direction of a column. */
    double edgeRadius(Pond pond, double dx, double dz, double rho) {
        double cos = rho > 1.0e-6 ? dx / rho : 1.0;
        double sin = rho > 1.0e-6 ? dz / rho : 0.0;
        double n = this.edgeNoise.sample(pond.shapeOffset() + cos * 1.3, sin * 1.3);
        return pond.radius() * (1.0 + pond.wobble() * n);
    }
}

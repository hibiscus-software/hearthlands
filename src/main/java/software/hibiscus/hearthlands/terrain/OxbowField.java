/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.function.DoubleBinaryOperator;

import software.hibiscus.hearthlands.terrain.noise.CellCache;
import software.hibiscus.hearthlands.terrain.noise.Hashing;

/**
 * Crescent ponds outside tight river bends. Candidates come from a jittered
 * grid; a candidate is kept only if the river close to it bends tightly.
 * The crescent follows an arc around the bend's center of curvature, offset
 * outward from the river, so it reads as a cut-off loop.
 */
final class OxbowField {
    /** Land between the river edge and the crescent, plus one. */
    static final double RIVER_GAP = 4.0;
    /** How far past the crescent's edge its shore ramp reaches. */
    static final double REACH = 32.0;

    record Oxbow(
        double centerX,
        double centerZ,
        double dirX,
        double dirZ,
        double radius,
        double halfWidth,
        double halfAngle,
        int depth,
        int waterLevel,
        double rimHeight
    ) {
        /**
         * Distance from the crescent edge, negative inside. {@code fraction}
         * receives how far toward the middle of the band an inside point is
         * (1 = middle).
         */
        double edgeDistance(double x, double z, double[] fraction) {
            double vx = x - this.centerX;
            double vz = z - this.centerZ;
            double rho = Math.sqrt(vx * vx + vz * vz);
            double theta = Math.abs(Math.atan2(this.dirX * vz - this.dirZ * vx, this.dirX * vx + this.dirZ * vz));
            double radial = Math.abs(rho - this.radius);
            if (theta <= this.halfAngle) {
                double t = theta / this.halfAngle;
                double localHalfWidth = this.halfWidth * Math.sqrt(1.0 - t * t);
                if (fraction != null) {
                    fraction[0] = localHalfWidth > 0.0 ? TerrainMath.clamp01(1.0 - radial / localHalfWidth) : 0.0;
                }
                return radial - localHalfWidth;
            }
            if (fraction != null) {
                fraction[0] = 0.0;
            }
            return Math.hypot(rho * (theta - this.halfAngle), radial);
        }
    }

    private final long seed;
    private final TerrainSettings.Oxbows settings;
    private final ChannelField rivers;
    /** Floodplain height at a point on the river's centerline, which sets the river's water level there. */
    private final DoubleBinaryOperator riverRim;
    private final CellCache<Oxbow> cache;

    OxbowField(long seed, TerrainSettings.Oxbows settings, ChannelField rivers, DoubleBinaryOperator riverRim) {
        this.seed = Hashing.derive(seed, "oxbows");
        this.settings = settings;
        this.rivers = rivers;
        this.riverRim = riverRim;
        this.cache = new CellCache<>(1024, this::candidate);
    }

    private Oxbow candidate(int cellX, int cellZ) {
        TerrainSettings.Oxbows s = this.settings;
        if (s.chance() <= 0.0) {
            return null;
        }
        long h = Hashing.hash(this.seed, cellX, cellZ);
        if (Hashing.unit(h) >= s.chance()) {
            return null;
        }
        double cell = s.cellSize();
        double px = (cellX + Hashing.unit(Hashing.mix(h + 1))) * cell;
        double pz = (cellZ + Hashing.unit(Hashing.mix(h + 2))) * cell;
        double[] q = this.rivers.project(px, pz, 8);
        if (q == null || Math.hypot(q[0] - px, q[1] - pz) > cell * 0.5) {
            return null;
        }
        ChannelField.Probe probe = this.rivers.probe(q[0], q[1]);
        double width = probe.width();
        double kappa = this.rivers.curvatureAt(q[0], q[1]);
        if (width <= 0.0 || Math.abs(kappa) < 1.0e-6) {
            return null;
        }
        double bendRadius = 1.0 / Math.abs(kappa);
        if (bendRadius > s.maxBendRadius() * width || bendRadius < 0.8 * width) {
            return null;
        }
        // Curvature > 0 means the inside of the bend is on the negative side of the field.
        double inside = kappa > 0.0 ? -1.0 : 1.0;
        double inX = probe.gradX() * inside;
        double inZ = probe.gradZ() * inside;
        double centerX = q[0] + inX * bendRadius;
        double centerZ = q[1] + inZ * bendRadius;
        double halfWidth = TerrainMath.lerp(s.minWidth(), s.maxWidth(), Hashing.unit(Hashing.mix(h + 3))) * 0.5;
        double radius = bendRadius + width * 0.5 + RIVER_GAP + halfWidth;
        int depthRange = Math.max(0, s.maxDepth() - s.minDepth());
        int depth = s.minDepth() + (int) (Hashing.unit(Hashing.mix(h + 4)) * (depthRange + 1));
        double rimHeight = this.riverRim.applyAsDouble(q[0], q[1]);
        int waterLevel = TerrainMath.floor(rimHeight) - 1;
        return new Oxbow(
            centerX, centerZ, -inX, -inZ, radius, halfWidth, Math.toRadians(s.arcDegrees() * 0.5), Math.max(1, depth), waterLevel, rimHeight
        );
    }

    /**
     * The oxbow closest to a column, with its edge distance in {@code out[0]}
     * and band fraction in {@code out[1]}, or null if none is near.
     */
    Oxbow nearest(double x, double z, double[] out) {
        double cell = this.settings.cellSize();
        int cx = TerrainMath.floor(x / cell);
        int cz = TerrainMath.floor(z / cell);
        Oxbow best = null;
        double bestDistance = REACH;
        double[] fraction = new double[1];
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                Oxbow oxbow = this.cache.get(cx + dx, cz + dz);
                if (oxbow == null) {
                    continue;
                }
                double d = oxbow.edgeDistance(x, z, fraction);
                if (d < bestDistance) {
                    bestDistance = d;
                    best = oxbow;
                    out[0] = d;
                    out[1] = fraction[0];
                }
            }
        }
        return best;
    }

    Oxbow candidateAt(int cellX, int cellZ) {
        return this.cache.get(cellX, cellZ);
    }
}

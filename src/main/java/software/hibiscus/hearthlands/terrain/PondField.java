/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.List;
import software.hibiscus.hearthlands.terrain.noise.CellCache;
import software.hibiscus.hearthlands.terrain.noise.Hashing;
import software.hibiscus.hearthlands.terrain.noise.SimplexNoise;

/**
 * Kettle ponds on a jittered grid, biased toward wet hollows and kept away
 * from rivers and creeks. Ponds come in size classes (many small, few
 * large); each has its own elongation, orientation and 2- or 3-lobed
 * outline, and a few of the largest hold a small island. Each pond,
 * including the shore ramp back up to the open land, stays inside its own
 * cell, so a column only ever looks at one candidate.
 */
final class PondField {
    /** How far past the water's edge a pond's shore ramp can reach. */
    static final double TRANSITION = 18.0;
    /** The largest class keeps at least this much land to a river. */
    private static final double LARGE_RIVER_CLEARANCE = 32.0;
    /** Rough share of wet pond cells with room for a pond of the largest class. */
    private static final double LARGE_FIT = 0.2;

    /**
     * A pond. {@code radius} is half its longest axis, {@code elongation} the
     * ratio of its axes, {@code cos}/{@code sin} the direction of the long
     * axis. An island, if any, sits at ({@code islandX}, {@code islandZ}) with
     * radius {@code islandRadius} (0 for none).
     */
    record Pond(
        double x,
        double z,
        double radius,
        double elongation,
        double cos,
        double sin,
        double wobble,
        double lobes,
        int lobeCount,
        double lobePhase,
        double shapeOffset,
        int depth,
        int waterLevel,
        int sizeClass,
        double islandX,
        double islandZ,
        double islandRadius
    ) {
        /** Half the shortest axis. */
        double minorRadius() {
            return this.radius / this.elongation;
        }

        boolean hasIsland() {
            return this.islandRadius > 0.0;
        }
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

    /** Furthest a pond of this radius can reach from its center, water and shore ramp. */
    private double extent(double radius) {
        TerrainSettings.Ponds s = this.settings;
        return radius * (1.0 + s.wobble() + s.lobes()) + TRANSITION + 1.0;
    }

    private Pond candidate(int cellX, int cellZ) {
        TerrainSettings.Ponds s = this.settings;
        List<TerrainSettings.PondClass> classes = s.classes();
        if (s.occupancy() <= 0.0 || classes.isEmpty()) {
            return null;
        }
        long h = Hashing.hash(this.seed, cellX, cellZ);
        double cell = s.cellSize();
        // The center the cell would have for the smallest pond, to judge the ground.
        double cx = (cellX + 0.5) * cell;
        double cz = (cellZ + 0.5) * cell;
        double shape = this.layers.swellShape(cx, cz);
        double wetness = this.layers.wetness(cx, cz, shape);
        double chance = TerrainMath.clamp(s.occupancy() * (0.8 + 2.2 * wetness), 0.0, 0.95);
        if (Hashing.unit(h) >= chance) {
            return null;
        }

        // The largest class needs a lot of room and prefers broad, wet low ground, so it is tried first in
        // more cells than its share (only a fraction of cells can hold one); where it does not fit, the
        // cell falls back to the smaller classes, picked by their shares.
        int largest = classes.size() - 1;
        if (largest > 0 && wetness >= 0.15) {
            double tryLarge = Math.min(1.0, classes.get(largest).share() / LARGE_FIT);
            if (Hashing.unit(Hashing.mix(h + 6)) < tryLarge) {
                Pond pond = this.tryClass(cellX, cellZ, h, largest, classes.get(largest), true);
                if (pond != null) {
                    return pond;
                }
            }
        }
        int smaller = Math.max(1, largest);
        double total = 0.0;
        for (int i = 0; i < smaller; i++) {
            total += classes.get(i).share();
        }
        double pick = Hashing.unit(Hashing.mix(h + 5)) * total;
        int kind = smaller - 1;
        for (int i = 0; i < smaller; i++) {
            if (pick < classes.get(i).share()) {
                kind = i;
                break;
            }
            pick -= classes.get(i).share();
        }
        for (; kind >= 0; kind--) {
            Pond pond = this.tryClass(cellX, cellZ, h, kind, classes.get(kind), false);
            if (pond != null) {
                return pond;
            }
        }
        return null;
    }

    private Pond tryClass(int cellX, int cellZ, long h, int kind, TerrainSettings.PondClass c, boolean large) {
        TerrainSettings.Ponds s = this.settings;
        double cell = s.cellSize();
        double u = Hashing.unit(Hashing.mix(h + 3 + 16L * kind));
        double radius = TerrainMath.lerp(c.minRadius(), c.maxRadius(), u);
        double margin = Math.min(this.extent(radius), cell * 0.5);
        if (this.extent(radius) > cell * 0.5) {
            radius = Math.max(c.minRadius(), (cell * 0.5 - TRANSITION - 1.0) / (1.0 + s.wobble() + s.lobes()));
        }
        double px = cellX * cell + margin + Hashing.unit(Hashing.mix(h + 1)) * (cell - 2.0 * margin);
        double pz = cellZ * cell + margin + Hashing.unit(Hashing.mix(h + 2)) * (cell - 2.0 * margin);
        double outer = radius * (1.0 + s.wobble() + s.lobes()) + 2.0;

        // Clearances use the robust channel distance: a meander can stray far from its belt.
        double clearance = large ? Math.max(s.riverClearance(), LARGE_RIVER_CLEARANCE) : s.riverClearance();
        ChannelField.Probe river = this.rivers.probe(px, pz);
        if (river.width() > 0.0) {
            double toRiver = this.rivers.robustDistance(px, pz, river.distance()) - river.halfWidth();
            if (toRiver - outer < clearance
                || toRiver - outer - TRANSITION < OxbowField.RIVER_GAP + 8.0 + OxbowField.REACH
                || river.absBeltDistance() - this.rivers.floorHalfWidth(river.width()) - outer < 0.0) {
                return null;
            }
        }
        ChannelField.Probe creek = this.creeks.probe(px, pz);
        if (creek.strength() > 0.0 && creek.width() > 0.0) {
            double toCreek = this.creeks.robustDistance(px, pz, creek.distance()) - creek.halfWidth();
            if (toCreek - outer - TRANSITION < 16.0
                || creek.absBeltDistance() - this.creeks.valleyHalfWidth(creek.width()) - outer - TRANSITION < 0.0) {
                return null;
            }
        }

        double shape = this.layers.swellShape(px, pz);
        double rimHeight = this.layers.base(px, pz) + this.layers.swells(px, pz, shape);
        int waterLevel = TerrainMath.floor(rimHeight) - 1;
        // Depth grows with the radius across the class.
        double t = c.maxRadius() > c.minRadius() ? TerrainMath.clamp01((radius - c.minRadius()) / (c.maxRadius() - c.minRadius())) : 0.5;
        int depth = Math.max(1, (int) Math.round(TerrainMath.lerp(c.minDepth(), c.maxDepth(), t)));

        double elongation = TerrainMath.lerp(1.0, Math.max(1.0, s.maxElongation()), Hashing.unit(Hashing.mix(h + 8)));
        double angle = Hashing.unit(Hashing.mix(h + 9)) * Math.PI;
        int lobeCount = 2 + (int) (Hashing.mix(h + 10) & 1L);
        double lobePhase = Hashing.unit(Hashing.mix(h + 11)) * Math.PI * 2.0;

        double islandX = 0.0;
        double islandZ = 0.0;
        double islandRadius = 0.0;
        double minor = radius / elongation;
        if (large && Hashing.unit(Hashing.mix(h + 12)) < s.islandChance()) {
            // 3-8 blocks across, off-center along the long axis, with open water all around.
            double r = TerrainMath.lerp(1.5, 4.0, Hashing.unit(Hashing.mix(h + 13)));
            r = Math.min(r, minor * (1.0 - s.wobble() - s.lobes()) * 0.4);
            if (r >= 1.5) {
                double along = (Hashing.unit(Hashing.mix(h + 14)) - 0.5) * radius * 0.6;
                islandX = px + Math.cos(angle) * along;
                islandZ = pz + Math.sin(angle) * along;
                islandRadius = r;
            }
        }
        return new Pond(
            px, pz, radius, elongation, Math.cos(angle), Math.sin(angle), s.wobble(), s.lobes(), lobeCount, lobePhase,
            Hashing.unit(Hashing.mix(h + 7)) * 1000.0, depth, waterLevel, kind, islandX, islandZ, islandRadius
        );
    }

    Pond at(double x, double z) {
        double cell = this.settings.cellSize();
        return this.cache.get(TerrainMath.floor(x / cell), TerrainMath.floor(z / cell));
    }

    Pond candidateAt(int cellX, int cellZ) {
        return this.cache.get(cellX, cellZ);
    }

    /**
     * Signed distance in blocks from a column to the pond's water's edge,
     * negative in the water. The outline is an ellipse with a 2- or 3-lobed
     * term and a smooth wobble; an island counts as land.
     */
    double edgeDistance(Pond pond, double x, double z) {
        double dx = x - pond.x();
        double dz = z - pond.z();
        // Long-axis and short-axis coordinates; the short one is stretched so the outline is a circle.
        double u = dx * pond.cos() + dz * pond.sin();
        double v = (-dx * pond.sin() + dz * pond.cos()) * pond.elongation();
        double rho = Math.sqrt(u * u + v * v);
        double cos = rho > 1.0e-6 ? u / rho : 1.0;
        double sin = rho > 1.0e-6 ? v / rho : 0.0;
        double phi = Math.atan2(sin, cos);
        double n = this.edgeNoise.sample(pond.shapeOffset() + cos * 1.3, sin * 1.3);
        double edge = pond.radius() * (1.0 + pond.wobble() * n + pond.lobes() * Math.cos(pond.lobeCount() * phi + pond.lobePhase()));
        // Back to blocks: the stretched distance shrinks by the local stretch of the short axis.
        double e2 = pond.elongation() * pond.elongation();
        double vr = v / pond.elongation();
        double stretch = rho > 1.0e-6 ? Math.sqrt(u * u + e2 * e2 * vr * vr) / rho : 1.0;
        double d = (rho - edge) / Math.max(1.0, stretch);
        if (pond.hasIsland()) {
            double island = pond.islandRadius() - Math.hypot(x - pond.islandX(), z - pond.islandZ());
            d = Math.max(d, island);
        }
        return d;
    }

    /** True on a pond's island. */
    static boolean onIsland(Pond pond, double x, double z) {
        return pond.hasIsland() && Math.hypot(x - pond.islandX(), z - pond.islandZ()) < pond.islandRadius();
    }
}

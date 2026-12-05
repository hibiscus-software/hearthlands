/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.ArrayList;
import java.util.List;

import software.hibiscus.hearthlands.terrain.noise.Hashing;
import software.hibiscus.hearthlands.terrain.noise.SimplexNoise;

/**
 * Answers what every column looks like, as a pure function of
 * {@code (seed, x, z)}. No Minecraft classes are used here, so the chunk
 * generator, the debug renderer and the tests all share this code.
 *
 * <p>A column is computed in two passes. The raw pass shapes the land and
 * decides water from the layered noise fields. The resolve pass looks at the
 * four neighbors' raw results and raises any land column that touches water
 * to at least one block above that water. Both passes only read pure
 * functions, so the result never depends on what was generated before.
 *
 * <p>Instances are immutable apart from small lock-free caches and are safe
 * to share between threads.
 */
public final class TerrainSampler {
    private static final double PATCH_WAVELENGTH = 11.0;

    private final long seed;
    private final TerrainSettings settings;
    private final HeightLayers layers;
    private final ChannelField rivers;
    private final ChannelField creeks;
    private final OxbowField oxbows;
    private final PondField ponds;
    private final SimplexNoise patches;
    private final SimplexNoise patches2;

    /**
     * Reach of the resolve pass's slope limiter: land is lifted to within one
     * block per block of any land column this close (Manhattan distance).
     */
    private static final int SLOPE_REACH = 4;
    /**
     * Ramp length of the valley floor around the channel itself, for the
     * places where a meander strays past the flat floor of its belt.
     */
    private static final double LOCAL_RAMP = 30.0;

    /** Raw per-column result before the resolve pass. */
    private record Raw(int height, int waterLevel, WaterType waterType, SurfaceKind surface) {
        boolean isWater() {
            return this.waterType != WaterType.NONE;
        }
    }

    /** Debug view of a channel field at one column. */
    public record ChannelInfo(double value, double distance, double curvature, double width, boolean outside) {
    }

    public TerrainSampler(long seed, TerrainSettings settings) {
        this.seed = seed;
        this.settings = settings;
        this.layers = new HeightLayers(seed, settings);
        this.rivers = new ChannelField(seed, "rivers", settings.rivers());
        this.creeks = new ChannelField(seed, "creeks", settings.creeks());
        this.oxbows = new OxbowField(seed, settings.oxbows(), this.rivers, this.layers);
        this.ponds = new PondField(seed, settings.ponds(), this.layers, this.rivers, this.creeks);
        this.patches = new SimplexNoise(Hashing.derive(seed, "surface/patches"));
        this.patches2 = new SimplexNoise(Hashing.derive(seed, "surface/patches2"));
    }

    public long seed() {
        return this.seed;
    }

    public TerrainSettings settings() {
        return this.settings;
    }

    /** The base layer alone. */
    public double baseHeight(double x, double z) {
        return this.layers.base(x, z);
    }

    /** Samples one column. */
    public ColumnSample sample(int x, int z) {
        return this.sampleArea(x, z, 1, 1)[0];
    }

    /**
     * Samples a rectangle of columns, row by row (index {@code dz * width + dx}).
     * Every column depends only on the raw results of its own small
     * neighborhood, so this gives exactly the same result as sampling the
     * columns one at a time or as part of any other area.
     */
    public ColumnSample[] sampleArea(int x0, int z0, int width, int depth) {
        int border = SLOPE_REACH;
        int rw = width + 2 * border;
        Raw[] grid = new Raw[rw * (depth + 2 * border)];
        ColumnSample[] out = new ColumnSample[width * depth];
        for (int dz = 0; dz < depth; dz++) {
            for (int dx = 0; dx < width; dx++) {
                out[dz * width + dx] = this.resolve(grid, rw, x0 - border, z0 - border, dx + border, dz + border);
            }
        }
        return out;
    }

    private Raw rawAt(Raw[] grid, int rw, int gx0, int gz0, int gx, int gz) {
        int i = gz * rw + gx;
        Raw raw = grid[i];
        if (raw == null) {
            raw = this.raw(gx0 + gx, gz0 + gz);
            grid[i] = raw;
        }
        return raw;
    }

    /**
     * The resolve pass, for one column:
     * <ol>
     *   <li>Land is lifted to at most one block below any land column next to
     *       it, two below any column two away, and so on up to
     *       {@link #SLOPE_REACH}. This is the smallest surface over the raw land
     *       that never steps more than one block, so rough spots in the noise
     *       fields (and cut-bank lips) cannot make cliffs. It only fills,
     *       never digs, and ignores water so channels stay open.</li>
     *   <li>Land touching water is raised to at least one block above it.</li>
     * </ol>
     */
    private ColumnSample resolve(Raw[] grid, int rw, int gx0, int gz0, int gx, int gz) {
        Raw center = this.rawAt(grid, rw, gx0, gz0, gx, gz);
        if (center.isWater()) {
            return new ColumnSample(center.height(), center.waterLevel(), center.waterType(), center.surface());
        }
        int height = center.height();
        for (int dz = -SLOPE_REACH; dz <= SLOPE_REACH; dz++) {
            int reach = SLOPE_REACH - Math.abs(dz);
            for (int dx = -reach; dx <= reach; dx++) {
                Raw n = this.rawAt(grid, rw, gx0, gz0, gx + dx, gz + dz);
                if (!n.isWater()) {
                    height = Math.max(height, n.height() - Math.abs(dx) - Math.abs(dz));
                }
            }
        }
        int[][] sides = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
        for (int[] side : sides) {
            Raw n = this.rawAt(grid, rw, gx0, gz0, gx + side[0], gz + side[1]);
            if (n.isWater()) {
                height = Math.max(height, n.waterLevel() + 1);
            }
        }
        return new ColumnSample(height, ColumnSample.NO_WATER, WaterType.NONE, center.surface());
    }

    /** River field at a column, for debugging meanders. */
    public ChannelInfo riverInfo(double x, double z) {
        ChannelField.Probe p = this.rivers.probe(x, z);
        return new ChannelInfo(p.value(), p.distance(), p.curvature(), p.width(), p.outside());
    }

    /** Creek field at a column, for debugging. */
    public ChannelInfo creekInfo(double x, double z) {
        ChannelField.Probe p = this.creeks.probe(x, z);
        return new ChannelInfo(p.value(), p.distance(), p.curvature(), p.width(), p.outside());
    }

    /** Centers of accepted oxbow crescents in a block rectangle, as {x, z} pairs. */
    public List<double[]> oxbowsIn(int minX, int minZ, int maxX, int maxZ) {
        double cell = this.settings.oxbows().cellSize();
        List<double[]> found = new ArrayList<>();
        for (int cz = TerrainMath.floor(minZ / cell); cz <= TerrainMath.floor(maxZ / cell); cz++) {
            for (int cx = TerrainMath.floor(minX / cell); cx <= TerrainMath.floor(maxX / cell); cx++) {
                OxbowField.Oxbow o = this.oxbows.candidateAt(cx, cz);
                if (o != null) {
                    double mx = o.centerX() + o.dirX() * o.radius();
                    double mz = o.centerZ() + o.dirZ() * o.radius();
                    if (mx >= minX && mx <= maxX && mz >= minZ && mz <= maxZ) {
                        found.add(new double[] {mx, mz});
                    }
                }
            }
        }
        return found;
    }

    /** Centers of accepted kettle ponds in a block rectangle, as {x, z} pairs. */
    public List<double[]> pondsIn(int minX, int minZ, int maxX, int maxZ) {
        double cell = this.settings.ponds().cellSize();
        List<double[]> found = new ArrayList<>();
        for (int cz = TerrainMath.floor(minZ / cell); cz <= TerrainMath.floor(maxZ / cell); cz++) {
            for (int cx = TerrainMath.floor(minX / cell); cx <= TerrainMath.floor(maxX / cell); cx++) {
                PondField.Pond p = this.ponds.candidateAt(cx, cz);
                if (p != null && p.x() >= minX && p.x() <= maxX && p.z() >= minZ && p.z() <= maxZ) {
                    found.add(new double[] {p.x(), p.z()});
                }
            }
        }
        return found;
    }

    private Raw raw(int x, int z) {
        // Open land: the four named layers.
        double shape = this.layers.swellShape(x, z);
        double wetness = this.layers.wetness(x, z, shape);
        double h = this.layers.base(x, z) + this.layers.swells(x, z, shape) + this.layers.detail(x, z) + this.layers.hollow(wetness);

        // Rivers. The valley follows the smooth belt centerline; the water level and the floor right
        // around the channel come from the base layer at the channel's own centerline point, which the
        // columns of one cross-section share.
        ChannelField.Probe river = this.rivers.probe(x, z);
        double riverRim = this.layers.base(river.centerX(), river.centerZ());
        int riverLevel = TerrainMath.floor(riverRim) - 1;
        double riverHalf = river.halfWidth();
        double riverDist = river.absDistance();
        double riverBelt = river.absBeltDistance();
        double riverFloor = this.rivers.floorHalfWidth(river.width());
        double riverValley = this.rivers.valleyHalfWidth(river.width());
        double riverBeltRim = this.layers.base(river.beltCenterX(), river.beltCenterZ());

        // Creeks: same rules, fading in and out, and dropping to the river level near a river.
        ChannelField.Probe creek = this.creeks.probe(x, z);
        double creekHalf = creek.halfWidth();
        double creekDist = creek.absDistance();
        double creekBelt = creek.absBeltDistance();
        double creekFloor = this.creeks.floorHalfWidth(creek.width());
        double creekValley = this.creeks.valleyHalfWidth(creek.width());
        double creekGate = TerrainMath.smoothstep(0.0, 0.5, creek.strength());
        double creekRim = Double.NaN;
        if (creekGate > 0.0) {
            double riverCap = riverBeltRim + Math.max(0.0, riverBelt - riverFloor) * 0.1;
            creekRim = Math.min(this.layers.base(creek.centerX(), creek.centerZ()), riverCap);
            double beltRim = Math.min(this.layers.base(creek.beltCenterX(), creek.beltCenterZ()), riverCap);
            double beltW = 1.0 - TerrainMath.smoothstep(creekFloor, creekValley, creekBelt);
            double localW = this.localWeight(this.creeks, creek, x, z, creekHalf + 1.0, beltW);
            h = blendValley(h, Math.max(beltW, localW) * creekGate, beltRim);
        }

        // River valley: blend swells and detail out toward a flat floodplain one block above the water.
        double riverBeltW = 1.0 - TerrainMath.smoothstep(riverFloor, riverValley, riverBelt);
        double riverLocalW = this.localWeight(this.rivers, river, x, z, riverHalf + 2.0, riverBeltW);
        h = blendValley(h, Math.max(riverBeltW, riverLocalW), riverBeltRim);

        // Bend asymmetry: cut bank outside, point bar inside.
        // Measured by how far the channel has swung off the belt centerline: smooth, unlike raw contour curvature.
        double bend = TerrainMath.smoothstep(0.3, 1.0, river.swing(this.settings.rivers().meanderAmplitude()));
        boolean outside = river.outside();
        // Kept gentle along the bank (it is on top of the slope away from the water) so it never makes a 2-block step.
        double cut = outside ? TerrainMath.clamp01((bend - 0.1) / 0.7) * 2.0 : 0.0;
        double lip = Double.NEGATIVE_INFINITY;
        if (cut > 0.0 && riverDist >= riverHalf && riverDist < riverHalf + 8.0) {
            lip = riverRim + cut - 0.4 * Math.max(0.0, riverDist - riverHalf - 1.5);
        }

        // Oxbows: flatten a rim around the crescent at the river's floodplain height.
        double[] oxbowOut = new double[2];
        OxbowField.Oxbow oxbow = this.oxbows.nearest(x, z, oxbowOut);
        if (oxbow != null) {
            double e = oxbowOut[0];
            double w = 1.0 - TerrainMath.smoothstep(OxbowField.RIM, OxbowField.RIM + OxbowField.TRANSITION, e);
            h = TerrainMath.lerp(h, oxbow.rimHeight(), w);
        }

        // Kettle ponds: flat rim, then a gentle slope back to the open land.
        PondField.Pond pond = this.ponds.at(x, z);
        double pondEdge = Double.POSITIVE_INFINITY;
        double pondRho = 0.0;
        double pondRadius = 1.0;
        if (pond != null) {
            double dx = x - pond.x();
            double dz = z - pond.z();
            pondRho = Math.sqrt(dx * dx + dz * dz);
            pondRadius = this.ponds.edgeRadius(pond, dx, dz, pondRho);
            pondEdge = pondRho - pondRadius;
            double rim = this.settings.ponds().rimWidth();
            if (pondEdge < rim + PondField.TRANSITION) {
                double w = 1.0 - TerrainMath.smoothstep(rim, rim + PondField.TRANSITION, pondEdge);
                h = TerrainMath.lerp(h, pond.rimHeight(), w);
            }
        }

        double patch = this.patches.sample(x / PATCH_WAVELENGTH, z / PATCH_WAVELENGTH);
        double patch2 = this.patches2.sample(x / PATCH_WAVELENGTH, z / PATCH_WAVELENGTH);

        // Water, by priority: river, creek, oxbow, pond.
        if (riverDist < riverHalf) {
            return this.riverWater(river, riverLevel, riverDist / riverHalf, bend, outside, patch, patch2);
        }
        if (!Double.isNaN(creekRim) && creekHalf >= 0.6 && creekDist < creekHalf) {
            int level = TerrainMath.floor(creekRim) - 1;
            double a = creekDist / creekHalf;
            int depth = Math.max(1, (int) Math.round(creek.depth() * creek.strength() * (1.0 - a * a)));
            SurfaceKind bed = patch > 0.35 ? SurfaceKind.RIVERBED_SAND : SurfaceKind.RIVERBED_GRAVEL;
            return new Raw(level - depth, level, WaterType.CREEK, bed);
        }
        if (oxbow != null && oxbowOut[0] < 0.0 && riverDist >= riverHalf + OxbowField.RIVER_GAP) {
            int depth = Math.max(1, (int) Math.round(oxbow.depth() * Math.sqrt(oxbowOut[1])));
            SurfaceKind bed = patch > 0.2 ? SurfaceKind.CLAY : SurfaceKind.MUD;
            return new Raw(oxbow.waterLevel() - depth, oxbow.waterLevel(), WaterType.OXBOW, bed);
        }
        if (pond != null && pondEdge < 0.0) {
            double f = TerrainMath.clamp01(pondRho / pondRadius);
            int depth = Math.max(1, (int) Math.round(pond.depth() * (1.0 - f * f)));
            SurfaceKind bed = patch > 0.25 ? SurfaceKind.CLAY : SurfaceKind.MUD;
            return new Raw(pond.waterLevel() - depth, pond.waterLevel(), WaterType.POND, bed);
        }

        // Land surface.
        int top = TerrainMath.floor(h);
        SurfaceKind surface = SurfaceKind.GRASS;
        double bankDist = riverDist - riverHalf;
        if (river.width() > 0.0 && bankDist < 8.0) {
            if (cut >= 0.9 && bankDist < 1.5) {
                surface = SurfaceKind.CUT_BANK;
            } else if (!outside && bend > 0.2 && bankDist < 1.0 + 5.0 * bend && top <= riverLevel + 1) {
                surface = patch2 > 0.0 ? SurfaceKind.SAND_BAR : SurfaceKind.GRAVEL_BAR;
            }
        }
        if (surface == SurfaceKind.GRASS && oxbow != null && oxbowOut[0] < 2.0) {
            surface = patch > 0.3 ? SurfaceKind.CLAY : SurfaceKind.MUD;
        }
        if (surface == SurfaceKind.GRASS && pond != null && pondEdge < 1.5) {
            if (!Double.isNaN(pond.sandAngle()) && angleDistance(Math.atan2(z - pond.z(), x - pond.x()), pond.sandAngle()) < 0.9) {
                surface = SurfaceKind.SAND;
            } else if (patch > 0.3) {
                surface = SurfaceKind.CLAY;
            } else {
                surface = SurfaceKind.MUD;
            }
        }
        // No lip right against an oxbow: its rim stays flat.
        boolean lipAllowed = oxbow == null || oxbowOut[0] >= OxbowField.RIM;
        if (lipAllowed) {
            top = Math.max(top, TerrainMath.floor(lip));
        }
        return new Raw(top, ColumnSample.NO_WATER, WaterType.NONE, surface);
    }

    /** Blends the land toward a valley floor height. */
    private static double blendValley(double h, double w, double rim) {
        return w <= 0.0 || Double.isNaN(rim) ? h : TerrainMath.lerp(h, rim, w);
    }

    /**
     * Valley weight around the channel itself, for meanders that stray past
     * the flat floor of their belt. Uses the robust distance because the
     * plain estimate spikes near saddles of the field.
     */
    private double localWeight(ChannelField field, ChannelField.Probe probe, double x, double z, double start, double beltW) {
        // Skipped where the plain estimate says the channel is far away. That estimate can be off near
        // saddles, but any seam that leaves is smoothed out by the resolve pass's slope limiter.
        if (beltW >= 1.0 || probe.width() <= 0.0 || probe.absDistance() > start + LOCAL_RAMP + 24.0) {
            return 0.0;
        }
        double d = field.robustDistance(x, z, probe.distance());
        return 1.0 - TerrainMath.smoothstep(start, start + LOCAL_RAMP, d);
    }

    private Raw riverWater(ChannelField.Probe river, int level, double a, double bend, boolean outside, double patch, double patch2) {
        double symmetric = 1.0 - a * a;
        double profile = outside
            ? TerrainMath.lerp(symmetric, 1.0 - a * a * a * a, bend)
            : TerrainMath.lerp(symmetric, Math.pow(1.0 - a, 1.6), bend);
        int depth = Math.max(1, (int) Math.round(river.depth() * profile));

        TerrainSettings.Channels s = this.rivers.settings();
        double wide = s.maxWidth() > s.minWidth() ? (river.width() - s.minWidth()) / (s.maxWidth() - s.minWidth()) : 0.0;
        SurfaceKind bed = SurfaceKind.RIVERBED_GRAVEL;
        if (outside && bend > 0.3 && a > 0.55 && patch2 > 0.0) {
            bed = SurfaceKind.CLAY;
        } else if ((wide > 0.55 && patch > -0.2) || (!outside && bend > 0.3 && a > 0.5 && patch > 0.0)) {
            bed = SurfaceKind.RIVERBED_SAND;
        }
        return new Raw(level - depth, level, WaterType.RIVER, bed);
    }

    private static double angleDistance(double a, double b) {
        double d = Math.abs(a - b) % (Math.PI * 2.0);
        return d > Math.PI ? Math.PI * 2.0 - d : d;
    }
}

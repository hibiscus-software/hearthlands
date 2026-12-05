/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import software.hibiscus.hearthlands.terrain.noise.Hashing;
import software.hibiscus.hearthlands.terrain.noise.SimplexNoise;

/**
 * Answers what every column looks like, as a pure function of
 * {@code (seed, x, z)}. No Minecraft classes are used here, so the chunk
 * generator, the debug renderer and the tests all share this code.
 *
 * <p>A column is computed in two passes. The raw pass shapes the land and
 * decides water from the layered noise fields. The resolve pass evens out
 * any step of more than one block between nearby land columns and keeps land
 * at least level with the water beside it. Both passes only read pure
 * functions, so the result never depends on what was generated before.
 *
 * <p>Instances are immutable apart from small lock-free caches and are safe
 * to share between threads.
 */
public final class TerrainSampler {
    private static final double PATCH_WAVELENGTH = 4.5;
    private static final double BED_WAVELENGTH = 40.0;
    /** Width over which land materials change from the waterline to plain grass. */
    private static final double SHORE_MATERIAL_WIDTH = 3.5;
    /**
     * Valleys start easing back up to the open land at this fraction of the
     * meander belt's floor half-width, so the valley sides are long and
     * gentle. The floor keeps part of the swells, so this adds no flat ground.
     */
    private static final double VALLEY_EASE = 0.5;
    /** Steepest rise per block of a shore ramp. */
    private static final double MAX_SHORE_SLOPE = 0.75;
    /** Amplitude and wavelength of the wobble in shore distances, in blocks. */
    private static final double SHORE_WOBBLE = 1.2;
    private static final double SHORE_WOBBLE_WAVELENGTH = 14.0;
    /** How far from a river's edge its shore ramp is applied. */
    private static final double RIVER_REACH = 40.0;
    /** How far from a creek's edge its shore ramp is applied. */
    private static final double CREEK_REACH = 24.0;

    private final long seed;
    private final TerrainSettings settings;
    private final HeightLayers layers;
    private final ChannelField rivers;
    private final ChannelField creeks;
    private final OxbowField oxbows;
    private final PondField ponds;
    private final SimplexNoise patches;
    private final SimplexNoise patches2;
    private final SimplexNoise patches3;
    private final SimplexNoise beds;
    private final SimplexNoise shoreWobble;

    /** Reach of the resolve pass's slope limiter, in blocks (Manhattan distance). */
    private static final int SLOPE_REACH = 4;
    /**
     * Where a channel steps down a level, the upper reach pours over the
     * lower one as flowing water one block above its surface, and that
     * layer spreads up to seven blocks. Banks flush with the lower reach
     * this close to higher water get a one block lip so it cannot spill.
     */
    private static final int STEP_REACH = 8;
    /** Border of raw columns kept around an area for the resolve pass. */
    private static final int BORDER = SLOPE_REACH + STEP_REACH;
    /**
     * Ramp length of the valley floor around the channel itself, for the
     * places where a meander strays past the floor of its belt.
     */
    private static final double LOCAL_RAMP = 24.0;

    private static final int[][] SIDES = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};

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
        this.patches3 = new SimplexNoise(Hashing.derive(seed, "surface/patches3"));
        this.beds = new SimplexNoise(Hashing.derive(seed, "surface/beds"));
        this.shoreWobble = new SimplexNoise(Hashing.derive(seed, "shores/wobble"));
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
        Grid grid = new Grid(x0 - BORDER, z0 - BORDER, width + 2 * BORDER, depth + 2 * BORDER);
        ColumnSample[] out = new ColumnSample[width * depth];
        for (int dz = 0; dz < depth; dz++) {
            for (int dx = 0; dx < width; dx++) {
                out[dz * width + dx] = this.resolve(grid, dx + BORDER, dz + BORDER);
            }
        }
        return out;
    }

    /** Lazily filled raw columns and despeckled land heights around an area. */
    private final class Grid {
        private final int x0;
        private final int z0;
        private final int width;
        private final Raw[] raws;
        private final int[] heights;
        private final int[] lips;

        Grid(int x0, int z0, int width, int depth) {
            this.x0 = x0;
            this.z0 = z0;
            this.width = width;
            this.raws = new Raw[width * depth];
            this.heights = new int[width * depth];
            Arrays.fill(this.heights, Integer.MIN_VALUE);
            this.lips = new int[width * depth];
            Arrays.fill(this.lips, Integer.MAX_VALUE);
        }

        /** Cached {@link TerrainSampler#stepLip}. */
        int lip(int gx, int gz) {
            int i = gz * this.width + gx;
            int lip = this.lips[i];
            if (lip == Integer.MAX_VALUE) {
                lip = TerrainSampler.this.stepLip(this, gx, gz);
                this.lips[i] = lip;
            }
            return lip;
        }

        Raw raw(int gx, int gz) {
            int i = gz * this.width + gx;
            Raw raw = this.raws[i];
            if (raw == null) {
                raw = TerrainSampler.this.raw(this.x0 + gx, this.z0 + gz);
                this.raws[i] = raw;
            }
            return raw;
        }

        /**
         * Land height with single-column bumps and pits removed: a column
         * above (or below) every land neighbor drops (or rises) to the
         * nearest of them. Short-wavelength noise leaves these wherever a
         * small peak just clips a whole block.
         */
        int height(int gx, int gz) {
            int i = gz * this.width + gx;
            int h = this.heights[i];
            if (h == Integer.MIN_VALUE) {
                h = this.raw(gx, gz).height();
                int above = Integer.MAX_VALUE;
                int below = Integer.MIN_VALUE;
                int land = 0;
                boolean allAbove = true;
                boolean allBelow = true;
                for (int[] side : SIDES) {
                    Raw n = this.raw(gx + side[0], gz + side[1]);
                    if (n.isWater()) {
                        continue;
                    }
                    land++;
                    allAbove &= n.height() > h;
                    allBelow &= n.height() < h;
                    above = Math.min(above, n.height());
                    below = Math.max(below, n.height());
                }
                if (land >= 3 && allAbove) {
                    h = above;
                } else if (land >= 3 && allBelow) {
                    h = below;
                }
                this.heights[i] = h;
            }
            return h;
        }
    }

    /**
     * The resolve pass, for one column. Over the land within
     * {@link #SLOPE_REACH} blocks (Manhattan distance) it takes the highest
     * surface that never climbs more than one block per block above the raw
     * land and the lowest that never drops more than one block per block below
     * it, and uses the midpoint. Where the raw land already steps by at most
     * one block both are the raw height, so nothing changes; spikes are
     * lowered and pits raised by the same amount, so hill tops do not turn
     * into plateaus. Water columns are left alone, and land is kept at least
     * level with any water next to it.
     */
    private ColumnSample resolve(Grid grid, int gx, int gz) {
        Raw center = grid.raw(gx, gz);
        if (center.isWater()) {
            return new ColumnSample(center.height(), center.waterLevel(), center.waterType(), center.surface());
        }
        int own = grid.height(gx, gz);
        int upper = own;
        int lower = own;
        int contain = Integer.MIN_VALUE;
        for (int dz = -SLOPE_REACH; dz <= SLOPE_REACH; dz++) {
            int reach = SLOPE_REACH - Math.abs(dz);
            for (int dx = -reach; dx <= reach; dx++) {
                int d = Math.abs(dx) + Math.abs(dz);
                int lip = grid.lip(gx + dx, gz + dz);
                if (lip != Integer.MIN_VALUE) {
                    contain = Math.max(contain, lip - d);
                }
                if (d == 0) {
                    continue;
                }
                Raw n = grid.raw(gx + dx, gz + dz);
                if (n.isWater()) {
                    contain = Math.max(contain, n.waterLevel() - d + 1);
                } else {
                    int h = grid.height(gx + dx, gz + dz);
                    upper = Math.max(upper, h - d);
                    lower = Math.min(lower, h + d);
                }
            }
        }
        int height = Math.max(contain, Math.floorDiv(upper + lower + 1, 2));
        return new ColumnSample(height, ColumnSample.NO_WATER, WaterType.NONE, center.surface());
    }

    /**
     * Lowest height a land column needs so the overflow below a level step
     * cannot spill onto it: one above the level of the water beside it, if
     * higher water lies within {@link #STEP_REACH} blocks. Integer.MIN_VALUE
     * if there is no such need. The resolve pass slopes away from it like
     * from water.
     */
    private int stepLip(Grid grid, int gx, int gz) {
        if (grid.raw(gx, gz).isWater()) {
            return Integer.MIN_VALUE;
        }
        int level = Integer.MIN_VALUE;
        for (int[] o : SIDES) {
            Raw n = grid.raw(gx + o[0], gz + o[1]);
            if (n.isWater()) {
                level = Math.max(level, n.waterLevel());
            }
        }
        if (level == Integer.MIN_VALUE) {
            return Integer.MIN_VALUE;
        }
        for (int dz = -STEP_REACH; dz <= STEP_REACH; dz++) {
            int reach = STEP_REACH - Math.abs(dz);
            for (int dx = -reach; dx <= reach; dx++) {
                Raw n = grid.raw(gx + dx, gz + dz);
                if (n.isWater() && n.waterLevel() > level) {
                    return level + 1;
                }
            }
        }
        return Integer.MIN_VALUE;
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
        TerrainSettings.Shores shores = this.settings.shores();

        // Open land: the four named layers.
        double shape = this.layers.swellShape(x, z);
        double wetness = this.layers.wetness(x, z, shape);
        double base = this.layers.base(x, z);
        double swells = this.layers.swells(x, z, shape);
        double hollow = this.layers.hollow(wetness);
        double h = base + swells + this.layers.detail(x, z) + hollow;

        // Shore distances wobble a little, so the flush strip and the shore ramps wander in and out
        // along the water instead of running parallel to it.
        double wobble = SHORE_WOBBLE * this.shoreWobble.sample(x / SHORE_WOBBLE_WAVELENGTH, z / SHORE_WOBBLE_WAVELENGTH);

        // Rivers. The valley and the water level follow the smooth belt centerline: every column of a
        // cross-section, land or water, agrees on it, so level steps run across the river, not along it.
        ChannelField.Probe river = this.rivers.probe(x, z);
        double[] smooth = new double[2];
        this.rivers.smoothDistances(x, z, smooth);
        double riverHalf = river.halfWidth();
        double riverDist = river.absDistance();
        double riverD = river.width() > 0.0 ? Math.abs(smooth[0]) : Double.POSITIVE_INFINITY;
        double riverBelt = Math.abs(smooth[1]);
        double riverBeltRim = this.rim(this.rivers, river, base, riverD, riverBelt);
        int riverLevel = TerrainMath.floor(riverBeltRim) - 1;
        double riverW = 0.0;
        if (river.width() > 0.0) {
            double beltW = 1.0 - TerrainMath.smoothstep(
                this.rivers.floorHalfWidth(river.width()) * VALLEY_EASE, this.rivers.valleyHalfWidth(river.width()), riverBelt
            );
            riverW = Math.max(beltW, localWeight(riverD, riverHalf + 2.0));
        }

        // Creeks: same rules, fading in and out, and dropping to the river level near a river.
        ChannelField.Probe creek = this.creeks.probe(x, z);
        double creekHalf = creek.halfWidth();
        double creekGate = TerrainMath.smoothstep(0.0, 0.5, creek.strength());
        double creekD = Double.POSITIVE_INFINITY;
        double creekW = 0.0;
        double creekRim = Double.NaN;
        double creekBeltRim = Double.NaN;
        if (creekGate > 0.0 && creek.width() > 0.0) {
            this.creeks.smoothDistances(x, z, smooth);
            creekD = Math.abs(smooth[0]);
            double creekBelt = Math.abs(smooth[1]);
            // A creek never sits above the river valley it drains into, nor, near the river, below the river.
            double riverValley = this.rivers.valleyHalfWidth(river.width());
            double riverCap = riverBeltRim + Math.max(0.0, riverBelt - this.rivers.floorHalfWidth(river.width())) * 0.1;
            double riverFloor = riverBeltRim - 30.0 * TerrainMath.smoothstep(riverValley, riverValley + 40.0, riverBelt);
            creekBeltRim = Math.max(Math.min(this.rim(this.creeks, creek, base, creekD, creekBelt), riverCap), riverFloor);
            creekRim = creekBeltRim;
            double beltW = 1.0 - TerrainMath.smoothstep(
                this.creeks.floorHalfWidth(creek.width()) * VALLEY_EASE, this.creeks.valleyHalfWidth(creek.width()), creekBelt
            );
            creekW = Math.max(beltW, localWeight(creekD, creekHalf + 1.0)) * creekGate;
        }

        // Valleys ease toward the floodplain height but keep part of the swells and all of the
        // detail, so the floor still undulates. Only the shore ramps below make ground truly flat.
        double valleyW = Math.max(riverW, creekW);
        if (valleyW > 0.0) {
            double share = riverW / (riverW + creekW);
            double rim = Double.isNaN(creekBeltRim) ? riverBeltRim : TerrainMath.lerp(creekBeltRim, riverBeltRim, share);
            double relief = TerrainMath.lerp(this.settings.creeks().valleyRelief(), this.settings.rivers().valleyRelief(), share);
            h -= valleyW * ((base - rim) + (1.0 - relief) * swells + 0.5 * hollow);
        }

        // Bend asymmetry, from how far the channel has swung off its belt centerline.
        // Only trusted where the plain distance estimate agrees with the robust one: near saddles of the
        // field the estimate, and the centerline point it projects to, change wildly from column to column.
        double trust = 1.0 - TerrainMath.smoothstep(2.0, 8.0, riverDist - riverD);
        double swing = river.swing(this.settings.rivers().meanderAmplitude()) * trust;
        double bend = TerrainMath.smoothstep(0.3, 1.0, swing);
        boolean outside = river.outside();
        double cut = outside ? TerrainMath.smoothstep(shores.cutBankThreshold(), Math.min(1.0, shores.cutBankThreshold() + 0.12), swing) : 0.0;
        double riverFlat = shores.riverFlat() + (outside ? 0.0 : shores.pointBarWidth() * bend);

        // Shores: every water body pulls the land beside it to its own level, then lets it rise along a ramp.
        double[] oxbowOut = new double[2];
        OxbowField.Oxbow oxbow = this.oxbows.nearest(x, z, oxbowOut);
        PondField.Pond pond = this.ponds.at(x, z);
        double pondEdge = Double.POSITIVE_INFINITY;
        if (pond != null) {
            double dx = x - pond.x();
            double dz = z - pond.z();
            double rho = Math.sqrt(dx * dx + dz * dz);
            pondEdge = rho - this.ponds.edgeRadius(pond, dx, dz, rho);
            if (pondEdge < PondField.TRANSITION) {
                h = this.shore(h, pond.waterLevel(), pondEdge + wobble, shores.pondFlat(), 0.0, PondField.TRANSITION);
            }
        }
        if (oxbow != null) {
            h = this.shore(h, oxbow.waterLevel(), oxbowOut[0] + wobble, shores.pondFlat(), 0.0, OxbowField.REACH - SHORE_WOBBLE);
        }
        boolean creekWater = !Double.isNaN(creekRim) && creekHalf >= 0.6;
        int creekLevel = Double.isNaN(creekRim) ? 0 : TerrainMath.floor(creekRim) - 1;
        if (!Double.isNaN(creekRim) && creekD - creekHalf < CREEK_REACH) {
            // Full strength wherever the creek has water (from half-width 0.6), fading out where it thins away.
            double w = TerrainMath.smoothstep(0.35, 0.6, creekHalf);
            h = TerrainMath.lerp(h, this.shore(h, creekLevel, creekD - creekHalf + wobble, shores.creekFlat(), 0.0, CREEK_REACH - SHORE_WOBBLE), w);
        }
        if (river.width() > 0.0 && riverD - riverHalf < RIVER_REACH) {
            // No cut bank where a creek or an oxbow is the nearer water: land stays flush with that water.
            if (creekWater) {
                cut *= TerrainMath.smoothstep(1.0, 4.0, creekD - creekHalf);
            }
            if (oxbow != null) {
                cut *= TerrainMath.smoothstep(1.0, 4.0, oxbowOut[0]);
            }
            h = this.shore(h, riverLevel, riverD - riverHalf + wobble, riverFlat, cut * shores.cutBankHeight(), RIVER_REACH - SHORE_WOBBLE);
        }

        double patch = this.patches.sample(x / PATCH_WAVELENGTH, z / PATCH_WAVELENGTH);
        double patch2 = this.patches2.sample(x / PATCH_WAVELENGTH, z / PATCH_WAVELENGTH);
        double beds = this.beds.sample(x / BED_WAVELENGTH, z / BED_WAVELENGTH);
        double ramp = shores.depthRamp();

        // Water, by priority: river, creek, oxbow, pond. Depth eases in from the edge.
        if (riverD < riverHalf) {
            double e = riverHalf - riverD;
            double r = outside ? ramp * TerrainMath.lerp(1.0, 0.5, bend) : TerrainMath.lerp(ramp, Math.max(ramp, riverHalf * 1.1), bend);
            int depth = waterDepth(river.depth(), e, r);
            TerrainSettings.Channels s = this.rivers.settings();
            double wide = s.maxWidth() > s.minWidth() ? TerrainMath.clamp01((river.width() - s.minWidth()) / (s.maxWidth() - s.minWidth())) : 0.0;
            // Slow water (wide reaches, insides of bends) drops sand and clay; fast water leaves gravel.
            double slow = 0.55 * beds + 0.9 * (wide - 0.5) + (outside ? -0.45 : 0.45) * bend;
            return new Raw(riverLevel - depth, riverLevel, WaterType.RIVER, this.bedSurface(e, slow, patch, patch2, false));
        }
        if (creekWater && creekD < creekHalf) {
            double e = creekHalf - creekD;
            int depth = waterDepth(creek.depth() * creek.strength(), e, Math.max(1.0, creekHalf));
            return new Raw(creekLevel - depth, creekLevel, WaterType.CREEK, this.bedSurface(e, 0.6 * beds - 0.45, patch, patch2, false));
        }
        if (oxbow != null && oxbowOut[0] < 0.0 && riverD >= riverHalf + OxbowField.RIVER_GAP) {
            double e = -oxbowOut[0];
            int depth = waterDepth(oxbow.depth(), e, ramp);
            return new Raw(oxbow.waterLevel() - depth, oxbow.waterLevel(), WaterType.OXBOW, this.bedSurface(e, 0.6 * beds, patch, patch2, true));
        }
        if (pond != null && pondEdge < 0.0) {
            double e = -pondEdge;
            int depth = waterDepth(pond.depth(), e, ramp);
            return new Raw(pond.waterLevel() - depth, pond.waterLevel(), WaterType.POND, this.bedSurface(e, 0.6 * beds, patch, patch2, true));
        }

        // Land. Jitter just before rounding breaks every ledge into a ragged line.
        int top = TerrainMath.floor(h + this.layers.dither(x, z));
        double riverShore = river.width() > 0.0 ? riverD - riverHalf : Double.POSITIVE_INFINITY;
        double flowingShore = Math.min(riverShore, creekWater ? creekD - creekHalf : Double.POSITIVE_INFINITY);
        double stillShore = Math.min(pond != null ? pondEdge : Double.POSITIVE_INFINITY, oxbow != null ? oxbowOut[0] : Double.POSITIVE_INFINITY);
        SurfaceKind surface;
        if (cut > 0.0 && riverShore < 3.0 && top >= riverLevel + 2) {
            surface = SurfaceKind.CUT_BANK;
        } else if (!outside && bend > 0.25 && riverShore < riverFlat + 0.8 * patch && riverShore <= flowingShore + 0.01 && top <= riverLevel) {
            surface = 0.55 * beds + 0.35 * patch2 > -0.1 ? SurfaceKind.SAND_BAR : SurfaceKind.GRAVEL_BAR;
        } else {
            double patch3 = this.patches3.sample(x / 3.5, z / 3.5);
            surface = landSurface(Math.min(flowingShore, stillShore), stillShore < flowingShore, patch, patch2, patch3);
        }
        return new Raw(top, ColumnSample.NO_WATER, WaterType.NONE, surface);
    }

    /**
     * Pulls land toward a water body's level: flush for {@code flat} blocks
     * from the edge (plus {@code lift} for a cut bank), then free to rise or
     * fall along a ramp that starts gentle and slowly steepens. The pull
     * fades out smoothly before {@code reach}, where the caller stops
     * looking at this water.
     */
    private double shore(double h, int level, double distance, double flat, double lift, double reach) {
        double fade = 1.0 - TerrainMath.smoothstep(reach - 8.0, reach, distance);
        return fade <= 0.0 ? h : TerrainMath.lerp(h, this.shoreClamp(h, level, distance, flat, lift), fade);
    }

    private double shoreClamp(double h, int level, double distance, double flat, double lift) {
        TerrainSettings.Shores s = this.settings.shores();
        double u = Math.max(0.0, distance - flat);
        // Rise per block grows from slope to MAX_SHORE_SLOPE, then stays there: steeper ramps would
        // be cut into neat 1:1 staircases by the slope limiter.
        double bend = s.steepening() > 0.0 ? Math.max(0.0, (MAX_SHORE_SLOPE - s.slope()) / (2.0 * s.steepening())) : 0.0;
        double r = u < bend
            ? u * (s.slope() + s.steepening() * u)
            : bend * (s.slope() + s.steepening() * bend) + (u - bend) * Math.max(s.slope(), MAX_SHORE_SLOPE);
        double center = level + 0.5 + lift;
        // Hard clamp in the flush strip, softened further out so the ramp has no crease.
        double k = Math.min(1.5, r);
        h = smoothMin(h, center + r, k);
        return -smoothMin(-h, -(center - r), k);
    }

    private static double smoothMin(double a, double b, double k) {
        if (k <= 0.0) {
            return Math.min(a, b);
        }
        double t = TerrainMath.clamp01(0.5 + 0.5 * (b - a) / k);
        return TerrainMath.lerp(b, a, t) - k * t * (1.0 - t);
    }

    /** Depth under a water column {@code e} blocks in from the edge: 1 at the edge, full after the ramp. */
    private static int waterDepth(double fullDepth, double e, double ramp) {
        if (e < 1.0) {
            return 1;
        }
        return Math.max(1, (int) Math.round(fullDepth * TerrainMath.smoothstep(0.0, ramp, e)));
    }

    /**
     * Bed material. Right under the edge it is sand or gravel (mud in still
     * water); further in, {@code slow} picks gravel, sand or clay. All
     * thresholds are dithered so patches interleave instead of forming rings.
     */
    private SurfaceKind bedSurface(double e, double slow, double patch, double patch2, boolean still) {
        double v = slow + 0.3 * patch2;
        if (e < 1.5 + 0.8 * patch) {
            if (still) {
                return v > 0.55 ? SurfaceKind.SAND : SurfaceKind.MUD;
            }
            return v > -0.1 ? SurfaceKind.SAND : SurfaceKind.GRAVEL;
        }
        if (still) {
            return v < 0.05 ? SurfaceKind.MUD : v < 0.6 ? SurfaceKind.CLAY : SurfaceKind.SAND;
        }
        return v < -0.15 ? SurfaceKind.GRAVEL : v < 0.5 ? SurfaceKind.SAND : SurfaceKind.CLAY;
    }

    /**
     * Land material by distance to the nearest water, compared against
     * noise thresholds: mud or dirt at the waterline, then grass with
     * scattered coarse dirt and mud, then plain grass.
     */
    private static SurfaceKind landSurface(double shore, boolean still, double patch, double patch2, double n) {
        double t = shore / SHORE_MATERIAL_WIDTH + 0.3 * patch;
        if (t < 0.3) {
            return patch2 > (still ? 0.5 : 0.05) ? SurfaceKind.DIRT : SurfaceKind.MUD;
        }
        if (t < 1.0) {
            if (n > 0.35) {
                return SurfaceKind.COARSE_DIRT;
            }
            if (n < -0.5 + 0.35 * t) {
                return SurfaceKind.MUD;
            }
        }
        return SurfaceKind.GRASS;
    }

    /**
     * Floodplain height for a channel, which sets its water level: the base
     * layer at the belt centerline, which every column of a cross-section
     * agrees on. Where a meander has strayed so far that the belt projection
     * is meaningless, it falls back to the channel's own centerline point,
     * and where that is unreliable too (near saddles of the field), to the
     * column itself. The blends are smooth, so the level never jumps.
     */
    private double rim(ChannelField field, ChannelField.Probe probe, double base, double distance, double beltDistance) {
        double room = field.floorHalfWidth(probe.width());
        double beltTrust = 1.0 - TerrainMath.smoothstep(room, room + 16.0, beltDistance - distance);
        double channelTrust = 1.0 - TerrainMath.smoothstep(2.0, 8.0, probe.absDistance() - distance);
        double local = beltTrust >= 1.0 ? 0.0 : TerrainMath.lerp(base, this.layers.base(probe.centerX(), probe.centerZ()), channelTrust);
        double belt = beltTrust <= 0.0 ? 0.0 : this.layers.base(probe.beltCenterX(), probe.beltCenterZ());
        return TerrainMath.lerp(local, belt, beltTrust);
    }

    /**
     * Valley weight around the channel itself, for meanders that stray past
     * the floor of their belt.
     */
    private static double localWeight(double distance, double start) {
        return 1.0 - TerrainMath.smoothstep(start, start + LOCAL_RAMP, distance);
    }

    /**
     * Rough distance from a column to the nearest water's edge (negative in
     * the water), from the water fields alone. Cheap enough for biome lookups.
     */
    public double waterDistance(double x, double z) {
        double best = Double.POSITIVE_INFINITY;
        double[] smooth = new double[2];
        ChannelField.Probe river = this.rivers.probe(x, z);
        if (river.width() > 0.0) {
            this.rivers.smoothDistances(x, z, smooth);
            best = Math.abs(smooth[0]) - river.halfWidth();
        }
        ChannelField.Probe creek = this.creeks.probe(x, z);
        if (creek.strength() > 0.0 && creek.halfWidth() >= 0.6) {
            this.creeks.smoothDistances(x, z, smooth);
            best = Math.min(best, Math.abs(smooth[0]) - creek.halfWidth());
        }
        double[] oxbowOut = new double[2];
        if (this.oxbows.nearest(x, z, oxbowOut) != null) {
            best = Math.min(best, oxbowOut[0]);
        }
        PondField.Pond pond = this.ponds.at(x, z);
        if (pond != null) {
            double dx = x - pond.x();
            double dz = z - pond.z();
            double rho = Math.sqrt(dx * dx + dz * dz);
            best = Math.min(best, rho - this.ponds.edgeRadius(pond, dx, dz, rho));
        }
        return best;
    }

    /**
     * Whether a column is within {@code distance} blocks of water, with a
     * dithered edge so biome borders are not smooth rings.
     */
    public boolean nearWater(double x, double z, double distance) {
        return this.waterDistance(x, z) + 2.5 * this.patches.sample(x / 9.0, z / 9.0) < distance;
    }
}

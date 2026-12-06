/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import software.hibiscus.hearthlands.terrain.noise.CellCache;
import software.hibiscus.hearthlands.terrain.noise.Hashing;
import software.hibiscus.hearthlands.terrain.noise.SimplexNoise;

/**
 * Answers what every column looks like, as a pure function of
 * {@code (seed, x, z)}. No Minecraft classes are used here, so the chunk
 * generator, the debug renderer and the tests all share this code.
 *
 * <p>A column is computed in three steps. The raw step shapes the land as a
 * continuous height from smooth noise, valleys and shore ramps, and decides
 * water. The smoothing step low-passes that height away from water and
 * rounds it to a block, once. The resolve step is a safety net: it evens out
 * any step of more than one block between nearby land columns and keeps land
 * at least level with the water beside it. On the smooth field it changes
 * almost nothing. Every step only reads pure functions, so the result never
 * depends on what was generated before.
 *
 * <p>Instances are immutable apart from small lock-free caches and are safe
 * to share between threads.
 */
public final class TerrainSampler {
    /** Wavelength of the noise that picks materials, so they change in broad patches. */
    private static final double PATCH_WAVELENGTH = 14.0;
    private static final double BED_WAVELENGTH = 40.0;
    /** Salt for the ramp bed patches. */
    private static final long SILL_SALT = 0x5111L;
    /**
     * Valleys start easing back up to the open land at this fraction of the
     * meander belt's floor half-width: past the widest meanders, so channels
     * never cut into a valley side. The floor keeps part of the swells, so
     * this adds no flat ground.
     */
    private static final double VALLEY_EASE = 1.0;
    /** Shortest valley side per block of valley depth: smoothstep peaks at 1.5 times the mean slope. */
    private static final double VALLEY_SIDE = 3.0;
    /** Steepest rise per block of a shore ramp. */
    private static final double MAX_SHORE_SLOPE = 0.6;
    /** Amplitude and wavelength of the slow wobble in shore distances, in blocks. */
    private static final double SHORE_WOBBLE = 0.8;
    private static final double SHORE_WOBBLE_WAVELENGTH = 40.0;
    /** How far from a river's edge its shore ramp is applied. */
    private static final double RIVER_REACH = 56.0;
    /** How far from a creek's edge its shore ramp is applied. */
    private static final double CREEK_REACH = 32.0;
    /**
     * Ramp length of the valley floor around the channel itself, for the
     * places where a meander strays past the floor of its belt.
     */
    private static final double LOCAL_RAMP = 40.0;

    /** Creeks join a river this much above its floodplain height, so never at a lower level. */
    private static final double JUNCTION_MARGIN = 0.5;
    /**
     * Below a step, the banks hold the upper level this far from the step
     * line, then ease down (see {@link StepField}). Where a creek meets a
     * river at a different level, the same is done around the junction.
     */
    private static final double STEP_HOLD = 1.5;
    /** Radius of the water cone in the resolve pass (it must fit in the grid border). */
    private static final int WATER_CONE = 5;
    /** Rows of flowing water a step's ramp takes: water amounts 7 down to 1. */
    private static final int RAMP_ROWS = ColumnSample.SOURCE - 1;
    /** Reach of the vanilla settling worked out around each ramp block. */
    private static final int RAMP_WINDOW = 10;
    /** How far across the flow a ramp row looks for the step line. */
    private static final int RAMP_LATERAL = 6;
    /** Rounds of agreeing on surfaces between neighbouring dry pockets. */
    private static final int POCKET_ROUNDS = 3;
    /** Exponent of a river's U-shaped bed: higher is flatter in the middle and steeper at the banks. */
    private static final double RIVER_U = 2.2;
    /** Blocks of creek per block of level difference at a creek mouth the step field missed. */
    private static final double MOUTH_RUN = 3.0;
    private static final double STEP_EASE = 4.0;
    /**
     * Creek water rises at most this much per block away from the river
     * valley, so creeks cut into their valley instead of stepping often.
     */
    private static final double CREEK_RISE = 0.04;

    /**
     * Spacing of the lattices the channel floodplain heights are cached on.
     * They change over hundreds of blocks, so interpolating loses nothing.
     */
    private static final int RIM_LATTICE = 4;

    /** Spacing of the lattice the smoothing pass samples the continuous land height on. */
    private static final int LATTICE = 4;
    /**
     * Cubic B-spline weights for the four lattice nodes around a column, by
     * the column's offset inside its lattice cell. The B-spline is itself a
     * low-pass filter: at a spacing of four blocks it acts like a Gaussian
     * with a sigma of about 2.3 blocks, sampled on top of the lattice's own
     * averaging.
     */
    private static final double[][] SPLINE = new double[LATTICE][];

    static {
        for (int i = 0; i < LATTICE; i++) {
            SPLINE[i] = new double[4];
            weights((double) i / LATTICE, SPLINE[i], new double[4], new double[4]);
        }
    }

    /** Cubic B-spline weights at {@code t} in [0, 1), with their first and second derivatives per block. */
    private static void weights(double t, double[] w, double[] d1, double[] d2) {
        double u = 1.0 - t;
        double d = LATTICE;
        w[0] = u * u * u / 6.0;
        w[1] = (3.0 * t * t * t - 6.0 * t * t + 4.0) / 6.0;
        w[2] = (-3.0 * t * t * t + 3.0 * t * t + 3.0 * t + 1.0) / 6.0;
        w[3] = t * t * t / 6.0;
        d1[0] = -u * u / 2.0 / d;
        d1[1] = (3.0 * t * t - 4.0 * t) / 2.0 / d;
        d1[2] = (-3.0 * t * t + 2.0 * t + 1.0) / 2.0 / d;
        d1[3] = t * t / 2.0 / d;
        d2[0] = u / (d * d);
        d2[1] = (3.0 * t - 2.0) / (d * d);
        d2[2] = (1.0 - 3.0 * t) / (d * d);
        d2[3] = t / (d * d);
    }

    /**
     * A hill top (or hollow bottom) whose top level, after rounding, would
     * cover fewer columns than this is rounded to the level below (above)
     * instead, so the land has no tiny closed contours.
     */
    private static final int MIN_CAP_AREA = 40;
    /** How far from a column its hill top or hollow bottom is looked for. */
    private static final double CAP_REACH = 16.0;
    /** Below this slope, a column with no clean extremum nearby counts its own patch. */
    private static final double FLAT_SLOPE = 0.12;
    /** How far out the quick check for a tiny patch looks. */
    private static final int PATCH_PROBE = 4;

    /** Smoothing fades in from this distance to the water's edge... */
    private static final double SMOOTH_NEAR = 1.5;
    /** ...and is complete from this one, so it never moves a shoreline. */
    private static final double SMOOTH_FAR = 4.5;

    /** Reach of the resolve pass's slope limiter, in blocks (Manhattan distance). */
    private static final int SLOPE_REACH = 6;
    /** Border of raw columns kept around an area: the limiter plus the despeckle and material cleanup. */
    /**
     * Grid border around a sampled area: the slope limiter's reach, or a ramp's reach (the settling
     * window, a row's look across and straight walk, then the water cone), widened by the pocket
     * surface rounds.
     */
    private static final int BORDER = Math.max(SLOPE_REACH + 1, RAMP_WINDOW + RAMP_LATERAL + RAMP_ROWS + WATER_CONE + 1) + POCKET_ROUNDS + 1;

    /** Salt for the small pebbly sand patches on bars and sandy beds. */
    private static final long PEBBLY_SALT = 0x9EBB1EL;
    /** Share of cluster cells that hold a pebbly sand patch. */
    private static final double PEBBLY_PATCHES = 0.06;
    /** Wavelength of the noise that sets the shore band widths. */
    private static final double BAND_WAVELENGTH = 14.0;

    private static final int[][] SIDES = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
    /** Extra blocks of channel lattice copied around a sampled area, for lookups a little outside it. */
    private static final int PATCH_MARGIN = 12;

    private final long seed;
    private final TerrainSettings settings;
    private final HeightLayers layers;
    private final ChannelField rivers;
    private final ChannelField creeks;
    private final OxbowField oxbows;
    private final PondField ponds;
    private final SimplexNoise patches;
    private final SimplexNoise patches2;
    private final SimplexNoise beds;
    private final SimplexNoise shoreWobble;
    private final CellCache<Double> lattice;
    private final CellCache<Double> riverRims;
    private final CellCache<Double> creekRims;
    private final CellCache<Cap> caps;
    private final StepField riverSteps;
    private final StepField creekSteps;
    private final CellCache<int[]> oxbowLevels;

    /**
     * Raw per-column result before smoothing and the resolve pass.
     *
     * @param land   continuous land height, also defined (near the water level) under water
     * @param smooth how much of the smoothed height a land column takes (0 next to water)
     * @param height bed height of a water column
     * @param strip  waterline material this column would get if it is part of the strip
     */
    private record Raw(double land, double smooth, int height, int waterLevel, WaterType waterType, SurfaceKind surface, SurfaceKind strip) {
        boolean isWater() {
            return this.waterType != WaterType.NONE;
        }
    }

    /**
     * How often the resolve pass's safety nets changed a land column.
     *
     * @param land       land columns looked at
     * @param despeckled columns the single-block despeckle moved
     * @param limited    columns the slope limiter moved
     * @param contained  columns raised to hold water in
     */
    public record ResolveStats(long land, long despeckled, long limited, long contained) {
    }

    /**
     * Debug view of a channel field at one column. {@code (gradX, gradZ)} is
     * the unit field gradient, square to the channel.
     */
    public record ChannelInfo(double value, double distance, double curvature, double width, boolean outside, double gradX, double gradZ, double strength) {
    }

    public TerrainSampler(long seed, TerrainSettings settings) {
        this.seed = seed;
        this.settings = settings;
        this.layers = new HeightLayers(seed, settings);
        double highest = settings.base().maxHeight();
        // Downstream growth: rivers widen as the base layer drops, a cheap, chunk-independent stand-in
        // for counting the creeks that have joined.
        this.rivers = new ChannelField(seed, "rivers", settings.rivers(), (x, z) -> highest - this.layers.base(x, z));
        this.creeks = new ChannelField(seed, "creeks", settings.creeks());
        this.caps = new CellCache<>(1024, this::cap);
        this.riverRims = new CellCache<>(4096, (i, j) -> this.rimExact(this.rivers, i * RIM_LATTICE, j * RIM_LATTICE));
        this.creekRims = new CellCache<>(4096, (i, j) -> this.rimExact(this.creeks, i * RIM_LATTICE, j * RIM_LATTICE));
        this.oxbows = new OxbowField(seed, settings.oxbows(), this.rivers);
        this.ponds = new PondField(seed, settings.ponds(), this.layers, this.rivers, this.creeks);
        double low = settings.base().minHeight();
        this.riverSteps = new StepField(seed, this.rivers, false, low, new StepField.Surroundings() {
            @Override
            public double stillWater(double x, double z) {
                return TerrainSampler.this.stillWaterDistance(x, z);
            }

            @Override
            public double otherWater(double x, double z) {
                return TerrainSampler.this.channelWaterDistance(TerrainSampler.this.creeks, x, z);
            }

            @Override
            public int riverLevel(double x, double z) {
                return StepField.NO_LEVEL;
            }

            @Override
            public double rim(double x, double z) {
                return TerrainSampler.this.rimAlong(TerrainSampler.this.rivers, x, z);
            }
        });
        this.creekSteps = new StepField(seed, this.creeks, true, low, new StepField.Surroundings() {
            @Override
            public double stillWater(double x, double z) {
                return TerrainSampler.this.stillWaterDistance(x, z);
            }

            @Override
            public double otherWater(double x, double z) {
                return TerrainSampler.this.channelWaterDistance(TerrainSampler.this.rivers, x, z);
            }

            @Override
            public int riverLevel(double x, double z) {
                return TerrainSampler.this.junctionLevel(x, z);
            }

            @Override
            public double rim(double x, double z) {
                return TerrainSampler.this.rimAlong(TerrainSampler.this.creeks, x, z);
            }
        });
        this.oxbowLevels = new CellCache<>(1024, (i, j) -> {
            OxbowField.Oxbow o = this.oxbows.candidateAt(i, j);
            return new int[] {o == null ? ColumnSample.NO_WATER : this.channelLevel(this.riverSteps, this.rivers, o.riverX(), o.riverZ()).water()};
        });
        this.patches = new SimplexNoise(Hashing.derive(seed, "surface/patches"));
        this.patches2 = new SimplexNoise(Hashing.derive(seed, "surface/patches2"));
        this.beds = new SimplexNoise(Hashing.derive(seed, "surface/beds"));
        this.shoreWobble = new SimplexNoise(Hashing.derive(seed, "shores/wobble"));
        this.lattice = new CellCache<>(4096, (i, j) -> this.raw(i * LATTICE, j * LATTICE).land());
    }

    public long seed() {
        return this.seed;
    }

    public TerrainSettings settings() {
        return this.settings;
    }

    /** The open-land height layers, for plant placement. */
    HeightLayers layers() {
        return this.layers;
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
        // Chunk-sized areas get local copies of the channel lattices around them; single columns and huge
        // areas stream through the caches.
        long columns = (long) width * depth;
        boolean local = columns >= 64 && columns <= 128 * 128;
        int m = BORDER + PATCH_MARGIN;
        Object rivers = local ? this.rivers.beginPatch(x0 - m, z0 - m, x0 + width + m, z0 + depth + m) : null;
        Object creeks = local ? this.creeks.beginPatch(x0 - m, z0 - m, x0 + width + m, z0 + depth + m) : null;
        try {
            for (int dz = 0; dz < depth; dz++) {
                for (int dx = 0; dx < width; dx++) {
                    out[dz * width + dx] = this.resolve(grid, dx + BORDER, dz + BORDER, null);
                }
            }
        } finally {
            if (local) {
                this.rivers.endPatch(rivers);
                this.creeks.endPatch(creeks);
            }
        }
        return out;
    }

    /** Counts what the resolve pass changes in a rectangle of columns. */
    public ResolveStats resolveStats(int x0, int z0, int width, int depth) {
        Grid grid = new Grid(x0 - BORDER, z0 - BORDER, width + 2 * BORDER, depth + 2 * BORDER);
        long[] counts = new long[4];
        for (int dz = 0; dz < depth; dz++) {
            for (int dx = 0; dx < width; dx++) {
                this.resolve(grid, dx + BORDER, dz + BORDER, counts);
            }
        }
        return new ResolveStats(counts[0], counts[1], counts[2], counts[3]);
    }

    /** Lazily filled raw columns, rounded and despeckled heights and materials around an area. */
    private final class Grid {
        private final int x0;
        private final int z0;
        private final int width;
        private final int depth;
        private final Raw[] raws;
        private final Raw[] waters;
        private final byte[] lowers;
        private final byte[] highers;
        private final byte[] flows;
        private final byte[] rows;
        private final byte[][] straights;
        private final int[] tops;
        private final int[] heights;
        private final SurfaceKind[] surfaces;
        private final SurfaceKind[] cleans;
        private final SurfaceKind[] shores;
        private final int[] shifts;

        Grid(int x0, int z0, int width, int depth) {
            this.x0 = x0;
            this.z0 = z0;
            this.width = width;
            this.depth = depth;
            this.raws = new Raw[width * depth];
            this.waters = new Raw[width * depth];
            this.lowers = new byte[width * depth];
            this.highers = new byte[width * depth];
            this.flows = new byte[width * depth];
            this.rows = new byte[width * depth];
            this.straights = new byte[SIDES.length][width * depth];
            Arrays.fill(this.flows, (byte) -1);
            this.tops = new int[width * depth];
            Arrays.fill(this.tops, Integer.MIN_VALUE);
            this.heights = new int[width * depth];
            Arrays.fill(this.heights, Integer.MIN_VALUE);
            this.surfaces = new SurfaceKind[width * depth];
            this.cleans = new SurfaceKind[width * depth];
            this.shores = new SurfaceKind[width * depth];
            this.shifts = new int[width * depth];
            Arrays.fill(this.shifts, Integer.MIN_VALUE);
        }

        /**
         * A column's raw sample with its water level held within
         * {@link #coneLevel} of the water around it: where two waters the
         * step field did not relate meet, the higher one cascades down in
         * single steps instead of standing several blocks above the other.
         */
        Raw water(int gx, int gz) {
            int i = gz * this.width + gx;
            Raw cached = this.waters[i];
            if (cached == null) {
                cached = this.coneWater(gx, gz);
                this.waters[i] = cached;
            }
            return cached;
        }

        private Raw coneWater(int gx, int gz) {
            Raw raw = this.raw(gx, gz);
            if (!raw.isWater()) {
                return raw;
            }
            int level = raw.waterLevel();
            int cap = level;
            for (int dz = -WATER_CONE; dz <= WATER_CONE; dz++) {
                for (int dx = -WATER_CONE; dx <= WATER_CONE; dx++) {
                    int d2 = dx * dx + dz * dz;
                    if (d2 == 0 || d2 > WATER_CONE * WATER_CONE) {
                        continue;
                    }
                    Raw n = this.raw(gx + dx, gz + dz);
                    if (n.isWater() && n.waterLevel() < cap - 1) {
                        double d = Math.sqrt(d2);
                        cap = Math.min(cap, n.waterLevel() + (int) Math.floor(d));
                    }
                }
            }
            if (cap >= level) {
                return raw;
            }
            int drop = level - cap;
            return new Raw(raw.land(), raw.smooth(), raw.height() - drop, cap, raw.waterType(), raw.surface(), raw.strip());
        }

        /**
         * Steps from a water column, through water at its own level, to the
         * nearest column beside lower water, plus one; {@link
         * ColumnSample#SOURCE} if that is more than {@link #RAMP_ROWS}.
         */
        int lower(int gx, int gz) {
            int i = gz * this.width + gx;
            if (this.lowers[i] == 0) {
                this.lowers[i] = (byte) this.search(gx, gz, -1);
            }
            return this.lowers[i];
        }

        /**
         * Steps from a water column, through water at its own level, to the
         * nearest column beside higher water, plus one; {@link
         * ColumnSample#SOURCE} if that is more than {@link #RAMP_ROWS}.
         */
        int higher(int gx, int gz) {
            int i = gz * this.width + gx;
            if (this.highers[i] == 0) {
                this.highers[i] = (byte) this.search(gx, gz, 1);
            }
            return this.highers[i];
        }

        /** Steps to the nearest column beside water below (sign -1) or above (sign 1) this column's level, plus one. */
        private int search(int gx, int gz, int sign) {
            int level = this.water(gx, gz).waterLevel();
            int span = 2 * RAMP_ROWS + 1;
            int mid = span / 2;
            boolean[] seen = new boolean[span * span];
            int[] queue = new int[span * span];
            int head = 0;
            int tail = 0;
            queue[tail++] = mid * span + mid;
            seen[mid * span + mid] = true;
            for (int ring = 0; head < tail && ring < RAMP_ROWS; ring++) {
                int end = tail;
                while (head < end) {
                    int cell = queue[head++];
                    int lx = cell % span;
                    int lz = cell / span;
                    for (int[] side : SIDES) {
                        Raw n = this.water(gx + lx - mid + side[0], gz + lz - mid + side[1]);
                        if (n.isWater() && Integer.signum(n.waterLevel() - level) == sign) {
                            return ring + 1;
                        }
                    }
                    for (int[] side : SIDES) {
                        int nx = lx + side[0];
                        int nz = lz + side[1];
                        if (nx < 0 || nz < 0 || nx >= span || nz >= span || seen[nz * span + nx]) {
                            continue;
                        }
                        seen[nz * span + nx] = true;
                        Raw n = this.water(gx + nx - mid, gz + nz - mid);
                        if (n.isWater() && n.waterLevel() == level) {
                            queue[tail++] = nz * span + nx;
                        }
                    }
                }
            }
            return ColumnSample.SOURCE;
        }

        /**
         * Blocks straight along a side, over land if need be but never past
         * higher water, from a water column to lower water; {@link
         * ColumnSample#SOURCE} past {@link #RAMP_ROWS}.
         */
        private int straight(int side, int gx, int gz) {
            byte[] cache = this.straights[side];
            int i = gz * this.width + gx;
            if (cache[i] == 0) {
                int level = this.water(gx, gz).waterLevel();
                int[] d = SIDES[side];
                int found = ColumnSample.SOURCE;
                for (int k = 1; k <= RAMP_ROWS; k++) {
                    Raw n = this.water(gx + k * d[0], gz + k * d[1]);
                    if (n.isWater() && n.waterLevel() < level) {
                        found = k;
                        break;
                    }
                    if (n.isWater() && n.waterLevel() > level) {
                        break;
                    }
                }
                cache[i] = (byte) found;
            }
            return cache[i];
        }

        /**
         * A water column's ramp row: the fewest blocks, straight along x or
         * z, from it or from the water at its level beside it across that
         * line (up to {@link #RAMP_LATERAL} blocks either way), to lower
         * water; {@link ColumnSample#SOURCE} past {@link #RAMP_ROWS}. Across
         * a straight step every block of a row gets the same number, even
         * where a bank juts out past the step line, so no flowing block ends
         * up beside two sources.
         */
        int row(int gx, int gz) {
            int i = gz * this.width + gx;
            if (this.rows[i] == 0) {
                int level = this.water(gx, gz).waterLevel();
                int best = ColumnSample.SOURCE;
                for (int side = 0; side < SIDES.length; side++) {
                    best = Math.min(best, this.straight(side, gx, gz));
                    // Across: the other axis.
                    int ax = SIDES[side][1];
                    int az = SIDES[side][0];
                    for (int sign = -1; sign <= 1; sign += 2) {
                        for (int k = 1; k <= RAMP_LATERAL; k++) {
                            int x = gx + sign * k * ax;
                            int z = gz + sign * k * az;
                            Raw n = this.water(x, z);
                            if (!n.isWater() || n.waterLevel() != level) {
                                break;
                            }
                            best = Math.min(best, this.straight(side, x, z));
                        }
                    }
                }
                this.rows[i] = (byte) best;
            }
            return this.rows[i];
        }

        /** Whether a column ends up land: not water, or a pocket beside a ramp that no water reaches. */
        boolean dry(int gx, int gz) {
            return !this.raw(gx, gz).isWater() || this.flow(gx, gz) == 0;
        }

        /**
         * Amount of a water column's top block once vanilla water has
         * settled: {@link ColumnSample#SOURCE} for a source, 1 to 7 on a
         * step's ramp, 0 where it runs dry. Columns past the last ramp {@link
         * #row} are placed as sources. Around the column, any flowing block
         * with two source neighbours turns into a source, as vanilla water
         * does, until none is left; each other block then holds 8 less its
         * distance from the nearest source, through water at its level.
         */
        int flow(int gx, int gz) {
            int i = gz * this.width + gx;
            if (this.flows[i] < 0) {
                this.flows[i] = (byte) (this.row(gx, gz) == ColumnSample.SOURCE ? ColumnSample.SOURCE : this.settle(gx, gz));
            }
            return this.flows[i];
        }

        private int settle(int gx, int gz) {
            int level = this.water(gx, gz).waterLevel();
            int span = 2 * RAMP_WINDOW + 1;
            int mid = RAMP_WINDOW;
            boolean[] water = new boolean[span * span];
            boolean[] source = new boolean[span * span];
            for (int lz = 0; lz < span; lz++) {
                for (int lx = 0; lx < span; lx++) {
                    int x = gx + lx - mid;
                    int z = gz + lz - mid;
                    Raw n = this.water(x, z);
                    if (n.isWater() && n.waterLevel() == level) {
                        water[lz * span + lx] = true;
                        source[lz * span + lx] = this.row(x, z) == ColumnSample.SOURCE;
                    }
                }
            }
            boolean changed = true;
            while (changed) {
                changed = false;
                for (int lz = 1; lz < span - 1; lz++) {
                    for (int lx = 1; lx < span - 1; lx++) {
                        int c = lz * span + lx;
                        if (!water[c] || source[c]) {
                            continue;
                        }
                        int sources = (source[c - 1] ? 1 : 0) + (source[c + 1] ? 1 : 0) + (source[c - span] ? 1 : 0) + (source[c + span] ? 1 : 0);
                        if (sources >= 2) {
                            source[c] = true;
                            changed = true;
                        }
                    }
                }
            }
            int center = mid * span + mid;
            if (source[center]) {
                return ColumnSample.SOURCE;
            }
            // Distance from the nearest source, through water at this level.
            int[] queue = new int[span * span];
            int[] dist = new int[span * span];
            Arrays.fill(dist, Integer.MAX_VALUE);
            int head = 0;
            int tail = 0;
            for (int c = 0; c < span * span; c++) {
                if (source[c]) {
                    dist[c] = 0;
                    queue[tail++] = c;
                }
            }
            while (head < tail) {
                int c = queue[head++];
                if (dist[c] >= ColumnSample.SOURCE) {
                    break;
                }
                int lx = c % span;
                int lz = c / span;
                for (int[] side : SIDES) {
                    int nx = lx + side[0];
                    int nz = lz + side[1];
                    if (nx < 0 || nz < 0 || nx >= span || nz >= span) {
                        continue;
                    }
                    int n = nz * span + nx;
                    if (water[n] && dist[n] == Integer.MAX_VALUE) {
                        dist[n] = dist[c] + 1;
                        queue[tail++] = n;
                    }
                }
            }
            return Math.max(0, ColumnSample.SOURCE - dist[center]);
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

        /** Continuous land height at a lattice node. */
        double node(int i, int j) {
            int gx = i * LATTICE - this.x0;
            int gz = j * LATTICE - this.z0;
            if (gx >= 0 && gz >= 0 && gx < this.width && gz < this.depth) {
                return this.raw(gx, gz).land();
            }
            return TerrainSampler.this.lattice.get(i, j);
        }

        /**
         * The land height rounded to a block, the only rounding it gets:
         * away from water the smoothed height, right at the water the
         * continuous height itself, and a blend in between. Water columns
         * give their bed height.
         */
        int top(int gx, int gz) {
            int i = gz * this.width + gx;
            int top = this.tops[i];
            if (top == Integer.MIN_VALUE) {
                Raw raw = this.raw(gx, gz);
                if (raw.isWater()) {
                    top = raw.height();
                } else if (raw.smooth() >= 1.0) {
                    top = this.smoothTop(this.x0 + gx, this.z0 + gz);
                } else {
                    double h = raw.land();
                    if (raw.smooth() > 0.0) {
                        h = TerrainMath.lerp(h, this.smoothed(this.x0 + gx, this.z0 + gz), raw.smooth());
                    }
                    top = TerrainMath.floor(h + 0.5);
                }
                this.tops[i] = top;
            }
            return top;
        }

        /**
         * Rounded smoothed height. Where the spline curves like a hill top
         * (or hollow bottom), this follows it to the extremum with Newton
         * steps and looks up how many columns round to the extremum's
         * level. If fewer than {@link #MIN_CAP_AREA}, columns on that tiny
         * cap take the next level down (or up) instead. Every column of a
         * cap finds the same extremum, so they all decide alike.
         */
        private int smoothTop(int x, int z) {
            double[] d = new double[6];
            this.spline(x, z, d);
            int top = TerrainMath.floor(d[0] + 0.5);
            double slope = d[1] * d[1] + d[2] * d[2];
            double[] p = TerrainSampler.this.extremum(x, z, d, this::spline);
            if (p == null) {
                // No clean extremum (a flat top that barely curves): on near-level land, count the
                // column's own patch instead.
                return slope < FLAT_SLOPE * FLAT_SLOPE ? top - this.patchShift(x, z, top) : top;
            }
            Cap cap = TerrainSampler.this.caps.get((int) Math.round(p[0]), (int) Math.round(p[1]));
            if (cap == null || cap.level() != top || cap.cells() == null || !cap.cells().contains(key(x, z))) {
                return top;
            }
            return top - cap.sign();
        }

        /**
         * 1 if the column sits on a patch of fewer than {@link #MIN_CAP_AREA}
         * columns at its level with only lower land around it, -1 if only
         * higher, else 0.
         */
        private int patchShift(int x, int z, int level) {
            int gx = x - this.x0;
            int gz = z - this.z0;
            boolean inside = gx >= 0 && gz >= 0 && gx < this.width && gz < this.depth;
            if (inside && this.shifts[gz * this.width + gx] != Integer.MIN_VALUE) {
                return this.shifts[gz * this.width + gx];
            }
            List<long[]> visited = new ArrayList<>();
            int shift = this.floodShift(x, z, level, visited);
            // Every column the flood reached lies on the same patch, so it gets the same answer.
            for (long[] c : visited) {
                int vx = (int) c[0] - this.x0;
                int vz = (int) c[1] - this.z0;
                if (vx >= 0 && vz >= 0 && vx < this.width && vz < this.depth) {
                    this.shifts[vz * this.width + vx] = shift;
                }
            }
            return shift;
        }

        private int floodShift(int x, int z, int level, List<long[]> visited) {
            double[] d = new double[6];
            // Quick out: level land on all four sides a few blocks away is no tiny patch.
            boolean open = true;
            for (int[] side : SIDES) {
                this.spline(x + side[0] * PATCH_PROBE, z + side[1] * PATCH_PROBE, d);
                if (TerrainMath.floor(d[0] + 0.5) != level) {
                    open = false;
                    break;
                }
            }
            if (open) {
                return 0;
            }
            ArrayDeque<long[]> queue = new ArrayDeque<>();
            HashSet<Long> seen = new HashSet<>();
            queue.add(new long[] {x, z});
            seen.add(key(x, z));
            int area = 0;
            boolean higher = false;
            boolean lower = false;
            while (!queue.isEmpty()) {
                long[] c = queue.poll();
                visited.add(c);
                if (++area >= MIN_CAP_AREA) {
                    return 0;
                }
                for (int[] side : SIDES) {
                    int nx = (int) c[0] + side[0];
                    int nz = (int) c[1] + side[1];
                    if (!seen.add(key(nx, nz))) {
                        continue;
                    }
                    this.spline(nx, nz, d);
                    int n = TerrainMath.floor(d[0] + 0.5);
                    if (n == level) {
                        queue.add(new long[] {nx, nz});
                    } else if (n > level) {
                        higher = true;
                    } else {
                        lower = true;
                    }
                }
                if (higher && lower) {
                    return 0;
                }
            }
            return lower ? 1 : higher ? -1 : 0;
        }

        private void spline(double x, double z, double[] out) {
            TerrainSampler.this.spline(x, z, out, this::node);
        }

        /** Cubic B-spline reconstruction of the land height from the lattice. */
        private double smoothed(int x, int z) {
            int i = Math.floorDiv(x, LATTICE);
            int j = Math.floorDiv(z, LATTICE);
            double[] wx = SPLINE[x - i * LATTICE];
            double[] wz = SPLINE[z - j * LATTICE];
            double sum = 0.0;
            for (int b = 0; b < 4; b++) {
                double row = 0.0;
                for (int a = 0; a < 4; a++) {
                    row += wx[a] * this.node(i - 1 + a, j - 1 + b);
                }
                sum += wz[b] * row;
            }
            return sum;
        }

        /**
         * Land height with single-column bumps and pits removed: a column
         * above (or below) every land neighbor drops (or rises) to the
         * nearest of them. A safety net; the smooth field rarely has any.
         */
        int height(int gx, int gz) {
            int i = gz * this.width + gx;
            int h = this.heights[i];
            if (h == Integer.MIN_VALUE) {
                h = this.top(gx, gz);
                int above = Integer.MAX_VALUE;
                int below = Integer.MIN_VALUE;
                int land = 0;
                boolean allAbove = true;
                boolean allBelow = true;
                for (int[] side : SIDES) {
                    if (this.raw(gx + side[0], gz + side[1]).isWater()) {
                        continue;
                    }
                    int n = this.top(gx + side[0], gz + side[1]);
                    land++;
                    allAbove &= n > h;
                    allBelow &= n < h;
                    above = Math.min(above, n);
                    below = Math.max(below, n);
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

        /**
         * Material before cleanup: grass that touches water becomes the
         * waterline strip, so the strip always runs unbroken along the edge.
         */
        SurfaceKind surface(int gx, int gz) {
            int i = gz * this.width + gx;
            SurfaceKind surface = this.surfaces[i];
            if (surface == null) {
                Raw raw = this.raw(gx, gz);
                surface = raw.surface();
                if (!raw.isWater() && surface.isTurf()) {
                    for (int[] side : SIDES) {
                        if (this.raw(gx + side[0], gz + side[1]).isWater()) {
                            surface = raw.strip();
                            break;
                        }
                    }
                }
                this.surfaces[i] = surface;
            }
            return surface;
        }

        /**
         * Final material: a column whose land (or water) neighbors, at least
         * three of them, all share one other material takes it too, so no
         * single block of a material is left on its own.
         */
        SurfaceKind cleanSurface(int gx, int gz) {
            int i = gz * this.width + gx;
            SurfaceKind clean = this.cleans[i];
            if (clean == null) {
                clean = this.computeClean(gx, gz);
                this.cleans[i] = clean;
            }
            return clean;
        }

        private SurfaceKind computeClean(int gx, int gz) {
            SurfaceKind own = this.surface(gx, gz);
            boolean water = this.raw(gx, gz).isWater();
            SurfaceKind other = null;
            int count = 0;
            for (int[] side : SIDES) {
                if (this.raw(gx + side[0], gz + side[1]).isWater() != water) {
                    continue;
                }
                SurfaceKind n = this.surface(gx + side[0], gz + side[1]);
                if (other == null) {
                    other = n;
                } else if (other != n) {
                    return own;
                }
                count++;
            }
            return count >= 3 && other != own ? other : own;
        }
    }

    /**
     * Shore bands on top of the clean materials. Pebbles or gravel within a
     * few blocks of sand become pebbly sand, and grass-like cover within a
     * block or two of mud becomes grassy mud, so pebbles never touch sand and
     * mud never touches turf. Band widths follow a coherent noise. Sand and
     * mud never change, so each column decides on its own. A source across
     * the waterline counts a block nearer, so the band runs along the land
     * there too and never leaves one block on its own.
     */
    /** {@link #shoreSurface} of a column's clean material, as it shows on top, cached. */
    private SurfaceKind shoreTop(Grid grid, int gx, int gz) {
        int i = gz * grid.width + gx;
        SurfaceKind top = grid.shores[i];
        if (top == null) {
            boolean water = grid.raw(gx, gz).isWater();
            top = this.shoreSurface(grid, gx, gz, grid.cleanSurface(gx, gz), water);
            if (water) {
                top = top.underWater();
            }
            grid.shores[i] = top;
        }
        return top;
    }

    /**
     * Final land material: the shore bands, then a land column whose land
     * neighbors, at least three, all share one other material takes it, as
     * long as that puts no pebbles next to sand and no turf next to mud.
     */
    private SurfaceKind landSurface(Grid grid, int gx, int gz) {
        SurfaceKind own = this.shoreTop(grid, gx, gz);
        SurfaceKind other = null;
        int count = 0;
        for (int[] side : SIDES) {
            if (grid.raw(gx + side[0], gz + side[1]).isWater()) {
                continue;
            }
            SurfaceKind n = this.shoreTop(grid, gx + side[0], gz + side[1]);
            if (other == null) {
                other = n;
            } else if (other != n) {
                return own;
            }
            count++;
        }
        if (count < 3 || other == own) {
            return own;
        }
        for (int[] side : SIDES) {
            SurfaceKind n = this.shoreTop(grid, gx + side[0], gz + side[1]);
            if (other.isGravelly() && n.isSandy() || other.isTurf() && n == SurfaceKind.MUD) {
                return own;
            }
        }
        return other;
    }

    private SurfaceKind shoreSurface(Grid grid, int gx, int gz, SurfaceKind own, boolean water) {
        SurfaceKind top = water ? own.underWater() : own;
        boolean gravelly = top.isGravelly();
        boolean turf = !water && top.isTurf();
        int x = grid.x0 + gx;
        int z = grid.z0 + gz;
        if (!gravelly && !turf) {
            if (top.isSandy() && Clusters.at(this.seed ^ PEBBLY_SALT, x, z, PEBBLY_PATCHES)) {
                return SurfaceKind.PEBBLY_SAND;
            }
            return own;
        }
        double n = 0.5 + 0.5 * this.shoreWobble.sample(x / BAND_WAVELENGTH + 31.7, z / BAND_WAVELENGTH - 12.3);
        int reach = gravelly ? 1 + (int) Math.min(2.0, n * 3.0) : 1 + (int) Math.min(1.0, n * 2.0);
        for (int dz = -reach - 1; dz <= reach + 1; dz++) {
            int span = reach + 1 - Math.abs(dz);
            for (int dx = -span; dx <= span; dx++) {
                int d = Math.abs(dx) + Math.abs(dz);
                if (d == 0) {
                    continue;
                }
                boolean nWater = grid.raw(gx + dx, gz + dz).isWater();
                if (d > (nWater == water ? reach : reach + 1)) {
                    continue;
                }
                SurfaceKind k = grid.cleanSurface(gx + dx, gz + dz);
                if (nWater) {
                    k = k.underWater();
                }
                if (gravelly ? k.isSandy() : k == SurfaceKind.MUD) {
                    return gravelly ? SurfaceKind.PEBBLY_SAND : SurfaceKind.GRASSY_MUD;
                }
            }
        }
        return own;
    }

    /** Lattice node lookup, from a grid or from the shared cache. */
    private interface Nodes {
        double node(int i, int j);
    }

    /** Spline height lookup at any point, filling {h, hx, hz, hxx, hxz, hzz}. */
    private interface Spline {
        void at(double x, double z, double[] out);
    }

    /** Spline height, slope and curvature at any point: {h, hx, hz, hxx, hxz, hzz}. */
    private void spline(double x, double z, double[] out, Nodes nodes) {
        double gx = x / LATTICE;
        double gz = z / LATTICE;
        int i = TerrainMath.floor(gx);
        int j = TerrainMath.floor(gz);
        double[] w0 = new double[4];
        double[] w1 = new double[4];
        double[] w2 = new double[4];
        double[] v0 = new double[4];
        double[] v1 = new double[4];
        double[] v2 = new double[4];
        weights(gx - i, w0, w1, w2);
        weights(gz - j, v0, v1, v2);
        Arrays.fill(out, 0.0);
        for (int b = 0; b < 4; b++) {
            double r0 = 0.0;
            double r1 = 0.0;
            double r2 = 0.0;
            for (int a = 0; a < 4; a++) {
                double n = nodes.node(i - 1 + a, j - 1 + b);
                r0 += w0[a] * n;
                r1 += w1[a] * n;
                r2 += w2[a] * n;
            }
            out[0] += v0[b] * r0;
            out[1] += v0[b] * r1;
            out[2] += v1[b] * r0;
            out[3] += v0[b] * r2;
            out[4] += v1[b] * r1;
            out[5] += v2[b] * r0;
        }
    }

    /**
     * The hill top or hollow bottom of the smoothed land near (x, z), found
     * with Newton steps on the spline, or null if the land there does not
     * curve like one or the extremum is far. {@code d} holds the spline at
     * (x, z) on entry and is overwritten.
     */
    private double[] extremum(double x, double z, double[] d, Spline spline) {
        double px = x;
        double pz = z;
        for (int k = 0; k < 12; k++) {
            if (k > 0) {
                spline.at(px, pz, d);
            }
            double det = d[3] * d[5] - d[4] * d[4];
            if (det <= 1.0e-12) {
                return null;
            }
            double sx = (d[5] * d[1] - d[4] * d[2]) / det;
            double sz = (d[3] * d[2] - d[4] * d[1]) / det;
            px -= sx;
            pz -= sz;
            if ((px - x) * (px - x) + (pz - z) * (pz - z) > CAP_REACH * CAP_REACH) {
                return null;
            }
            if (sx * sx + sz * sz < 1.0e-8) {
                return new double[] {px, pz};
            }
        }
        return null;
    }

    /**
     * The rounded level of the extremum next to a column, whether it is a
     * hill top or a hollow, and, if fewer than {@link #MIN_CAP_AREA} columns
     * around it round to that level, which ones. Null if there is no
     * extremum, or no column reaches its level. A pure function of the
     * column, cached.
     */
    private Cap cap(int ix, int iz) {
        Spline spline = (x, z, out) -> this.spline(x, z, out, this.lattice::get);
        double[] d = new double[6];
        spline.at(ix, iz, d);
        double[] p = this.extremum(ix, iz, d, spline);
        if (p == null) {
            return null;
        }
        spline.at(p[0], p[1], d);
        int sign = d[3] < 0.0 ? 1 : -1;
        int level = TerrainMath.floor(d[0] + 0.5);
        int cx = (int) Math.round(p[0]);
        int cz = (int) Math.round(p[1]);
        // Flood the columns that round to the extremum's level, up to the area limit.
        ArrayDeque<long[]> queue = new ArrayDeque<>();
        HashSet<Long> seen = new HashSet<>();
        spline.at(cx, cz, d);
        if (TerrainMath.floor(d[0] + 0.5) != level) {
            return null;
        }
        queue.add(new long[] {cx, cz});
        seen.add(key(cx, cz));
        HashSet<Long> cells = new HashSet<>();
        while (!queue.isEmpty() && cells.size() < MIN_CAP_AREA) {
            long[] c = queue.poll();
            cells.add(key((int) c[0], (int) c[1]));
            for (int[] side : SIDES) {
                int nx = (int) c[0] + side[0];
                int nz = (int) c[1] + side[1];
                if (!seen.add(key(nx, nz))) {
                    continue;
                }
                spline.at(nx, nz, d);
                if (TerrainMath.floor(d[0] + 0.5) == level) {
                    queue.add(new long[] {nx, nz});
                }
            }
        }
        return new Cap(level, sign, cells.size() < MIN_CAP_AREA ? cells : null);
    }

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }

    /** A hill top (sign 1) or hollow (-1) level, and its columns if it is too small to keep (else null). */
    private record Cap(int level, int sign, HashSet<Long> cells) {
    }

    /**
     * The resolve pass, for one column. Over the land within
     * {@link #SLOPE_REACH} blocks (Manhattan distance) it takes the highest
     * surface that never climbs more than one block per block above the
     * land and the lowest that never drops more than one block per block
     * below it, and uses the midpoint. Where the land already steps by at
     * most one block both are the column's own height, so nothing changes.
     * Water columns are left alone, and land is kept at least level with any
     * water next to it.
     */
    private ColumnSample resolve(Grid grid, int gx, int gz, long[] counts) {
        Raw center = grid.raw(gx, gz);
        SurfaceKind surface = center.isWater() ? this.shoreSurface(grid, gx, gz, grid.cleanSurface(gx, gz), true) : this.landSurface(grid, gx, gz);
        if (center.isWater()) {
            return this.resolveWater(grid, gx, gz, center, surface);
        }
        int own = grid.height(gx, gz);
        int upper = own;
        int lower = own;
        int contain = Integer.MIN_VALUE;
        for (int dz = -SLOPE_REACH; dz <= SLOPE_REACH; dz++) {
            int reach = SLOPE_REACH - Math.abs(dz);
            for (int dx = -reach; dx <= reach; dx++) {
                int d = Math.abs(dx) + Math.abs(dz);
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
        int limited = Math.floorDiv(upper + lower + 1, 2);
        int height = Math.max(contain, limited);
        if (counts != null) {
            counts[0]++;
            counts[1] += own != grid.top(gx, gz) ? 1 : 0;
            counts[2] += limited != own ? 1 : 0;
            counts[3] += height != limited ? 1 : 0;
        }
        return new ColumnSample(height, ColumnSample.NO_WATER, WaterType.NONE, surface);
    }

    /**
     * A water column within {@link #RAMP_ROWS} rows of lower water, counted
     * along water at its own level, is part of a step's ramp (see
     * {@link StepRole}): its top block is flowing water, one less than the
     * row behind it, falling to 1 beside the lower water where the ramp is a
     * plain run. That is exactly the state vanilla water settles in. The row
     * beside the lower water is one block deep, so the water under it never
     * feeds the lower water's top block, and the bed slopes down from it one
     * block a row on both sides. A column no flowing water reaches
     * at all runs dry (see {@link #pocket}).
     */
    private ColumnSample resolveWater(Grid grid, int gx, int gz, Raw raw, SurfaceKind surface) {
        Raw center = grid.water(gx, gz);
        int level = center.waterLevel();
        int flow = grid.flow(gx, gz);
        if (flow == 0) {
            return this.pocket(grid, gx, gz, level, surface);
        }
        // The water beside land is always 1 deep, so every bank drops in a single block first.
        int bed = center.height();
        for (int[] side : SIDES) {
            if (grid.dry(gx + side[0], gz + side[1])) {
                bed = Math.max(bed, level - 1);
            }
        }
        // Under a step the bed climbs one block a row on both sides, up to
        // the 1-deep row beside the lower water, instead of standing as a wall.
        int lower = grid.lower(gx, gz);
        int higher = grid.higher(gx, gz);
        if (lower < ColumnSample.SOURCE) {
            bed = Math.max(bed, level - lower);
        }
        if (higher < ColumnSample.SOURCE) {
            bed = Math.max(bed, level - higher);
        }
        if (flow < ColumnSample.SOURCE) {
            return new ColumnSample(bed, level, center.waterType(), this.waterSurface(grid, gx, gz), StepRole.RAMP, flow);
        }
        return new ColumnSample(bed, level, center.waterType(), surface);
    }

    /**
     * A column beside a ramp that no flowing water reaches: a sliver of the
     * upper reach running along the lower one, or a band of a cascade where
     * unrelated waters meet. Vanilla would let its top block run dry, so it
     * is land: its own bed laid bare, flush with the highest water beside it.
     * Hemmed in by three banks (or other pockets) of one kind, or beside
     * banks of one kind, it takes their surface instead, if that clashes with
     * nothing beside it; a bare bed that would clash turns to coarse dirt
     * (see {@link #pocketSurface}).
     */
    private ColumnSample pocket(Grid grid, int gx, int gz, int level, SurfaceKind surface) {
        int top = level;
        for (int[] side : SIDES) {
            Raw n = grid.water(gx + side[0], gz + side[1]);
            if (n.isWater()) {
                top = Math.max(top, n.waterLevel());
            }
        }
        return new ColumnSample(top, ColumnSample.NO_WATER, WaterType.NONE, this.pocketSurface(grid, gx, gz, POCKET_ROUNDS));
    }

    /**
     * A pocket's surface after some rounds of looking at its neighbours,
     * each round seeing the neighbouring pockets' surfaces from the round
     * before (round 0: the bare bed).
     */
    private SurfaceKind pocketSurface(Grid grid, int gx, int gz, int round) {
        SurfaceKind bare = this.waterSurface(grid, gx, gz).underWater();
        if (round == 0) {
            return bare;
        }
        List<SurfaceKind> around = new ArrayList<>(4);
        List<SurfaceKind> dry = new ArrayList<>(4);
        List<SurfaceKind> land = new ArrayList<>(4);
        for (int[] side : SIDES) {
            int nx = gx + side[0];
            int nz = gz + side[1];
            if (!grid.raw(nx, nz).isWater()) {
                SurfaceKind bank = this.landSurface(grid, nx, nz);
                around.add(bank);
                dry.add(bank);
                land.add(bank);
            } else if (grid.flow(nx, nz) == 0) {
                SurfaceKind other = this.pocketSurface(grid, nx, nz, round - 1);
                dry.add(other);
                // It may settle on any of these, so keep clear of them all.
                around.add(other);
                around.add(this.waterSurface(grid, nx, nz).underWater());
                for (int[] far : SIDES) {
                    if (!grid.raw(nx + far[0], nz + far[1]).isWater()) {
                        around.add(this.landSurface(grid, nx + far[0], nz + far[1]));
                    }
                }
            } else {
                around.add(this.waterSurface(grid, nx, nz).underWater());
            }
        }
        if (dry.size() >= 3 && dry.stream().allMatch(dry.get(0)::equals) && around.stream().noneMatch(n -> clashes(dry.get(0), n))) {
            return dry.get(0);
        }
        if (!land.isEmpty() && land.stream().allMatch(land.get(0)::equals) && around.stream().noneMatch(n -> clashes(land.get(0), n))) {
            // Beside the bank: the bank runs on over it.
            return land.get(0);
        }
        // Coarse dirt clashes with no shore surface.
        return around.stream().anyMatch(n -> clashes(bare, n)) ? SurfaceKind.COARSE_DIRT : bare;
    }

    /** The surface {@link #resolveWater} gives a water column: a ramp's rapids bed, or its shore-shaped bed. */
    private SurfaceKind waterSurface(Grid grid, int gx, int gz) {
        int flow = grid.flow(gx, gz);
        SurfaceKind base = flow > 0 && flow < ColumnSample.SOURCE ? this.sillSurface(grid.x0 + gx, grid.z0 + gz) : grid.cleanSurface(gx, gz);
        return this.shoreSurface(grid, gx, gz, base, true);
    }

    /** Surfaces that must never touch: pebbles or gravel against sand, mud against turf. */
    private static boolean clashes(SurfaceKind a, SurfaceKind b) {
        return a.isGravelly() && b.isSandy() || a.isSandy() && b.isGravelly() || a == SurfaceKind.MUD && b.isTurf() || a.isTurf() && b == SurfaceKind.MUD;
    }

    /** Floodplain height for a channel family at a column's belt foot, for debugging. */
    double debugRim(boolean river, double x, double z) {
        ChannelField field = river ? this.rivers : this.creeks;
        double[] foot = field.beltFoot(x, z);
        return this.rimAlong(field, foot[0], foot[1]);
    }

    /** River and creek steps near a point, for debugging: {cx, cz, ux, uz, upper, lower}. */
    List<double[]> debugSteps(double x, double z) {
        List<double[]> out = new ArrayList<>(this.riverSteps.stepsNear(x, z));
        out.addAll(this.creekSteps.stepsNear(x, z));
        return out;
    }

    /** Creek level details at a column, for debugging. */
    String debugRaw(int x, int z) {
        ChannelField.Probe r = this.rivers.probe(x, z);
        return this.raw(x, z).toString() + " river d=" + r.distance() + " w=" + r.width() + " lvl=" + this.channelLevel(this.riverSteps, this.rivers, x, z);
    }

    String debugCreekLevel(int x, int z) {
        return this.debugLevel(false, x, z);
    }

    String debugLevel(boolean river, int x, int z) {
        ChannelField field = river ? this.rivers : this.creeks;
        StepField steps = river ? this.riverSteps : this.creekSteps;
        double[] foot = field.beltFoot(x, z);
        StepField.Level l = steps.levelAt(x, z, 0.0);
        ChannelField.Probe p = field.probe(x, z);
        return "foot " + Math.round(foot[0]) + "," + Math.round(foot[1]) + " d=" + String.format("%.1f", foot[2]) + " level " + l
            + " junction " + this.junctionLevel(foot[0], foot[1]) + " rim " + String.format("%.2f", this.rimAlong(field, foot[0], foot[1]))
            + " half " + String.format("%.2f", p.halfWidth()) + " " + steps.debugSegment(x, z) + " REASONS " + steps.debugReasons(x, z, 160) + " WALK " + steps.debugWalk(x, z, 300);
    }

    /** Why step sites were rejected so far, for debugging. */
    String debugRejections(boolean river) {
        return (river ? this.riverSteps : this.creekSteps).rejectionCounts().toString();
    }

    /** River field at a column, for debugging meanders. */
    public ChannelInfo riverInfo(double x, double z) {
        ChannelField.Probe p = this.rivers.probe(x, z);
        return new ChannelInfo(p.value(), p.distance(), p.curvature(), p.width(), p.outside(), p.gradX(), p.gradZ(), p.strength());
    }

    /** Creek field at a column, for debugging. */
    public ChannelInfo creekInfo(double x, double z) {
        ChannelField.Probe p = this.creeks.probe(x, z);
        return new ChannelInfo(p.value(), p.distance(), p.curvature(), p.width(), p.outside(), p.gradX(), p.gradZ(), p.strength());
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
                    found.add(new double[] {p.x(), p.z(), p.radius(), p.elongation(), p.depth(), p.sizeClass(), p.islandRadius()});
                }
            }
        }
        return found;
    }

    private Raw raw(int x, int z) {
        TerrainSettings.Shores shores = this.settings.shores();

        // Open land: smooth base plus smooth swells, kept continuous until the very end.
        double shape = this.layers.swellShape(x, z);
        double base = this.layers.base(x, z);
        double swells = this.layers.swells(x, z, shape);
        double h = base + swells;

        // Shore distances wobble slowly, so the flush strip and the shore ramps gently wander along the water.
        double wobble = SHORE_WOBBLE * this.shoreWobble.sample(x / SHORE_WOBBLE_WAVELENGTH, z / SHORE_WOBBLE_WAVELENGTH);

        // Rivers. The valley follows the smooth belt centerline.
        ChannelField.Probe river = this.rivers.probe(x, z);
        double[] smooth = {river.smooth(), river.smoothBelt()};
        boolean hasRiver = river.width() > 0.0;
        double riverHalf = river.halfWidth();
        double riverDist = river.absDistance();
        double riverD = hasRiver ? Math.abs(smooth[0]) : Double.POSITIVE_INFINITY;
        double riverBelt = Math.abs(smooth[1]);
        double riverBeltRim = this.rim(this.rivers, river, base, riverD, riverBelt);
        double riverW = 0.0;
        if (hasRiver) {
            double depth = base - riverBeltRim + (1.0 - this.settings.rivers().valleyRelief()) * swells;
            double beltW = 1.0 - valleySide(this.rivers, river.width(), depth, riverBelt);
            riverW = softMax(beltW, localWeight(riverD, riverHalf + 2.0));
        }
        double riverEdge = riverD - riverHalf;
        // The probe's centerline point (and so the level) is only trusted where its distance agrees with the robust one.
        double riverTrust = 1.0 - TerrainMath.smoothstep(2.0, 8.0, riverDist - riverD);
        StepField.Level riverLevel = hasRiver && riverEdge < RIVER_REACH ? this.channelLevel(this.riverSteps, this.rivers, x, z) : null;

        // Creeks: same rules, fading in and out, and dropping to the river level near a river.
        ChannelField.Probe creek = this.creeks.probe(x, z);
        double creekHalf = creek.halfWidth();
        // The valley outlasts the water: past a creek's head it runs on as a dry dip and fades out slowly.
        double creekGate = creek.valley();
        double creekD = Double.POSITIVE_INFINITY;
        double creekDist = Double.POSITIVE_INFINITY;
        double creekW = 0.0;
        double creekBeltRim = Double.NaN;
        if (creekGate > 0.0) {
            smooth[0] = creek.smooth();
            smooth[1] = creek.smoothBelt();
            creekD = Math.abs(smooth[0]);
            creekDist = creek.absDistance();
            double creekBelt = Math.abs(smooth[1]);
            creekBeltRim = this.capToRiver(this.rim(this.creeks, creek, base, creekD, creekBelt), riverBeltRim, riverBelt, river.width());
            double depth = base - creekBeltRim + (1.0 - this.settings.creeks().valleyRelief()) * swells;
            double beltW = 1.0 - valleySide(this.creeks, creek.width(), depth, creekBelt);
            creekW = softMax(beltW, localWeight(creekD, creekHalf + 1.0)) * creekGate;
        }
        boolean hasCreek = !Double.isNaN(creekBeltRim);
        boolean creekWater = hasCreek && creekHalf >= 0.6;
        double creekEdge = creekD - creekHalf;
        double creekTrust = 1.0 - TerrainMath.smoothstep(2.0, 8.0, creekDist - creekD);
        StepField.Level creekLevel = hasCreek && creekEdge < CREEK_REACH ? this.channelLevel(this.creekSteps, this.creeks, x, z) : null;

        // Safety net at a creek mouth the step field missed: near the river the creek's level is held
        // within one block per MOUTH_RUN blocks of the river's, so the two never meet more than a
        // block apart and the creek cascades down to it in single steps.
        if (riverLevel != null && creekLevel != null && creekWater) {
            int slack = (int) Math.floor(Math.max(0.0, riverEdge) / MOUTH_RUN);
            int mouth = riverLevel.water();
            int clamped = Math.max(mouth - slack, Math.min(mouth + slack, creekLevel.water()));
            if (clamped != creekLevel.water()) {
                creekLevel = new StepField.Level(clamped, 0.0, creekLevel.rim(), 0.0);
            }
        }

        // Where a creek meets a river at a different level, the higher one pours over the lower one:
        // the lower one's banks near the junction stand at the higher level. That counts the other's own
        // banks too, which are raised where it steps down just upstream.
        if (riverLevel != null && creekLevel != null && creekWater) {
            double gap = creekLevel.bank() - riverLevel.water();
            if (gap > 0.0) {
                riverLevel = lifted(riverLevel, gap, creekEdge);
            }
            gap = riverLevel.bank() - creekLevel.water();
            if (gap > 0.0) {
                creekLevel = lifted(creekLevel, gap, riverEdge);
            }
        }

        // Valleys ease toward the floodplain height but keep part of the swells, so the floor still rolls
        // gently. Only the shore ramps below make ground truly flat.
        double valleyW = softMax(riverW, creekW);
        if (valleyW > 0.0) {
            double share = riverW / (riverW + creekW);
            double rim = hasCreek ? TerrainMath.lerp(creekBeltRim, riverBeltRim, share) : riverBeltRim;
            double relief = TerrainMath.lerp(this.settings.creeks().valleyRelief(), this.settings.rivers().valleyRelief(), share);
            h -= valleyW * ((base - rim) + (1.0 - relief) * swells);
        }

        // Bend asymmetry, from how far the channel has swung off its belt centerline.
        double swing = river.swing(this.rivers.meanderAmplitude(river.width())) * riverTrust;
        double bend = TerrainMath.smoothstep(0.3, 1.0, swing);
        boolean outside = river.outside();
        double cut = outside ? TerrainMath.smoothstep(shores.cutBankThreshold(), Math.min(1.0, shores.cutBankThreshold() + 0.12), swing) : 0.0;
        // Shore flats and point bars scale with the river's width.
        double flatScale = TerrainMath.clamp(river.width() / 13.0, 0.7, 1.6);
        double riverFlat = flatScale * (shores.riverFlat() + (outside ? 0.0 : shores.pointBarWidth() * bend));

        // Shores: every water body pulls the land beside it to its own level, then lets it rise along a ramp.
        double[] oxbowOut = new double[2];
        OxbowField.Oxbow oxbow = this.oxbows.nearest(x, z, oxbowOut);
        PondField.Pond pond = this.ponds.at(x, z);
        double pondEdge = Double.POSITIVE_INFINITY;
        if (pond != null) {
            pondEdge = this.ponds.edgeDistance(pond, x, z);
            if (pondEdge < PondField.TRANSITION) {
                h = this.shore(h, pond.waterLevel(), pondEdge + wobble, shores.pondFlat(), 0.0, PondField.TRANSITION);
            }
            if (pondEdge >= 0.0 && PondField.onIsland(pond, x, z)) {
                // A low island: one block above the water.
                h = pond.waterLevel() + 1.0;
            }
        }
        double oxbowEdge = oxbow != null ? oxbowOut[0] : Double.POSITIVE_INFINITY;
        if (oxbow != null) {
            h = this.shore(h, this.oxbowLevel(oxbow), oxbowEdge + wobble, shores.pondFlat(), 0.0, OxbowField.REACH - SHORE_WOBBLE);
        }
        if (creekLevel != null) {
            // Full wherever the creek has water; past its head it fades with the valley. It fades by moving
            // the shore ramp outward, not by blending, so a half-faded ramp is never steeper than a whole one.
            double w = Math.max(creekGate, TerrainMath.smoothstep(0.35, 0.6, creekHalf));
            double edge = creekEdge + wobble + (1.0 - w) * CREEK_REACH;
            double bank = this.bank(this.creeks, creek, creekLevel, creekTrust, creekEdge + wobble, shores.creekFlat());
            h = this.shore(h, bank, edge, shores.creekFlat(), 0.0, CREEK_REACH - SHORE_WOBBLE);
        }
        if (riverLevel != null) {
            // No cut bank where a creek or an oxbow is the nearer water: land stays flush with that water.
            if (creekWater) {
                cut *= TerrainMath.smoothstep(1.0, 4.0, creekEdge);
            }
            if (oxbow != null) {
                cut *= TerrainMath.smoothstep(1.0, 4.0, oxbowEdge);
            }
            double bank = this.bank(this.rivers, river, riverLevel, riverTrust, riverEdge + wobble, riverFlat);
            h = this.shore(h, bank, riverEdge + wobble, riverFlat, cut * shores.cutBankHeight(), RIVER_REACH - SHORE_WOBBLE);
        }

        double patch = this.patches.sample(x / PATCH_WAVELENGTH, z / PATCH_WAVELENGTH);
        double patch2 = this.patches2.sample(x / PATCH_WAVELENGTH, z / PATCH_WAVELENGTH);
        double beds = this.beds.sample(x / BED_WAVELENGTH, z / BED_WAVELENGTH);
        double ramp = shores.depthRamp();

        // Water, by priority: river, creek, oxbow, pond. Depth eases in from the edge.
        if (riverLevel != null && riverD < riverHalf) {
            double e = riverHalf - riverD;
            // Inside a bend a shallow shelf (at most a quarter of the width) runs beside the point bar,
            // then the bed drops to the same flat floor.
            double shelf = outside ? 0.0 : Math.max(0.0, 0.5 * riverHalf * bend - 1.0);
            int depth = e < shelf + 1.0 ? 1 : riverDepth(river.depth(), e - shelf, riverHalf - shelf);
            TerrainSettings.Channels s = this.rivers.settings();
            double wide = s.maxWidth() > s.minWidth() ? TerrainMath.clamp01((river.width() - s.minWidth()) / (s.maxWidth() - s.minWidth())) : 0.0;
            // Slow water (wide reaches, insides of bends) drops sand and clay; fast water leaves gravel.
            double slow = 0.55 * beds + 0.9 * (wide - 0.5) + (outside ? -0.45 : 0.45) * bend;
            int level = riverLevel.water();
            return new Raw(h, 0.0, level - depth, level, WaterType.RIVER, this.bedSurface(x, z, e, slow, patch, patch2, false), null);
        }
        if (creekWater && creekLevel != null && creekD < creekHalf) {
            double e = creekHalf - creekD;
            int depth = waterDepth(creek.depth() * creek.strength(), e, 2.0 * creekHalf);
            int level = creekLevel.water();
            return new Raw(h, 0.0, level - depth, level, WaterType.CREEK, this.bedSurface(x, z, e, 0.6 * beds - 0.45, patch, patch2, false), null);
        }
        if (oxbow != null && oxbowEdge < 0.0 && riverD >= riverHalf + OxbowField.RIVER_GAP) {
            double e = -oxbowEdge;
            int depth = waterDepth(oxbow.depth(), e, 2.0 * oxbow.halfWidth());
            int level = this.oxbowLevel(oxbow);
            return new Raw(h, 0.0, level - depth, level, WaterType.OXBOW, this.bedSurface(x, z, e, 0.6 * beds, patch, patch2, true), null);
        }
        if (pond != null && pondEdge < 0.0) {
            double e = -pondEdge;
            int depth = waterDepth(pond.depth(), e, 2.0 * pond.minorRadius());
            return new Raw(h, 0.0, pond.waterLevel() - depth, pond.waterLevel(), WaterType.POND, this.bedSurface(x, z, e, 0.6 * beds, patch, patch2, true), null);
        }

        // Land.
        double riverShore = riverLevel != null ? riverEdge : Double.POSITIVE_INFINITY;
        double flowingShore = Math.min(riverShore, creekWater ? creekEdge : Double.POSITIVE_INFINITY);
        double stillShore = Math.min(pondEdge, oxbowEdge);
        double shore = Math.min(flowingShore, stillShore);
        double weight = TerrainMath.smoothstep(SMOOTH_NEAR, SMOOTH_FAR, shore);
        int top = TerrainMath.floor(h + 0.5);
        boolean still = stillShore < flowingShore;
        // Waterline strip on a gentle bank: mud and wet turf, a little coarse dirt beside flowing water.
        SurfaceKind strip = still ? (patch2 > 0.2 ? SurfaceKind.WET_TURF : SurfaceKind.MUD)
                : patch2 > 0.6 ? SurfaceKind.COARSE_DIRT : patch2 > -0.15 ? SurfaceKind.WET_TURF : SurfaceKind.MUD;
        SurfaceKind surface;
        if (cut > 0.0 && riverShore < 3.0 && top >= riverLevel.water() + 2) {
            surface = SurfaceKind.CUT_BANK;
        } else if (!outside && bend > 0.25 && riverShore < riverFlat + 0.8 * patch && riverShore <= flowingShore + 0.01 && top <= riverLevel.water()) {
            surface = 0.55 * beds + 0.35 * patch2 > -0.1 ? SurfaceKind.SAND_BAR : SurfaceKind.GRAVEL_BAR;
        } else if (shore < 2.5 + 0.7 * patch2) {
            // One or two blocks back: wet turf with some sparse grass.
            surface = patch > 0.4 ? SurfaceKind.SPARSE_GRASS : SurfaceKind.WET_TURF;
        } else if (shore < 6.5 + 1.2 * patch2) {
            // A few blocks back: grass with patches of sparse grass.
            surface = patch > 0.15 ? SurfaceKind.SPARSE_GRASS : SurfaceKind.GRASS;
        } else {
            surface = SurfaceKind.GRASS;
        }
        return new Raw(h, weight, top, ColumnSample.NO_WATER, WaterType.NONE, surface, strip);
    }

    /**
     * Water level of a channel near a column, from its step field. Columns
     * too far from the belt for the step field to tell (the far ends of wide
     * shore ramps) take the floodplain height less one.
     */
    private StepField.Level channelLevel(StepField steps, ChannelField field, double x, double z) {
        double[] foot = field.beltFoot(x, z);
        double rim = this.rimAlong(field, foot[0], foot[1]);
        StepField.Level level = steps.levelAt(x, z, rim);
        return level != null ? level : new StepField.Level(TerrainMath.floor(rim) - 1, 0.0, rim, Double.POSITIVE_INFINITY);
    }

    /** Water level of an oxbow: the river's level where it was cut off. */
    private int oxbowLevel(OxbowField.Oxbow oxbow) {
        return this.oxbowLevels.get(oxbow.cellX(), oxbow.cellZ())[0];
    }

    /** Distance from a point to the nearest oxbow or pond edge, or a large value. */
    private double stillWaterDistance(double x, double z) {
        double best = 1.0e9;
        double[] out = new double[2];
        if (this.oxbows.nearest(x, z, out) != null) {
            best = out[0];
        }
        double cell = this.settings.ponds().cellSize();
        int cx = TerrainMath.floor(x / cell);
        int cz = TerrainMath.floor(z / cell);
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                PondField.Pond pond = this.ponds.candidateAt(cx + dx, cz + dz);
                if (pond != null) {
                    best = Math.min(best, this.ponds.edgeDistance(pond, x, z));
                }
            }
        }
        return best;
    }

    /** Distance from a point to the water's edge of a channel family, or a large value where it has no water. */
    private double channelWaterDistance(ChannelField field, double x, double z) {
        // Width is read at the column near a channel but at the belt further out, so one probe can miss water
        // that starts close by: probe rings around the point too. A probe's distance plus its offset from the
        // point bounds the point's own distance.
        double best = 1.0e9;
        for (int ring = 0; ring <= 3; ring++) {
            double r = ring * 8.0;
            int n = ring == 0 ? 1 : 6 * ring;
            for (int i = 0; i < n; i++) {
                double a = 2.0 * Math.PI * i / n;
                ChannelField.Probe p = field.probe(x + Math.cos(a) * r, z + Math.sin(a) * r);
                if (p.halfWidth() >= 0.6) {
                    best = Math.min(best, Math.abs(p.smooth()) - p.halfWidth() + r);
                }
            }
        }
        return best;
    }

    /**
     * For a point on a creek: the level of a river the creek runs into
     * nearby, or {@link StepField#NO_LEVEL}. Within this reach the creek
     * may meet the river, so its level there is pinned to the river's.
     */
    private int junctionLevel(double x, double z) {
        ChannelField.Probe river = this.rivers.probe(x, z);
        if (river.width() <= 0.0) {
            return StepField.NO_LEVEL;
        }
        double reach = StepField.JUNCTION_RUN + 4.0;
        if (Math.abs(river.smooth()) - river.halfWidth() > reach) {
            return StepField.NO_LEVEL;
        }
        return this.channelLevel(this.riverSteps, this.rivers, river.centerX(), river.centerZ()).water();
    }

    /**
     * Height a channel's shore ramp is centered on. Along the water it is
     * the exact bank height, a whole block (or a block above it below a
     * step), so the flush strip sits right at the water. Further out that
     * eases into the continuous floodplain height, which has no steps, so
     * the rest of the ramp follows the water in smooth lines. Where the
     * column's centerline point is not trusted, the floodplain height is
     * read at its belt centerline point instead.
     */
    private double bank(ChannelField field, ChannelField.Probe probe, StepField.Level level, double trust, double distance, double flat) {
        double loose = TerrainMath.lerp(this.rimAlong(field, probe.beltCenterX(), probe.beltCenterZ()), level.rim(), trust) - 1.0;
        // The flush strip always sits at the water's own bank height: the water may have had to cut
        // well below its floodplain, and land standing at the floodplain beside it would be a cliff.
        double exact = level.bank();
        double far = Math.max(loose, exact);
        // Where the water had to cut below its floodplain, the bank rises back to it over a longer ramp.
        double deficit = Math.max(0.0, far - exact);
        return TerrainMath.lerp(far, exact, 1.0 - TerrainMath.smoothstep(flat + 2.0, flat + 10.0 + 2.5 * deficit, distance));
    }

    /**
     * 0 on a valley floor, rising to 1 at its edge. The side is at least
     * {@link #VALLEY_SIDE} blocks long per block of depth, so deep valleys
     * get long, gentle sides instead of steep ones.
     */
    private static double valleySide(ChannelField field, double width, double depth, double belt) {
        double floor = field.floorHalfWidth(width) * VALLEY_EASE;
        double edge = Math.max(field.valleyHalfWidth(width), floor + VALLEY_SIDE * depth);
        return TerrainMath.smoothstep(floor, edge, belt);
    }

    /** A level whose banks rise by {@code gap} near other, higher water {@code distance} blocks away. */
    private static StepField.Level lifted(StepField.Level level, double gap, double distance) {
        double lift = gap * (1.0 - TerrainMath.smoothstep(STEP_HOLD, STEP_HOLD + STEP_EASE, distance));
        return lift > level.lift() ? new StepField.Level(level.water(), lift, level.rim(), level.stepDistance()) : level;
    }

    /**
     * Floodplain height for a point on a channel's centerline, which sets
     * the water level there; {@link #rimExact}, interpolated from a cached
     * lattice.
     */
    private double rimAlong(ChannelField field, double x, double z) {
        CellCache<Double> cache = field == this.rivers ? this.riverRims : this.creekRims;
        double gx = x / RIM_LATTICE;
        double gz = z / RIM_LATTICE;
        int i = TerrainMath.floor(gx);
        int j = TerrainMath.floor(gz);
        double fx = gx - i;
        double fz = gz - j;
        double top = TerrainMath.lerp(cache.get(i, j), cache.get(i + 1, j), fx);
        double bottom = TerrainMath.lerp(cache.get(i, j + 1), cache.get(i + 1, j + 1), fx);
        return TerrainMath.lerp(top, bottom, fz);
    }

    /**
     * Floodplain height for a point on a channel's centerline: the base
     * layer plus the channel's share of the swells, where the point projects
     * onto the belt centerline. That is smooth and steady along the channel.
     * Where a meander has strayed too far from its belt for the projection to
     * mean anything, it eases to the same height at the point itself. Creeks
     * are also held to the river valley they drain into.
     */
    private double rimExact(ChannelField field, double cx, double cz) {
        double[] foot = field.beltFoot(cx, cz);
        TerrainSettings.Channels s = field.settings();
        double[] size = new double[4];
        field.sizeAt(cx, cz, size);
        double amplitude = field.meanderAmplitude(size[0]);
        double trust = 1.0 - TerrainMath.smoothstep(1.3 * amplitude, 1.3 * amplitude + 16.0, foot[2]);
        double belt = trust > 0.0 ? this.floodplain(foot[0], foot[1], s.waterRelief()) : 0.0;
        double rim = trust >= 1.0 ? belt : TerrainMath.lerp(this.floodplain(cx, cz, s.waterRelief()), belt, trust);
        if (field != this.creeks) {
            return rim;
        }
        double riverWidth = this.rivers.probe(cx, cz).width();
        if (riverWidth <= 0.0) {
            return rim;
        }
        // Near the river, the creek's floodplain is the river's own, read from the river's centerline.
        double[] smooth = new double[2];
        this.rivers.smoothDistances(cx, cz, smooth);
        double riverBelt = Math.abs(smooth[1]);
        double[] riverFoot = this.rivers.beltFoot(cx, cz);
        double riverRim = this.floodplain(riverFoot[0], riverFoot[1], this.rivers.settings().waterRelief());
        return this.capToRiver(rim, riverRim, riverBelt, riverWidth);
    }

    /** The base layer plus a share of the swells. */
    private double floodplain(double x, double z, double relief) {
        double base = this.layers.base(x, z);
        return relief > 0.0 ? base + relief * this.layers.swells(x, z, this.layers.swellShape(x, z)) : base;
    }

    /**
     * A creek never rises faster than {@link #CREEK_RISE} per block away from
     * the river valley it drains into, nor, near the river, sits below the
     * river.
     */
    private double capToRiver(double creekRim, double riverRim, double riverBelt, double riverWidth) {
        if (riverWidth <= 0.0) {
            return creekRim;
        }
        double valley = this.rivers.valleyHalfWidth(riverWidth);
        double cap = riverRim + Math.max(0.0, riverBelt - this.rivers.floorHalfWidth(riverWidth)) * CREEK_RISE;
        // Never below the river: a creek that met the river a level lower would take its overflow.
        double floor = riverRim + JUNCTION_MARGIN - 30.0 * TerrainMath.smoothstep(valley, valley + 40.0, riverBelt);
        return Math.max(Math.min(creekRim, cap), floor);
    }

    /**
     * Pulls land toward a water body's bank height: flush for {@code flat}
     * blocks from the edge (plus {@code lift} for a cut bank), then free to
     * rise or fall along a ramp that starts gentle and slowly steepens. The
     * pull fades out smoothly before {@code reach}, where the caller stops
     * looking at this water.
     */
    private double shore(double h, double bank, double distance, double flat, double lift, double reach) {
        double fade = 1.0 - TerrainMath.smoothstep(reach - 8.0, reach, distance);
        return fade <= 0.0 ? h : TerrainMath.lerp(h, this.shoreClamp(h, bank, distance, flat, lift), fade);
    }

    private double shoreClamp(double h, double bank, double distance, double flat, double lift) {
        TerrainSettings.Shores s = this.settings.shores();
        double u = Math.max(0.0, distance - flat);
        // Rise per block grows from slope to MAX_SHORE_SLOPE, then stays there: steeper ramps would
        // be cut into neat 1:1 staircases by the slope limiter.
        double bend = s.steepening() > 0.0 ? Math.max(0.0, (MAX_SHORE_SLOPE - s.slope()) / (2.0 * s.steepening())) : 0.0;
        double r = u < bend
            ? u * (s.slope() + s.steepening() * u)
            : bend * (s.slope() + s.steepening() * bend) + (u - bend) * Math.max(s.slope(), MAX_SHORE_SLOPE);
        // Rounded to the nearest block at the end, so the flush strip sits right on the bank height.
        double center = bank + lift;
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

    /** Maximum of two weights in [0, 1] without a crease where they cross. */
    private static double softMax(double a, double b) {
        return TerrainMath.clamp01(-smoothMin(-a, -b, 0.1));
    }

    /**
     * Depth under a river column {@code e} blocks in from the edge (past any
     * shelf), across a bed {@code half} blocks to the deepest line: a U that
     * drops steeply at the banks and keeps deepening, more gently, to the
     * middle.
     */
    private static int riverDepth(double fullDepth, double e, double half) {
        if (e < 1.0) {
            return 1;
        }
        double u = TerrainMath.clamp01(1.0 - e / Math.max(1.0, half));
        return Math.max(1, (int) Math.round(fullDepth * (1.0 - Math.pow(u, RIVER_U))));
    }

    /** Depth under a water column {@code e} blocks in from the edge: 1 at the edge, full after the ramp. */
    private static int waterDepth(double fullDepth, double e, double width) {
        if (e < 1.0) {
            return 1;
        }
        // A shallow U: the bank drops fast (half the full depth one block in, all of it within a few
        // blocks), and the middle is a flat bed.
        double ramp = TerrainMath.clamp(0.2 * width + 1.0, 2.0, 4.0);
        double f = Math.min(1.0, 0.5 + 0.5 * (e - 1.0) / (ramp - 1.0));
        return Math.max(1, (int) Math.round(fullDepth * f));
    }

    /**
     * Bed material. Right under the edge it is sand or gravel (mud in still
     * water); further in, {@code slow} picks gravel, sand or clay. The
     * patch noise is broad, so materials form coherent zones.
     */
    private SurfaceKind bedSurface(int x, int z, double e, double slow, double patch, double patch2, boolean still) {
        double v = slow + 0.3 * patch2;
        if (e < 1.5 + 0.8 * patch) {
            // Shallow edge: wet sand and pebbles, silt in still water.
            if (still) {
                return v > 0.6 ? SurfaceKind.SAND : SurfaceKind.SILT;
            }
            return v > -0.1 ? SurfaceKind.WET_SAND : SurfaceKind.RIVER_PEBBLES;
        }
        if (still) {
            // Pond and oxbow beds: silt and mud, some clay, a little sand.
            return v < 0.0 ? SurfaceKind.SILT : v < 0.4 ? SurfaceKind.MUD : v < 0.7 ? SurfaceKind.CLAY : SurfaceKind.SAND;
        }
        if (v < -0.15) {
            // Fast, narrow water: gravel and pebbles, the odd granite cluster.
            if (Clusters.at(this.seed ^ Clusters.GRANITE_SALT, x, z, 0.08)) {
                return SurfaceKind.GRANITE;
            }
            return patch > 0.0 ? SurfaceKind.GRAVEL : SurfaceKind.RIVER_PEBBLES;
        }
        // Slow, wide water: sand and silt, small clay patches.
        return v < 0.45 ? SurfaceKind.SAND : v < 0.95 ? SurfaceKind.SILT : SurfaceKind.CLAY;
    }

    /** Bed under a step's ramp: granite clusters, pebbles and gravel in coarse patches. */
    private SurfaceKind sillSurface(int x, int z) {
        if (Clusters.at(this.seed ^ Clusters.GRANITE_SALT, x, z, 0.35)) {
            return SurfaceKind.GRANITE;
        }
        long h = Hashing.hash(this.seed ^ SILL_SALT, Math.floorDiv(x, 3), Math.floorDiv(z, 3));
        return (h & 1L) == 0L ? SurfaceKind.RIVER_PEBBLES : SurfaceKind.GRAVEL;
    }

    /**
     * Floodplain height for a channel's valley: the base layer at the belt
     * centerline, which every column of a cross-section agrees on. Where a
     * meander has strayed so far that the belt projection is meaningless,
     * it falls back to the channel's own centerline point, and where that is
     * unreliable too (near saddles of the field), to the column itself. The
     * blends are smooth, so the valley never jumps.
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
        ChannelField.Probe river = this.rivers.probe(x, z);
        if (river.width() > 0.0) {
            best = Math.abs(river.smooth()) - river.halfWidth();
        }
        ChannelField.Probe creek = this.creeks.probe(x, z);
        if (creek.strength() > 0.0 && creek.halfWidth() >= 0.6) {
            best = Math.min(best, Math.abs(creek.smooth()) - creek.halfWidth());
        }
        double[] oxbowOut = new double[2];
        if (this.oxbows.nearest(x, z, oxbowOut) != null) {
            best = Math.min(best, oxbowOut[0]);
        }
        PondField.Pond pond = this.ponds.at(x, z);
        if (pond != null) {
            best = Math.min(best, this.ponds.edgeDistance(pond, x, z));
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

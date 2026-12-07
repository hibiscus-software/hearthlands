/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.ArrayList;
import java.util.List;

import software.hibiscus.hearthlands.terrain.noise.CellCache;
import software.hibiscus.hearthlands.terrain.noise.Hashing;
import software.hibiscus.hearthlands.terrain.noise.SimplexNoise;

/**
 * Where meadow grasses, wildflowers and shrubs grow on open land: a pure
 * function of the seed and position, built on the terrain sampler and the
 * aquatic plants (which keep the columns they fill).
 *
 * <p>Plants grow in drifts and stands of one species. Each layer (tall-grass
 * stands, flower drifts, clover and foxtail patches) is a jittered grid of
 * discs, one per cell at most, whose species is picked from the terrain at
 * the disc's centre. Inside a disc plants are densest in the middle and thin
 * out to the edge. Ryegrass and fescue fill the rest in broad patches, sedge
 * takes over near water, and some ground stays bare. Shrubs stand alone or
 * in small groups, and hedgerows run along gently curving lines that look
 * like old field boundaries.
 *
 * <p>Priority in a column: hedgerow, shrub, flower, tall grass, clover,
 * foxtail, sedge, short grass.
 */
public final class LandPlants {
    /** Exact distances to water are measured this far. */
    private static final int WATER_LOOK = 6;
    /** Grid margin: the water look, plus one ring of columns for the blackthorn joins. */
    private static final int MARGIN = WATER_LOOK + 1;

    /** Join bits of a blackthorn plant. */
    public static final int NORTH = 1;
    public static final int EAST = 2;
    public static final int SOUTH = 4;
    public static final int WEST = 8;

    /** How far a drift's edge wobbles, as a share of its radius. */
    private static final double EDGE_WOBBLE = 0.22;
    private static final double EDGE_WAVELENGTH = 5.0;

    /**
     * A land plant: its kind, the Y of its lowest block, and for blackthorn
     * which sides join a neighbouring blackthorn ({@link #NORTH} ...).
     */
    public record Plant(LandPlantKind kind, int y, int joins) {
    }

    /**
     * A rectangle's plants, and the column samples they were picked from: the
     * rectangle grown by {@code margin} on every side, row by row.
     */
    public record Decoration(AquaticPlants.Plant[] aquatic, Plant[] land, ColumnSample[] columns, int margin) {
        /** Width of a row of {@link #columns}. */
        public int stride(int width) {
            return width + 2 * this.margin;
        }
    }

    /**
     * A hedgerow: it starts at {@code (x, z)} and runs {@code length + 1}
     * blocks along x ({@code axis} 0) or z (1) in direction {@code dir}.
     */
    public record Hedgerow(int x, int z, int axis, int dir, int length) {
    }

    /** One disc of a drift layer. {@code kind} is the drift's species (the dominant colour for colour mixes). */
    private record Drift(double x, double z, double r, LandPlantKind kind, double density, long hash) {
    }

    /** A small group of shrubs at fixed columns. */
    private record Group(int[] xs, int[] zs, LandPlantKind kind) {
        boolean has(int x, int z) {
            for (int i = 0; i < this.xs.length; i++) {
                if (this.xs[i] == x && this.zs[i] == z) {
                    return true;
                }
            }
            return false;
        }
    }

    private record Hedge(int x, int z, int axis, int dir, int length, double slope, double amp, double wave, double phase,
                         LandPlantKind[] parts) {
        /** Offset across the line at {@code t} along it. */
        int minor(int t) {
            return (int) Math.round(this.slope * t + this.amp * (Math.sin(2.0 * Math.PI * t / this.wave + this.phase) - Math.sin(this.phase)));
        }
    }

    /** Terrain at a point, for picking a drift's species. */
    private record Env(double shape, double slope, double wetness, double water) {
        boolean damp() {
            return this.water < 30.0 || this.wetness > 0.25;
        }

        boolean dry() {
            return this.shape > 0.3 && this.water > 40.0;
        }
    }

    private final TerrainSampler sampler;
    private final AquaticPlants aquatic;
    private final HeightLayers layers;
    private final TerrainSettings.Meadow m;
    private final long seed;
    private final SimplexNoise grassSpecies;
    private final SimplexNoise grassDensity;
    private final SimplexNoise edge;
    private final SimplexNoise flowerRegion;
    private final CellCache<Drift> tall;
    private final CellCache<Drift> flowers;
    private final CellCache<Drift> clover;
    private final CellCache<Drift> foxtail;
    private final CellCache<Group> hawthorns;
    private final CellCache<Group> hazels;
    private final CellCache<Group> elders;
    private final CellCache<Group> thickets;
    private final CellCache<Hedge[]> hedges;
    private final OakTrees trees;
    private final ForestFloor forestFloor;

    public LandPlants(AquaticPlants aquatic) {
        this.aquatic = aquatic;
        this.sampler = aquatic.sampler();
        this.layers = this.sampler.layers();
        this.m = this.sampler.settings().meadow();
        this.seed = Hashing.derive(this.sampler.seed(), "land_plants");
        this.grassSpecies = this.noise("grass_species");
        this.grassDensity = this.noise("grass_density");
        this.edge = this.noise("edge");
        this.flowerRegion = this.noise("flower_region");
        this.tall = new CellCache<>(1024, (i, j) -> this.drift(this.m.tallGrass(), 0x7A11L, i, j, this::tallChance, this::tallKind));
        this.flowers = new CellCache<>(4096, (i, j) -> this.drift(this.m.flowers(), 0xF10EL, i, j, this::flowerChance, this::flowerKind));
        this.clover = new CellCache<>(4096, (i, j) -> this.drift(this.m.clover(), 0xC10EL, i, j, (x, z) -> this.m.clover().chance(),
            (env, h) -> LandPlantKind.CLOVER_PATCH));
        this.foxtail = new CellCache<>(4096, (i, j) -> this.drift(this.m.foxtail(), 0xF0C5L, i, j, (x, z) -> this.m.foxtail().chance(),
            (env, h) -> LandPlantKind.FOXTAIL));
        this.hawthorns = new CellCache<>(4096, this::hawthorn);
        this.hazels = new CellCache<>(1024, this::hazel);
        this.elders = new CellCache<>(4096, this::elder);
        this.thickets = new CellCache<>(256, this::thicket);
        this.hedges = new CellCache<>(256, this::hedgesIn);
        this.trees = new OakTrees(this);
        this.forestFloor = new ForestFloor(this);
    }

    /** The leaf litter, twigs, acorns and fungi on the ground. */
    public ForestFloor forestFloor() {
        return this.forestFloor;
    }

    /** The trees on open land. */
    public OakTrees trees() {
        return this.trees;
    }

    private SimplexNoise noise(String name) {
        return new SimplexNoise(Hashing.derive(this.seed, name));
    }

    public TerrainSampler sampler() {
        return this.sampler;
    }

    public AquaticPlants aquatic() {
        return this.aquatic;
    }

    /** The land plant in one column, or null. */
    public Plant plantAt(int x, int z) {
        return this.decorate(x, z, 1, 1).land()[0];
    }

    /** Land plants for a rectangle of columns, row by row; null where nothing grows. */
    public Plant[] area(int x0, int z0, int width, int depth) {
        return this.decorate(x0, z0, width, depth).land();
    }

    /** Aquatic and land plants for a rectangle of columns, from one terrain sample. */
    public Decoration decorate(int x0, int z0, int width, int depth) {
        int gw = width + 2 * MARGIN;
        int gd = depth + 2 * MARGIN;
        ColumnSample[] c = this.sampler.sampleArea(x0 - MARGIN, z0 - MARGIN, gw, gd);
        // Land plants are decided for the area plus one ring, so blackthorn can see its neighbours.
        int rw = width + 2;
        int rd = depth + 2;
        AquaticPlants.Plant[] wet = this.aquatic.area(c, gw, MARGIN - 1, MARGIN - 1, x0 - 1, z0 - 1, rw, rd);
        byte[] cover = this.cover(x0 - 1, z0 - 1, rw, rd);
        Plant[] ring = new Plant[rw * rd];
        for (int dz = 0; dz < rd; dz++) {
            for (int dx = 0; dx < rw; dx++) {
                int i = dz * rw + dx;
                if (wet[i] == null && cover[i] != CLEARED) {
                    Plant p = this.plant(c, gw, dx + MARGIN - 1, dz + MARGIN - 1, x0 - 1 + dx, z0 - 1 + dz);
                    ring[i] = cover[i] == SHADED ? this.shaded(p, x0 - 1 + dx, z0 - 1 + dz) : p;
                }
            }
        }
        AquaticPlants.Plant[] aquaticOut = new AquaticPlants.Plant[width * depth];
        Plant[] landOut = new Plant[width * depth];
        for (int dz = 0; dz < depth; dz++) {
            for (int dx = 0; dx < width; dx++) {
                int i = (dz + 1) * rw + dx + 1;
                aquaticOut[dz * width + dx] = wet[i];
                Plant p = ring[i];
                if (p != null && p.kind() == LandPlantKind.BLACKTHORN) {
                    int joins = (isBlackthorn(ring[i - rw]) ? NORTH : 0) | (isBlackthorn(ring[i + 1]) ? EAST : 0)
                        | (isBlackthorn(ring[i + rw]) ? SOUTH : 0) | (isBlackthorn(ring[i - 1]) ? WEST : 0);
                    p = new Plant(p.kind(), p.y(), joins);
                }
                landOut[dz * width + dx] = p;
            }
        }
        return new Decoration(aquaticOut, landOut, c, MARGIN);
    }

    /** Cover codes: nothing over a column, a crown over it, or a trunk, root, low limb or erratic in it. */
    private static final byte OPEN = 0;
    private static final byte SHADED = 1;
    private static final byte CLEARED = 2;

    /** What trees and erratics leave of each column of a rectangle, row by row. */
    private byte[] cover(int x0, int z0, int width, int depth) {
        byte[] cover = new byte[width * depth];
        for (OakTrees.Tree tree : this.trees.treesNear(x0, z0, x0 + width - 1, z0 + depth - 1)) {
            software.hibiscus.hearthlands.terrain.trees.TreeTemplate t = tree.template();
            for (int dz = t.minDz(); dz <= t.maxDz(); dz++) {
                for (int dx = t.minDx(); dx <= t.maxDx(); dx++) {
                    boolean clear = t.clearsAt(dx, dz);
                    if (!clear && !t.crownAt(dx, dz)) {
                        continue;
                    }
                    int x = tree.worldX(dx, dz) - x0;
                    int z = tree.worldZ(dx, dz) - z0;
                    if (x >= 0 && z >= 0 && x < width && z < depth) {
                        int i = z * width + x;
                        cover[i] = (byte) Math.max(cover[i], clear ? CLEARED : SHADED);
                    }
                }
            }
        }
        Erratics erratics = this.sampler.features().erratics();
        if (!erratics.in(x0, z0, x0 + width - 1, z0 + depth - 1).isEmpty()) {
            for (int dz = 0; dz < depth; dz++) {
                for (int dx = 0; dx < width; dx++) {
                    if (erratics.near(x0 + dx, z0 + dz, 0.0)) {
                        cover[dz * width + dx] = CLEARED;
                    }
                }
            }
        }
        return cover;
    }

    /** Under a crown: shorter grass, fewer tall grasses and flowers. */
    private Plant shaded(Plant p, int x, int z) {
        if (p == null) {
            return null;
        }
        double u = this.unit(0x5ADEL, x, z);
        LandPlantKind kind = p.kind();
        if (kind.height() == 2) {
            return u < 0.55 ? new Plant(this.shortGrass(x, z), p.y(), 0) : null;
        }
        if (kind.group() == LandPlantKind.Group.FLOWER) {
            return u < 0.3 ? p : null;
        }
        if (kind.group() == LandPlantKind.Group.GRASS) {
            return u < 0.75 ? p : null;
        }
        return p;
    }

    private LandPlantKind shortGrass(int x, int z) {
        double l = this.m.shortGrassWavelength();
        double v = this.grassSpecies.sample(x / l, z / l) + 0.5 * (this.unit(0x6A56L, x, z) - 0.5);
        return v > 0.0 ? LandPlantKind.RYEGRASS : LandPlantKind.FESCUE;
    }

    private static boolean isBlackthorn(Plant p) {
        return p != null && p.kind() == LandPlantKind.BLACKTHORN;
    }

    /** Open land: dry ground with grass on top. */
    static boolean openLand(ColumnSample col) {
        SurfaceKind s = col.surface();
        return !col.hasWater() && (s == SurfaceKind.GRASS || s == SurfaceKind.SPARSE_GRASS || s == SurfaceKind.WET_TURF
            || s == SurfaceKind.TRAIL_EDGE || s.isPatchGrass());
    }

    /** Whether a land column is on the waterline strip: flush with still water beside it. */
    static boolean onStrip(ColumnSample[] c, int w, int gx, int gz) {
        int height = c[gz * w + gx].height();
        for (int[] side : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            ColumnSample n = c[(gz + side[1]) * w + gx + side[0]];
            if (n.hasWater() && n.waterLevel() == height) {
                return true;
            }
        }
        return false;
    }

    /** Distance to the nearest water column, up to {@link #WATER_LOOK} (larger when none is that near). */
    private static double waterDistance(ColumnSample[] c, int w, int gx, int gz) {
        double best = WATER_LOOK + 1.0;
        for (int dz = -WATER_LOOK; dz <= WATER_LOOK; dz++) {
            for (int dx = -WATER_LOOK; dx <= WATER_LOOK; dx++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d < best && c[(gz + dz) * w + gx + dx].hasWater()) {
                    best = d;
                }
            }
        }
        return best;
    }

    private Plant plant(ColumnSample[] c, int w, int gx, int gz, int x, int z) {
        ColumnSample col = c[gz * w + gx];
        if (col.hasWater()) {
            return null;
        }
        int y = col.height() + 1;
        SurfaceKind ground = col.surface();
        boolean strip = onStrip(c, w, gx, gz);
        // The waterline strip and grassy mud only get sedge.
        if (strip || ground == SurfaceKind.GRASSY_MUD) {
            boolean ok = ground == SurfaceKind.GRASSY_MUD || openLand(col);
            return ok && this.unit(0x5ED6EL, x, z) < this.m.sedgeDensity() * 0.75 ? new Plant(LandPlantKind.SEDGE_TUFT, y, 0) : null;
        }
        if (!openLand(col)) {
            // Trail centres and rock: nothing grows.
            return null;
        }
        if (ground == SurfaceKind.TRAIL_EDGE) {
            // Trail edges: short grasses only (and a hedgerow crossing a trail leaves a gap).
            return this.unit(0x7A1EL, x, z) < this.m.shortGrass() * 0.7 ? new Plant(this.shortGrass(x, z), y, 0) : null;
        }
        if (ground.isPatchGrass()) {
            // Grass in a rock patch: short grasses and low flowers.
            Plant p = this.plant(x, z, y, c, w, gx, gz, col);
            if (p == null || p.kind().height() == 1 && p.kind().group() != LandPlantKind.Group.SHRUB) {
                return p;
            }
            return this.unit(0x9A7CL, x, z) < 0.6 ? new Plant(this.shortGrass(x, z), y, 0) : null;
        }
        return this.plant(x, z, y, c, w, gx, gz, col);
    }

    /** A plant on open turf. */
    private Plant plant(int x, int z, int y, ColumnSample[] c, int w, int gx, int gz, ColumnSample col) {
        double water = waterDistance(c, w, gx, gz);

        // Hedgerows.
        int[] side = new int[1];
        LandPlantKind hedge = this.hedgeAt(x, z, side);
        if (side[0] == 0) {
            if (hedge == null) {
                // A free column for a young tree.
                return null;
            }
            if (hedge != LandPlantKind.SEDGE_TUFT) {
                return water > this.m.hedgerows().waterClearance() ? new Plant(hedge, y, 0) : null;
            }
            // Gateway: falls through to grass.
        }

        // Shrubs.
        LandPlantKind shrub = this.shrubAt(x, z, water);
        if (shrub != null) {
            return new Plant(shrub, y, 0);
        }

        double wobble = EDGE_WOBBLE * this.edge.sample(x / EDGE_WAVELENGTH, z / EDGE_WAVELENGTH);
        double[] nd = new double[1];

        // Tall-grass stands, and wild rose tangles at their edges.
        Drift stand = this.nearest(this.tall, this.m.tallGrass().cellSize(), x, z, wobble, nd);
        double standNd = stand != null ? nd[0] : 2.0;
        if (this.briarAt(x, z)) {
            return new Plant(LandPlantKind.WILD_ROSE_BRIAR, y, 0);
        }

        // Right beside a hedgerow: a thin fringe of taller grass and a few flowers.
        if (side[0] == 1) {
            double u = this.unit(0x51DEL, x, z);
            if (u < 0.05) {
                return new Plant(u < 0.03 ? LandPlantKind.QUEEN_ANNES_LACE : LandPlantKind.RED_CLOVER, y, 0);
            }
            if (u < 0.15) {
                return new Plant(this.unit(0x51DFL, x >> 4, z >> 4) < 0.5 ? LandPlantKind.BLUESTEM : LandPlantKind.SWITCHGRASS, y, 0);
            }
        }

        // Flower drifts. Tall stands stay mostly flower-free, apart from goldenrod and milkweed at their edges.
        Drift drift = this.nearest(this.flowers, this.m.flowers().cellSize(), x, z, wobble, nd);
        if (drift != null && this.unit(0xF1L, x, z) < drift.density() * (1.0 - nd[0] * nd[0])) {
            boolean edgeFlower = drift.kind() == LandPlantKind.TALL_GOLDENROD || drift.kind() == LandPlantKind.MILKWEED;
            if (standNd >= 0.85 || (edgeFlower && standNd > 0.55)) {
                return new Plant(this.variant(drift, x, z), y, 0);
            }
        }

        if (stand != null && this.unit(0x7A1L, x, z) < this.m.tallGrass().density() * (1.0 - standNd * standNd)) {
            return new Plant(stand.kind(), y, 0);
        }

        // Clover carpets, with red clover in and just beside them.
        Drift carpet = this.nearest(this.clover, this.m.clover().cellSize(), x, z, wobble, nd, 1.35);
        if (carpet != null) {
            double u = this.unit(0xC1L, x, z);
            if (nd[0] < 1.0 && u < carpet.density() * (1.0 - nd[0] * nd[0] * nd[0])) {
                return new Plant(this.unit(0xC2L, x, z) < 0.12 ? LandPlantKind.RED_CLOVER : LandPlantKind.CLOVER_PATCH, y, 0);
            }
            if (nd[0] >= 1.0 && u < 0.12) {
                return new Plant(LandPlantKind.RED_CLOVER, y, 0);
            }
        }

        Drift fox = this.nearest(this.foxtail, this.m.foxtail().cellSize(), x, z, wobble, nd);
        if (fox != null && this.unit(0xF0L, x, z) < fox.density() * (1.0 - nd[0] * nd[0])) {
            return new Plant(LandPlantKind.FOXTAIL, y, 0);
        }

        // Sedge on damp ground: near water and in wet hollows.
        double sedge = 0.0;
        if (water <= this.m.sedgeReach()) {
            sedge = this.m.sedgeDensity() * (1.0 - TerrainMath.smoothstep(1.0, this.m.sedgeReach() + 0.5, water));
        } else {
            double wet = this.layers.wetness(x, z, this.layers.swellShape(x, z));
            sedge = 0.35 * TerrainMath.smoothstep(0.45, 0.85, wet);
        }
        double u = this.unit(0x6A55L, x, z);
        if (u < sedge) {
            return new Plant(LandPlantKind.SEDGE_TUFT, y, 0);
        }

        // Ryegrass and fescue in broad overlapping patches; the rest stays bare.
        double density = this.m.shortGrass() * (0.85 + 0.3 * this.grassDensity.sample(x / 60.0, z / 60.0));
        if ((u - sedge) / (1.0 - sedge) < density) {
            return new Plant(this.shortGrass(x, z), y, 0);
        }
        return null;
    }

    private double unit(long salt, int x, int z) {
        return Hashing.unit(Hashing.hash(this.seed ^ salt, x, z));
    }

    // Drifts.

    private interface Chance {
        double at(double x, double z);
    }

    private interface Species {
        LandPlantKind pick(Env env, long hash);
    }

    private Drift drift(TerrainSettings.Patches p, long salt, int i, int j, Chance chance, Species species) {
        long h = Hashing.hash(this.seed ^ salt, i, j);
        double cell = p.cellSize();
        double x = (i + 0.1 + 0.8 * Hashing.unit(Hashing.mix(h ^ 1L))) * cell;
        double z = (j + 0.1 + 0.8 * Hashing.unit(Hashing.mix(h ^ 2L))) * cell;
        if (Hashing.unit(h) >= chance.at(x, z)) {
            return null;
        }
        double r = TerrainMath.lerp(p.minRadius(), p.maxRadius(), Hashing.unit(Hashing.mix(h ^ 3L)));
        LandPlantKind kind = species.pick(this.env(x, z), Hashing.mix(h ^ 4L));
        double density = p.density();
        if (kind == LandPlantKind.BUTTERCUP || kind == LandPlantKind.DAISY_PATCH) {
            // Low carpets.
            density = Math.min(1.0, density + 0.1);
        }
        return new Drift(x, z, r, kind, density, Hashing.mix(h ^ 5L));
    }

    /** The drift a column is deepest in, with its normalized distance from the centre (under 1), or null. */
    private Drift nearest(CellCache<Drift> cache, double cell, int x, int z, double wobble, double[] nd) {
        return this.nearest(cache, cell, x, z, wobble, nd, 1.0);
    }

    private Drift nearest(CellCache<Drift> cache, double cell, int x, int z, double wobble, double[] nd, double reach) {
        int ci = (int) Math.floor(x / cell);
        int cj = (int) Math.floor(z / cell);
        Drift best = null;
        double bestD = reach;
        for (int j = cj - 1; j <= cj + 1; j++) {
            for (int i = ci - 1; i <= ci + 1; i++) {
                Drift d = cache.get(i, j);
                if (d == null) {
                    continue;
                }
                double n = Math.sqrt((x - d.x) * (x - d.x) + (z - d.z) * (z - d.z)) / d.r + wobble;
                if (n < bestD) {
                    bestD = n;
                    best = d;
                }
            }
        }
        nd[0] = Math.max(0.0, bestD);
        return best;
    }

    private Env env(double x, double z) {
        double shape = this.layers.swellShape(x, z);
        double e = 4.0;
        double gx = this.height(x + e, z) - this.height(x - e, z);
        double gz = this.height(x, z + e) - this.height(x, z - e);
        double slope = Math.sqrt(gx * gx + gz * gz) / (2.0 * e);
        return new Env(shape, slope, this.layers.wetness(x, z, shape), this.sampler.waterDistance(x, z));
    }

    private double height(double x, double z) {
        return this.layers.base(x, z) + this.layers.swells(x, z, this.layers.swellShape(x, z));
    }

    /** Tall prairie stands: more on swell tops and open slopes, fewer near water. */
    private double tallChance(double x, double z) {
        Env env = this.env(x, z);
        double c = this.m.tallGrass().chance()
            * (0.5 + 1.2 * TerrainMath.smoothstep(0.0, 0.6, env.shape()) + 0.8 * TerrainMath.smoothstep(0.03, 0.1, env.slope()));
        return env.water() < 20.0 ? c * 0.3 : Math.min(0.95, c);
    }

    private LandPlantKind tallKind(Env env, long h) {
        return (h & 1L) == 0L ? LandPlantKind.BLUESTEM : LandPlantKind.SWITCHGRASS;
    }

    /** A low-frequency noise makes some areas flower meadows and others almost flowerless. */
    private double flowerChance(double x, double z) {
        double l = this.m.flowerRegionWavelength();
        double t = TerrainMath.smoothstep(-0.2, 0.5, this.flowerRegion.sample(x / l, z / l));
        return TerrainMath.lerp(this.m.barrenFlowerChance(), this.m.flowers().chance(), t);
    }

    /** Picks a drift's species from the terrain at its centre. */
    private LandPlantKind flowerKind(Env env, long h) {
        boolean damp = env.damp();
        boolean dry = env.dry();
        boolean slope = env.slope() > 0.07;
        LandPlantKind[] kinds = {
            LandPlantKind.BLACK_EYED_SUSAN, LandPlantKind.PURPLE_CONEFLOWER, LandPlantKind.ASTER, LandPlantKind.DAISY_PATCH,
            LandPlantKind.TALL_GOLDENROD, LandPlantKind.MILKWEED, LandPlantKind.BUTTERCUP,
            LandPlantKind.QUEEN_ANNES_LACE, LandPlantKind.CHICORY, LandPlantKind.WHITE_YARROW,
            LandPlantKind.PURPLE_WILD_LUPINE
        };
        double[] weights = {
            1.0, 1.2, 0.8, damp ? 0.2 : 0.8,
            damp ? 2.5 : 0.25, damp ? 1.5 : 0.25, damp ? 2.0 : 0.1,
            dry ? 2.0 : 0.4, dry ? 1.5 : 0.3, dry ? 2.0 : 0.4,
            slope ? 3.0 : 0.5
        };
        double total = 0.0;
        for (double w : weights) {
            total += w;
        }
        double u = Hashing.unit(h) * total;
        int pick = 0;
        while (pick < weights.length - 1 && u >= weights[pick]) {
            u -= weights[pick];
            pick++;
        }
        LandPlantKind kind = kinds[pick];
        if (kind == LandPlantKind.PURPLE_WILD_LUPINE) {
            // The drift's dominant colour: purple most often.
            double c = Hashing.unit(Hashing.mix(h));
            kind = c < 0.45 ? LandPlantKind.PURPLE_WILD_LUPINE : c < 0.65 ? LandPlantKind.PINK_WILD_LUPINE
                : c < 0.82 ? LandPlantKind.WHITE_WILD_LUPINE : LandPlantKind.RED_WILD_LUPINE;
        }
        return kind;
    }

    /** The flower in one column of a drift: lupines, yarrows and coneflowers mix colours around a dominant one. */
    private LandPlantKind variant(Drift drift, int x, int z) {
        double u = this.unit(0xC0L, x, z);
        return switch (drift.kind().species()) {
            case PURPLE_WILD_LUPINE -> {
                if (u < 0.72) {
                    yield drift.kind();
                }
                LandPlantKind[] all = {LandPlantKind.PURPLE_WILD_LUPINE, LandPlantKind.PINK_WILD_LUPINE, LandPlantKind.WHITE_WILD_LUPINE, LandPlantKind.RED_WILD_LUPINE};
                yield all[(int) ((u - 0.72) / 0.28 * 4.0) & 3];
            }
            case WHITE_YARROW -> u < 0.8 ? LandPlantKind.WHITE_YARROW : u < 0.9 ? LandPlantKind.YELLOW_YARROW : LandPlantKind.RED_YARROW;
            case PURPLE_CONEFLOWER -> u < 0.85 ? LandPlantKind.PURPLE_CONEFLOWER : LandPlantKind.RED_CONEFLOWER;
            default -> drift.kind();
        };
    }

    // Shrubs.

    private LandPlantKind shrubAt(int x, int z, double water) {
        TerrainSettings.Shrubs s = this.m.shrubs();
        Group g = this.groupAt(this.thickets, s.thicketCell(), x, z);
        if (g == null) {
            g = this.groupAt(this.hawthorns, s.hawthornCell(), x, z);
        }
        if (g == null) {
            g = this.groupAt(this.hazels, s.hazelCell(), x, z);
        }
        if (g == null && water >= 3.0) {
            // Elderberries stand back from the waterline strip.
            g = this.groupAt(this.elders, s.elderCell(), x, z);
        }
        return g == null ? null : g.kind();
    }

    private Group groupAt(CellCache<Group> cache, double cell, int x, int z) {
        int ci = (int) Math.floor(x / cell);
        int cj = (int) Math.floor(z / cell);
        for (int j = cj - 1; j <= cj + 1; j++) {
            for (int i = ci - 1; i <= ci + 1; i++) {
                Group g = cache.get(i, j);
                if (g != null && g.has(x, z)) {
                    return g;
                }
            }
        }
        return null;
    }

    /** A group's members around a jittered centre in its cell, at most {@code spread} blocks from it. */
    private Group group(long h, double cell, int i, int j, int count, int spread, LandPlantKind kind) {
        int cx = (int) Math.floor((i + 0.2 + 0.6 * Hashing.unit(Hashing.mix(h ^ 1L))) * cell);
        int cz = (int) Math.floor((j + 0.2 + 0.6 * Hashing.unit(Hashing.mix(h ^ 2L))) * cell);
        int[] xs = new int[count];
        int[] zs = new int[count];
        xs[0] = cx;
        zs[0] = cz;
        long bits = Hashing.mix(h ^ 3L);
        for (int k = 1; k < count; k++) {
            bits = Hashing.mix(bits + k);
            xs[k] = cx + (int) Long.remainderUnsigned(bits, 2 * spread + 1) - spread;
            zs[k] = cz + (int) Long.remainderUnsigned(bits >>> 20, 2 * spread + 1) - spread;
        }
        return new Group(xs, zs, kind);
    }

    /** Lone hawthorns and groups of two to four, all flowering or all fruiting. */
    private Group hawthorn(int i, int j) {
        TerrainSettings.Shrubs s = this.m.shrubs();
        long h = Hashing.hash(this.seed ^ 0x4A77L, i, j);
        if (Hashing.unit(h) >= s.hawthornChance()) {
            return null;
        }
        double u = Hashing.unit(Hashing.mix(h ^ 9L));
        int count = u < 0.4 ? 1 : u < 0.65 ? 2 : u < 0.85 ? 3 : 4;
        LandPlantKind kind = (Hashing.mix(h ^ 10L) & 1L) == 0L ? LandPlantKind.FLOWERING_HAWTHORN : LandPlantKind.FRUITING_HAWTHORN;
        return this.group(h, s.hawthornCell(), i, j, count, 3, kind);
    }

    /** Hazel clusters of three to seven, on swell sides and in sheltered dips. */
    private Group hazel(int i, int j) {
        TerrainSettings.Shrubs s = this.m.shrubs();
        long h = Hashing.hash(this.seed ^ 0x4A2EL, i, j);
        double cell = s.hazelCell();
        Env env = this.env((i + 0.5) * cell, (j + 0.5) * cell);
        double chance = s.hazelChance() * (env.slope() > 0.06 || env.shape() < -0.25 ? 1.0 : 0.2);
        if (Hashing.unit(h) >= chance) {
            return null;
        }
        int count = 3 + (int) Long.remainderUnsigned(Hashing.mix(h ^ 9L), 5);
        return this.group(h, cell, i, j, count, 3, LandPlantKind.HAZEL_SHRUB);
    }

    /** Elderberries, singly or in pairs, within reach of water. */
    private Group elder(int i, int j) {
        TerrainSettings.Shrubs s = this.m.shrubs();
        long h = Hashing.hash(this.seed ^ 0xE1DEL, i, j);
        if (Hashing.unit(h) >= s.elderChance()) {
            return null;
        }
        Group g = this.group(h, s.elderCell(), i, j, Hashing.unit(Hashing.mix(h ^ 9L)) < 0.6 ? 1 : 2, 2, LandPlantKind.ELDERBERRY_SHRUB);
        double water = this.sampler.waterDistance(g.xs()[0], g.zs()[0]);
        return water >= 2.0 && water <= s.elderReach() ? g : null;
    }

    /** Short blackthorn thickets: three to six pieces joined side by side. */
    private Group thicket(int i, int j) {
        TerrainSettings.Shrubs s = this.m.shrubs();
        long h = Hashing.hash(this.seed ^ 0x7C1EL, i, j);
        if (Hashing.unit(h) >= s.thicketChance()) {
            return null;
        }
        int count = 3 + (int) Long.remainderUnsigned(Hashing.mix(h ^ 9L), 4);
        Group start = this.group(h, s.thicketCell(), i, j, 1, 0, LandPlantKind.BLACKTHORN);
        int[] xs = new int[count];
        int[] zs = new int[count];
        xs[0] = start.xs()[0];
        zs[0] = start.zs()[0];
        long bits = Hashing.mix(h ^ 11L);
        int[][] steps = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int k = 1; k < count; k++) {
            // Grow from a random piece in a random direction onto a free column.
            for (int tries = 0; tries < 16; tries++) {
                bits = Hashing.mix(bits + tries);
                int from = (int) Long.remainderUnsigned(bits, k);
                int[] d = steps[(int) ((bits >>> 32) & 3L)];
                int nx = xs[from] + d[0];
                int nz = zs[from] + d[1];
                boolean taken = false;
                for (int q = 0; q < k; q++) {
                    taken |= xs[q] == nx && zs[q] == nz;
                }
                if (!taken) {
                    xs[k] = nx;
                    zs[k] = nz;
                    break;
                }
                xs[k] = xs[0];
                zs[k] = zs[0];
            }
        }
        return new Group(xs, zs, LandPlantKind.BLACKTHORN);
    }

    /** Wild rose tangles, three to eight blocks across, on the edge of some tall-grass stands. */
    private boolean briarAt(int x, int z) {
        double cell = this.m.tallGrass().cellSize();
        int ci = (int) Math.floor(x / cell);
        int cj = (int) Math.floor(z / cell);
        for (int j = cj - 1; j <= cj + 1; j++) {
            for (int i = ci - 1; i <= ci + 1; i++) {
                Drift d = this.tall.get(i, j);
                if (d == null || Hashing.unit(d.hash()) >= this.m.shrubs().briarChance()) {
                    continue;
                }
                double angle = 2.0 * Math.PI * Hashing.unit(Hashing.mix(d.hash() ^ 1L));
                double r = 1.5 + 2.5 * Hashing.unit(Hashing.mix(d.hash() ^ 2L));
                double tx = d.x() + Math.cos(angle) * d.r();
                double tz = d.z() + Math.sin(angle) * d.r();
                double n = Math.sqrt((x - tx) * (x - tx) + (z - tz) * (z - tz)) / r;
                if (n < 1.0 && this.unit(0xB1A2L, x, z) < 0.75 * (1.0 - n * n)) {
                    return true;
                }
            }
        }
        return false;
    }

    // Hedgerows.

    /**
     * The hedgerow part in a column. {@code side[0]} is 0 on a hedgerow line
     * (the result is its shrub, null for a free column, or SEDGE_TUFT as a
     * marker for a gateway), 1 or 2 beside one, else 3 (result null).
     */
    private LandPlantKind hedgeAt(int x, int z, int[] side) {
        double cell = this.m.hedgerows().cellSize();
        int ci = (int) Math.floor(x / cell);
        int cj = (int) Math.floor(z / cell);
        side[0] = 3;
        for (int j = cj - 1; j <= cj + 1; j++) {
            for (int i = ci - 1; i <= ci + 1; i++) {
                for (Hedge h : this.hedges.get(i, j)) {
                    int major = h.axis() == 0 ? x : z;
                    int minor = h.axis() == 0 ? z : x;
                    int t = h.dir() * (major - (h.axis() == 0 ? h.x() : h.z()));
                    if (t < 0 || t > h.length()) {
                        continue;
                    }
                    int a = h.minor(t);
                    int lo = a;
                    int hi = a;
                    if (t > 0) {
                        int b = h.minor(t - 1);
                        lo = Math.min(a, b);
                        hi = Math.max(a, b);
                    }
                    int v = minor - (h.axis() == 0 ? h.z() : h.x());
                    int d = v < lo ? lo - v : v > hi ? v - hi : 0;
                    if (d == 0) {
                        side[0] = 0;
                        return h.parts()[t];
                    }
                    if (d < side[0]) {
                        side[0] = d;
                    }
                }
            }
        }
        return null;
    }

    /** Hedgerows starting in a cell: none, one, or two meeting at a right angle like a field corner. */
    private Hedge[] hedgesIn(int i, int j) {
        TerrainSettings.Hedgerows s = this.m.hedgerows();
        long h = Hashing.hash(this.seed ^ 0x4ED6EL, i, j);
        if (Hashing.unit(h) >= s.chance()) {
            return new Hedge[0];
        }
        int x = (int) Math.floor((i + 0.15 + 0.7 * Hashing.unit(Hashing.mix(h ^ 1L))) * s.cellSize());
        int z = (int) Math.floor((j + 0.15 + 0.7 * Hashing.unit(Hashing.mix(h ^ 2L))) * s.cellSize());
        long bits = Hashing.mix(h ^ 3L);
        List<Hedge> out = new ArrayList<>(2);
        boolean corner = (bits & 1L) == 0L;
        int axis = (int) ((bits >>> 1) & 1L);
        for (int k = 0; k < (corner ? 2 : 1); k++) {
            int dir = ((bits >>> (2 + k)) & 1L) == 0L ? 1 : -1;
            Hedge hedge = this.hedge(Hashing.mix(h ^ (100L + k)), x, z, k == 0 ? axis : 1 - axis, dir);
            if (hedge != null) {
                out.add(hedge);
            }
        }
        return out.toArray(new Hedge[0]);
    }

    private Hedge hedge(long h, int x, int z, int axis, int dir) {
        TerrainSettings.Hedgerows s = this.m.hedgerows();
        int length = (int) Math.round(TerrainMath.lerp(s.minLength(), s.maxLength(), Hashing.unit(h))) - 1;
        double slope = 0.24 * (Hashing.unit(Hashing.mix(h ^ 1L)) - 0.5);
        double amp = 1.5 + 2.5 * Hashing.unit(Hashing.mix(h ^ 2L));
        double wave = 50.0 + 70.0 * Hashing.unit(Hashing.mix(h ^ 3L));
        double phase = 2.0 * Math.PI * Hashing.unit(Hashing.mix(h ^ 4L));
        Hedge probe = new Hedge(x, z, axis, dir, length, slope, amp, wave, phase, null);
        // Stop short of water: the hedgerow ends before the first place along it that comes near water.
        int end = length;
        for (int t = 0; t <= length; t++) {
            int major = (axis == 0 ? x : z) + dir * t;
            int minor = (axis == 0 ? z : x) + probe.minor(t);
            double water = axis == 0 ? this.sampler.waterDistance(major, minor) : this.sampler.waterDistance(minor, major);
            if (water < s.waterClearance() + 3.0) {
                end = t - 1;
                break;
            }
        }
        if (end + 1 < s.minLength()) {
            return null;
        }
        LandPlantKind[] parts = new LandPlantKind[end + 1];
        long bits = Hashing.mix(h ^ 5L);
        int gate = 20 + (int) Long.remainderUnsigned(bits, 21);
        bits = Hashing.mix(bits);
        int free = 15 + (int) Long.remainderUnsigned(bits, 16);
        int run = 0;
        LandPlantKind species = LandPlantKind.BLACKTHORN;
        for (int t = 0; t <= end; t++) {
            if (t == gate && t + 4 < end) {
                // A gateway of two to four blocks.
                bits = Hashing.mix(bits);
                int gap = 2 + (int) Long.remainderUnsigned(bits, 3);
                for (int g = 0; g < gap && t <= end; g++, t++) {
                    parts[t] = LandPlantKind.SEDGE_TUFT;
                }
                t--;
                bits = Hashing.mix(bits);
                gate = t + 20 + (int) Long.remainderUnsigned(bits, 21);
                if (free <= t) {
                    free = t + 8;
                }
                run = 0;
                continue;
            }
            if (t == free) {
                // A free column for a young oak.
                parts[t] = null;
                bits = Hashing.mix(bits);
                free = t + 15 + (int) Long.remainderUnsigned(bits, 16);
                continue;
            }
            if (run == 0) {
                bits = Hashing.mix(bits);
                double u = Hashing.unit(bits);
                species = u < 0.6 ? LandPlantKind.BLACKTHORN
                    : u < 0.7 ? LandPlantKind.FLOWERING_HAWTHORN
                    : u < 0.8 ? LandPlantKind.FRUITING_HAWTHORN
                    : u < 0.9 ? LandPlantKind.HAZEL_SHRUB : LandPlantKind.WILD_ROSE_BRIAR;
                run = 3 + (int) Long.remainderUnsigned(bits >>> 20, 8);
            }
            parts[t] = species;
            run--;
        }
        // One block wide throughout (two only where the line steps sideways, to stay joined).
        return new Hedge(x, z, axis, dir, end, slope, amp, wave, phase, parts);
    }

    /** Cell size of the hedgerow grid. */
    double hedgerowCellSize() {
        return this.m.hedgerows().cellSize();
    }

    /** The free columns (left for young oaks) of the hedgerows that start in a hedgerow cell. */
    List<int[]> hedgerowFreeColumns(int i, int j) {
        List<int[]> out = new ArrayList<>();
        for (Hedge h : this.hedges.get(i, j)) {
            for (int t = 0; t <= h.length(); t++) {
                if (h.parts()[t] != null) {
                    continue;
                }
                int major = (h.axis() == 0 ? h.x() : h.z()) + h.dir() * t;
                int minor = (h.axis() == 0 ? h.z() : h.x()) + h.minor(t);
                out.add(h.axis() == 0 ? new int[] {major, minor} : new int[] {minor, major});
            }
        }
        return out;
    }

    /** Whether a shrub group (outside hedgerows) has a member between {@code min} and {@code max} blocks from a column. */
    boolean shrubNear(int x, int z, int min, int max) {
        for (int dz = -max; dz <= max; dz++) {
            for (int dx = -max; dx <= max; dx++) {
                int d2 = dx * dx + dz * dz;
                if (d2 <= max * max && d2 >= min * min && this.shrubAt(x + dx, z + dz, 100.0) != null) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Hedgerows that start in the cells overlapping a rectangle, for tests and the preview. */
    public List<Hedgerow> hedgerowsIn(int minX, int minZ, int maxX, int maxZ) {
        double cell = this.m.hedgerows().cellSize();
        List<Hedgerow> out = new ArrayList<>();
        for (int j = (int) Math.floor(minZ / cell); j <= (int) Math.floor(maxZ / cell); j++) {
            for (int i = (int) Math.floor(minX / cell); i <= (int) Math.floor(maxX / cell); i++) {
                for (Hedge h : this.hedges.get(i, j)) {
                    out.add(new Hedgerow(h.x(), h.z(), h.axis(), h.dir(), h.length()));
                }
            }
        }
        return out;
    }

    /** The columns a hedgerow's line covers at {@code t} along it (inclusive range across it), for tests. */
    public int[] hedgerowSpan(Hedgerow hedgerow, int t) {
        double cell = this.m.hedgerows().cellSize();
        int i = (int) Math.floor(hedgerow.x() / cell);
        int j = (int) Math.floor(hedgerow.z() / cell);
        for (Hedge h : this.hedges.get(i, j)) {
            if (h.axis() == hedgerow.axis() && h.dir() == hedgerow.dir() && h.x() == hedgerow.x() && h.z() == hedgerow.z()) {
                int a = h.minor(t);
                int lo = a;
                int hi = a;
                if (t > 0) {
                    lo = Math.min(a, h.minor(t - 1));
                    hi = Math.max(a, h.minor(t - 1));
                }
                return new int[] {lo, hi};
            }
        }
        return null;
    }
}

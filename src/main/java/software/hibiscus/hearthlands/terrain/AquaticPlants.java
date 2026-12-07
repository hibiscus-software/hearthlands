/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import software.hibiscus.hearthlands.terrain.noise.Hashing;
import software.hibiscus.hearthlands.terrain.noise.SimplexNoise;

/**
 * Where aquatic and waterside plants grow: a pure function of the seed and
 * position, built on the terrain sampler. Each species has its own broad
 * noise, so plants grow in single-species stands with open water and bare
 * bank between them. Nothing grows within two blocks of a step or on
 * flowing water.
 */
public final class AquaticPlants {
    /** Columns sampled around an area: step clearance and shore distance look this far. */
    static final int MARGIN = 4;
    /** Wavelength of the stand noises. */
    private static final double STAND = 22.0;
    /** Wavelength of the small-group noises. */
    private static final double GROUP = 9.0;
    /** Lily colour cells. */
    private static final int LILY_CELL = 20;

    /** A plant in one column: its kind, the Y of its lowest block and how many blocks tall it is. */
    public record Plant(PlantKind kind, int y, int size) {
    }

    private final TerrainSampler sampler;
    private final long seed;
    private final SimplexNoise cattails;
    private final SimplexNoise bulrush;
    private final SimplexNoise reed;
    private final SimplexNoise groups;
    private final SimplexNoise marigold;
    private final SimplexNoise cress;
    private final SimplexNoise lilies;
    private final SimplexNoise duckweed;
    private final SimplexNoise pondweed;
    private final SimplexNoise eelgrass;
    private final SimplexNoise weeds;
    private final SimplexNoise kelp;
    private final SimplexNoise choice;

    public AquaticPlants(TerrainSampler sampler) {
        this.sampler = sampler;
        this.seed = Hashing.derive(sampler.seed(), "plants");
        this.cattails = this.noise("cattails");
        this.bulrush = this.noise("bulrush");
        this.reed = this.noise("reed");
        this.groups = this.noise("groups");
        this.marigold = this.noise("marigold");
        this.cress = this.noise("cress");
        this.lilies = this.noise("lilies");
        this.duckweed = this.noise("duckweed");
        this.pondweed = this.noise("pondweed");
        this.eelgrass = this.noise("eelgrass");
        this.weeds = this.noise("weeds");
        this.kelp = this.noise("kelp");
        this.choice = this.noise("choice");
    }

    private SimplexNoise noise(String name) {
        return new SimplexNoise(Hashing.derive(this.seed, name));
    }

    public TerrainSampler sampler() {
        return this.sampler;
    }

    /** The plant in one column, or null. */
    public Plant plantAt(int x, int z) {
        return this.area(x, z, 1, 1)[0];
    }

    /** Plants for a rectangle of columns, row by row; null where nothing grows. */
    public Plant[] area(int x0, int z0, int width, int depth) {
        int w = width + 2 * MARGIN;
        int d = depth + 2 * MARGIN;
        ColumnSample[] c = this.sampler.sampleArea(x0 - MARGIN, z0 - MARGIN, w, d);
        return this.area(c, w, MARGIN, MARGIN, x0, z0, width, depth);
    }

    /**
     * Plants for a rectangle of columns from an already sampled grid of
     * width {@code gw}, in which {@code (x0, z0)} is at {@code (ox, oz)}. The
     * grid must reach {@link #MARGIN} columns past the rectangle on every side.
     */
    Plant[] area(ColumnSample[] c, int gw, int ox, int oz, int x0, int z0, int width, int depth) {
        if (ox < MARGIN || oz < MARGIN || ox + width + MARGIN > gw || (oz + depth + MARGIN) * gw > c.length) {
            throw new IllegalArgumentException("grid too small for the plant area");
        }
        Plant[] out = new Plant[width * depth];
        for (int dz = 0; dz < depth; dz++) {
            for (int dx = 0; dx < width; dx++) {
                out[dz * width + dx] = this.plant(c, gw, dx + ox, dz + oz, x0 + dx, z0 + dz);
            }
        }
        return out;
    }

    private Plant plant(ColumnSample[] c, int w, int gx, int gz, int x, int z) {
        ColumnSample col = c[gz * w + gx];
        // Clear of steps by two blocks in every direction.
        for (int dz = -2; dz <= 2; dz++) {
            for (int dx = -2; dx <= 2; dx++) {
                if (c[(gz + dz) * w + gx + dx].step() != StepRole.NONE) {
                    return null;
                }
            }
        }
        double h = Hashing.unit(Hashing.hash(this.seed, x, z));
        if (!col.hasWater()) {
            return this.landPlant(c, w, gx, gz, col, x, z, h);
        }
        if (!validGround(col.surface())) {
            return null;
        }
        int depth = col.waterLevel() - col.height();
        int shore = this.shoreDistance(c, w, gx, gz);
        WaterType type = col.waterType();
        boolean still = type == WaterType.POND || type == WaterType.OXBOW;
        boolean slow = still || (type == WaterType.RIVER && slowBed(col.surface()));
        int bed = col.height() + 1;
        int top = col.waterLevel() + 1;

        if (depth == 1 && shore == 1) {
            PlantKind margin = this.tallMargin(x, z, still, slow, h);
            if (margin != null) {
                return new Plant(margin, bed, this.marginSize(margin, x, z));
            }
            if (slow && this.groups.sample(x / GROUP, z / GROUP) > 0.55 && h < 0.8) {
                return new Plant(this.choice.sample(x / GROUP, z / GROUP) > 0.0 ? PlantKind.PICKERELWEED : PlantKind.ARROWHEAD, bed, 2);
            }
        }
        // Watercress reaches a little way out over the shallows of moving water.
        if (depth == 1 && shore <= 2 && !still && this.cress.sample(x / GROUP, z / GROUP) > 0.5 && h < 0.75) {
            return new Plant(PlantKind.WATERCRESS, bed, 2);
        }
        // Lilies: a few small, loose single-colour clusters, never a carpet over the whole pond.
        if (still && depth <= 3 && shore >= 2 && this.lilies.sample(x / GROUP, z / GROUP) > 0.55 && h < 0.5) {
            long cell = Hashing.hash(this.seed ^ 0x1111L, Math.floorDiv(x, LILY_CELL), Math.floorDiv(z, LILY_CELL));
            double u = Hashing.unit(cell);
            PlantKind lily = u < 0.6 ? PlantKind.WHITE_WATER_LILY : u < 0.9 ? PlantKind.PINK_WATER_LILY : PlantKind.PURPLE_WATER_LILY;
            return new Plant(lily, top, 1);
        }
        if (still && shore <= 2 && this.duckweed.sample(x / GROUP, z / GROUP) > 0.4 && h < 0.85) {
            return new Plant(PlantKind.DUCKWEED, top, 1);
        }
        if (((still && shore <= 4) || (slow && shore <= 3)) && this.pondweed.sample(x / GROUP, z / GROUP) > 0.55 && h < 0.6) {
            return new Plant(PlantKind.FLOATING_PONDWEED, top, 1);
        }
        if (type == WaterType.RIVER && depth >= 4 && shore >= 4 && this.kelp.sample(x / STAND, z / STAND) > 0.45 && h < 0.4) {
            int length = 2 + (int) Long.remainderUnsigned(Hashing.mix(Hashing.hash(this.seed ^ 0x4E1FL, x, z)), depth - 2);
            return new Plant(PlantKind.FRESHWATER_KELP, bed, length);
        }
        // Submerged beds: broad, dense meadows on the floor. Eelgrass in rivers; hornwort and waterweed in
        // still and slow water, each in its own stands.
        if (type == WaterType.RIVER && depth >= 2 && depth <= 4 && this.eelgrass.sample(x / STAND, z / STAND) > 0.05 && h < 0.85) {
            return new Plant(PlantKind.EELGRASS, bed, 1);
        }
        if (slow && depth >= 1 && depth <= 3 && this.weeds.sample(x / STAND, z / STAND) > 0.0 && h < 0.85) {
            return new Plant(this.choice.sample(x / STAND, z / STAND) > 0.0 ? PlantKind.HORNWORT : PlantKind.WATERWEED, bed, 1);
        }
        if (depth <= 2 && (col.surface() == SurfaceKind.GRAVEL || col.surface() == SurfaceKind.RIVER_PEBBLES) && h < 0.05) {
            return new Plant(PlantKind.ALGAE_COVERED_STONES, bed, 1);
        }
        return null;
    }

    /** Plants on the wet strip: land flush with the still, source water beside it. */
    private Plant landPlant(ColumnSample[] c, int w, int gx, int gz, ColumnSample col, int x, int z, double h) {
        SurfaceKind ground = col.surface();
        if (!validGround(ground) || ground == SurfaceKind.SAND_BAR || ground == SurfaceKind.GRAVEL_BAR) {
            return null;
        }
        ColumnSample water = null;
        for (int[] side : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            ColumnSample n = c[(gz + side[1]) * w + gx + side[0]];
            if (n.hasWater() && n.waterLevel() == col.height()) {
                water = n;
                break;
            }
        }
        if (water == null) {
            return null;
        }
        boolean still = water.waterType() == WaterType.POND || water.waterType() == WaterType.OXBOW;
        boolean slow = still || (water.waterType() == WaterType.RIVER && slowBed(water.surface()));
        PlantKind margin = this.tallMargin(x, z, still, slow, h);
        if (margin != null) {
            return new Plant(margin, col.height() + 1, this.marginSize(margin, x, z));
        }
        if ((ground == SurfaceKind.MUD || ground == SurfaceKind.GRASSY_MUD || ground == SurfaceKind.WET_TURF) && this.marigold.sample(x / GROUP, z / GROUP) > (still ? 0.4 : 0.55) && h < 0.6) {
            return new Plant(PlantKind.MARSH_MARIGOLD, col.height() + 1, 2);
        }
        return null;
    }

    /** Blocks tall: common reed is two (three in ten), three (just under half) or four blocks; the rest two. */
    private int marginSize(PlantKind kind, int x, int z) {
        if (kind != PlantKind.COMMON_REED) {
            return 2;
        }
        double u = Hashing.unit(Hashing.hash(this.seed ^ 0x2EEDL, x, z));
        return u < 0.3 ? 2 : u < 0.75 ? 3 : 4;
    }

    /** Cattails, bulrush or common reed, in dense single-species stands beside still and slow water. */
    private PlantKind tallMargin(int x, int z, boolean still, boolean slow, double h) {
        if (!slow) {
            return null;
        }
        double a = this.cattails.sample(x / STAND, z / STAND);
        double b = this.bulrush.sample(x / STAND, z / STAND);
        double r = this.reed.sample(x / STAND, z / STAND);
        double best = Math.max(a, Math.max(b, r));
        if (best < (still ? 0.66 : 0.74) || h > 0.88) {
            return null;
        }
        return best == a ? PlantKind.CATTAILS : best == b ? PlantKind.BULRUSH : PlantKind.COMMON_REED;
    }

    /** Distance in blocks (Manhattan) from a water column to the nearest land, up to {@code MARGIN + 1}. */
    private int shoreDistance(ColumnSample[] c, int w, int gx, int gz) {
        int best = MARGIN + 1;
        for (int dz = -MARGIN; dz <= MARGIN; dz++) {
            for (int dx = -MARGIN; dx <= MARGIN; dx++) {
                int dist = Math.abs(dx) + Math.abs(dz);
                if (dist < best && !c[(gz + dz) * w + gx + dx].hasWater()) {
                    best = dist;
                }
            }
        }
        return best;
    }

    /** Ground the plants accept (granite and cut banks are bare rock and dry earth). */
    static boolean validGround(SurfaceKind kind) {
        return kind != SurfaceKind.GRANITE && kind != SurfaceKind.CUT_BANK;
    }

    private static boolean slowBed(SurfaceKind kind) {
        return kind == SurfaceKind.SAND || kind == SurfaceKind.SILT || kind == SurfaceKind.CLAY
            || kind == SurfaceKind.WET_SAND || kind == SurfaceKind.PEBBLY_SAND || kind == SurfaceKind.MUD || kind == SurfaceKind.GRASSY_MUD;
    }
}

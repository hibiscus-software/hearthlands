/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntBinaryOperator;

import software.hibiscus.hearthlands.terrain.noise.CellCache;
import software.hibiscus.hearthlands.terrain.noise.Hashing;
import software.hibiscus.hearthlands.terrain.noise.SimplexNoise;

/**
 * Glacial erratics: lone boulders left on the grassland, sometimes a small
 * group, one per jittered grid cell at most. Each is a noise-distorted
 * ellipsoid, wider than tall, sunk into the ground by about a third of its
 * height, of stone, cobblestone and andesite in small clusters with mossy
 * cobblestone mostly on top and on the north side.
 *
 * <p>Where and how big an erratic is depends only on the seed and the
 * height layers; its blocks also on the ground heights passed to
 * {@link #blocks}, so every chunk can build its own part of a boulder that
 * crosses chunk borders. Never calls {@link TerrainSampler#sampleArea}.
 */
public final class Erratics {
    public enum Size {
        /** A stone of one to three blocks, just showing above the grass. */
        TINY,
        SMALL, MEDIUM, LARGE
    }

    public enum Material {
        STONE, COBBLESTONE, ANDESITE, MOSSY_COBBLESTONE
    }

    /**
     * One boulder.
     *
     * @param x       centre x
     * @param z       centre z
     * @param radius  bound of its footprint around the centre
     * @param size    size class
     * @param hash    per-boulder hash
     * @param rx      horizontal semi-axis along {@code angle}, before distortion
     * @param rz      horizontal semi-axis across {@code angle}
     * @param angle   orientation of the long axis
     * @param height  height above the ground, in blocks
     * @param patch   whether a rock patch surrounds it
     */
    public record Erratic(double x, double z, double radius, Size size, long hash, double rx, double rz, double angle, double height,
                          boolean patch) {
    }

    /** Receives an erratic's blocks. */
    public interface Sink {
        void accept(int x, int y, int z, Material material);
    }

    /** Largest footprint bound of any erratic, plus the furthest a group member sits from its cell's centre. */
    private static final double MAX_REACH = 9.0 + 11.0;
    /** How much the outline is pushed in and out by noise, as a share of the radius. */
    private static final double DISTORT = 0.22;
    /** Steepest base-layer slope an erratic sits on. */
    private static final double MAX_SLOPE = 0.3;

    private final TerrainSampler sampler;
    private final Trails trails;
    private final TerrainSettings.Erratics s;
    private final long seed;
    private final SimplexNoise outline;
    private final SimplexNoise bulge;
    private final SimplexNoise stone;
    private final SimplexNoise moss;
    private final CellCache<Erratic[]> cells;
    private final CellCache<Erratic[]> scattered;

    Erratics(TerrainSampler sampler, Trails trails) {
        this.sampler = sampler;
        this.trails = trails;
        this.s = sampler.settings().features().erratics();
        this.seed = Hashing.derive(sampler.seed(), "erratics");
        this.outline = new SimplexNoise(Hashing.derive(this.seed, "outline"));
        this.bulge = new SimplexNoise(Hashing.derive(this.seed, "bulge"));
        this.stone = new SimplexNoise(Hashing.derive(this.seed, "stone"));
        this.moss = new SimplexNoise(Hashing.derive(this.seed, "moss"));
        this.cells = new CellCache<>(1024, this::cell);
        this.scattered = new CellCache<>(4096, this::scatter);
    }

    /** Erratics whose footprint overlaps a rectangle. */
    public List<Erratic> in(int minX, int minZ, int maxX, int maxZ) {
        List<Erratic> out = new ArrayList<>();
        this.collect(this.cells, this.s.cellSize(), minX, minZ, maxX, maxZ, out);
        this.collect(this.scattered, this.s.scatterCellSize(), minX, minZ, maxX, maxZ, out);
        return out;
    }

    private void collect(CellCache<Erratic[]> layer, double cell, int minX, int minZ, int maxX, int maxZ, List<Erratic> out) {
        for (int j = (int) Math.floor((minZ - MAX_REACH) / cell); j <= (int) Math.floor((maxZ + MAX_REACH) / cell); j++) {
            for (int i = (int) Math.floor((minX - MAX_REACH) / cell); i <= (int) Math.floor((maxX + MAX_REACH) / cell); i++) {
                for (Erratic e : layer.get(i, j)) {
                    if (e.x() + e.radius() >= minX && e.x() - e.radius() <= maxX + 1 && e.z() + e.radius() >= minZ && e.z() - e.radius() <= maxZ + 1) {
                        out.add(e);
                    }
                }
            }
        }
    }

    /** Whether an erratic's footprint is within {@code margin} blocks of a column. */
    public boolean near(int x, int z, double margin) {
        return this.near(this.cells, this.s.cellSize(), x, z, margin) || this.near(this.scattered, this.s.scatterCellSize(), x, z, margin);
    }

    private boolean near(CellCache<Erratic[]> layer, double cell, int x, int z, double margin) {
        double reach = MAX_REACH + margin;
        for (int j = (int) Math.floor((z - reach) / cell); j <= (int) Math.floor((z + reach) / cell); j++) {
            for (int i = (int) Math.floor((x - reach) / cell); i <= (int) Math.floor((x + reach) / cell); i++) {
                for (Erratic e : layer.get(i, j)) {
                    double dx = x + 0.5 - e.x();
                    double dz = z + 0.5 - e.z();
                    if (Math.sqrt(dx * dx + dz * dz) - e.radius() < margin) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // Placement.

    private Erratic[] cell(int i, int j) {
        long h = Hashing.hash(this.seed, i, j);
        if (Hashing.unit(h) >= this.s.chance()) {
            return new Erratic[0];
        }
        double cell = this.s.cellSize();
        double cx = (i + 0.15 + 0.7 * Hashing.unit(Hashing.mix(h ^ 1L))) * cell;
        double cz = (j + 0.15 + 0.7 * Hashing.unit(Hashing.mix(h ^ 2L))) * cell;
        boolean group = Hashing.unit(Hashing.mix(h ^ 3L)) < this.s.groupChance();
        int count = group ? 2 + (int) Long.remainderUnsigned(Hashing.mix(h ^ 4L), 3) : 1;
        HeightLayers layers = this.sampler.layers();
        double shape = layers.swellShape(cx, cz);
        // A crest makes the first boulder more likely to be large.
        double crest = TerrainMath.smoothstep(0.35, 0.75, shape);
        List<Erratic> out = new ArrayList<>(count);
        long bits = Hashing.mix(h ^ 5L);
        for (int k = 0; k < count; k++) {
            bits = Hashing.mix(bits + k);
            double x = cx;
            double z = cz;
            if (k > 0) {
                double a = 2.0 * Math.PI * Hashing.unit(bits);
                double d = 4.0 + 6.0 * Hashing.unit(Hashing.mix(bits ^ 1L));
                x += Math.cos(a) * d;
                z += Math.sin(a) * d;
            }
            Size size = this.size(Hashing.mix(bits ^ 2L), k == 0 ? crest : 0.0, group);
            Erratic e = this.erratic(x, z, size, Hashing.mix(bits ^ 3L));
            if (e != null && this.fits(e, out)) {
                out.add(e);
            }
        }
        return out.toArray(new Erratic[0]);
    }

    /** A scattered stone: tiny or small, alone, never with a patch; centred on a column so a tiny one is never empty. */
    private Erratic[] scatter(int i, int j) {
        long h = Hashing.hash(this.seed ^ 0x5CA7L, i, j);
        if (Hashing.unit(h) >= this.s.scatterChance()) {
            return new Erratic[0];
        }
        double cell = this.s.scatterCellSize();
        double x = Math.floor((i + 0.1 + 0.8 * Hashing.unit(Hashing.mix(h ^ 1L))) * cell) + 0.5;
        double z = Math.floor((j + 0.1 + 0.8 * Hashing.unit(Hashing.mix(h ^ 2L))) * cell) + 0.5;
        Size size = Hashing.unit(Hashing.mix(h ^ 3L)) < this.s.scatterTinyShare() ? Size.TINY : Size.SMALL;
        Erratic e = this.erratic(x, z, size, Hashing.mix(h ^ 4L));
        if (!this.fits(e, List.of()) || this.near(this.cells, this.s.cellSize(), (int) Math.floor(x), (int) Math.floor(z), e.radius() + 3.0)) {
            return new Erratic[0];
        }
        return new Erratic[] {new Erratic(e.x(), e.z(), e.radius(), e.size(), e.hash(), e.rx(), e.rz(), e.angle(), e.height(), false)};
    }

    /** Size class: small, medium and large by the shares, large more likely on a crest, never large in a group but the first. */
    private Size size(long h, double crest, boolean group) {
        double u = Hashing.unit(h);
        double large = 1.0 - this.s.smallShare() - this.s.mediumShare();
        large *= 1.0 + 2.5 * crest;
        if (group && crest == 0.0) {
            large *= 0.3;
        }
        if (u < large) {
            return Size.LARGE;
        }
        u = (u - large) / (1.0 - large);
        return u < this.s.smallShare() / (this.s.smallShare() + this.s.mediumShare()) ? Size.SMALL : Size.MEDIUM;
    }

    private Erratic erratic(double x, double z, Size size, long h) {
        double u1 = Hashing.unit(h);
        double u2 = Hashing.unit(Hashing.mix(h ^ 1L));
        // Width and height above the ground.
        double width = switch (size) {
            case TINY -> 1.2 + 0.8 * u1;
            case SMALL -> 1.8 + 1.6 * u1;
            case MEDIUM -> 3.6 + 2.6 * u1;
            case LARGE -> 6.5 + 4.0 * u1;
        };
        double height = switch (size) {
            case TINY -> 1.0 + 0.4 * u2;
            case SMALL -> 1.0 + 1.2 * u2;
            case MEDIUM -> 2.0 + 2.0 * u2;
            case LARGE -> 3.5 + 3.0 * u2;
        };
        height = Math.max(1.0, Math.min(height, width * 0.75));
        // A third of the boulder is under ground; at the ground plane the ellipsoid is 0.943 of its full width.
        double half = width / 2.0 / 0.943;
        double stretch = 1.0 + 0.3 * Hashing.unit(Hashing.mix(h ^ 2L));
        double rx = half;
        double rz = half / stretch;
        double angle = Math.PI * Hashing.unit(Hashing.mix(h ^ 3L));
        double radius = Math.max(rx, rz) * (1.0 + DISTORT) + 1.0;
        boolean patch = Hashing.unit(Hashing.mix(h ^ 4L)) < this.s.patchChance();
        return new Erratic(x, z, radius, size, h, rx, rz, angle, height, patch);
    }

    /** Away from water, trails, steep ground and the boulders already in the group. */
    private boolean fits(Erratic e, List<Erratic> group) {
        for (Erratic o : group) {
            double dx = e.x() - o.x();
            double dz = e.z() - o.z();
            if (Math.sqrt(dx * dx + dz * dz) < e.radius() + o.radius() + 1.0) {
                return false;
            }
        }
        if (this.slope(e.x(), e.z(), e.radius() + 2.0) > MAX_SLOPE) {
            return false;
        }
        if (!clearOfWater(this.sampler, e.x(), e.z(), e.radius(), this.s.waterClearance())) {
            return false;
        }
        return !this.trails.near((int) Math.floor(e.x()), (int) Math.floor(e.z()), e.radius() + 2.0);
    }

    /**
     * Whether a disc keeps a clearance from water. The water distance is an
     * estimate that is only reliable close to the water (beside a narrow
     * creek it can read tens of blocks), so it is probed on a grid over the
     * whole disc and its clearance, every one and a half blocks.
     */
    static boolean clearOfWater(TerrainSampler sampler, double x, double z, double r, double clearance) {
        if (sampler.waterDistance(x, z) < r + clearance + 1.0) {
            return false;
        }
        double reach = r + clearance;
        for (double dz = -reach; dz <= reach; dz += 1.5) {
            for (double dx = -reach; dx <= reach; dx += 1.5) {
                if (dx * dx + dz * dz <= reach * reach && sampler.waterDistance(x + dx, z + dz) < 1.5) {
                    return false;
                }
            }
        }
        return true;
    }

    private double slope(double x, double z, double e) {
        double gx = this.height(x + e, z) - this.height(x - e, z);
        double gz = this.height(x, z + e) - this.height(x, z - e);
        return Math.sqrt(gx * gx + gz * gz) / (2.0 * e);
    }

    private double height(double x, double z) {
        HeightLayers layers = this.sampler.layers();
        return layers.base(x, z) + layers.swells(x, z, layers.swellShape(x, z));
    }

    // Blocks.

    /**
     * An erratic's blocks. {@code ground} gives the height (top solid
     * block) of the terrain at a column; blocks go into the ground too, and
     * down to the ground wherever the boulder's underside would float.
     */
    public void blocks(Erratic e, IntBinaryOperator ground, Sink sink) {
        int g0 = ground.applyAsInt((int) Math.floor(e.x()), (int) Math.floor(e.z()));
        int x0 = (int) Math.floor(e.x() - e.radius());
        int x1 = (int) Math.floor(e.x() + e.radius());
        int z0 = (int) Math.floor(e.z() - e.radius());
        int z1 = (int) Math.floor(e.z() + e.radius());
        int w = x1 - x0 + 1;
        int d = z1 - z0 + 1;
        // Column spans first, so the moss can tell which sides are exposed.
        int[] low = new int[w * d];
        int[] top = new int[w * d];
        for (int z = z0; z <= z1; z++) {
            for (int x = x0; x <= x1; x++) {
                int i = (z - z0) * w + x - x0;
                top[i] = Integer.MIN_VALUE;
                double half = this.halfHeight(e, x, z);
                if (half <= 0.0) {
                    continue;
                }
                double c = 0.75 * e.height();
                double cy = g0 + 1 + e.height() - c;
                int t = (int) Math.floor(cy + half - 0.5);
                int g = ground.applyAsInt(x, z);
                if (t <= g) {
                    continue;
                }
                int b = (int) Math.ceil(cy - half - 0.5);
                low[i] = Math.max(Math.min(b, g + 1), g - 3);
                top[i] = t;
            }
        }
        for (int z = z0; z <= z1; z++) {
            for (int x = x0; x <= x1; x++) {
                int i = (z - z0) * w + x - x0;
                if (top[i] == Integer.MIN_VALUE) {
                    continue;
                }
                int north = z > z0 ? top[i - w] : Integer.MIN_VALUE;
                for (int y = low[i]; y <= top[i]; y++) {
                    sink.accept(x, y, z, this.material(x, y, z, y == top[i], y > north));
                }
            }
        }
    }

    /** Half the ellipsoid's thickness at a column (distorted by noise), or 0 outside it. */
    private double halfHeight(Erratic e, int x, int z) {
        double dx = x + 0.5 - e.x();
        double dz = z + 0.5 - e.z();
        double cos = Math.cos(e.angle());
        double sin = Math.sin(e.angle());
        double u = (dx * cos + dz * sin) / e.rx();
        double v = (-dx * sin + dz * cos) / e.rz();
        double r2 = u * u + v * v;
        double off = e.hash() & 0xFFFFL;
        double n = this.outline.sample((x + off) / 3.5, (z - off) / 3.5);
        r2 *= 1.0 / ((1.0 + DISTORT * n) * (1.0 + DISTORT * n));
        if (r2 >= 1.0) {
            return 0.0;
        }
        double b = 1.0 + 0.15 * this.bulge.sample((x - off) / 2.5, (z + off) / 2.5);
        return 0.75 * e.height() * Math.sqrt(1.0 - r2) * b;
    }

    /**
     * Stone, cobblestone and andesite in clusters of a few blocks; mossy
     * cobblestone mostly on top and on the north side, in patches.
     */
    private Material material(int x, int y, int z, boolean onTop, boolean northFace) {
        double m = this.moss.sample(x / 2.2 + y * 0.31, z / 2.2 - y * 0.47);
        if (onTop && m > -0.35 || northFace && m > -0.05 || m > 0.75) {
            return Material.MOSSY_COBBLESTONE;
        }
        double v = this.stone.sample(x / 2.4 + y * 0.43, z / 2.4 - y * 0.29);
        return v < -0.2 ? Material.ANDESITE : v < 0.25 ? Material.STONE : Material.COBBLESTONE;
    }
}

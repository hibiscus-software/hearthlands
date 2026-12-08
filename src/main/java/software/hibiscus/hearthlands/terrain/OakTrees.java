/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import software.hibiscus.hearthlands.terrain.noise.CellCache;
import software.hibiscus.hearthlands.terrain.noise.Hashing;
import software.hibiscus.hearthlands.terrain.trees.TreeKind;
import software.hibiscus.hearthlands.terrain.trees.TreeTemplate;

/**
 * Where trees grow on open land: a pure function of the seed and position.
 * Each kind of tree has its own jittered grid; a cell holds a tree, a pair
 * or a copse at most. A tree is a template, the world position of its ground
 * anchor (the first block above the ground at the trunk), a rotation and
 * whether it is mirrored.
 *
 * <p>Layers come in priority order: field oaks, copses, bur oaks, snags,
 * young oaks beside shrubs, young oaks in hedgerows. A tree is dropped if
 * its crown would overlap a tree of an earlier layer (copse trees may touch
 * each other). Every tree keeps clear of water, steep ground, trails and
 * erratics, and its limbs never run into the ground. More species add a
 * layer here.
 */
public final class OakTrees {
    /** What a tree is there for. */
    public enum Role {
        FIELD, COPSE, COPSE_CENTRE, COPSE_EDGE, BUR, SNAG, YOUNG_BESIDE_SHRUB, YOUNG_IN_HEDGEROW
    }

    /**
     * One tree.
     *
     * @param template the template
     * @param x        world x of the ground anchor
     * @param y        world y of the ground anchor (one above the ground's top block)
     * @param z        world z of the ground anchor
     * @param rotation clockwise quarter turns (0 to 3), applied after the mirror
     * @param mirror   mirrored front to back (z flipped) before turning
     * @param role     why it is there
     */
    public record Tree(TreeTemplate template, int x, int y, int z, int rotation, boolean mirror, Role role) {
        /** World x of a template column. */
        public int worldX(int dx, int dz) {
            return this.x + transformX(dx, dz, this.rotation, this.mirror);
        }

        /** World z of a template column. */
        public int worldZ(int dx, int dz) {
            return this.z + transformZ(dx, dz, this.rotation, this.mirror);
        }

        public double reach() {
            return this.template.reach();
        }

        public TreeKind kind() {
            return this.template.kind();
        }
    }

    /**
     * x after mirroring (z flipped, vanilla's {@code LEFT_RIGHT}) and turning
     * clockwise, the way a structure template is placed with a zero pivot.
     */
    public static int transformX(int dx, int dz, int rotation, boolean mirror) {
        int z = mirror ? -dz : dz;
        return switch (rotation & 3) {
            case 1 -> -z;
            case 2 -> -dx;
            case 3 -> z;
            default -> dx;
        };
    }

    public static int transformZ(int dx, int dz, int rotation, boolean mirror) {
        int z = mirror ? -dz : dz;
        return switch (rotation & 3) {
            case 1 -> dx;
            case 2 -> -z;
            case 3 -> -dx;
            default -> z;
        };
    }

    /** Furthest any tree reaches from its anchor, plus a copse's spread from its centre. */
    private static final double MAX_REACH = 22.0;
    private static final double COPSE_SPREAD = 48.0;
    private static final Tree[] NONE = new Tree[0];

    /** No trunk stands within this many blocks of a cave entrance's funnel or cut. */
    private static final double ENTRANCE_CLEARANCE = 4.0;
    /** No copse is centred this close to one. */
    private static final double COPSE_ENTRANCE_CLEARANCE = 16.0;

    private final TerrainSampler sampler;
    private final HeightLayers layers;
    private final LandPlants plants;
    private final GroundFeatures features;
    private final TerrainSettings.Trees s;
    private final long seed;
    private final CellCache<Tree[]> fieldOaks;
    private final CellCache<Tree[]> copses;
    private final CellCache<Tree[]> burOaks;
    private final CellCache<Tree[]> snags;
    private final CellCache<Tree[]> loneYoung;
    private final CellCache<Tree[]> hedgeYoung;

    OakTrees(LandPlants plants) {
        this.plants = plants;
        this.sampler = plants.sampler();
        this.layers = this.sampler.layers();
        this.features = this.sampler.features();
        this.s = this.sampler.settings().features().trees();
        this.seed = Hashing.derive(this.sampler.seed(), "oak_trees");
        this.fieldOaks = new CellCache<>(256, this::fieldOak);
        this.copses = new CellCache<>(256, this::copse);
        this.burOaks = new CellCache<>(256, this::burOak);
        this.snags = new CellCache<>(256, this::snag);
        this.loneYoung = new CellCache<>(1024, this::loneYoung);
        this.hedgeYoung = new CellCache<>(256, this::hedgeYoung);
    }

    // Queries.

    /** Trees whose crown or roots may reach into a rectangle (inclusive bounds). */
    public List<Tree> treesNear(int minX, int minZ, int maxX, int maxZ) {
        List<Tree> out = new ArrayList<>();
        for (int layer = 0; layer < 6; layer++) {
            this.collect(layer, minX, minZ, maxX, maxZ, out);
        }
        return out;
    }

    /** The tree whose ground anchor is at a column, or null. */
    public Tree treeAt(int x, int z) {
        for (Tree t : this.treesNear(x, z, x, z)) {
            if (t.x() == x && t.z() == z) {
                return t;
            }
        }
        return null;
    }

    private void collect(int layer, int minX, int minZ, int maxX, int maxZ, List<Tree> out) {
        CellCache<Tree[]> cache = this.cache(layer);
        double cell = this.cellSize(layer);
        double spread = layer == 1 ? COPSE_SPREAD + MAX_REACH : MAX_REACH + (layer == 2 ? 30.0 : 0.0);
        for (int j = (int) Math.floor((minZ - spread) / cell); j <= (int) Math.floor((maxZ + spread) / cell); j++) {
            for (int i = (int) Math.floor((minX - spread) / cell); i <= (int) Math.floor((maxX + spread) / cell); i++) {
                for (Tree t : cache.get(i, j)) {
                    double r = t.reach() + 1.0;
                    if (t.x() + r >= minX && t.x() - r <= maxX && t.z() + r >= minZ && t.z() - r <= maxZ) {
                        out.add(t);
                    }
                }
            }
        }
    }

    private CellCache<Tree[]> cache(int layer) {
        return switch (layer) {
            case 0 -> this.fieldOaks;
            case 1 -> this.copses;
            case 2 -> this.burOaks;
            case 3 -> this.snags;
            case 4 -> this.loneYoung;
            default -> this.hedgeYoung;
        };
    }

    private double cellSize(int layer) {
        return switch (layer) {
            case 0 -> this.s.fieldOaks().cellSize();
            case 1 -> this.s.copses().cellSize();
            case 2 -> this.s.burOaks().cellSize();
            case 3 -> this.s.snags().cellSize();
            case 4 -> this.s.loneYoungOaks().cellSize();
            default -> this.plants.hedgerowCellSize();
        };
    }

    /** Whether a crown at a point would overlap a tree of an earlier layer. */
    private boolean crowded(int layer, double x, double z, double reach) {
        List<Tree> near = new ArrayList<>();
        int r = (int) Math.ceil(reach + MAX_REACH);
        for (int l = 0; l < layer; l++) {
            this.collect(l, (int) x - r, (int) z - r, (int) x + r, (int) z + r, near);
        }
        for (Tree t : near) {
            double dx = t.x() - x;
            double dz = t.z() - z;
            if (dx * dx + dz * dz < (t.reach() + reach) * (t.reach() + reach)) {
                return true;
            }
        }
        return false;
    }

    // Ground: the sampled terrain around a candidate, filled a 16 x 16 tile at a time.

    private final class Ground {
        private final Map<Long, ColumnSample[]> tiles = new HashMap<>();

        ColumnSample at(int x, int z) {
            int tx = x >> 4;
            int tz = z >> 4;
            ColumnSample[] tile = this.tiles.computeIfAbsent(((long) tx << 32) ^ (tz & 0xFFFFFFFFL),
                k -> OakTrees.this.sampler.sampleArea(tx << 4, tz << 4, 16, 16));
            return tile[(z & 15) * 16 + (x & 15)];
        }
    }

    /**
     * Places a template at a column if it fits there in some rotation:
     * tries the turns and mirrors in an order the hash picks. Null if none fits.
     */
    private Tree fit(Ground ground, TreeTemplate t, int x, int z, long h, Role role) {
        double clearance = t.size().large() ? this.s.largeWaterClearance() : this.s.waterClearance();
        if (this.sampler.waterDistance(x, z) < clearance || this.sampler.caves().entrances().near(x, z, ENTRANCE_CLEARANCE)) {
            return null;
        }
        // The water fields are rough (they miss soaks and step pools): look at the columns.
        int r = (int) Math.ceil(clearance) - 1;
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                if (dx * dx + dz * dz < clearance * clearance && ground.at(x + dx, z + dz).hasWater()) {
                    return null;
                }
            }
        }
        int start = (int) Long.remainderUnsigned(h, 8);
        for (int k = 0; k < 8; k += 3) {
            int v = (start + k) & 7;
            Tree tree = this.fit(ground, t, x, z, v & 3, (v & 4) != 0, role);
            if (tree != null) {
                return tree;
            }
        }
        return null;
    }

    private Tree fit(Ground ground, TreeTemplate t, int x, int z, int rotation, boolean mirror, Role role) {
        // Trunk footprint: the ground under it sets the height and may not be steep.
        int lo = Integer.MAX_VALUE;
        int hi = Integer.MIN_VALUE;
        int span = 1;
        int[][] trunk = t.trunk();
        for (int[] c : trunk) {
            int wx = x + transformX(c[0], c[1], rotation, mirror);
            int wz = z + transformZ(c[0], c[1], rotation, mirror);
            ColumnSample col = ground.at(wx, wz);
            if (!LandPlants.openLand(col)) {
                return null;
            }
            lo = Math.min(lo, col.height());
            hi = Math.max(hi, col.height());
            span = Math.max(span, Math.max(Math.abs(c[0]), Math.abs(c[1])) * 2);
        }
        if (trunk.length == 0) {
            lo = hi = ground.at(x, z).height();
        }
        if (hi - lo > Math.max(1.0, this.s.maxTrunkSlope() * span)) {
            return null;
        }
        int y = lo + 1;
        Trails trails = this.features.trails();
        Erratics erratics = this.features.erratics();
        for (int dz = t.minDz(); dz <= t.maxDz(); dz++) {
            for (int dx = t.minDx(); dx <= t.maxDx(); dx++) {
                boolean crown = t.crownAt(dx, dz);
                boolean clear = t.clearsAt(dx, dz);
                if (!crown && !clear) {
                    continue;
                }
                int wx = x + transformX(dx, dz, rotation, mirror);
                int wz = z + transformZ(dx, dz, rotation, mirror);
                ColumnSample col = ground.at(wx, wz);
                if (col.hasWater()) {
                    return null;
                }
                int low = t.lowAt(dx, dz);
                // No limb or leaf runs into the ground; roots at the surface never hang in the air.
                if (low != Integer.MAX_VALUE && col.height() >= y + low) {
                    return null;
                }
                if (clear) {
                    if (col.height() < y - 1 && t.size() != TreeTemplate.Size.FALLEN) {
                        return null;
                    }
                    if (col.surface().isTrail() || erratics.near(wx, wz, 1.0) || trails.near(wx, wz, 0.5)) {
                        return null;
                    }
                }
            }
        }
        return new Tree(t, x, y, z, rotation, mirror, role);
    }

    private TreeTemplate pick(TreeKind kind, TreeTemplate.Size size, long h) {
        List<TreeTemplate> list = TreeTemplate.of(kind, size);
        return list.get((int) Long.remainderUnsigned(h, list.size()));
    }

    private double unit(long h) {
        return Hashing.unit(h);
    }

    /** A jittered point in a cell, kept {@code margin} (a share of the cell) from its edges. */
    private int[] point(long h, double cell, int i, int j, double margin) {
        double m = Math.min(0.45, margin);
        int x = (int) Math.floor((i + m + (1.0 - 2.0 * m) * this.unit(Hashing.mix(h ^ 1L))) * cell);
        int z = (int) Math.floor((j + m + (1.0 - 2.0 * m) * this.unit(Hashing.mix(h ^ 2L))) * cell);
        return new int[] {x, z};
    }

    /** Swell crest (0..1) and slope at a point, from the open-land layers. */
    private double[] env(double x, double z) {
        double shape = this.layers.swellShape(x, z);
        double e = 4.0;
        double gx = this.height(x + e, z) - this.height(x - e, z);
        double gz = this.height(x, z + e) - this.height(x, z - e);
        return new double[] {shape, Math.sqrt(gx * gx + gz * gz) / (2.0 * e)};
    }

    private double height(double x, double z) {
        return this.layers.base(x, z) + this.layers.swells(x, z, this.layers.swellShape(x, z));
    }

    // Layers.

    /** Lone field oaks in open grassland, on gentle crests and wide flat ground. */
    private Tree[] fieldOak(int i, int j) {
        TerrainSettings.Grid g = this.s.fieldOaks();
        long h = Hashing.hash(this.seed ^ 0xF1E1DL, i, j);
        int[] p = this.point(h, g.cellSize(), i, j, g.minSpacing() / (2.0 * g.cellSize()));
        double[] env = this.env(p[0], p[1]);
        double prefer = Math.max(TerrainMath.smoothstep(0.1, 0.6, env[0]), 1.0 - TerrainMath.smoothstep(0.02, 0.07, env[1]));
        if (this.unit(h) >= g.chance() * (0.35 + 0.65 * prefer) || this.sampler.waterDistance(p[0], p[1]) < 25.0) {
            return NONE;
        }
        TreeTemplate.Size size = this.unit(Hashing.mix(h ^ 3L)) < 0.5 ? TreeTemplate.Size.BIG : TreeTemplate.Size.HUGE;
        Ground ground = new Ground();
        for (int k = 0; k < 2; k++) {
            TreeTemplate t = this.pick(TreeKind.FIELD_OAK, k == 0 ? size : TreeTemplate.Size.BIG, Hashing.mix(h ^ (4L + k)));
            Tree tree = this.fit(ground, t, p[0], p[1], Hashing.mix(h ^ 9L), Role.FIELD);
            if (tree != null) {
                return new Tree[] {tree};
            }
        }
        return NONE;
    }

    /** White oak copses: crowns touching, young oaks round the edge, maybe a huge oak in the middle, a snag, a fallen oak. */
    private Tree[] copse(int i, int j) {
        TerrainSettings.Copses c = this.s.copses();
        long h = Hashing.hash(this.seed ^ 0xC0B5EL, i, j);
        if (this.unit(h) >= c.chance()) {
            return NONE;
        }
        int[] centre = this.point(h, c.cellSize(), i, j, 0.2);
        if (this.sampler.waterDistance(centre[0], centre[1]) < 16.0 || this.crowded(1, centre[0], centre[1], 8.0)
            || this.sampler.caves().entrances().near(centre[0], centre[1], COPSE_ENTRANCE_CLEARANCE)) {
            return NONE;
        }
        Ground ground = new Ground();
        int count = c.minTrees() + (int) Long.remainderUnsigned(Hashing.mix(h ^ 3L), Math.max(1, c.maxTrees() - c.minTrees() + 1));
        boolean huge = count >= 5 && this.unit(Hashing.mix(h ^ 4L)) < c.hugeChance();
        List<Tree> members = new ArrayList<>();
        double angle = 2.0 * Math.PI * this.unit(Hashing.mix(h ^ 5L));
        long bits = Hashing.mix(h ^ 6L);
        for (int k = 0; k < count; k++) {
            bits = Hashing.mix(bits + k);
            TreeTemplate.Size size;
            if (k == 0 && huge) {
                size = TreeTemplate.Size.HUGE;
            } else {
                double u = this.unit(bits);
                size = u < 0.3 ? TreeTemplate.Size.BIG : u < 0.72 ? TreeTemplate.Size.MEDIUM : TreeTemplate.Size.SMALL;
            }
            TreeTemplate t = this.pick(TreeKind.WHITE_OAK, size, Hashing.mix(bits ^ 1L));
            Tree placed = null;
            if (k == 0) {
                placed = this.fit(ground, t, centre[0], centre[1], Hashing.mix(bits ^ 2L), huge ? Role.COPSE_CENTRE : Role.COPSE);
            } else {
                double a = angle + k * 2.399963;
                for (double d = 4.0; d <= COPSE_SPREAD - t.reach() && placed == null; d += 1.5) {
                    int x = centre[0] + (int) Math.round(Math.cos(a) * d);
                    int z = centre[1] + (int) Math.round(Math.sin(a) * d);
                    if (!this.spaced(members, x, z, t.reach(), 0.72)) {
                        continue;
                    }
                    placed = this.fit(ground, t, x, z, Hashing.mix(bits ^ 2L), Role.COPSE);
                    if (placed != null && this.crowded(1, x, z, t.reach())) {
                        placed = null;
                    }
                }
            }
            if (placed != null) {
                members.add(placed);
            }
        }
        if (members.isEmpty()) {
            return NONE;
        }
        // Edge trees: young oaks, sometimes a snag and a fallen oak, just outside the crowns.
        List<Tree> out = new ArrayList<>(members);
        int young = 2 + (int) Long.remainderUnsigned(Hashing.mix(h ^ 7L), 4);
        boolean snag = this.unit(Hashing.mix(h ^ 8L)) < c.snagChance();
        boolean fallen = this.unit(Hashing.mix(h ^ 9L)) < c.fallenChance();
        int edges = young + (snag ? 1 : 0) + (fallen ? 1 : 0);
        double edgeAngle = 2.0 * Math.PI * this.unit(Hashing.mix(h ^ 10L));
        for (int k = 0; k < edges; k++) {
            bits = Hashing.mix(bits ^ (100L + k));
            TreeTemplate t = k < young ? this.pick(TreeKind.YOUNG_OAK, TreeTemplate.Size.YOUNG, bits)
                : snag && k == young ? this.pick(TreeKind.DEAD_OAK, TreeTemplate.Size.SNAG, bits)
                : this.pick(TreeKind.FALLEN_OAK, TreeTemplate.Size.FALLEN, bits);
            double a = edgeAngle + 2.0 * Math.PI * (k + 0.3 * this.unit(Hashing.mix(bits ^ 1L))) / edges;
            Tree placed = null;
            for (double d = 4.0; d <= COPSE_SPREAD && placed == null; d += 1.0) {
                int x = centre[0] + (int) Math.round(Math.cos(a) * d);
                int z = centre[1] + (int) Math.round(Math.sin(a) * d);
                if (!this.outside(out, x, z, t.reach() + 1.0)) {
                    continue;
                }
                // The first spot clear of the crowns, then a block or two further out.
                int extra = (int) Long.remainderUnsigned(Hashing.mix(bits ^ 2L), 3);
                x = centre[0] + (int) Math.round(Math.cos(a) * (d + extra));
                z = centre[1] + (int) Math.round(Math.sin(a) * (d + extra));
                placed = this.fit(ground, t, x, z, Hashing.mix(bits ^ 3L), Role.COPSE_EDGE);
                if (placed != null && this.crowded(1, x, z, t.reach())) {
                    placed = null;
                }
                if (placed == null) {
                    break;
                }
            }
            if (placed != null) {
                out.add(placed);
            }
        }
        return out.toArray(NONE);
    }

    /** Whether a crown at a point leaves every member at least {@code share} of the summed reaches away (crowns may touch). */
    private boolean spaced(List<Tree> trees, int x, int z, double reach, double share) {
        for (Tree t : trees) {
            double dx = t.x() - x;
            double dz = t.z() - z;
            double min = share * (t.reach() + reach);
            if (dx * dx + dz * dz < min * min) {
                return false;
            }
        }
        return true;
    }

    /** Whether a crown at a point stays outside every other crown. */
    private boolean outside(List<Tree> trees, int x, int z, double reach) {
        return this.spaced(trees, x, z, reach, 1.0);
    }

    /** Bur oaks, singly or in pairs, on drier slopes and crests. */
    private Tree[] burOak(int i, int j) {
        TerrainSettings.Grid g = this.s.burOaks();
        long h = Hashing.hash(this.seed ^ 0xB0A0L, i, j);
        int[] p = this.point(h, g.cellSize(), i, j, g.minSpacing() / (2.0 * g.cellSize()));
        double[] env = this.env(p[0], p[1]);
        double water = this.sampler.waterDistance(p[0], p[1]);
        double prefer = Math.max(TerrainMath.smoothstep(0.05, 0.5, env[0]), TerrainMath.smoothstep(0.03, 0.08, env[1])) * (water > 30.0 ? 1.0 : 0.4);
        if (this.unit(h) >= g.chance() * (0.25 + 0.75 * prefer)) {
            return NONE;
        }
        Ground ground = new Ground();
        List<Tree> out = new ArrayList<>(2);
        double u = this.unit(Hashing.mix(h ^ 3L));
        TreeTemplate.Size size = u < 0.4 ? TreeTemplate.Size.MEDIUM : u < 0.82 ? TreeTemplate.Size.BIG : TreeTemplate.Size.HUGE;
        TreeTemplate t = this.pick(TreeKind.BUR_OAK, size, Hashing.mix(h ^ 4L));
        Tree first = this.fit(ground, t, p[0], p[1], Hashing.mix(h ^ 5L), Role.BUR);
        if (first == null || this.crowded(2, p[0], p[1], t.reach())) {
            return NONE;
        }
        out.add(first);
        if (this.unit(Hashing.mix(h ^ 6L)) < this.s.burOakPairChance()) {
            TreeTemplate t2 = this.pick(TreeKind.BUR_OAK, this.unit(Hashing.mix(h ^ 7L)) < 0.6 ? TreeTemplate.Size.MEDIUM : TreeTemplate.Size.BIG,
                Hashing.mix(h ^ 8L));
            double a = 2.0 * Math.PI * this.unit(Hashing.mix(h ^ 9L));
            double d = first.reach() + t2.reach() + 1.0 + 3.0 * this.unit(Hashing.mix(h ^ 10L));
            int x = p[0] + (int) Math.round(Math.cos(a) * d);
            int z = p[1] + (int) Math.round(Math.sin(a) * d);
            Tree second = this.fit(ground, t2, x, z, Hashing.mix(h ^ 11L), Role.BUR);
            if (second != null && !this.crowded(2, x, z, t2.reach())) {
                out.add(second);
            }
        }
        return out.toArray(NONE);
    }

    /** Lone snags in open grassland. */
    private Tree[] snag(int i, int j) {
        TerrainSettings.Grid g = this.s.snags();
        long h = Hashing.hash(this.seed ^ 0x5A46L, i, j);
        if (this.unit(h) >= g.chance()) {
            return NONE;
        }
        int[] p = this.point(h, g.cellSize(), i, j, 0.1);
        if (this.sampler.waterDistance(p[0], p[1]) < 15.0) {
            return NONE;
        }
        TreeTemplate t = this.pick(TreeKind.DEAD_OAK, TreeTemplate.Size.SNAG, Hashing.mix(h ^ 3L));
        Tree tree = this.fit(new Ground(), t, p[0], p[1], Hashing.mix(h ^ 4L), Role.SNAG);
        return tree == null || this.crowded(3, p[0], p[1], t.reach()) ? NONE : new Tree[] {tree};
    }

    /** A few young oaks on their own beside shrubs. */
    private Tree[] loneYoung(int i, int j) {
        TerrainSettings.Grid g = this.s.loneYoungOaks();
        long h = Hashing.hash(this.seed ^ 0x7055L, i, j);
        if (this.unit(h) >= g.chance()) {
            return NONE;
        }
        int[] p = this.point(h, g.cellSize(), i, j, 0.1);
        if (!this.plants.shrubNear(p[0], p[1], 2, 5)) {
            return NONE;
        }
        TreeTemplate t = this.pick(TreeKind.YOUNG_OAK, TreeTemplate.Size.YOUNG, Hashing.mix(h ^ 3L));
        Tree tree = this.fit(new Ground(), t, p[0], p[1], Hashing.mix(h ^ 4L), Role.YOUNG_BESIDE_SHRUB);
        return tree == null || this.crowded(4, p[0], p[1], t.reach()) ? NONE : new Tree[] {tree};
    }

    /** Young oaks in about half of the free columns left in the hedgerows that start in a hedgerow cell. */
    private Tree[] hedgeYoung(int i, int j) {
        List<int[]> free = this.plants.hedgerowFreeColumns(i, j);
        if (free.isEmpty()) {
            return NONE;
        }
        Ground ground = new Ground();
        List<Tree> out = new ArrayList<>();
        for (int[] c : free) {
            long h = Hashing.hash(this.seed ^ 0x4ED6L, c[0], c[1]);
            if (this.unit(h) >= this.s.hedgerowYoungShare()) {
                continue;
            }
            TreeTemplate t = this.pick(TreeKind.YOUNG_OAK, TreeTemplate.Size.YOUNG, Hashing.mix(h ^ 1L));
            Tree tree = this.fit(ground, t, c[0], c[1], Hashing.mix(h ^ 2L), Role.YOUNG_IN_HEDGEROW);
            if (tree != null && !this.crowded(5, c[0], c[1], t.reach())) {
                out.add(tree);
            }
        }
        return out.toArray(NONE);
    }
}

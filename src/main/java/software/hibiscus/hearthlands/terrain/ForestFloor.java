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
import software.hibiscus.hearthlands.terrain.trees.TreeTemplate;
import software.hibiscus.hearthlands.terrain.trees.Wood;

/**
 * The forest floor: leaf litter, fallen twigs and acorns under each tree,
 * honey fungus by the trunks, bracket fungus on dead wood, and field
 * mushrooms, fairy rings, puffballs and shaggy ink caps in the open.
 *
 * <p>Every decision depends only on the seed, the trees (their templates and
 * rotations) and the column samples of the columns themselves and their near
 * neighbours, so any chunk decides its columns the same way whichever chunk
 * comes first. Minecraft-free; the world side checks the blocks.
 */
public final class ForestFloor {
    /** What lies on a column. */
    public enum Kind {
        LITTER, TWIGS, ACORNS, FIELD_MUSHROOM, PUFFBALL, SHAGGY_INK_CAP, HONEY_FUNGUS, BRACKET_FUNGUS
    }

    /**
     * One piece of the forest floor.
     *
     * @param kind   what it is
     * @param x      world x
     * @param y      world y of the block itself (one above the ground for ground scatter)
     * @param z      world z
     * @param amount leaf litter segments (1 to 4), twig weight (0 light, 1 medium, 2 heavy) or acorn count (1 to 4); else 1
     * @param wood   the twigs' oak, else null
     * @param facing horizontal facing, 0 north, 1 east, 2 south, 3 west (leaf litter, and bracket fungus away from its wood)
     */
    public record Scatter(Kind kind, int x, int y, int z, int amount, Wood wood, int facing) {
        /** Whether it lies on the ground (all but bracket fungus). */
        public boolean onGround() {
            return this.kind != Kind.BRACKET_FUNGUS;
        }
    }

    /**
     * The forest floor of a rectangle.
     *
     * @param ground   ground scatter per column, row by row (null where nothing)
     * @param brackets bracket fungus on the tree trunks in the rectangle
     */
    public record Floor(Scatter[] ground, List<Scatter> brackets) {
    }

    /** x, z steps of the four horizontal facings. */
    private static final int[][] STEPS = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
    /** Copses spread their floor this far past each crown, so the floor between touching crowns is one patch. */
    private static final double COPSE_SPREAD = 2.0;
    /** Mushrooms in the open keep this far from water. */
    private static final int WATER_GAP = 2;

    private final LandPlants plants;
    private final TerrainSampler sampler;
    private final TerrainSettings.ForestFloor s;
    private final long seed;
    private final SimplexNoise patchiness;

    ForestFloor(LandPlants plants) {
        this.plants = plants;
        this.sampler = plants.sampler();
        this.s = this.sampler.settings().features().forestFloor();
        this.seed = Hashing.derive(this.sampler.seed(), "forest_floor");
        this.patchiness = new SimplexNoise(Hashing.derive(this.seed, "patchiness"));
    }

    // Under the trees.

    /** The tree whose floor a column is part of, and how far out under it the column is (0 at the trunk, 1 at the crown's reach). */
    private record Cover(OakTrees.Tree tree, double d, boolean crown, boolean beside) {
    }

    /**
     * The floor of a rectangle. {@code c} holds the column samples of the
     * rectangle grown by {@code margin} on every side ({@code margin} at
     * least {@link #WATER_GAP} + 2), row by row, {@code stride} wide.
     */
    public Floor decorate(int x0, int z0, int width, int depth, ColumnSample[] c, int stride, int margin) {
        Scatter[] ground = new Scatter[width * depth];
        List<OakTrees.Tree> trees = this.plants.trees().treesNear(x0 - 4, z0 - 4, x0 + width + 3, z0 + depth + 3);
        Cover[] cover = this.cover(trees, x0, z0, width, depth);
        boolean[] honey = this.honey(trees, x0, z0, width, depth);
        for (int dz = 0; dz < depth; dz++) {
            for (int dx = 0; dx < width; dx++) {
                int i = dz * width + dx;
                int x = x0 + dx;
                int z = z0 + dz;
                ColumnSample col = c[(dz + margin) * stride + dx + margin];
                if (!floorGround(col)) {
                    continue;
                }
                int y = col.height() + 1;
                if (honey[i]) {
                    ground[i] = new Scatter(Kind.HONEY_FUNGUS, x, y, z, 1, null, 0);
                } else if (cover[i] != null) {
                    ground[i] = this.underTree(cover[i], x, y, z);
                }
            }
        }
        this.open(x0, z0, width, depth, c, stride, margin, cover, ground);
        clearTrees(trees, x0, z0, width, depth, ground);
        List<Scatter> brackets = new ArrayList<>();
        for (OakTrees.Tree t : trees) {
            this.brackets(t, x0, z0, width, depth, c, stride, margin, brackets);
        }
        return new Floor(ground, brackets);
    }

    /** Drops ground pieces where a tree's trunk, root flare, limb or leaves already fill the block. */
    private static void clearTrees(List<OakTrees.Tree> trees, int x0, int z0, int width, int depth, Scatter[] ground) {
        for (OakTrees.Tree t : trees) {
            TreeTemplate tt = t.template();
            for (int dz = tt.minDz(); dz <= tt.maxDz(); dz++) {
                for (int dx = tt.minDx(); dx <= tt.maxDx(); dx++) {
                    int low = tt.lowAt(dx, dz);
                    if (low == Integer.MAX_VALUE) {
                        continue;
                    }
                    int x = t.worldX(dx, dz) - x0;
                    int z = t.worldZ(dx, dz) - z0;
                    if (x < 0 || z < 0 || x >= width || z >= depth) {
                        continue;
                    }
                    Scatter s = ground[z * width + x];
                    if (s != null && t.y() + low <= s.y()) {
                        ground[z * width + x] = null;
                    }
                }
            }
        }
    }

    /** Ground the floor lies on: grass, sparse grass, coarse dirt; trail edges for ink caps. Never water, rock, sand, mud or trail centres. */
    private static boolean floorGround(ColumnSample col) {
        if (col.hasWater()) {
            return false;
        }
        SurfaceKind k = col.surface();
        return k == SurfaceKind.GRASS || k == SurfaceKind.SPARSE_GRASS || k == SurfaceKind.COARSE_DIRT || k == SurfaceKind.TRAIL_EDGE;
    }

    /** For each column, the tree (of those whose floor reaches it) it is nearest the trunk of, relative to the tree's reach. */
    private Cover[] cover(List<OakTrees.Tree> trees, int x0, int z0, int width, int depth) {
        Cover[] out = new Cover[width * depth];
        for (OakTrees.Tree t : trees) {
            TreeTemplate tt = t.template();
            double reach = Math.max(1.5, t.reach());
            boolean fallen = tt.size() == TreeTemplate.Size.FALLEN;
            for (int dz = tt.minDz() - 1; dz <= tt.maxDz() + 1; dz++) {
                for (int dx = tt.minDx() - 1; dx <= tt.maxDx() + 1; dx++) {
                    boolean crown = tt.crownAt(dx, dz);
                    // A fallen oak's floor is the ground right beside its trunk and root plate.
                    boolean beside = fallen && !crown
                        && (tt.crownAt(dx + 1, dz) || tt.crownAt(dx - 1, dz) || tt.crownAt(dx, dz + 1) || tt.crownAt(dx, dz - 1));
                    if (!crown && !beside) {
                        continue;
                    }
                    int x = t.worldX(dx, dz);
                    int z = t.worldZ(dx, dz);
                    this.offer(out, x0, z0, width, depth, x, z, t, Math.sqrt(dx * dx + dz * dz) / reach, crown, beside);
                }
            }
            if (copse(t) && tt.size() != TreeTemplate.Size.YOUNG) {
                // Fill the ground between touching copse crowns.
                double r = reach + COPSE_SPREAD;
                int ri = (int) Math.ceil(r);
                for (int dz = -ri; dz <= ri; dz++) {
                    for (int dx = -ri; dx <= ri; dx++) {
                        double dist = Math.sqrt(dx * dx + dz * dz);
                        if (dist <= r) {
                            this.offer(out, x0, z0, width, depth, t.x() + dx, t.z() + dz, t, dist / reach, false, false);
                        }
                    }
                }
            }
        }
        return out;
    }

    private void offer(Cover[] out, int x0, int z0, int width, int depth, int x, int z, OakTrees.Tree t, double d, boolean crown, boolean beside) {
        if (x < x0 || z < z0 || x >= x0 + width || z >= z0 + depth) {
            return;
        }
        int i = (z - z0) * width + x - x0;
        Cover old = out[i];
        if (old == null) {
            out[i] = new Cover(t, d, crown, beside);
            return;
        }
        // Nearest trunk wins, ties by position, so the order the trees come in makes no difference.
        boolean wins = old.tree() == t ? d < old.d()
            : d < old.d() || d == old.d() && (t.x() < old.tree().x() || t.x() == old.tree().x() && t.z() < old.tree().z());
        boolean anyCrown = crown || old.crown();
        if (wins) {
            out[i] = new Cover(t, d, anyCrown, old.tree() == t ? beside || old.beside() : beside);
        } else {
            out[i] = new Cover(old.tree(), old.d(), anyCrown, old.tree() == t ? beside || old.beside() : old.beside());
        }
    }

    private static boolean copse(OakTrees.Tree t) {
        return switch (t.role()) {
            case COPSE, COPSE_CENTRE -> true;
            default -> false;
        };
    }

    private Scatter underTree(Cover cv, int x, int y, int z) {
        OakTrees.Tree t = cv.tree();
        TreeTemplate.Size size = t.template().size();
        Wood wood = t.template().wood();
        long h = Hashing.hash(this.seed, x, z);
        double u = Hashing.unit(h);
        double d = Math.min(1.25, cv.d());
        switch (size) {
            case FALLEN -> {
                // Twigs along the trunk.
                return cv.beside() && u < 0.3 ? this.twigs(x, y, z, wood, h) : null;
            }
            case SNAG -> {
                return cv.crown() && u < this.s.twigShare() * 1.5 ? this.twigs(x, y, z, wood, h) : null;
            }
            case YOUNG -> {
                if (u < this.s.twigShare() * 0.35) {
                    return this.twigs(x, y, z, wood, h);
                }
                return u < 0.3 * (1.0 - d) ? this.litter(x, y, z, d, h) : null;
            }
            default -> {
                double twig = this.s.twigShare();
                double acorn = this.s.acornShare();
                if (!cv.crown()) {
                    // Between copse crowns: thinner, no acorns.
                    twig *= 0.5;
                    acorn = 0.0;
                }
                if (u < twig) {
                    return this.twigs(x, y, z, wood, h);
                }
                if (u < twig + acorn) {
                    double v = Hashing.unit(Hashing.mix(h ^ 7L));
                    int n = v < 0.45 ? 1 : v < 0.8 ? 2 : v < 0.93 ? 3 : 4;
                    return new Scatter(Kind.ACORNS, x, y, z, n, null, 0);
                }
                // Thickest near the trunk, thinning to gaps at the crown's edge, in loose patches.
                double p = this.s.litterCover() * (2.0 - 1.5 * d) * (0.75 + 0.5 * (0.5 + 0.5 * this.patchiness.sample(x / 5.0, z / 5.0)));
                if (u < twig + acorn + Math.min(0.95, p) * (1.0 - twig - acorn)) {
                    return this.litter(x, y, z, d, h);
                }
                return null;
            }
        }
    }

    private Scatter twigs(int x, int y, int z, Wood wood, long h) {
        double v = Hashing.unit(Hashing.mix(h ^ 3L));
        return new Scatter(Kind.TWIGS, x, y, z, v < 0.7 ? 0 : v < 0.92 ? 1 : 2, wood, 0);
    }

    private Scatter litter(int x, int y, int z, double d, long h) {
        double jitter = Hashing.unit(Hashing.mix(h ^ 5L)) - 0.5;
        int segments = Math.max(1, Math.min(4, 4 - (int) Math.floor(d * 3.4 + jitter)));
        return new Scatter(Kind.LITTER, x, y, z, segments, null, (int) Long.remainderUnsigned(Hashing.mix(h ^ 6L), 4));
    }

    /** Honey fungus: a cluster of two to five beside the trunk of about a third of the mature and fallen trees. */
    private boolean[] honey(List<OakTrees.Tree> trees, int x0, int z0, int width, int depth) {
        boolean[] out = new boolean[width * depth];
        for (OakTrees.Tree t : trees) {
            TreeTemplate.Size size = t.template().size();
            if (size == TreeTemplate.Size.YOUNG || size == TreeTemplate.Size.SNAG) {
                continue;
            }
            long h = Hashing.hash(this.seed ^ 0x40E7L, t.x(), t.z());
            if (Hashing.unit(h) >= this.s.honeyFungusChance()) {
                continue;
            }
            double cx;
            double cz;
            if (size == TreeTemplate.Size.FALLEN) {
                // Beside a random part of the trunk or root plate.
                int[][] cells = t.template().cells();
                int[] cell = cells[(int) Long.remainderUnsigned(Hashing.mix(h ^ 1L), cells.length)];
                int[] step = STEPS[(int) Long.remainderUnsigned(Hashing.mix(h ^ 2L), 4)];
                cx = t.worldX(cell[0], cell[2]) + OakTrees.transformX(step[0], step[1], t.rotation(), t.mirror()) * 1.5 + 0.5;
                cz = t.worldZ(cell[0], cell[2]) + OakTrees.transformZ(step[0], step[1], t.rotation(), t.mirror()) * 1.5 + 0.5;
            } else {
                double trunk = 0.0;
                for (int[] p : t.template().trunk()) {
                    trunk = Math.max(trunk, Math.sqrt(p[0] * p[0] + p[1] * p[1]));
                }
                double a = 2.0 * Math.PI * Hashing.unit(Hashing.mix(h ^ 1L));
                double r = trunk + 1.0 + 2.0 * Hashing.unit(Hashing.mix(h ^ 2L));
                cx = t.x() + 0.5 + Math.cos(a) * r;
                cz = t.z() + 0.5 + Math.sin(a) * r;
            }
            int n = 2 + (int) Long.remainderUnsigned(Hashing.mix(h ^ 3L), 4);
            long bits = Hashing.mix(h ^ 4L);
            for (int k = 0; k < n; k++) {
                bits = Hashing.mix(bits + k);
                int x = (int) Math.floor(cx + (Hashing.unit(bits) - 0.5) * 2.6);
                int z = (int) Math.floor(cz + (Hashing.unit(Hashing.mix(bits ^ 1L)) - 0.5) * 2.6);
                if (x >= x0 && z >= z0 && x < x0 + width && z < z0 + depth) {
                    out[(z - z0) * width + x - x0] = true;
                }
            }
        }
        return out;
    }

    // Bracket fungus.

    /** Bracket fungus on a snag or fallen oak (two in three), or the trunk of a living huge oak (one in ten): stacked on one side. */
    private void brackets(OakTrees.Tree t, int x0, int z0, int width, int depth, ColumnSample[] c, int stride, int margin, List<Scatter> out) {
        TreeTemplate tt = t.template();
        TreeTemplate.Size size = tt.size();
        boolean dead = size == TreeTemplate.Size.SNAG || size == TreeTemplate.Size.FALLEN;
        long h = Hashing.hash(this.seed ^ 0xB4AC7L, t.x(), t.z());
        double chance = dead ? this.s.bracketChance() : size == TreeTemplate.Size.HUGE ? this.s.hugeBracketChance() : 0.0;
        if (Hashing.unit(h) >= chance) {
            return;
        }
        int count = dead ? 1 + (int) Long.remainderUnsigned(Hashing.mix(h ^ 1L), 4) : 1 + (int) Long.remainderUnsigned(Hashing.mix(h ^ 1L), 2);
        // Spots: a wood block with nothing of the tree on one side, above ground; living trees only low on the trunk.
        java.util.Set<Long> filled = new java.util.HashSet<>();
        for (int[] cell : tt.cells()) {
            filled.add(key(cell[0], cell[1], cell[2]));
        }
        List<int[]> spots = new ArrayList<>();
        for (int[] cell : tt.cells()) {
            if (cell[3] != TreeTemplate.Part.WOOD.ordinal() || cell[1] < 0 || !dead && cell[1] > 5) {
                continue;
            }
            for (int f = 0; f < 4; f++) {
                int[] step = STEPS[f];
                if (!filled.contains(key(cell[0] + step[0], cell[1], cell[2] + step[1]))) {
                    spots.add(new int[] {cell[0] + step[0], cell[1], cell[2] + step[1], f});
                }
            }
        }
        if (spots.isEmpty()) {
            return;
        }
        int[] first = spots.get((int) Long.remainderUnsigned(Hashing.mix(h ^ 2L), spots.size()));
        List<int[]> chosen = new ArrayList<>();
        chosen.add(first);
        long bits = Hashing.mix(h ^ 3L);
        for (int k = 1; k < count; k++) {
            int[] last = chosen.get(chosen.size() - 1);
            bits = Hashing.mix(bits + k);
            int gap = 1 + (int) Long.remainderUnsigned(bits, 2);
            int[] next = null;
            // Above or below on the same side of the same column first; else beside it along the trunk.
            for (int[] p : spots) {
                if (p[3] == last[3] && p[0] == last[0] && p[2] == last[2] && Math.abs(p[1] - last[1]) == gap && !contains(chosen, p)) {
                    next = p;
                    break;
                }
            }
            if (next == null) {
                for (int[] p : spots) {
                    if (p[3] == last[3] && p[1] == last[1] && Math.abs(p[0] - last[0]) + Math.abs(p[2] - last[2]) == 2 && !contains(chosen, p)) {
                        next = p;
                        break;
                    }
                }
            }
            if (next == null) {
                break;
            }
            chosen.add(next);
        }
        for (int[] p : chosen) {
            int x = t.worldX(p[0], p[2]);
            int z = t.worldZ(p[0], p[2]);
            if (x < x0 || z < z0 || x >= x0 + width || z >= z0 + depth) {
                continue;
            }
            int y = t.y() + p[1];
            ColumnSample col = c[(z - z0 + margin) * stride + x - x0 + margin];
            if (col.height() + 1 >= y || col.hasWater() && col.surfaceY() + 1 >= y) {
                continue;
            }
            int[] step = STEPS[p[3]];
            int fx = OakTrees.transformX(step[0], step[1], t.rotation(), t.mirror());
            int fz = OakTrees.transformZ(step[0], step[1], t.rotation(), t.mirror());
            out.add(new Scatter(Kind.BRACKET_FUNGUS, x, y, z, 1, null, facing(fx, fz)));
        }
    }

    private static boolean contains(List<int[]> list, int[] p) {
        for (int[] q : list) {
            if (q[0] == p[0] && q[1] == p[1] && q[2] == p[2] && q[3] == p[3]) {
                return true;
            }
        }
        return false;
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 0xFFFF) << 32) | ((long) (y & 0xFFFF) << 16) | (z & 0xFFFF);
    }

    private static int facing(int dx, int dz) {
        for (int f = 0; f < 4; f++) {
            if (STEPS[f][0] == dx && STEPS[f][1] == dz) {
                return f;
            }
        }
        throw new IllegalArgumentException(dx + "," + dz);
    }

    // In the open.

    /** Field mushroom groups, fairy rings, puffballs and shaggy ink caps on open columns. */
    private void open(int x0, int z0, int width, int depth, ColumnSample[] c, int stride, int margin, Cover[] cover, Scatter[] ground) {
        int x1 = x0 + width - 1;
        int z1 = z0 + depth - 1;
        // Field mushrooms: a loose group of three to eight.
        this.cells(this.s.fieldMushrooms(), 0xF1E1DL, x0, z0, x1, z1, 4.0, (h, cx, cz) -> {
            int n = 3 + (int) Long.remainderUnsigned(Hashing.mix(h ^ 3L), 6);
            long bits = Hashing.mix(h ^ 4L);
            for (int k = 0; k < n; k++) {
                bits = Hashing.mix(bits + k);
                int x = (int) Math.floor(cx + (Hashing.unit(bits) - 0.5) * 7.0);
                int z = (int) Math.floor(cz + (Hashing.unit(Hashing.mix(bits ^ 1L)) - 0.5) * 7.0);
                this.mushroom(Kind.FIELD_MUSHROOM, x, z, x0, z0, width, depth, c, stride, margin, cover, ground, false);
            }
        });
        // Fairy rings: single mushrooms with gaps, around a ring six to fourteen across, on open flat ground.
        this.cells(this.s.fairyRings(), 0xFA1A7L, x0, z0, x1, z1, 8.0, (h, cx, cz) -> {
            if (!this.ringGround(cx, cz)) {
                return;
            }
            double r = ringRadius(h);
            int ri = (int) Math.ceil(r) + 1;
            for (int z = (int) Math.floor(cz) - ri; z <= (int) Math.floor(cz) + ri; z++) {
                for (int x = (int) Math.floor(cx) - ri; x <= (int) Math.floor(cx) + ri; x++) {
                    double dx = x + 0.5 - cx;
                    double dz = z + 0.5 - cz;
                    if (Math.abs(Math.sqrt(dx * dx + dz * dz) - r) < 0.5 && Hashing.unit(Hashing.hash(h, x, z)) < 0.7) {
                        this.mushroom(Kind.FIELD_MUSHROOM, x, z, x0, z0, width, depth, c, stride, margin, cover, ground, false);
                    }
                }
            }
        });
        // Puffballs: alone or in pairs.
        this.cells(this.s.puffballs(), 0x9FFBL, x0, z0, x1, z1, 2.0, (h, cx, cz) -> {
            int x = (int) Math.floor(cx);
            int z = (int) Math.floor(cz);
            this.mushroom(Kind.PUFFBALL, x, z, x0, z0, width, depth, c, stride, margin, cover, ground, false);
            if (Hashing.unit(Hashing.mix(h ^ 3L)) < 0.4) {
                int[] step = STEPS[(int) Long.remainderUnsigned(Hashing.mix(h ^ 4L), 4)];
                this.mushroom(Kind.PUFFBALL, x + step[0], z + step[1], x0, z0, width, depth, c, stride, margin, cover, ground, false);
            }
        });
        // Shaggy ink caps: three to six, where the ground is disturbed: trail edges, near (not at) water, beside hedgerows.
        this.cells(this.s.inkCaps(), 0x1C4C4L, x0, z0, x1, z1, 3.0, (h, cx, cz) -> this.inkCaps(h, cx, cz, x0, z0, width, depth, c, stride, margin, cover, ground));
        double hedgeCell = this.plants.hedgerowCellSize();
        for (int j = (int) Math.floor((z0 - 48) / hedgeCell); j <= (int) Math.floor((z1 + 48) / hedgeCell); j++) {
            for (int i = (int) Math.floor((x0 - 48) / hedgeCell); i <= (int) Math.floor((x1 + 48) / hedgeCell); i++) {
                for (int[] gap : this.plants.hedgerowFreeColumns(i, j)) {
                    long h = Hashing.hash(this.seed ^ 0x4ED6EL, gap[0], gap[1]);
                    if (gap[0] >= x0 - 3 && gap[0] <= x1 + 3 && gap[1] >= z0 - 3 && gap[1] <= z1 + 3 && Hashing.unit(h) < 0.12) {
                        this.cluster(Kind.SHAGGY_INK_CAP, h, gap[0] + 0.5, gap[1] + 0.5, x0, z0, width, depth, c, stride, margin, cover, ground);
                    }
                }
            }
        }
    }

    /** Fairy rings whose centre is in a rectangle, as {x, z, radius}, for tests and the report. */
    public List<double[]> fairyRingsIn(int x0, int z0, int x1, int z1) {
        List<double[]> out = new ArrayList<>();
        this.cells(this.s.fairyRings(), 0xFA1A7L, x0, z0, x1, z1, 0.0, (h, cx, cz) -> {
            if (this.ringGround(cx, cz)) {
                out.add(new double[] {cx, cz, ringRadius(h)});
            }
        });
        return out;
    }

    private boolean ringGround(double cx, double cz) {
        return this.slope(cx, cz, 6.0) <= 0.05 && this.sampler.waterDistance(cx, cz) >= 12.0;
    }

    private static double ringRadius(long h) {
        return 3.0 + 4.0 * Hashing.unit(Hashing.mix(h ^ 3L));
    }

    private interface CellAction {
        void at(long h, double cx, double cz);
    }

    /** Calls {@code action} for each grid cell's point within {@code reach} of the rectangle. */
    private void cells(TerrainSettings.Grid grid, long salt, int x0, int z0, int x1, int z1, double reach, CellAction action) {
        double cell = grid.cellSize();
        for (int j = (int) Math.floor((z0 - reach) / cell); j <= (int) Math.floor((z1 + reach) / cell); j++) {
            for (int i = (int) Math.floor((x0 - reach) / cell); i <= (int) Math.floor((x1 + reach) / cell); i++) {
                long h = Hashing.hash(this.seed ^ salt, i, j);
                if (Hashing.unit(h) >= grid.chance()) {
                    continue;
                }
                double cx = (i + 0.1 + 0.8 * Hashing.unit(Hashing.mix(h ^ 1L))) * cell;
                double cz = (j + 0.1 + 0.8 * Hashing.unit(Hashing.mix(h ^ 2L))) * cell;
                if (cx >= x0 - reach && cx <= x1 + 1 + reach && cz >= z0 - reach && cz <= z1 + 1 + reach) {
                    action.at(h, cx, cz);
                }
            }
        }
    }

    private void inkCaps(long h, double cx, double cz, int x0, int z0, int width, int depth, ColumnSample[] c, int stride, int margin,
                         Cover[] cover, Scatter[] ground) {
        int x = (int) Math.floor(cx);
        int z = (int) Math.floor(cz);
        // The centre decides: a trail edge, or disturbed ground (sparse grass, coarse dirt) three to eight blocks from water.
        ColumnSample centre = this.column(x, z, x0, z0, c, stride, margin);
        if (centre == null || centre.hasWater()) {
            return;
        }
        boolean trail = centre.surface() == SurfaceKind.TRAIL_EDGE;
        boolean disturbed = (centre.surface() == SurfaceKind.SPARSE_GRASS || centre.surface() == SurfaceKind.COARSE_DIRT)
            && this.sampler.waterDistance(cx, cz) > 3.0 && this.sampler.waterDistance(cx, cz) < 8.0;
        if (trail || disturbed) {
            this.cluster(Kind.SHAGGY_INK_CAP, h, cx, cz, x0, z0, width, depth, c, stride, margin, cover, ground);
        }
    }

    private void cluster(Kind kind, long h, double cx, double cz, int x0, int z0, int width, int depth, ColumnSample[] c, int stride, int margin,
                         Cover[] cover, Scatter[] ground) {
        int n = 3 + (int) Long.remainderUnsigned(Hashing.mix(h ^ 3L), 4);
        long bits = Hashing.mix(h ^ 4L);
        for (int k = 0; k < n; k++) {
            bits = Hashing.mix(bits + k);
            int x = (int) Math.floor(cx + (Hashing.unit(bits) - 0.5) * 4.0);
            int z = (int) Math.floor(cz + (Hashing.unit(Hashing.mix(bits ^ 1L)) - 0.5) * 4.0);
            this.mushroom(kind, x, z, x0, z0, width, depth, c, stride, margin, cover, ground, true);
        }
    }

    /** The sample of a column if it is in the rectangle or its margin, else null. */
    private ColumnSample column(int x, int z, int x0, int z0, ColumnSample[] c, int stride, int margin) {
        int gx = x - x0 + margin;
        int gz = z - z0 + margin;
        if (gx < 0 || gz < 0 || gx >= stride || gz >= c.length / stride) {
            return null;
        }
        return c[gz * stride + gx];
    }

    /** A mushroom on an open column of the rectangle: grass (or a trail edge for ink caps), nothing over it, no water within two blocks. */
    private void mushroom(Kind kind, int x, int z, int x0, int z0, int width, int depth, ColumnSample[] c, int stride, int margin,
                          Cover[] cover, Scatter[] ground, boolean trailEdge) {
        if (x < x0 || z < z0 || x >= x0 + width || z >= z0 + depth) {
            return;
        }
        int i = (z - z0) * width + x - x0;
        if (ground[i] != null || cover[i] != null) {
            return;
        }
        ColumnSample col = c[(z - z0 + margin) * stride + x - x0 + margin];
        SurfaceKind k = col.surface();
        boolean ok = k == SurfaceKind.GRASS || k == SurfaceKind.SPARSE_GRASS || trailEdge && (k == SurfaceKind.TRAIL_EDGE || k == SurfaceKind.COARSE_DIRT);
        if (!ok || col.hasWater()) {
            return;
        }
        for (int dz = -WATER_GAP; dz <= WATER_GAP; dz++) {
            for (int dx = -WATER_GAP; dx <= WATER_GAP; dx++) {
                if (c[(z - z0 + margin + dz) * stride + x - x0 + margin + dx].hasWater()) {
                    return;
                }
            }
        }
        ground[i] = new Scatter(kind, x, col.height() + 1, z, 1, null, 0);
    }

    private double slope(double x, double z, double e) {
        HeightLayers l = this.sampler.layers();
        double gx = l.base(x + e, z) + l.swells(x + e, z, l.swellShape(x + e, z)) - l.base(x - e, z) - l.swells(x - e, z, l.swellShape(x - e, z));
        double gz = l.base(x, z + e) + l.swells(x, z + e, l.swellShape(x, z + e)) - l.base(x, z - e) - l.swells(x, z - e, l.swellShape(x, z - e));
        return Math.sqrt(gx * gx + gz * gz) / (2.0 * e);
    }
}

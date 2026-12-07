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
 * Patches of rock showing through the grass: around about half the
 * erratics, and on their own (more on swell crests and steeper ground).
 * They replace the top block only. Rock (cobblestone, andesite, mossy
 * cobblestone toward the edges) is densest in the middle and thins out to
 * scattered blocks at a dithered edge; the rest is grass and sparse grass.
 * A small filter keeps any one block from standing alone among another
 * material.
 */
public final class RockPatches {
    /**
     * A patch: centre, radius, whether it surrounds an erratic, and whether
     * it is a moss patch (moss and mossy cobblestone in sparse grass) rather
     * than a rock patch.
     */
    public record Patch(double x, double z, double r, long hash, boolean aroundErratic, boolean moss) {
    }

    /** Edge wobble as a share of the radius. */
    private static final double WOBBLE = 0.25;
    /** Rock share at the centre of a patch. */
    private static final double CENTRE_ROCK = 0.9;
    /** Patches are looked up per bucket of this many blocks. */
    private static final int BUCKET = 16;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    /** The diagonals and the cells two away: the other neighbours of a column's neighbours. */
    private static final int[][] OUTER = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}, {2, 0}, {-2, 0}, {0, 2}, {0, -2}};

    private final TerrainSampler sampler;
    private final Trails trails;
    private final Erratics erratics;
    private final TerrainSettings.RockPatches s;
    private final long seed;
    private final SimplexNoise edge;
    private final SimplexNoise dither;
    private final SimplexNoise kind;
    private final SimplexNoise mossy;
    private final SimplexNoise grass;
    private final CellCache<Patch> standAlone;
    private final CellCache<Patch> mossPatches;
    private final CellCache<Patch[]> buckets;

    RockPatches(TerrainSampler sampler, Trails trails, Erratics erratics) {
        this.sampler = sampler;
        this.trails = trails;
        this.erratics = erratics;
        this.s = sampler.settings().features().rockPatches();
        this.seed = Hashing.derive(sampler.seed(), "rock_patches");
        this.edge = new SimplexNoise(Hashing.derive(this.seed, "edge"));
        this.dither = new SimplexNoise(Hashing.derive(this.seed, "dither"));
        this.kind = new SimplexNoise(Hashing.derive(this.seed, "kind"));
        this.mossy = new SimplexNoise(Hashing.derive(this.seed, "mossy"));
        this.grass = new SimplexNoise(Hashing.derive(this.seed, "grass"));
        this.standAlone = new CellCache<>(1024, this::standAlone);
        this.mossPatches = new CellCache<>(1024, this::mossPatch);
        this.buckets = new CellCache<>(4096, this::bucket);
    }

    /** The rock patch surface of a turf column, or null outside patches. */
    public SurfaceKind surfaceAt(int x, int z, SurfaceKind current) {
        if (current == SurfaceKind.WET_TURF) {
            return null;
        }
        Patch[] near = this.buckets.get(Math.floorDiv(x, BUCKET), Math.floorDiv(z, BUCKET));
        if (near.length == 0) {
            return null;
        }
        if (!this.inside(near, x, z)) {
            return null;
        }
        if (!this.rock(near, x, z) && !this.walledIn(near, x, z)) {
            return this.sparse(near, x, z) ? SurfaceKind.PATCH_SPARSE_GRASS : SurfaceKind.PATCH_GRASS;
        }
        return this.material(near, x, z);
    }

    /** Patches whose disc overlaps a rectangle, for tests and the preview. */
    public List<Patch> patchesIn(int minX, int minZ, int maxX, int maxZ) {
        List<Patch> out = new ArrayList<>();
        for (int j = Math.floorDiv(minZ, BUCKET); j <= Math.floorDiv(maxZ, BUCKET); j++) {
            for (int i = Math.floorDiv(minX, BUCKET); i <= Math.floorDiv(maxX, BUCKET); i++) {
                for (Patch p : this.buckets.get(i, j)) {
                    int bi = Math.floorDiv((int) Math.floor(p.x()), BUCKET);
                    int bj = Math.floorDiv((int) Math.floor(p.z()), BUCKET);
                    // Report each patch once: from the bucket its centre is in, or the first one inside the rectangle.
                    int ci = Math.max(Math.floorDiv(minX, BUCKET), Math.min(Math.floorDiv(maxX, BUCKET), bi));
                    int cj = Math.max(Math.floorDiv(minZ, BUCKET), Math.min(Math.floorDiv(maxZ, BUCKET), bj));
                    if (ci == i && cj == j && p.x() + p.r() * (1 + WOBBLE) >= minX && p.x() - p.r() * (1 + WOBBLE) <= maxX + 1
                        && p.z() + p.r() * (1 + WOBBLE) >= minZ && p.z() - p.r() * (1 + WOBBLE) <= maxZ + 1) {
                        out.add(p);
                    }
                }
            }
        }
        return out;
    }

    // Patches.

    private Patch standAlone(int i, int j) {
        long h = Hashing.hash(this.seed, i, j);
        double cell = this.s.cellSize();
        double x = (i + 0.15 + 0.7 * Hashing.unit(Hashing.mix(h ^ 1L))) * cell;
        double z = (j + 0.15 + 0.7 * Hashing.unit(Hashing.mix(h ^ 2L))) * cell;
        HeightLayers layers = this.sampler.layers();
        double shape = layers.swellShape(x, z);
        double slope = this.slope(x, z, 4.0);
        double pref = 0.35 + 0.65 * Math.max(TerrainMath.smoothstep(0.25, 0.65, shape), TerrainMath.smoothstep(0.04, 0.1, slope));
        if (Hashing.unit(h) >= this.s.chance() * pref) {
            return null;
        }
        double r = TerrainMath.lerp(this.s.minRadius(), this.s.maxRadius(), Hashing.unit(Hashing.mix(h ^ 3L)));
        Patch p = new Patch(x, z, r, Hashing.mix(h ^ 4L), false, false);
        return this.clear(p) && !this.erratics.near((int) Math.floor(x), (int) Math.floor(z), 2.0) ? p : null;
    }

    /** A moss patch: anywhere on open land, a little more often on flats and in hollows than on steep ground. */
    private Patch mossPatch(int i, int j) {
        long h = Hashing.hash(this.seed ^ 0x3055L, i, j);
        double cell = this.s.mossCellSize();
        double x = (i + 0.15 + 0.7 * Hashing.unit(Hashing.mix(h ^ 1L))) * cell;
        double z = (j + 0.15 + 0.7 * Hashing.unit(Hashing.mix(h ^ 2L))) * cell;
        double pref = 1.0 - 0.5 * TerrainMath.smoothstep(0.06, 0.14, this.slope(x, z, 4.0));
        if (Hashing.unit(h) >= this.s.mossChance() * pref) {
            return null;
        }
        // Mostly small tufts, some middling, now and then a wide spread.
        double u = Hashing.unit(Hashing.mix(h ^ 3L));
        double r = TerrainMath.lerp(this.s.mossMinRadius(), this.s.mossMaxRadius(), Math.pow(u, 2.2));
        Patch p = new Patch(x, z, r, Hashing.mix(h ^ 4L), false, true);
        return this.clear(p) && !this.erratics.near((int) Math.floor(x), (int) Math.floor(z), r + 2.0) ? p : null;
    }

    /** Away from water and trails. */
    private boolean clear(Patch p) {
        double outer = p.r() * (1.0 + WOBBLE) + 1.0;
        if (!Erratics.clearOfWater(this.sampler, p.x(), p.z(), outer, this.s.waterClearance())) {
            return false;
        }
        return !this.trails.near((int) Math.floor(p.x()), (int) Math.floor(p.z()), outer);
    }

    private double slope(double x, double z, double e) {
        HeightLayers l = this.sampler.layers();
        double gx = l.base(x + e, z) + l.swells(x + e, z, l.swellShape(x + e, z)) - l.base(x - e, z) - l.swells(x - e, z, l.swellShape(x - e, z));
        double gz = l.base(x, z + e) + l.swells(x, z + e, l.swellShape(x, z + e)) - l.base(x, z - e) - l.swells(x, z - e, l.swellShape(x, z - e));
        return Math.sqrt(gx * gx + gz * gz) / (2.0 * e);
    }

    /** Every patch that may reach into a bucket. */
    private Patch[] bucket(int bi, int bj) {
        int minX = bi * BUCKET;
        int minZ = bj * BUCKET;
        int maxX = minX + BUCKET - 1;
        int maxZ = minZ + BUCKET - 1;
        double reach = Math.max(this.s.maxRadius(), this.s.mossMaxRadius()) * (1.0 + WOBBLE) + 12.0;
        List<Patch> out = new ArrayList<>();
        for (int layer = 0; layer < 2; layer++) {
            CellCache<Patch> patches = layer == 0 ? this.standAlone : this.mossPatches;
            double cell = layer == 0 ? this.s.cellSize() : this.s.mossCellSize();
            for (int j = (int) Math.floor((minZ - reach) / cell); j <= (int) Math.floor((maxZ + reach) / cell); j++) {
                for (int i = (int) Math.floor((minX - reach) / cell); i <= (int) Math.floor((maxX + reach) / cell); i++) {
                    Patch p = patches.get(i, j);
                    if (p != null && overlaps(p, minX, minZ, maxX, maxZ)) {
                        out.add(p);
                    }
                }
            }
        }
        for (Erratics.Erratic e : this.erratics.in(minX - 16, minZ - 16, maxX + 16, maxZ + 16)) {
            if (!e.patch()) {
                continue;
            }
            double r = Math.max(e.rx(), e.rz()) + 1.5 + 2.0 * Hashing.unit(Hashing.mix(e.hash() ^ 0x9A7CL));
            Patch p = new Patch(e.x(), e.z(), r, Hashing.mix(e.hash() ^ 0x9A7DL), true, false);
            if (overlaps(p, minX, minZ, maxX, maxZ) && this.clear(p)) {
                out.add(p);
            }
        }
        return out.toArray(new Patch[0]);
    }

    private static boolean overlaps(Patch p, int minX, int minZ, int maxX, int maxZ) {
        // Filters look up to four columns away from the one asked for.
        double reach = p.r() * (1.0 + WOBBLE) + 6.0;
        return p.x() + reach >= minX && p.x() - reach <= maxX + 1 && p.z() + reach >= minZ && p.z() - reach <= maxZ + 1;
    }

    // Columns.

    /** Normalized distance into a patch (under 1 inside, 0 at the centre), with a wobbly edge. */
    private double nd(Patch p, int x, int z) {
        double dx = x + 0.5 - p.x();
        double dz = z + 0.5 - p.z();
        double d = Math.sqrt(dx * dx + dz * dz) / p.r();
        if (d > 1.0 + WOBBLE + 0.1) {
            return 2.0;
        }
        return d + WOBBLE * this.edge.sample(x / 3.0, z / 3.0);
    }

    /** Whether a column is in a patch before the filter. */
    private boolean rawInside(Patch[] near, int x, int z) {
        for (Patch p : near) {
            if (this.nd(p, x, z) < 1.0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a column is in a patch after the filter: a lone column out
     * from the outline is left out, and a lone hole in a patch is filled
     * unless that would leave it alone (its neighbours each standing by
     * themselves).
     */
    private boolean inside(Patch[] near, int x, int z) {
        boolean own = this.rawInside(near, x, z);
        int count = 0;
        for (int[] side : SIDES) {
            if (this.rawInside(near, x + side[0], z + side[1])) {
                count++;
            }
        }
        if (own) {
            return count > 0;
        }
        if (count < 4) {
            return false;
        }
        for (int[] o : OUTER) {
            if (Math.abs(o[0]) == 1 && this.rawInside(near, x + o[0], z + o[1])) {
                return true;
            }
        }
        return false;
    }

    /** The patch a column is deepest in if that is a moss patch, else null. */
    private Patch mossPatch(Patch[] near, int x, int z) {
        double best = Double.POSITIVE_INFINITY;
        Patch deepest = null;
        for (Patch p : near) {
            double n = this.nd(p, x, z);
            if (n < best) {
                best = n;
                deepest = p;
            }
        }
        return deepest != null && deepest.moss() ? deepest : null;
    }

    private boolean mossAt(Patch[] near, int x, int z) {
        return this.mossPatch(near, x, z) != null;
    }

    private double depth(Patch[] near, int x, int z) {
        double best = 1.0;
        for (Patch p : near) {
            best = Math.min(best, this.nd(p, x, z));
        }
        return Math.max(0.0, best);
    }

    /** Rock before the filter: dithered blobs, densest in the middle. */
    private boolean rawRock(Patch[] near, int x, int z) {
        double n = this.depth(near, x, z);
        if (n >= 1.0) {
            return false;
        }
        double p = CENTRE_ROCK * (1.0 - n * n);
        double d = 0.5 + 0.5 * this.dither.sample(x / 1.6, z / 1.6);
        return d < p && this.inside(near, x, z);
    }

    /**
     * Rock after the filter: a lone rock block becomes grass, and a lone
     * grass block among rock becomes rock unless that would leave it alone
     * (its four rock neighbours each standing by themselves).
     */
    private boolean rock(Patch[] near, int x, int z) {
        boolean own = this.rawRock(near, x, z);
        int count = 0;
        for (int[] side : SIDES) {
            if (this.rawRock(near, x + side[0], z + side[1])) {
                count++;
            }
        }
        if (own) {
            return count > 0;
        }
        if (count < 4) {
            return false;
        }
        for (int[] o : OUTER) {
            if (this.rawRock(near, x + o[0], z + o[1])) {
                return true;
            }
        }
        return false;
    }

    /** A grass column with rock on all four sides after the filter (its neighbours were filled in): it is filled too. */
    private boolean walledIn(Patch[] near, int x, int z) {
        for (int[] side : SIDES) {
            if (!this.rock(near, x + side[0], z + side[1])) {
                return false;
            }
        }
        return true;
    }

    /** The rock material before the filter: mossy toward the edges and beside grass, else cobblestone or andesite blobs. */
    private SurfaceKind rawMaterial(Patch[] near, int x, int z) {
        double n = this.depth(near, x, z);
        Patch moss = this.mossPatch(near, x, z);
        if (moss != null) {
            // Moss, around a core of mossy cobblestone in the wider patches.
            double core = moss.r() < 3.5 ? 0.0 : 0.3 + 0.1 * this.kind.sample(x / 4.0, z / 4.0);
            return n < core ? SurfaceKind.ROCK_MOSSY_COBBLESTONE : SurfaceKind.ROCK_MOSS;
        }
        double edgeWeight = TerrainMath.smoothstep(0.35, 0.9, n);
        double m = 0.5 + 0.5 * this.mossy.sample(x / 2.0, z / 2.0);
        if (m < 0.15 + 0.75 * edgeWeight) {
            return SurfaceKind.ROCK_MOSSY_COBBLESTONE;
        }
        return this.kind.sample(x / 2.5, z / 2.5) < 0.0 ? SurfaceKind.ROCK_COBBLESTONE : SurfaceKind.ROCK_ANDESITE;
    }

    /** Material of a rock column: its own, unless at least three rock neighbours all share another. */
    private SurfaceKind material(Patch[] near, int x, int z) {
        SurfaceKind own = this.rawMaterial(near, x, z);
        SurfaceKind other = null;
        int count = 0;
        for (int[] side : SIDES) {
            int nx = x + side[0];
            int nz = z + side[1];
            if (!this.rock(near, nx, nz)) {
                continue;
            }
            SurfaceKind k = this.rawMaterial(near, nx, nz);
            if (other == null) {
                other = k;
            } else if (other != k) {
                return own;
            }
            count++;
        }
        return count >= 3 && other != own ? other : own;
    }

    /** Grass columns of a patch: sparse grass nearer the middle, in blobs; never outside the patch. */
    private boolean rawSparse(Patch[] near, int x, int z) {
        double n = this.depth(near, x, z);
        // Around moss the grass is all sparse.
        double share = this.mossAt(near, x, z) ? 2.0 : 0.75 - 0.5 * n;
        return this.inside(near, x, z) && 0.5 + 0.5 * this.grass.sample(x / 2.2, z / 2.2) < share;
    }

    /**
     * Sparse grass after the filter: a sparse block with no sparse grass
     * beside it becomes plain patch grass, and a plain block with sparse
     * grass on every side becomes sparse, as long as some of that sparse
     * grass has more beside it and stays.
     */
    private boolean sparse(Patch[] near, int x, int z) {
        boolean own = this.rawSparse(near, x, z);
        int grassSides = 0;
        int sparseSides = 0;
        for (int[] side : SIDES) {
            int nx = x + side[0];
            int nz = z + side[1];
            if (this.rock(near, nx, nz)) {
                continue;
            }
            grassSides++;
            if (this.rawSparse(near, nx, nz)) {
                sparseSides++;
            }
        }
        if (own) {
            return sparseSides > 0;
        }
        if (grassSides < 3 || sparseSides < grassSides) {
            return false;
        }
        // Some sparse neighbour must have sparse grass of its own on another side.
        for (int[] side : SIDES) {
            int nx = x + side[0];
            int nz = z + side[1];
            if (this.rock(near, nx, nz)) {
                continue;
            }
            for (int[] next : SIDES) {
                int mx = nx + next[0];
                int mz = nz + next[1];
                if ((mx != x || mz != z) && this.rawSparse(near, mx, mz) && !this.rock(near, mx, mz)) {
                    return true;
                }
            }
        }
        return false;
    }
}

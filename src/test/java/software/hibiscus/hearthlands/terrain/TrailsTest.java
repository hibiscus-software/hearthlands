/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

/** Animal trails: determinism, chunk independence, water, lengths and coverage. */
class TrailsTest {
    private static final long SEED = 12345L;

    private static TerrainSampler sampler(long seed) {
        return new TerrainSampler(seed, TerrainSettings.DEFAULT);
    }

    /** A point on a trail centre in a rectangle, as {x, z}. */
    private static int[] somePoint(TerrainSampler s, int minX, int minZ, int maxX, int maxZ) {
        for (Trails.Trail t : s.features().trails().trailsIn(minX, minZ, maxX, maxZ)) {
            int k = t.xs().length / 2;
            return new int[] {t.xs()[k], t.zs()[k]};
        }
        return null;
    }

    @Test
    void deterministicAndChunkIndependent() {
        TerrainSampler a = sampler(SEED);
        int[] p = somePoint(a, -1024, -1024, 1024, 1024);
        assertNotNull(p, "no trail near the origin");
        int x0 = Math.floorDiv(p[0], 16) * 16 - 16;
        int z0 = Math.floorDiv(p[1], 16) * 16 - 16;
        // The whole area at once, from a fresh sampler.
        ColumnSample[] whole = sampler(SEED).sampleArea(x0, z0, 48, 48);
        // Chunk by chunk, from another fresh sampler, in a scrambled order.
        TerrainSampler b = sampler(SEED);
        int[][] order = {{2, 1}, {0, 0}, {1, 2}, {2, 2}, {1, 0}, {0, 2}, {2, 0}, {1, 1}, {0, 1}};
        int trail = 0;
        for (int[] c : order) {
            ColumnSample[] chunk = b.sampleArea(x0 + c[0] * 16, z0 + c[1] * 16, 16, 16);
            for (int dz = 0; dz < 16; dz++) {
                for (int dx = 0; dx < 16; dx++) {
                    SurfaceKind w = whole[(c[1] * 16 + dz) * 48 + c[0] * 16 + dx].surface();
                    assertEquals(w, chunk[dz * 16 + dx].surface());
                    trail += w.isTrail() ? 1 : 0;
                }
            }
        }
        assertTrue(trail > 20, "trail columns: " + trail);
        // Single columns agree too.
        Trails t = a.features().trails();
        for (int dz = 0; dz < 48; dz += 3) {
            for (int dx = 0; dx < 48; dx += 3) {
                SurfaceKind w = whole[dz * 48 + dx].surface();
                if (w.isTrail()) {
                    assertEquals(w, t.surfaceAt(x0 + dx, z0 + dz, SurfaceKind.GRASS));
                }
            }
        }
    }

    @Test
    void neverUnderWaterAndCentresJoined() {
        TerrainSampler s = sampler(SEED);
        int size = 1024;
        ColumnSample[] c = s.sampleArea(-size / 2, -size / 2, size, size);
        int centre = 0;
        int lonely = 0;
        for (int z = 1; z < size - 1; z++) {
            for (int x = 1; x < size - 1; x++) {
                ColumnSample col = c[z * size + x];
                if (!col.surface().isTrail()) {
                    continue;
                }
                assertTrue(!col.hasWater(), "trail under water");
                if (col.surface().isTrailCentre()) {
                    centre++;
                    boolean joined = false;
                    for (int dz = -1; dz <= 1; dz++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            if ((dx != 0 || dz != 0) && c[(z + dz) * size + x + dx].surface().isTrailCentre()) {
                                joined = true;
                            }
                        }
                    }
                    lonely += joined ? 0 : 1;
                }
            }
        }
        assertTrue(centre > 0);
        // Only centre blocks that break into the edge stand alone.
        assertTrue(lonely < centre * 0.08, "lonely centre blocks: " + lonely + " of " + centre);
    }

    /** Whether a real water column is within {@code r} blocks of a column. */
    private static boolean waterColumnNear(TerrainSampler s, int x, int z, int r) {
        ColumnSample[] c = s.sampleArea(x - r, z - r, 2 * r + 1, 2 * r + 1);
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                if (dx * dx + dz * dz <= r * r && c[(dz + r) * (2 * r + 1) + dx + r].hasWater()) {
                    return true;
                }
            }
        }
        return false;
    }

    @Test
    void statistics() {
        TerrainSampler s = sampler(SEED);
        Trails trails = s.features().trails();
        int half = 2048;
        double c = TerrainSettings.DEFAULT.features().trails().cellSize();
        int n = 0;
        int forks = 0;
        int water = 0;
        int pondEnds = 0;
        int farEnds = 0;
        int[] lengths = new int[7];
        String pondTrail = null;
        double total = 0.0;
        for (int j = (int) Math.floor(-half / c); j < Math.ceil(half / c); j++) {
            for (int i = (int) Math.floor(-half / c); i < Math.ceil(half / c); i++) {
                for (Trails.Trail t : trails.cellTrails(i, j)) {
                    n++;
                    forks += t.fork() ? 1 : 0;
                    double len = t.length();
                    total += len;
                    lengths[Math.min(6, (int) (len / 50.0))]++;
                    int ex = t.xs()[t.xs().length - 1];
                    int ez = t.zs()[t.zs().length - 1];
                    if (t.endsAtWater()) {
                        if (waterColumnNear(s, ex, ez, 3)) {
                            water++;
                        } else {
                            farEnds++;
                        }
                        // Ponds: the end lies within a pond's reach.
                        for (double[] p : s.pondsIn(ex - 40, ez - 40, ex + 40, ez + 40)) {
                            if (Math.hypot(p[0] - ex, p[1] - ez) < p[2] * p[3] + 3.0) {
                                pondEnds++;
                                if (pondTrail == null && !t.fork()) {
                                    pondTrail = String.format("from (%d, %d) to (%d, %d), %.0f blocks, pond at (%.0f, %.0f)",
                                        t.xs()[0], t.zs()[0], ex, ez, len, p[0], p[1]);
                                }
                                break;
                            }
                        }
                    }
                }
            }
        }
        // Coverage over a sample of the area.
        int size = 1024;
        ColumnSample[] cols = s.sampleArea(-size / 2, -size / 2, size, size);
        int land = 0;
        int on = 0;
        for (ColumnSample col : cols) {
            if (!col.hasWater()) {
                land++;
                on += col.surface().isTrail() ? 1 : 0;
            }
        }
        System.out.printf("trails over 4096^2: %d lines (%d forks), %.0f blocks long in total, %d end at water (%d at ponds)%n",
            n, forks, total, water, pondEnds);
        System.out.printf("ends flagged at water with no water column within 3 blocks: %d%n", farEnds);
        System.out.printf("lengths by 50 blocks: %s%n", java.util.Arrays.toString(lengths));
        System.out.printf("coverage (1024^2 at the origin): %.2f%% of land%n", 100.0 * on / land);
        System.out.println("trail ending at a pond: " + pondTrail);
        assertTrue(farEnds <= water / 10, "ends flagged at water with no water column within 3: " + farEnds);
        assertTrue(n > 100 && n < 400, "trail count " + n);
        assertTrue(water > n * 0.5, "most trails end at water: " + water + " of " + n);
        List<Trails.Trail> none = trails.trailsIn(100000, 100000, 100000, 100000);
        assertNotNull(none);
    }
}

/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** Rock patches: determinism, chunk independence, water clearance, rock share, no lone blocks, counts. */
class RockPatchesTest {
    private static final long SEED = 12345L;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private static TerrainSampler sampler(long seed) {
        return new TerrainSampler(seed, TerrainSettings.DEFAULT);
    }

    /** A patch's columns on plain grass, with a one-block margin of null outside. */
    private static SurfaceKind[][] grid(RockPatches patches, RockPatches.Patch p, int[] origin) {
        int reach = (int) Math.ceil(p.r() * 1.4) + 3;
        int x0 = (int) Math.floor(p.x()) - reach;
        int z0 = (int) Math.floor(p.z()) - reach;
        int w = 2 * reach + 1;
        origin[0] = x0;
        origin[1] = z0;
        SurfaceKind[][] g = new SurfaceKind[w][w];
        for (int dz = 0; dz < w; dz++) {
            for (int dx = 0; dx < w; dx++) {
                g[dz][dx] = patches.surfaceAt(x0 + dx, z0 + dz, SurfaceKind.GRASS);
            }
        }
        return g;
    }

    private static boolean rock(SurfaceKind k) {
        return k != null && k.isRock();
    }

    @Test
    void deterministic() {
        RockPatches a = sampler(SEED).features().rockPatches();
        RockPatches b = sampler(SEED).features().rockPatches();
        assertEquals(a.patchesIn(-1024, -1024, 1023, 1023), b.patchesIn(-1024, -1024, 1023, 1023));
        for (RockPatches.Patch p : a.patchesIn(-512, -512, 511, 511)) {
            for (int z = (int) p.z() - 8; z <= (int) p.z() + 8; z++) {
                for (int x = (int) p.x() - 8; x <= (int) p.x() + 8; x++) {
                    assertEquals(a.surfaceAt(x, z, SurfaceKind.GRASS), b.surfaceAt(x, z, SurfaceKind.GRASS));
                }
            }
        }
    }

    /** The overlay of a chunk alone equals the overlay of a bigger area that holds it. */
    @Test
    void chunkIndependent() {
        TerrainSampler whole = sampler(SEED);
        List<RockPatches.Patch> found = whole.features().rockPatches().patchesIn(-1024, -1024, 1023, 1023);
        assertFalse(found.isEmpty());
        int checked = 0;
        for (RockPatches.Patch p : found) {
            if (checked++ >= 8) {
                break;
            }
            int cx = Math.floorDiv((int) Math.floor(p.x()), 16) * 16;
            int cz = Math.floorDiv((int) Math.floor(p.z()), 16) * 16;
            ColumnSample[] big = whole.sampleArea(cx - 16, cz - 16, 48, 48);
            for (int ox = -16; ox <= 16; ox += 16) {
                for (int oz = -16; oz <= 16; oz += 16) {
                    ColumnSample[] own = sampler(SEED).sampleArea(cx + ox, cz + oz, 16, 16);
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            assertEquals(big[(z + oz + 16) * 48 + x + ox + 16], own[z * 16 + x],
                                "column " + (cx + ox + x) + ", " + (cz + oz + z));
                        }
                    }
                }
            }
        }
    }

    /** No patch column (rock or patch grass) lies within the clearance of water. */
    @Test
    void keepClearOfWater() {
        TerrainSampler sampler = sampler(SEED);
        double clearance = TerrainSettings.DEFAULT.features().rockPatches().waterClearance();
        int reach = (int) Math.ceil(clearance);
        int patches = 0;
        for (RockPatches.Patch p : sampler.features().rockPatches().patchesIn(-1536, -1536, 1535, 1535)) {
            int r = (int) Math.ceil(p.r() * 1.4) + 2 + reach;
            int x0 = (int) Math.floor(p.x()) - r;
            int z0 = (int) Math.floor(p.z()) - r;
            int w = 2 * r + 1;
            ColumnSample[] area = sampler.sampleArea(x0, z0, w, w);
            for (int z = reach; z < w - reach; z++) {
                for (int x = reach; x < w - reach; x++) {
                    SurfaceKind k = area[z * w + x].surface();
                    if (!k.isRock() && !k.isPatchGrass()) {
                        continue;
                    }
                    patches++;
                    for (int dz = -reach; dz <= reach; dz++) {
                        for (int dx = -reach; dx <= reach; dx++) {
                            if (dx * dx + dz * dz <= clearance * clearance) {
                                assertFalse(area[(z + dz) * w + x + dx].hasWater(), "water within " + clearance + " of patch column " + (x0 + x) + ", " + (z0 + z));
                            }
                        }
                    }
                }
            }
        }
        assertTrue(patches > 0, "no patch columns reached the surface");
    }

    /**
     * The repository's own rule on generated land: no land column has all
     * its land neighbours on one other surface, around any patch.
     */
    @Test
    void noIsolatedSurfacesAroundPatches() {
        TerrainSampler sampler = sampler(SEED);
        int isolated = 0;
        int checked = 0;
        for (RockPatches.Patch p : sampler.features().rockPatches().patchesIn(-2048, -2048, 2047, 2047)) {
            int r = (int) Math.ceil(p.r() * 1.4) + 4;
            int x0 = (int) Math.floor(p.x()) - r;
            int z0 = (int) Math.floor(p.z()) - r;
            int w = 2 * r + 1;
            int n = ContourMetrics.isolatedSurfaces(sampler.sampleArea(x0, z0, w, w), w, w);
            if (n > 0 && isolated < 5) {
                System.out.println("Isolated surfaces near " + p);
            }
            isolated += n;
            checked++;
        }
        System.out.printf("Isolated surfaces around %d patches: %d%n", checked, isolated);
        assertEquals(0, isolated);
    }

    /** Rock share 30-60% per patch, densest in the middle, mossy toward the edge, no lone blocks. */
    @Test
    void shapeAndCounts() {
        TerrainSampler sampler = sampler(SEED);
        RockPatches patches = sampler.features().rockPatches();
        List<RockPatches.Patch> all = patches.patchesIn(-2048, -2048, 2047, 2047);
        int standAlone = 0;
        long covered = 0;
        long rockTotal = 0;
        long loneRock = 0;
        long loneMaterial = 0;
        long loneGrass = 0;
        double minShare = 1.0;
        double maxShare = 0.0;
        int outOfRange = 0;
        double innerRock = 0;
        double innerCount = 0;
        double outerRock = 0;
        double outerCount = 0;
        long mossInner = 0;
        long mossOuter = 0;
        Map<SurfaceKind, Long> kinds = new EnumMap<>(SurfaceKind.class);
        for (RockPatches.Patch p : all) {
            if (!p.aroundErratic()) {
                standAlone++;
            }
            int[] o = new int[2];
            SurfaceKind[][] g = grid(patches, p, o);
            int w = g.length;
            long cols = 0;
            long rock = 0;
            for (int z = 1; z < w - 1; z++) {
                for (int x = 1; x < w - 1; x++) {
                    SurfaceKind k = g[z][x];
                    if (k == null) {
                        continue;
                    }
                    cols++;
                    kinds.merge(k, 1L, Long::sum);
                    double d = Math.hypot(o[0] + x + 0.5 - p.x(), o[1] + z + 0.5 - p.z()) / p.r();
                    if (d < 0.5) {
                        innerCount++;
                    } else if (d > 0.75) {
                        outerCount++;
                    }
                    if (!k.isRock()) {
                        int same = 0;
                        int grass = 0;
                        for (int[] s : SIDES) {
                            SurfaceKind n = g[z + s[1]][x + s[0]];
                            if (!rock(n)) {
                                grass++;
                                if (n == k || (n == null && k == SurfaceKind.PATCH_GRASS)) {
                                    same++;
                                }
                            }
                        }
                        if (grass >= 3 && same == 0) {
                            if (loneGrass < 5) {
                                StringBuilder b = new StringBuilder();
                                for (int dz = -2; dz <= 2; dz++) {
                                    b.append(' ');
                                    for (int dx = -2; dx <= 2; dx++) {
                                        SurfaceKind n = z + dz >= 0 && z + dz < w && x + dx >= 0 && x + dx < w ? g[z + dz][x + dx] : null;
                                        b.append(n == null ? '.' : n.isRock() ? '#' : n == SurfaceKind.PATCH_SPARSE_GRASS ? ':' : ',');
                                    }
                                }
                                System.out.println("Lone grass at " + (o[0] + x) + ", " + (o[1] + z) + ":" + b);
                            }
                            loneGrass++;
                        }
                        continue;
                    }
                    rock++;
                    if (d < 0.5) {
                        innerRock++;
                        if (k == SurfaceKind.ROCK_MOSSY_COBBLESTONE) {
                            mossInner++;
                        }
                    } else if (d > 0.75) {
                        outerRock++;
                        if (k == SurfaceKind.ROCK_MOSSY_COBBLESTONE) {
                            mossOuter++;
                        }
                    }
                    int rockSides = 0;
                    SurfaceKind other = null;
                    boolean uniform = true;
                    for (int[] s : SIDES) {
                        SurfaceKind n = g[z + s[1]][x + s[0]];
                        if (rock(n)) {
                            rockSides++;
                            if (other == null) {
                                other = n;
                            } else if (other != n) {
                                uniform = false;
                            }
                        }
                    }
                    if (rockSides == 0) {
                        if (loneRock == 0) {
                            System.out.println("Lone rock at " + (o[0] + x) + ", " + (o[1] + z) + " in " + p);
                        }
                        loneRock++;
                    }
                    if (rockSides == 4 && uniform && other != k) {
                        loneMaterial++;
                    }
                }
            }
            covered += cols;
            rockTotal += rock;
            if (cols >= 12) {
                double share = rock / (double) cols;
                minShare = Math.min(minShare, share);
                maxShare = Math.max(maxShare, share);
                if (share < 0.25 || share > 0.65) {
                    outOfRange++;
                }
            }
        }
        double share = rockTotal / (double) covered;
        System.out.printf("Rock patches over 4096² (seed %d): %d (%d stand-alone, %d around erratics), %d columns (%.3f%% of the area)%n",
            SEED, all.size(), standAlone, all.size() - standAlone, covered, 100.0 * covered / (4096.0 * 4096.0));
        System.out.printf("Rock share %.3f overall, per patch %.3f-%.3f (%d of %d outside 25-65%%); inner %.2f, outer %.2f%n",
            share, minShare, maxShare, outOfRange, all.size(), innerRock / innerCount, outerRock / outerCount);
        System.out.printf("Mossy share of rock: inner %.2f, outer %.2f; columns %s%n",
            mossInner / Math.max(1.0, innerRock), mossOuter / Math.max(1.0, outerRock), kinds);
        System.out.printf("Lone rock %d, lone material %d, lone grass kind %d%n", loneRock, loneMaterial, loneGrass);
        assertTrue(share >= 0.3 && share <= 0.6, "rock share " + share);
        assertTrue(outOfRange <= all.size() / 10, outOfRange + " patches outside 25-65% rock");
        assertTrue(innerRock / innerCount > outerRock / outerCount, "not densest in the middle");
        assertTrue(mossOuter / Math.max(1.0, outerRock) > mossInner / Math.max(1.0, innerRock), "moss not toward the edges");
        assertEquals(0, loneRock, "lone rock blocks");
        assertEquals(0, loneMaterial, "lone material blocks");
        assertEquals(0, loneGrass, "lone grass blocks of one kind among the other");
        // One stand-alone patch per 100-200 blocks: 4096² holds about 420 to 1680.
        assertTrue(standAlone >= 400 && standAlone <= 1700, "stand-alone patches " + standAlone);
    }
}

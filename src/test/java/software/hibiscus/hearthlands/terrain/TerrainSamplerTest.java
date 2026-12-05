/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class TerrainSamplerTest {
    private static final long[] SEEDS = {12345L, -7L, 0x5EED_CAFEL};
    private static final int AREA = 768;

    private static TerrainSampler sampler(long seed) {
        return new TerrainSampler(seed, TerrainSettings.DEFAULT);
    }

    /** A test area centered on a river crossing, so rivers, banks and steps get covered. */
    private static int[] riverArea(TerrainSampler sampler) {
        for (int r = 0; r < 4000; r += 64) {
            for (int x = -r; x <= r; x += 64) {
                TerrainSampler.ChannelInfo info = sampler.riverInfo(x, r);
                if (Math.abs(info.distance()) < info.width()) {
                    return new int[] {x - AREA / 2, r - AREA / 2};
                }
            }
        }
        return new int[] {-AREA / 2, -AREA / 2};
    }

    @Test
    void sameSeedGivesIdenticalSamples() {
        for (long seed : SEEDS) {
            TerrainSampler a = sampler(seed);
            TerrainSampler b = sampler(seed);
            for (int i = 0; i < 4000; i++) {
                int x = (i * 7919) % 20000 - 10000;
                int z = (i * 104729) % 20000 - 10000;
                assertEquals(a.sample(x, z), b.sample(x, z), "seed " + seed + " at " + x + "," + z);
            }
        }
    }

    @Test
    void differentSeedsDiffer() {
        TerrainSampler a = sampler(1L);
        TerrainSampler b = sampler(2L);
        int differences = 0;
        for (int i = 0; i < 200; i++) {
            if (a.sample(i * 37, i * 53).height() != b.sample(i * 37, i * 53).height()) {
                differences++;
            }
        }
        assertTrue(differences > 100, "only " + differences + " columns differ");
    }

    @Test
    void chunkSampledAloneMatchesLargerArea() {
        for (long seed : SEEDS) {
            TerrainSampler big = sampler(seed);
            int[] origin = riverArea(big);
            int x0 = Math.floorDiv(origin[0], 16) * 16;
            int z0 = Math.floorDiv(origin[1], 16) * 16;
            int size = 256;
            ColumnSample[] area = big.sampleArea(x0, z0, size, size);
            for (int cz = 0; cz < size; cz += 16) {
                for (int cx = 0; cx < size; cx += 16) {
                    // A fresh sampler with empty caches, sampling just this chunk.
                    ColumnSample[] chunk = sampler(seed).sampleArea(x0 + cx, z0 + cz, 16, 16);
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            assertEquals(area[(cz + z) * size + cx + x], chunk[z * 16 + x]);
                        }
                    }
                }
            }
            // Single-column sampling agrees with area sampling too.
            for (int i = 0; i < 500; i++) {
                int x = (i * 31) % size;
                int z = (i * 17) % size;
                assertEquals(area[z * size + x], big.sample(x0 + x, z0 + z));
            }
        }
    }

    @Test
    void waterIsContained() {
        for (long seed : SEEDS) {
            TerrainSampler sampler = sampler(seed);
            int[] o = riverArea(sampler);
            ColumnSample[] area = sampler.sampleArea(o[0], o[1], AREA, AREA);
            List<String> failures = new ArrayList<>();
            int water = 0;
            for (int z = 1; z < AREA - 1; z++) {
                for (int x = 1; x < AREA - 1; x++) {
                    ColumnSample c = area[z * AREA + x];
                    if (!c.hasWater()) {
                        continue;
                    }
                    water++;
                    assertTrue(c.height() < c.waterLevel(), "water column without depth");
                    for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        ColumnSample n = area[(z + d[1]) * AREA + x + d[0]];
                        // Flush is enough: water only spreads sideways into air at its own level.
                        if (!n.hasWater() && n.height() < c.waterLevel()) {
                            failures.add((o[0] + x) + "," + (o[1] + z) + " " + c + " next to " + n);
                        } else if (n.hasWater() && Math.abs(n.waterLevel() - c.waterLevel()) > 2) {
                            failures.add("step > 2 at " + (o[0] + x) + "," + (o[1] + z));
                        }
                    }
                }
            }
            assertTrue(water > 0, "test area for seed " + seed + " has no water");
            assertTrue(failures.isEmpty(), failures.size() + " containment failures, e.g. " + failures.subList(0, Math.min(5, failures.size())));
        }
    }

    @Test
    void noCliffsOnLand() {
        for (long seed : SEEDS) {
            TerrainSampler sampler = sampler(seed);
            int[] o = riverArea(sampler);
            ColumnSample[] area = sampler.sampleArea(o[0], o[1], AREA, AREA);
            List<String> failures = new ArrayList<>();
            for (int z = 0; z < AREA; z++) {
                for (int x = 0; x < AREA; x++) {
                    ColumnSample c = area[z * AREA + x];
                    for (int[] d : new int[][] {{1, 0}, {0, 1}}) {
                        if (x + d[0] >= AREA || z + d[1] >= AREA) {
                            continue;
                        }
                        ColumnSample n = area[(z + d[1]) * AREA + x + d[0]];
                        int diff = Math.abs(c.height() - n.height());
                        if (!c.hasWater() && !n.hasWater() && diff > 1) {
                            failures.add((o[0] + x) + "," + (o[1] + z) + " " + c + " vs " + n);
                        }
                    }
                }
            }
            assertTrue(failures.isEmpty(), failures.size() + " cliffs, e.g. " + failures.subList(0, Math.min(5, failures.size())));
        }
    }

    @Test
    void baseLayerIsSmooth() {
        TerrainSampler sampler = sampler(SEEDS[0]);
        TerrainSettings.Base base = TerrainSettings.DEFAULT.base();
        for (int i = 0; i < 20000; i++) {
            int x = (i * 7919) % 40000 - 20000;
            int z = (i * 104729) % 40000 - 20000;
            double h = sampler.baseHeight(x, z);
            assertTrue(h >= base.minHeight() && h <= base.maxHeight());
            assertTrue(Math.abs(sampler.baseHeight(x + 12, z) - h) <= 1.0);
            assertTrue(Math.abs(sampler.baseHeight(x, z + 12) - h) <= 1.0);
        }
    }

    /**
     * Land meets water gently: a column next to water is flush with it or one
     * block above, except at tagged cut banks (at most two). One block
     * further out it is at most two above. The first water column is one
     * block deep.
     */
    @Test
    void shorelinesSlopeIntoTheWater() {
        for (long seed : SEEDS) {
            TerrainSampler sampler = sampler(seed);
            int[] o = riverArea(sampler);
            ColumnSample[] area = sampler.sampleArea(o[0], o[1], AREA, AREA);
            List<String> failures = new ArrayList<>();
            int shore = 0;
            int flush = 0;
            int edges = 0;
            int shallowEdges = 0;
            for (int z = 2; z < AREA - 2; z++) {
                for (int x = 2; x < AREA - 2; x++) {
                    ColumnSample c = area[z * AREA + x];
                    if (c.hasWater()) {
                        if (touches(area, x, z, false)) {
                            edges++;
                            shallowEdges += c.waterLevel() - c.height() == 1 ? 1 : 0;
                        }
                        continue;
                    }
                    int level = waterLevelNear(area, x, z, 1);
                    if (level != ColumnSample.NO_WATER) {
                        shore++;
                        int drop = c.height() - level;
                        flush += drop == 0 ? 1 : 0;
                        if (drop > (c.surface() == SurfaceKind.CUT_BANK ? 2 : 1)) {
                            failures.add((o[0] + x) + "," + (o[1] + z) + " drops " + drop + " into water: " + c);
                        }
                    } else {
                        level = waterLevelNear(area, x, z, 2);
                        if (level != ColumnSample.NO_WATER && c.height() - level > 3) {
                            failures.add((o[0] + x) + "," + (o[1] + z) + " rises " + (c.height() - level) + " two blocks from water");
                        }
                    }
                }
            }
            assertTrue(shore > 0, "no shoreline in the test area for seed " + seed);
            assertTrue(flush > shore * 0.8, "only " + flush + " of " + shore + " shore columns are flush with the water");
            assertTrue(shallowEdges > edges * 0.9, "only " + shallowEdges + " of " + edges + " edge water columns are 1 deep");
            // A meander neck or a creek joining a river can leave a rare extra block between two levels.
            assertTrue(failures.size() <= shore / 2000, failures.size() + " steep shore columns, e.g. " + failures.subList(0, Math.min(5, failures.size())));
        }
    }

    /** Whether a column has a 4-neighbor that is water ({@code water}) or land. */
    private static boolean touches(ColumnSample[] area, int x, int z, boolean water) {
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            if (area[(z + d[1]) * AREA + x + d[0]].hasWater() == water) {
                return true;
            }
        }
        return false;
    }

    /** Highest water level among columns exactly {@code reach} blocks away (Manhattan), or NO_WATER. */
    private static int waterLevelNear(ColumnSample[] area, int x, int z, int reach) {
        int level = ColumnSample.NO_WATER;
        for (int dz = -reach; dz <= reach; dz++) {
            int dx = reach - Math.abs(dz);
            for (int sx : dx == 0 ? new int[] {0} : new int[] {-dx, dx}) {
                ColumnSample n = area[(z + dz) * AREA + x + sx];
                if (n.hasWater()) {
                    level = Math.max(level, n.waterLevel());
                }
            }
        }
        return level;
    }

    /**
     * 1-block ledges must not run in long straight lines. Before contour
     * dithering the longest straight run in 1024x1024 blocks was 35 to 42
     * blocks, with about 0.35% of all runs longer than 12.
     */
    @Test
    void ledgesAreNotLongStraightLines() {
        for (long seed : SEEDS) {
            TerrainSampler sampler = sampler(seed);
            int[] o = riverArea(sampler);
            ColumnSample[] area = sampler.sampleArea(o[0] - 128, o[1] - 128, 1024, 1024);
            ContourMetrics.Result result = ContourMetrics.measure(area, 1024, 1024);
            assertTrue(result.longest() <= 28, "seed " + seed + ": " + result);
            assertTrue(result.over12() <= result.runs() * 0.0005, "seed " + seed + ": " + result);
            assertTrue(ContourMetrics.specklePercent(heights(area), 1024, 1024) < 0.02, "seed " + seed + ": too many single-block bumps");
        }
    }

    private static int[] heights(ColumnSample[] area) {
        int[] h = new int[area.length];
        for (int i = 0; i < area.length; i++) {
            h[i] = area[i].hasWater() ? ContourMetrics.WATER : area[i].height();
        }
        return h;
    }

    /**
     * The riparian biome rule: deterministic, always true right at the
     * water, never true well away from it.
     */
    @Test
    void riparianZoneFollowsTheWater() {
        TerrainSampler a = sampler(SEEDS[0]);
        TerrainSampler b = sampler(SEEDS[0]);
        int[] o = riverArea(a);
        ColumnSample[] area = a.sampleArea(o[0], o[1], 256, 256);
        int water = 0;
        int far = 0;
        for (int z = 0; z < 256; z += 2) {
            for (int x = 0; x < 256; x += 2) {
                int wx = o[0] + x;
                int wz = o[1] + z;
                boolean near = a.nearWater(wx, wz, 8.0);
                assertEquals(near, b.nearWater(wx, wz, 8.0));
                if (area[z * 256 + x].hasWater()) {
                    water++;
                    assertTrue(near, "water column " + wx + "," + wz + " is not riparian");
                } else if (a.waterDistance(wx, wz) > 14.0) {
                    far++;
                    assertFalse(near, wx + "," + wz + " is riparian far from water");
                }
            }
        }
        assertTrue(water > 0 && far > 0);
    }

    @Test
    void allWaterTypesAppear() {
        TerrainSampler sampler = sampler(SEEDS[0]);
        assertFalse(sampler.oxbowsIn(-4096, -4096, 4096, 4096).isEmpty(), "no oxbows");
        assertFalse(sampler.pondsIn(-2048, -2048, 2048, 2048).isEmpty(), "no ponds");
        boolean[] seen = new boolean[WaterType.values().length];
        ColumnSample[] area = sampler.sampleArea(-1024, -1024, 2048, 2048);
        for (ColumnSample c : area) {
            seen[c.waterType().ordinal()] = true;
        }
        assertTrue(seen[WaterType.RIVER.ordinal()], "no river");
        assertTrue(seen[WaterType.CREEK.ordinal()], "no creek");
        assertTrue(seen[WaterType.POND.ordinal()], "no pond");
        assertNotEquals(0, sampler.oxbowsIn(-4096, -4096, 4096, 4096).size());
    }
}

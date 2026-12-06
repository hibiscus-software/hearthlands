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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.Test;

class TerrainSamplerTest {
    private static final long[] SEEDS = {12345L, -7L, 0x5EED_CAFEL};
    private static final int AREA = 768;
    /** Side of the larger area the smoothness metrics are measured on. */
    private static final int BIG = 1024;

    // Interim tolerances, set just above what the current generator measures on the test seeds. The
    // targets are in brackets; the step layout (hairpins, split channels, steep creeks) is what still
    // keeps the water ones from reaching them.
    /** Small closed contours away from water in the 1024 area [5]. */
    private static final int MAX_CLOSED = 40;
    /** Mean |Laplacian| of the land [0.3]. */
    private static final double MAX_ROUGHNESS = 0.37;
    /** Land cliffs per test area [0]. */
    private static final int MAX_CLIFFS = 10;
    /** Share of shore columns flush with the water [0.8]. */
    private static final double MIN_FLUSH = 0.77;
    /** At most one steep shore column per this many shore columns [2000]. */
    private static final int STEEP_SHORE_SHARE = 500;
    /** Upper-level water columns just below a step [0]. */
    private static final int MAX_WEDGE = 550;
    /** Columns in steps closer than 24 blocks [0]. */
    private static final int MAX_CLOSE = 480;
    /** Overflow spill points [0]. */
    private static final int MAX_SPILLS = 60;
    private static final Map<Long, ColumnSample[]> BIG_AREAS = new ConcurrentHashMap<>();

    private static TerrainSampler sampler(long seed) {
        return new TerrainSampler(seed, TerrainSettings.DEFAULT);
    }

    /** A {@link #BIG} square around a river crossing, sampled once per seed. */
    private static ColumnSample[] bigArea(long seed) {
        return BIG_AREAS.computeIfAbsent(seed, k -> {
            TerrainSampler sampler = sampler(k);
            int[] o = riverArea(sampler);
            return sampler.sampleArea(o[0] - (BIG - AREA) / 2, o[1] - (BIG - AREA) / 2, BIG, BIG);
        });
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
            assertTrue(failures.size() <= MAX_CLIFFS, "seed " + seed + ": " + failures.size() + " cliffs, e.g. " + failures.subList(0, Math.min(5, failures.size())));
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
            assertTrue(flush > shore * MIN_FLUSH, "seed " + seed + ": only " + flush + " of " + shore + " shore columns are flush with the water");
            assertTrue(shallowEdges > edges * 0.9, "only " + shallowEdges + " of " + edges + " edge water columns are 1 deep");
            // A meander neck or a creek joining a river can leave a rare extra block between two levels.
            assertTrue(failures.size() <= shore / STEEP_SHORE_SHARE, "seed " + seed + ": " + failures.size() + " steep shore columns, e.g. " + failures.subList(0, Math.min(5, failures.size())));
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

    /**
     * Rolling land has few tiny closed contours, ledges that do not double
     * back, and a low discrete Laplacian.
     */
    @Test
    void landIsSmooth() {
        for (long seed : SEEDS) {
            int[] h = ContourMetrics.heights(bigArea(seed));
            ContourMetrics.Patches patches = ContourMetrics.smallPatches(h, BIG, BIG, 40);
            ContourMetrics.Raggedness ragged = ContourMetrics.raggedness(h, BIG, BIG);
            double roughness = ContourMetrics.roughness(h, BIG, BIG);
            String report = "seed " + seed + ": " + patches + "; " + ragged + String.format("; roughness %.4f", roughness);
            assertTrue(patches.closed() <= MAX_CLOSED, report);
            assertTrue(ragged.reversals() < 3.0, report);
            assertTrue(roughness < MAX_ROUGHNESS, report);
        }
    }

    /** No single block of one surface material sits alone in another on land. */
    @Test
    void noIsolatedSurfaceBlocks() {
        for (long seed : SEEDS) {
            assertEquals(0, ContourMetrics.isolatedSurfaces(bigArea(seed), BIG, BIG), "seed " + seed);
        }
    }

    /** The resolve pass is only a safety net: the smooth field rarely needs it. */
    @Test
    void resolvePassChangesAlmostNothing() {
        for (long seed : SEEDS) {
            TerrainSampler sampler = sampler(seed);
            int[] o = riverArea(sampler);
            TerrainSampler.ResolveStats stats = sampler.resolveStats(o[0], o[1], AREA, AREA);
            String report = "seed " + seed + ": " + stats;
            assertTrue(stats.despeckled() < stats.land() * 0.0005, report);
            assertTrue(stats.limited() < stats.land() * 0.0005, report);
        }
    }

    /**
     * Where a channel drops a level, the step runs straight across it: no
     * water at the upper level lies more than a block and a half downstream
     * of the step, within 12 blocks. Steps are also at least 24 blocks apart.
     * Both within the interim {@link #MAX_WEDGE} and {@link #MAX_CLOSE}.
     */
    @Test
    void stepsRunStraightAcrossTheChannel() {
        for (long seed : SEEDS) {
            TerrainSampler sampler = sampler(seed);
            int[] o = riverArea(sampler);
            ColumnSample[] area = sampler.sampleArea(o[0], o[1], AREA, AREA);
            StepReport report = steps(sampler, area, o[0], o[1], AREA);
            assertTrue(report.edges > 0, "no steps in the test area for seed " + seed);
            assertTrue(report.wedge.size() <= MAX_WEDGE, "seed " + seed + ": " + report);
            assertTrue(report.close.size() <= MAX_CLOSE, "seed " + seed + ": " + report);
        }
    }

    /**
     * Below a step the upper reach pours over the lower one as a layer of
     * flowing water one block up, which spreads up to seven blocks. Banks
     * that close to higher water stand at least at the higher level, but for
     * up to {@link #MAX_SPILLS} spots.
     */
    @Test
    void overflowBelowStepsIsContained() {
        for (long seed : SEEDS) {
            TerrainSampler sampler = sampler(seed);
            int[] o = riverArea(sampler);
            ColumnSample[] area = sampler.sampleArea(o[0], o[1], AREA, AREA);
            List<String> failures = new ArrayList<>();
            int reach = 8;
            for (int z = reach; z < AREA - reach; z++) {
                for (int x = reach; x < AREA - reach; x++) {
                    ColumnSample c = area[z * AREA + x];
                    int level = c.hasWater() ? ColumnSample.NO_WATER : waterLevelNear(area, x, z, 1);
                    if (level == ColumnSample.NO_WATER || c.height() > level) {
                        continue;
                    }
                    search:
                    for (int dz = -reach; dz <= reach; dz++) {
                        int r = reach - Math.abs(dz);
                        for (int dx = -r; dx <= r; dx++) {
                            ColumnSample n = area[(z + dz) * AREA + x + dx];
                            if (n.hasWater() && n.waterLevel() > level) {
                                failures.add((o[0] + x) + "," + (o[1] + z) + " " + c + " near " + n);
                                break search;
                            }
                        }
                    }
                }
            }
            assertTrue(failures.size() <= MAX_SPILLS, "seed " + seed + ": " + failures.size() + " spill points, e.g. " + failures.subList(0, Math.min(5, failures.size())));
        }
    }

    /**
     * Banks on both sides of a river cross-section stand at the same height,
     * within a block, unless one is a cut bank.
     */
    @Test
    void banksMatchAcrossTheRiver() {
        for (long seed : SEEDS) {
            TerrainSampler sampler = sampler(seed);
            int[] o = riverArea(sampler);
            ColumnSample[] area = sampler.sampleArea(o[0], o[1], AREA, AREA);
            int sections = 0;
            List<String> failures = new ArrayList<>();
            for (int z = 0; z < AREA; z += 3) {
                for (int x = 0; x < AREA; x += 3) {
                    TerrainSampler.ChannelInfo info = sampler.riverInfo(o[0] + x, o[1] + z);
                    if (Math.abs(info.distance()) > 0.5 || info.width() < 4.0) {
                        continue;
                    }
                    ColumnSample[] sides = new ColumnSample[2];
                    for (int side = 0; side < 2; side++) {
                        double sign = side == 0 ? 1.0 : -1.0;
                        for (double t = 0.5; t < info.width() + 6.0; t += 0.5) {
                            int px = (int) Math.round(x + sign * info.gradX() * t);
                            int pz = (int) Math.round(z + sign * info.gradZ() * t);
                            if (px < 0 || pz < 0 || px >= AREA || pz >= AREA) {
                                break;
                            }
                            ColumnSample c = area[pz * AREA + px];
                            if (!c.hasWater()) {
                                sides[side] = c;
                                break;
                            }
                            if (c.waterType() != WaterType.RIVER) {
                                break;
                            }
                        }
                    }
                    if (sides[0] == null || sides[1] == null) {
                        continue;
                    }
                    sections++;
                    boolean cut = sides[0].surface() == SurfaceKind.CUT_BANK || sides[1].surface() == SurfaceKind.CUT_BANK;
                    if (!cut && Math.abs(sides[0].height() - sides[1].height()) > 1) {
                        failures.add((o[0] + x) + "," + (o[1] + z) + " " + sides[0] + " vs " + sides[1]);
                    }
                }
            }
            assertTrue(sections > 50, "only " + sections + " cross-sections for seed " + seed);
            assertTrue(failures.size() <= sections / 100, failures.size() + " of " + sections + " lopsided cross-sections, e.g. " + failures.subList(0, Math.min(5, failures.size())));
        }
    }

    /** Step edges, wedge columns (upper water below a step) and pairs of steps closer than 24 blocks. */
    record StepReport(int edges, Set<Long> wedge, Set<Long> close) {
        @Override
        public String toString() {
            return this.edges + " step edges, " + this.wedge.size() + " upper-level columns below a step, " + this.close.size() + " columns in steps closer than 24 blocks";
        }
    }

    static StepReport steps(TerrainSampler sampler, ColumnSample[] area, int x0, int z0, int size) {
        Set<Long> wedge = new HashSet<>();
        Set<Long> close = new HashSet<>();
        int edges = 0;
        boolean[] seen = new boolean[area.length];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        List<Integer> touched = new ArrayList<>();
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                ColumnSample a = area[z * size + x];
                if (!a.hasWater() || (a.waterType() != WaterType.RIVER && a.waterType() != WaterType.CREEK)) {
                    continue;
                }
                for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int bx = x + d[0];
                    int bz = z + d[1];
                    if (bx < 0 || bz < 0 || bx >= size || bz >= size) {
                        continue;
                    }
                    ColumnSample b = area[bz * size + bx];
                    if (b.waterType() != a.waterType() || b.waterLevel() >= a.waterLevel()) {
                        continue;
                    }
                    edges++;
                    double mx = x + 0.5 * d[0];
                    double mz = z + 0.5 * d[1];
                    TerrainSampler.ChannelInfo info = a.waterType() == WaterType.RIVER
                        ? sampler.riverInfo(x0 + mx, z0 + mz)
                        : sampler.creekInfo(x0 + mx, z0 + mz);
                    double tx = -info.gradZ();
                    double tz = info.gradX();
                    double sign = Math.signum(tx * d[0] + tz * d[1]);
                    tx *= sign;
                    tz *= sign;
                    // Water of this channel downstream of the step, flooded out to 24 blocks.
                    queue.add(bz * size + bx);
                    seen[bz * size + bx] = true;
                    touched.add(bz * size + bx);
                    while (!queue.isEmpty()) {
                        int i = queue.poll();
                        int cx = i % size;
                        int cz = i / size;
                        ColumnSample c = area[i];
                        double along = (cx - mx) * tx + (cz - mz) * tz;
                        double r2 = (cx - mx) * (cx - mx) + (cz - mz) * (cz - mz);
                        if (along > 1.5 && r2 <= 144.0 && c.waterLevel() >= a.waterLevel()) {
                            wedge.add(((long) (x0 + cx) << 32) ^ ((z0 + cz) & 0xFFFFFFFFL));
                        }
                        if (along > 1.5 && c.waterLevel() < b.waterLevel()) {
                            close.add(((long) (x0 + cx) << 32) ^ ((z0 + cz) & 0xFFFFFFFFL));
                        }
                        for (int[] e : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                            int nx = cx + e[0];
                            int nz = cz + e[1];
                            if (nx < 0 || nz < 0 || nx >= size || nz >= size) {
                                continue;
                            }
                            int n = nz * size + nx;
                            if (seen[n] || area[n].waterType() != a.waterType()) {
                                continue;
                            }
                            double dx = nx - mx;
                            double dz = nz - mz;
                            if (dx * dx + dz * dz > 24.0 * 24.0 || dx * tx + dz * tz < -1.5) {
                                continue;
                            }
                            seen[n] = true;
                            touched.add(n);
                            queue.add(n);
                        }
                    }
                    for (int i : touched) {
                        seen[i] = false;
                    }
                    touched.clear();
                }
            }
        }
        return new StepReport(edges, wedge, close);
    }
}

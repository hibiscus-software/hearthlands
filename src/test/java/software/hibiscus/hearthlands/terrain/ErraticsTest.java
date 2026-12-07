/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** Glacial erratics: determinism, chunk independence, water clearance, shape and counts. */
class ErraticsTest {
    private static final long SEED = 12345L;

    private static TerrainSampler sampler(long seed) {
        return new TerrainSampler(seed, TerrainSettings.DEFAULT);
    }

    /** Ground heights from single-column samples, cached. */
    private static java.util.function.IntBinaryOperator ground(TerrainSampler sampler) {
        Map<Long, Integer> cache = new HashMap<>();
        return (x, z) -> cache.computeIfAbsent(((long) x << 32) ^ (z & 0xFFFFFFFFL), k -> sampler.sample(x, z).height());
    }

    private static Set<String> blocks(Erratics erratics, Erratics.Erratic e, java.util.function.IntBinaryOperator ground) {
        Set<String> out = new HashSet<>();
        erratics.blocks(e, ground, (x, y, z, m) -> out.add(x + "," + y + "," + z + "," + m));
        return out;
    }

    @Test
    void deterministic() {
        Erratics a = sampler(SEED).features().erratics();
        Erratics b = sampler(SEED).features().erratics();
        assertEquals(a.in(-1024, -1024, 1023, 1023), b.in(-1024, -1024, 1023, 1023));
        // Queried in another order, through a different cache state.
        List<Erratics.Erratic> pieces = new ArrayList<>();
        for (int z = 768; z >= -1024; z -= 256) {
            for (int x = 768; x >= -1024; x -= 256) {
                for (Erratics.Erratic e : b.in(x, z, x + 255, z + 255)) {
                    if (!pieces.contains(e)) {
                        pieces.add(e);
                    }
                }
            }
        }
        assertEquals(new HashSet<>(a.in(-1024, -1024, 1023, 1023)), new HashSet<>(pieces));
    }

    /**
     * A large erratic's blocks, built chunk by chunk the way the generator
     * does (heights from the chunk's own sample inside it, single columns
     * outside), are exactly the whole boulder.
     */
    @Test
    void largeErraticsAreChunkIndependent() {
        TerrainSampler sampler = sampler(SEED);
        Erratics erratics = sampler.features().erratics();
        List<Erratics.Erratic> large = erratics.in(-4096, -4096, 4095, 4095).stream().filter(e -> e.size() == Erratics.Size.LARGE).limit(6).toList();
        assertFalse(large.isEmpty(), "no large erratics");
        int crossing = 0;
        for (Erratics.Erratic e : large) {
            Set<String> whole = blocks(erratics, e, ground(sampler));
            assertFalse(whole.isEmpty());
            Set<String> pieced = new HashSet<>();
            int cx0 = Math.floorDiv((int) Math.floor(e.x() - e.radius()), 16);
            int cx1 = Math.floorDiv((int) Math.floor(e.x() + e.radius()), 16);
            int cz0 = Math.floorDiv((int) Math.floor(e.z() - e.radius()), 16);
            int cz1 = Math.floorDiv((int) Math.floor(e.z() + e.radius()), 16);
            if (cx1 > cx0 || cz1 > cz0) {
                crossing++;
            }
            for (int cz = cz0; cz <= cz1; cz++) {
                for (int cx = cx0; cx <= cx1; cx++) {
                    int x0 = cx * 16;
                    int z0 = cz * 16;
                    // A fresh sampler per chunk: nothing cached from the other chunks.
                    TerrainSampler own = sampler(SEED);
                    Erratics ownErratics = own.features().erratics();
                    ColumnSample[] area = own.sampleArea(x0, z0, 16, 16);
                    for (Erratics.Erratic f : ownErratics.in(x0, z0, x0 + 15, z0 + 15)) {
                        if (!f.equals(e)) {
                            continue;
                        }
                        ownErratics.blocks(f, (x, z) -> x >= x0 && x < x0 + 16 && z >= z0 && z < z0 + 16
                            ? area[(z - z0) * 16 + x - x0].height() : own.sample(x, z).height(), (x, y, z, m) -> {
                            if (x >= x0 && x < x0 + 16 && z >= z0 && z < z0 + 16) {
                                pieced.add(x + "," + y + "," + z + "," + m);
                            }
                        });
                    }
                }
            }
            assertEquals(whole, pieced, "erratic at " + e.x() + ", " + e.z());
        }
        assertTrue(crossing > 0, "no large erratic crossed a chunk border");
    }

    /** No erratic block column is in water or within the clearance of it. */
    @Test
    void keepClearOfWater() {
        TerrainSampler sampler = sampler(SEED);
        Erratics erratics = sampler.features().erratics();
        double clearance = TerrainSettings.DEFAULT.features().erratics().waterClearance();
        int reach = (int) Math.ceil(clearance);
        for (Erratics.Erratic e : erratics.in(-2048, -2048, 2047, 2047)) {
            int x0 = (int) Math.floor(e.x() - e.radius()) - reach;
            int z0 = (int) Math.floor(e.z() - e.radius()) - reach;
            int w = (int) Math.ceil(2 * e.radius()) + 2 * reach + 2;
            ColumnSample[] area = sampler.sampleArea(x0, z0, w, w);
            Set<Long> columns = new HashSet<>();
            erratics.blocks(e, (x, z) -> area[(z - z0) * w + x - x0].height(), (x, y, z, m) -> columns.add(((long) x << 32) ^ (z & 0xFFFFFFFFL)));
            for (long key : columns) {
                int x = (int) (key >> 32);
                int z = (int) key;
                for (int dz = -reach; dz <= reach; dz++) {
                    for (int dx = -reach; dx <= reach; dx++) {
                        if (dx * dx + dz * dz <= clearance * clearance) {
                            assertFalse(area[(z + dz - z0) * w + x + dx - x0].hasWater(), "water within " + clearance + " of erratic at " + x + ", " + z);
                        }
                    }
                }
            }
        }
    }

    /** Sizes above ground, sunk depth, moss on top and north, and counts over 4096². */
    @Test
    void shapesAndCounts() {
        TerrainSampler sampler = sampler(SEED);
        Erratics erratics = sampler.features().erratics();
        RockPatches patches = sampler.features().rockPatches();
        List<Erratics.Erratic> all = erratics.in(-2048, -2048, 2047, 2047);
        Map<Erratics.Size, Integer> sizes = new EnumMap<>(Erratics.Size.class);
        Map<Erratics.Material, Integer> materials = new EnumMap<>(Erratics.Material.class);
        Map<String, Integer> groups = new HashMap<>();
        double cell = TerrainSettings.DEFAULT.features().erratics().cellSize();
        int withPatch = 0;
        String largeWithPatch = null;
        int mossTop = 0;
        int tops = 0;
        for (Erratics.Erratic e : all) {
            sizes.merge(e.size(), 1, Integer::sum);
            groups.merge(Math.floorDiv((int) e.x(), (int) cell) + "," + Math.floorDiv((int) e.z(), (int) cell), 1, Integer::sum);
            if (e.patch()) {
                withPatch++;
            }
            var ground = ground(sampler);
            Map<Long, int[]> span = new HashMap<>();
            erratics.blocks(e, ground, (x, y, z, m) -> {
                materials.merge(m, 1, Integer::sum);
                span.merge(((long) x << 32) ^ (z & 0xFFFFFFFFL), new int[] {y, y, m == Erratics.Material.MOSSY_COBBLESTONE ? 1 : 0},
                    (a, b) -> b[1] > a[1] ? new int[] {Math.min(a[0], b[0]), b[1], b[2]} : new int[] {Math.min(a[0], b[0]), a[1], a[2]});
            });
            int g0 = ground.applyAsInt((int) Math.floor(e.x()), (int) Math.floor(e.z()));
            int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE, top = Integer.MIN_VALUE;
            for (Map.Entry<Long, int[]> s : span.entrySet()) {
                int x = (int) (s.getKey() >> 32);
                int z = (int) (long) s.getKey();
                if (s.getValue()[1] > ground.applyAsInt(x, z)) {
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minZ = Math.min(minZ, z);
                    maxZ = Math.max(maxZ, z);
                }
                top = Math.max(top, s.getValue()[1]);
                tops++;
                mossTop += s.getValue()[2];
            }
            int wide = Math.max(maxX - minX, maxZ - minZ) + 1;
            int high = top - g0;
            // Nominal widths 1-2, 2-3, 4-6 and 7-10, with up to two blocks of noise distortion.
            int[][] range = {{1, 3, 1, 1}, {1, 5, 1, 3}, {2, 8, 1, 4}, {5, 13, 2, 7}};
            int[] r = range[e.size().ordinal()];
            assertTrue(wide >= r[0] && wide <= r[1], e.size() + " width " + wide + " at " + e.x() + ", " + e.z());
            assertTrue(high >= r[2] && high <= r[3] + 1, e.size() + " height " + high + " at " + e.x() + ", " + e.z());
            if (e.size() == Erratics.Size.LARGE && e.patch() && largeWithPatch == null) {
                Erratics.Erratic f = e;
                long rock = 0;
                for (int z = (int) f.z() - 12; z <= (int) f.z() + 12; z++) {
                    for (int x = (int) f.x() - 12; x <= (int) f.x() + 12; x++) {
                        if (patches.surfaceAt(x, z, SurfaceKind.GRASS) != null) {
                            rock++;
                        }
                    }
                }
                if (rock > 0) {
                    largeWithPatch = Math.round(f.x()) + ", " + g0 + ", " + Math.round(f.z()) + " (patch columns " + rock + ")";
                }
            }
        }
        long grouped = groups.values().stream().filter(n -> n > 1).count();
        System.out.printf("Erratics over 4096² (seed %d): %d (%s), %d groups of 2-4, %d with a rock patch%n", SEED, all.size(), sizes, grouped, withPatch);
        System.out.printf("Erratic blocks: %s; mossy on %d of %d column tops%n", materials, mossTop, tops);
        System.out.println("Large erratic with a rock patch: " + largeWithPatch);
        int total = all.size();
        assertTrue(total > 0);
        // Scattered tiny and small stones outnumber the boulders; a few are large.
        double tiny = sizes.getOrDefault(Erratics.Size.TINY, 0) / (double) total;
        double large = sizes.getOrDefault(Erratics.Size.LARGE, 0) / (double) total;
        assertTrue(tiny > 0.3 && tiny < 0.8, "tiny share " + tiny);
        assertTrue(large > 0.005 && large < 0.1, "large share " + large);
        // Boulders: one spot per 100-200 blocks; with the scattered stones, one rock per 40-80 blocks.
        long boulders = all.stream().filter(e -> e.size() == Erratics.Size.MEDIUM || e.size() == Erratics.Size.LARGE).count();
        assertTrue(boulders >= 300 && boulders <= 1700, "boulders " + boulders);
        assertTrue(total >= 2600 && total <= 10500, "rocks " + total);
        assertTrue(largeWithPatch != null);
    }
}

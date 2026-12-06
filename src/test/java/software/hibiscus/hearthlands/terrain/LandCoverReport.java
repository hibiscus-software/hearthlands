/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.stream.IntStream;

/**
 * Land plant cover over an area against the Handoff 05 targets, and places
 * to look at in game. Arguments: seed centerX centerZ size.
 */
public final class LandCoverReport {
    private static final int TILE = 128;

    private LandCoverReport() {
    }

    public static void main(String[] args) {
        long seed = Long.parseLong(args[0]);
        int cx = Integer.parseInt(args[1]);
        int cz = Integer.parseInt(args[2]);
        int size = Integer.parseInt(args[3]);
        int x0 = cx - size / 2;
        int z0 = cz - size / 2;
        LandPlants plants = new LandPlants(new AquaticPlants(new TerrainSampler(seed, TerrainSettings.DEFAULT)));
        int kinds = LandPlantKind.values().length;
        AtomicLongArray counts = new AtomicLongArray(kinds + 1);
        short[] code = new short[size * size];
        boolean[] pondNear = new boolean[size * size];
        int tiles = size / TILE;
        long start = System.nanoTime();
        IntStream.range(0, tiles * tiles).parallel().forEach(t -> {
            int tx = (t % tiles) * TILE;
            int tz = (t / tiles) * TILE;
            int m = 13;
            int w = TILE + 2 * m;
            ColumnSample[] c = plants.sampler().sampleArea(x0 + tx - m, z0 + tz - m, w, w);
            LandPlants.Decoration d = plants.decorate(x0 + tx, z0 + tz, TILE, TILE);
            for (int dz = 0; dz < TILE; dz++) {
                for (int dx = 0; dx < TILE; dx++) {
                    ColumnSample col = c[(dz + m) * w + dx + m];
                    int i = (tz + dz) * size + tx + dx;
                    LandPlants.Plant p = d.land()[dz * TILE + dx];
                    boolean open = LandPlants.openLand(col) && !LandPlants.onStrip(c, w, dx + m, dz + m)
                        && d.aquatic()[dz * TILE + dx] == null;
                    if (open) {
                        counts.incrementAndGet(kinds);
                    }
                    if (p != null) {
                        counts.incrementAndGet(p.kind().ordinal());
                        code[i] = (short) (p.kind().ordinal() + 1);
                        if (p.kind() == LandPlantKind.ELDERBERRY_SHRUB) {
                            for (int qz = -12; qz <= 12 && !pondNear[i]; qz++) {
                                for (int qx = -12; qx <= 12; qx++) {
                                    if (c[(dz + m + qz) * w + dx + m + qx].waterType() == WaterType.POND) {
                                        pondNear[i] = true;
                                        break;
                                    }
                                }
                            }
                        }
                    } else if (open) {
                        code[i] = -1;
                    }
                }
            }
        });
        double seconds = (System.nanoTime() - start) / 1.0e9;
        long open = counts.get(kinds);
        long grass = 0;
        long flowers = 0;
        long shrubs = 0;
        long planted = 0;
        System.out.printf("seed %d, %d x %d around (%d, %d): %d open land columns (%.1f%%), %.1f s%n",
            seed, size, size, cx, cz, open, 100.0 * open / ((long) size * size), seconds);
        for (LandPlantKind k : LandPlantKind.values()) {
            long n = counts.get(k.ordinal());
            planted += n;
            switch (k.group()) {
                case GRASS -> grass += n;
                case FLOWER -> flowers += n;
                case SHRUB -> shrubs += n;
            }
            System.out.printf("  %-20s %8d  %6.2f%%%n", k.name().toLowerCase(), n, 100.0 * n / open);
        }
        long shortGrass = counts.get(LandPlantKind.RYEGRASS.ordinal()) + counts.get(LandPlantKind.FESCUE.ordinal());
        long tall = counts.get(LandPlantKind.BLUESTEM.ordinal()) + counts.get(LandPlantKind.SWITCHGRASS.ordinal());
        System.out.printf("ryegrass + fescue %.1f%% (target 45-60), tall grass %.1f%% (10-15), foxtail %.1f%% (3-5), clover %.1f%% (3-5)%n",
            pct(shortGrass, open), pct(tall, open), pct(counts.get(LandPlantKind.FOXTAIL.ordinal()), open),
            pct(counts.get(LandPlantKind.CLOVER_PATCH.ordinal()), open));
        System.out.printf("all grass %.1f%%, flowers %.1f%% (4-8), shrubs %.2f%% (1-2), bare %.1f%% (20-30)%n",
            pct(grass, open), pct(flowers, open), pct(shrubs, open), pct(open - planted, open));

        // Flower cover per 128 x 128 block: meadows against nearly flowerless ground.
        List<Double> blocks = new ArrayList<>();
        double bestMeadow = -1.0;
        int[] meadow = new int[2];
        for (int bz = 0; bz < size; bz += 128) {
            for (int bx = 0; bx < size; bx += 128) {
                long f = 0;
                long o = 0;
                for (int z = bz; z < bz + 128; z++) {
                    for (int x = bx; x < bx + 128; x++) {
                        short k = code[z * size + x];
                        if (k != 0) {
                            o++;
                            if (k > 0 && LandPlantKind.values()[k - 1].group() == LandPlantKind.Group.FLOWER) {
                                f++;
                            }
                        }
                    }
                }
                if (o > 128 * 128 / 2) {
                    double share = (double) f / o;
                    blocks.add(share);
                    if (share > bestMeadow) {
                        bestMeadow = share;
                        meadow[0] = x0 + bx + 64;
                        meadow[1] = z0 + bz + 64;
                    }
                }
            }
        }
        blocks.sort(null);
        if (!blocks.isEmpty()) {
            System.out.printf("flower cover per 128 block: min %.1f%%, 10th %.1f%%, median %.1f%%, 90th %.1f%%, max %.1f%%%n",
                100 * blocks.get(0), 100 * blocks.get(blocks.size() / 10), 100 * blocks.get(blocks.size() / 2),
                100 * blocks.get(blocks.size() * 9 / 10), 100 * blocks.get(blocks.size() - 1));
        }

        List<LandPlants.Hedgerow> hedgerows = plants.hedgerowsIn(x0, z0, x0 + size - 1, z0 + size - 1);
        int corners = 0;
        int[] corner = null;
        for (int a = 0; a < hedgerows.size(); a++) {
            for (int b = a + 1; b < hedgerows.size(); b++) {
                LandPlants.Hedgerow p = hedgerows.get(a);
                LandPlants.Hedgerow q = hedgerows.get(b);
                if (p.x() == q.x() && p.z() == q.z() && p.axis() != q.axis()) {
                    corners++;
                    if (corner == null || Math.abs(p.x() - cx) + Math.abs(p.z() - cz) < Math.abs(corner[0] - cx) + Math.abs(corner[1] - cz)) {
                        corner = new int[] {p.x(), p.z()};
                    }
                }
            }
        }
        int minLength = Integer.MAX_VALUE;
        int maxLength = 0;
        for (LandPlants.Hedgerow h : hedgerows) {
            minLength = Math.min(minLength, h.length() + 1);
            maxLength = Math.max(maxLength, h.length() + 1);
        }
        System.out.printf("hedgerows: %d (%d corners), lengths %d-%d, one per %.0f blocks square of open land%n",
            hedgerows.size(), corners, minLength, maxLength, Math.sqrt((double) open / Math.max(1, hedgerows.size())));

        System.out.printf("flower meadow: %d %d (%.0f%% flowers)%n", meadow[0], meadow[1], 100 * bestMeadow);
        int[] lupine = densest(code, size, 24, k -> k.species() == LandPlantKind.PURPLE_WILD_LUPINE);
        System.out.printf("lupine drift: %d %d (%d lupines in 24 x 24)%n", x0 + lupine[0], z0 + lupine[1], lupine[2]);
        int[] stand = densest(code, size, 32, k -> k == LandPlantKind.BLUESTEM || k == LandPlantKind.SWITCHGRASS);
        System.out.printf("tall-grass stand: %d %d (%d in 32 x 32)%n", x0 + stand[0], z0 + stand[1], stand[2]);
        if (corner != null) {
            System.out.printf("hedgerow corner: %d %d%n", corner[0], corner[1]);
        }
        int[] elder = null;
        for (int i = 0; i < size * size; i++) {
            if (pondNear[i]) {
                int ex = x0 + i % size;
                int ez = z0 + i / size;
                if (elder == null || Math.abs(ex - cx) + Math.abs(ez - cz) < Math.abs(elder[0] - cx) + Math.abs(elder[1] - cz)) {
                    elder = new int[] {ex, ez};
                }
            }
        }
        if (elder != null) {
            System.out.printf("elderberry by a pond: %d %d%n", elder[0], elder[1]);
        }
    }

    private static double pct(long n, long of) {
        return 100.0 * n / Math.max(1, of);
    }

    /** The window centre with the most matching plants, and their count. */
    private static int[] densest(short[] code, int size, int window, java.util.function.Predicate<LandPlantKind> match) {
        int[] sums = new int[(size + 1) * (size + 1)];
        for (int z = 0; z < size; z++) {
            int row = 0;
            for (int x = 0; x < size; x++) {
                short k = code[z * size + x];
                row += k > 0 && match.test(LandPlantKind.values()[k - 1]) ? 1 : 0;
                sums[(z + 1) * (size + 1) + x + 1] = sums[z * (size + 1) + x + 1] + row;
            }
        }
        int[] best = {0, 0, -1};
        for (int z = 0; z + window <= size; z += 4) {
            for (int x = 0; x + window <= size; x += 4) {
                int n = sums[(z + window) * (size + 1) + x + window] - sums[z * (size + 1) + x + window]
                    - sums[(z + window) * (size + 1) + x] + sums[z * (size + 1) + x];
                if (n > best[2]) {
                    best = new int[] {x + window / 2, z + window / 2, n};
                }
            }
        }
        return best;
    }
}

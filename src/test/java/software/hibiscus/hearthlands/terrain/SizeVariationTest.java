/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** River, creek and pond size variation (Handoff 04a). */
class SizeVariationTest {
    private static final long[] SEEDS = {12345L, -7L, 0x5EED_CAFEL};
    private static final int OVERVIEW = 8192;

    /** Width never changes by more than one block over 12 blocks along a channel. */
    @Test
    void widthChangesSlowly() {
        for (long seed : SEEDS) {
            TerrainSampler sampler = new TerrainSampler(seed, TerrainSettings.DEFAULT);
            int checked = 0;
            List<String> failures = new ArrayList<>();
            for (int z = -2048; z < 2048; z += 7) {
                for (int x = -2048; x < 2048; x += 7) {
                    for (int kind = 0; kind < 2; kind++) {
                        TerrainSampler.ChannelInfo a = kind == 0 ? sampler.riverInfo(x, z) : sampler.creekInfo(x, z);
                        if (a.width() <= 0.0 || Math.abs(a.distance()) > 1.0) {
                            continue;
                        }
                        // Walk 12 blocks along the channel in 3-block steps, snapping back onto the centerline.
                        TerrainSampler.ChannelInfo b = a;
                        double bx = x - a.distance() * a.gradX();
                        double bz = z - a.distance() * a.gradZ();
                        double dirX = -a.gradZ();
                        double dirZ = a.gradX();
                        for (int step = 0; step < 4 && b != null; step++) {
                            bx += 3.0 * dirX;
                            bz += 3.0 * dirZ;
                            b = kind == 0 ? sampler.riverInfo(bx, bz) : sampler.creekInfo(bx, bz);
                            bx -= b.distance() * b.gradX();
                            bz -= b.distance() * b.gradZ();
                            // Keep walking the same way along the new tangent.
                            double nx = -b.gradZ();
                            double nz = b.gradX();
                            if (nx * dirX + nz * dirZ < 0.0) {
                                nx = -nx;
                                nz = -nz;
                            }
                            dirX = nx;
                            dirZ = nz;
                            if (Math.abs(b.distance()) > 2.0 || b.width() <= 0.0) {
                                b = null;
                            }
                        }
                        if (b == null) {
                            continue;
                        }
                        b = kind == 0 ? sampler.riverInfo(bx, bz) : sampler.creekInfo(bx, bz);
                        // Creek heads fade in and out; there width follows the fade, not the creek's size.
                        if (a.strength() < 0.999 || b.strength() < 0.999) {
                            continue;
                        }
                        checked++;
                        if (Math.abs(b.width() - a.width()) > 1.0) {
                            failures.add((kind == 0 ? "river " : "creek ") + x + "," + z + " " + a.width() + " -> " + b.width());
                        }
                    }
                }
            }
            System.out.printf("seed %d: %d width pairs checked, %d too fast%n", seed, checked, failures.size());
            assertTrue(checked > 1000, "only " + checked + " pairs");
            assertTrue(failures.size() <= checked / 200, failures.size() + " fast width changes, e.g. " + failures.subList(0, Math.min(5, failures.size())));
        }
    }

    /** Over an 8192 square, rivers come in all three classes and ponds in about the target shares. */
    @Test
    void sizeHistograms() {
        for (long seed : SEEDS) {
            TerrainSampler sampler = new TerrainSampler(seed, TerrainSettings.DEFAULT);
            int half = OVERVIEW / 2;
            int[] rivers = new int[3];
            int[] creeks = new int[3];
            for (int z = -half; z < half; z += 8) {
                for (int x = -half; x < half; x += 8) {
                    TerrainSampler.ChannelInfo r = sampler.riverInfo(x, z);
                    if (r.width() > 0.0 && Math.abs(r.distance()) < 4.0) {
                        rivers[r.width() < 10.5 ? 0 : r.width() < 16.5 ? 1 : 2]++;
                    }
                    TerrainSampler.ChannelInfo c = sampler.creekInfo(x, z);
                    if (c.width() > 1.0 && Math.abs(c.distance()) < 4.0) {
                        creeks[c.width() < 3.5 ? 0 : c.width() < 5.0 ? 1 : 2]++;
                    }
                }
            }
            List<double[]> ponds = sampler.pondsIn(-half, -half, half, half);
            int[] pondClasses = new int[3];
            for (double[] p : ponds) {
                pondClasses[(int) p[5]]++;
            }
            int riverTotal = rivers[0] + rivers[1] + rivers[2];
            System.out.printf("seed %d rivers (small/medium/large): %s of %d; creeks: %s; ponds: %s of %d%n", seed,
                shares(rivers), riverTotal, shares(creeks), shares(pondClasses), ponds.size());
            for (int i = 0; i < 3; i++) {
                assertTrue(rivers[i] > riverTotal * 0.05, "river class " + i + " missing for seed " + seed + ": " + shares(rivers));
            }
            double[] target = {0.6, 0.3, 0.1};
            for (int i = 0; i < 3; i++) {
                double share = (double) pondClasses[i] / ponds.size();
                assertTrue(Math.abs(share - target[i]) < 0.1, "pond class " + i + " share " + share + " for seed " + seed);
            }
        }
    }

    private static String shares(int[] counts) {
        int total = counts[0] + counts[1] + counts[2];
        return String.format("%.0f%% / %.0f%% / %.0f%%", 100.0 * counts[0] / total, 100.0 * counts[1] / total, 100.0 * counts[2] / total);
    }

    /** River depth follows width; pond depth follows size. */
    @Test
    void depthFollowsSize() {
        for (long seed : SEEDS) {
            TerrainSampler sampler = new TerrainSampler(seed, TerrainSettings.DEFAULT);
            int checked = 0;
            int off = 0;
            for (int z = -1024; z < 1024; z += 5) {
                for (int x = -1024; x < 1024; x += 5) {
                    TerrainSampler.ChannelInfo r = sampler.riverInfo(x, z);
                    if (r.width() < 9.0 || Math.abs(r.distance()) > 0.5) {
                        continue;
                    }
                    ColumnSample c = sampler.sample(x, z);
                    if (c.waterType() != WaterType.RIVER || c.step() != StepRole.NONE) {
                        continue;
                    }
                    TerrainSettings.Channels rs = TerrainSettings.DEFAULT.rivers();
                    int expected = (int) Math.round(TerrainMath.clamp(rs.sizes().depthRatio() * r.width(), rs.minDepth(), rs.maxDepth()));
                    int depth = c.waterLevel() - c.height();
                    checked++;
                    if (Math.abs(depth - expected) > 1) {
                        off++;
                    }
                }
            }
            System.out.printf("seed %d: %d river centre columns, %d off the depth-width rule%n", seed, checked, off);
            assertTrue(checked > 100);
            assertTrue(off <= checked / 10, off + " of " + checked + " river centres off the depth rule");

            for (double[] p : sampler.pondsIn(-4096, -4096, 4096, 4096)) {
                TerrainSettings.PondClass c = TerrainSettings.DEFAULT.ponds().classes().get((int) p[5]);
                assertTrue(p[4] >= c.minDepth() && p[4] <= c.maxDepth(), "pond depth " + p[4] + " outside its class");
                double t = (p[2] - c.minRadius()) / (c.maxRadius() - c.minRadius());
                double expected = c.minDepth() + t * (c.maxDepth() - c.minDepth());
                assertTrue(Math.abs(p[4] - expected) <= 0.51, "pond depth " + p[4] + " does not follow its radius " + p[2]);
            }
        }
    }

    /** A large pond looks the same whichever chunk it is sampled from. */
    @Test
    void largePondsAreChunkIndependent() {
        int found = 0;
        for (long seed : SEEDS) {
            TerrainSampler sampler = new TerrainSampler(seed, TerrainSettings.DEFAULT);
            for (double[] p : sampler.pondsIn(-4096, -4096, 4096, 4096)) {
                if (p[5] != 2 || found >= 12) {
                    continue;
                }
                found++;
                int r = (int) Math.ceil(p[2] * 1.4) + 2;
                int x0 = (int) Math.floor(p[0]) - r;
                int z0 = (int) Math.floor(p[1]) - r;
                int size = 2 * r + 1;
                ColumnSample[] big = new TerrainSampler(seed, TerrainSettings.DEFAULT).sampleArea(x0, z0, size, size);
                // Each corner chunk of the pond's box, sampled on its own by a fresh sampler.
                for (int[] corner : new int[][] {{x0, z0}, {x0 + size - 1, z0}, {x0, z0 + size - 1}, {x0 + size - 1, z0 + size - 1}}) {
                    int cx = Math.floorDiv(corner[0], 16) * 16;
                    int cz = Math.floorDiv(corner[1], 16) * 16;
                    ColumnSample[] chunk = new TerrainSampler(seed, TerrainSettings.DEFAULT).sampleArea(cx, cz, 16, 16);
                    for (int dz = 0; dz < 16; dz++) {
                        for (int dx = 0; dx < 16; dx++) {
                            int bx = cx + dx - x0;
                            int bz = cz + dz - z0;
                            if (bx >= 0 && bx < size && bz >= 0 && bz < size) {
                                assertEquals(big[bz * size + bx], chunk[dz * 16 + dx], "seed " + seed + " at " + (cx + dx) + "," + (cz + dz));
                            }
                        }
                    }
                }
            }
        }
        assertTrue(found > 3, "only " + found + " large ponds");
    }

    /** No pond touches a river, a creek, an oxbow or another pond. */
    @Test
    void pondsKeepClear() {
        for (long seed : SEEDS) {
            TerrainSampler sampler = new TerrainSampler(seed, TerrainSettings.DEFAULT);
            List<double[]> ponds = sampler.pondsIn(-2048, -2048, 2048, 2048);
            for (double[] p : ponds) {
                int r = (int) Math.ceil(p[2] * 1.4) + 4;
                int x0 = (int) Math.floor(p[0]) - r;
                int z0 = (int) Math.floor(p[1]) - r;
                int size = 2 * r + 1;
                ColumnSample[] area = sampler.sampleArea(x0, z0, size, size);
                for (int z = 1; z < size - 1; z++) {
                    for (int x = 1; x < size - 1; x++) {
                        if (area[z * size + x].waterType() != WaterType.POND) {
                            continue;
                        }
                        for (int dz = -1; dz <= 1; dz++) {
                            for (int dx = -1; dx <= 1; dx++) {
                                WaterType n = area[(z + dz) * size + x + dx].waterType();
                                assertTrue(n == WaterType.POND || n == WaterType.NONE,
                                    "pond at " + (x0 + x) + "," + (z0 + z) + " touches " + n + " (seed " + seed + ")");
                            }
                        }
                    }
                }
                for (double[] q : ponds) {
                    if (q != p) {
                        double gap = Math.hypot(p[0] - q[0], p[1] - q[1]) - (p[2] + q[2]) * 1.35;
                        assertTrue(gap >= 16.0, "ponds at " + (int) p[0] + "," + (int) p[1] + " and " + (int) q[0] + "," + (int) q[1] + " are too close");
                    }
                }
            }
        }
    }
}

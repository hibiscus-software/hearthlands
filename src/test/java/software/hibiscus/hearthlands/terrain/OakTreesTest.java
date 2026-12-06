/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import software.hibiscus.hearthlands.terrain.trees.TreeTemplate;

/** Tree placement rules, determinism and chunk independence. */
class OakTreesTest {
    private static final long[] SEEDS = {12345L, -7L};
    private static final int AREA = 768;
    private static final int M = 12;

    private static OakTrees trees(long seed) {
        return new LandPlants(new AquaticPlants(new TerrainSampler(seed, TerrainSettings.DEFAULT))).trees();
    }

    /** Trees anchored inside the area. */
    private static List<OakTrees.Tree> anchored(OakTrees trees, int x0, int z0, int size) {
        List<OakTrees.Tree> out = new ArrayList<>();
        for (OakTrees.Tree t : trees.treesNear(x0, z0, x0 + size - 1, z0 + size - 1)) {
            if (t.x() >= x0 && t.x() < x0 + size && t.z() >= z0 && t.z() < z0 + size) {
                out.add(t);
            }
        }
        return out;
    }

    @Test
    void deterministicAndChunkIndependent() {
        for (long seed : SEEDS) {
            int x0 = -AREA / 2;
            Set<OakTrees.Tree> whole = new HashSet<>(anchored(trees(seed), x0, x0, AREA));
            assertTrue(whole.size() > 20, "too few trees: " + whole.size());
            assertEquals(whole, new HashSet<>(anchored(trees(seed), x0, x0, AREA)));
            // Chunk by chunk, last chunk first, in a fresh instance.
            OakTrees fresh = trees(seed);
            Set<OakTrees.Tree> chunked = new HashSet<>();
            for (int cz = AREA / 16 - 1; cz >= 0; cz--) {
                for (int cx = AREA / 16 - 1; cx >= 0; cx--) {
                    chunked.addAll(anchored(fresh, x0 + cx * 16, x0 + cz * 16, 16));
                }
            }
            assertEquals(whole, chunked);
        }
    }

    @Test
    void treesKeepTheRules() {
        for (long seed : SEEDS) {
            LandPlants plants = new LandPlants(new AquaticPlants(new TerrainSampler(seed, TerrainSettings.DEFAULT)));
            OakTrees trees = plants.trees();
            TerrainSampler sampler = plants.sampler();
            TerrainSettings.Trees s = sampler.settings().features().trees();
            int x0 = -AREA / 2;
            int w = AREA + 2 * M;
            ColumnSample[] c = sampler.sampleArea(x0 - M, x0 - M, w, w);
            List<OakTrees.Tree> all = anchored(trees, x0 + M, x0 + M, AREA - 2 * M);
            Map<Long, OakTrees.Tree> crowns = new HashMap<>();
            int overlaps = 0;
            for (OakTrees.Tree t : all) {
                TreeTemplate tt = t.template();
                int min = Integer.MAX_VALUE;
                int max = Integer.MIN_VALUE;
                for (int[] p : tt.trunk()) {
                    ColumnSample col = c[(t.worldZ(p[0], p[1]) - x0 + M) * w + t.worldX(p[0], p[1]) - x0 + M];
                    min = Math.min(min, col.height());
                    max = Math.max(max, col.height());
                }
                if (tt.trunk().length == 0) {
                    // Young oaks stand on a branch-thick stem: the anchor column is the trunk.
                    min = max = c[(t.z() - x0 + M) * w + t.x() - x0 + M].height();
                }
                if (tt.size() != TreeTemplate.Size.FALLEN) {
                    double span = 1.0;
                    for (int[] p : tt.trunk()) {
                        span = Math.max(span, Math.max(Math.abs(p[0]), Math.abs(p[1])) * 2.0);
                    }
                    assertTrue(max - min <= Math.max(1.0, s.maxTrunkSlope() * span), t + " slope " + (max - min));
                }
                assertEquals(min + 1, t.y(), t + " not on the ground");
                int clearance = (int) (tt.size().large() ? s.largeWaterClearance() : s.waterClearance());
                // Clearance from the anchor (the trunk's centre) to the nearest water column.
                for (int dz = -clearance + 1; dz < clearance; dz++) {
                    for (int dx = -clearance + 1; dx < clearance; dx++) {
                        if (dx * dx + dz * dz < clearance * clearance) {
                            ColumnSample col = c[(t.z() + dz - x0 + M) * w + t.x() + dx - x0 + M];
                            assertTrue(!col.hasWater(), t + " within " + clearance + " of water");
                        }
                    }
                }
                for (int dz = tt.minDz(); dz <= tt.maxDz(); dz++) {
                    for (int dx = tt.minDx(); dx <= tt.maxDx(); dx++) {
                        if (tt.crownAt(dx, dz)) {
                            long key = ((long) t.worldX(dx, dz) << 32) ^ (t.worldZ(dx, dz) & 0xffffffffL);
                            OakTrees.Tree other = crowns.put(key, t);
                            if (other != null && other != t && !(copse(t) && copse(other))) {
                                overlaps++;
                            }
                        }
                    }
                }
            }
            assertEquals(0, overlaps, "crowns overlapping outside copses");
        }
    }

    private static boolean copse(OakTrees.Tree t) {
        return switch (t.role()) {
            case COPSE, COPSE_CENTRE, COPSE_EDGE -> true;
            default -> false;
        };
    }
}

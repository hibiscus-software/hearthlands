/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Plant placement rules, determinism and chunk independence. */
class AquaticPlantsTest {
    private static final long[] SEEDS = {12345L, -7L, 0x5EED_CAFEL};
    private static final int AREA = 512;

    @Test
    void plantsFollowTheRules() {
        for (long seed : SEEDS) {
            TerrainSampler sampler = new TerrainSampler(seed, TerrainSettings.DEFAULT);
            AquaticPlants plants = new AquaticPlants(sampler);
            int x0 = -AREA / 2;
            int z0 = -AREA / 2;
            int m = 3;
            int w = AREA + 2 * m;
            ColumnSample[] c = sampler.sampleArea(x0 - m, z0 - m, w, w);
            AquaticPlants.Plant[] p = plants.area(x0, z0, AREA, AREA);
            List<String> failures = new ArrayList<>();
            Map<PlantKind, Integer> counts = new EnumMap<>(PlantKind.class);
            int stillShore = 0;
            int stillTall = 0;
            int riverShore = 0;
            int riverTall = 0;
            for (int z = 0; z < AREA; z++) {
                for (int x = 0; x < AREA; x++) {
                    int gx = x + m;
                    int gz = z + m;
                    ColumnSample col = c[gz * w + gx];
                    AquaticPlants.Plant plant = p[z * AREA + x];
                    // Shoreline: land flush with water beside it.
                    WaterType beside = null;
                    if (!col.hasWater()) {
                        for (int[] s : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                            ColumnSample n = c[(gz + s[1]) * w + gx + s[0]];
                            if (n.hasWater()) {
                                beside = n.waterType();
                            }
                        }
                    }
                    boolean tall = plant != null && (plant.kind().form() == PlantKind.Form.TALL_MARGIN
                        || plant.kind() == PlantKind.CATTAILS || plant.kind() == PlantKind.BULRUSH);
                    if (beside == WaterType.POND || beside == WaterType.OXBOW) {
                        stillShore++;
                        stillTall += tall ? 1 : 0;
                    } else if (beside == WaterType.RIVER) {
                        riverShore++;
                        riverTall += tall ? 1 : 0;
                    }
                    if (plant == null) {
                        continue;
                    }
                    counts.merge(plant.kind(), 1, Integer::sum);
                    String where = (x0 + x) + "," + (z0 + z) + " " + plant + " " + col;
                    for (int dz = -2; dz <= 2; dz++) {
                        for (int dx = -2; dx <= 2; dx++) {
                            if (c[(gz + dz) * w + gx + dx].step() != StepRole.NONE) {
                                failures.add("near step " + where);
                            }
                        }
                    }
                    if (!AquaticPlants.validGround(col.surface())) {
                        failures.add("bad ground " + where);
                    }
                    int depth = col.hasWater() ? col.waterLevel() - col.height() : 0;
                    boolean ok = switch (plant.kind().form()) {
                        case MARGIN, TALL_MARGIN -> plant.y() == col.height() + 1 && (col.hasWater() ? depth == 1 : this.flushBeside(c, w, gx, gz, col));
                        case SURFACE -> col.hasWater() && plant.y() == col.waterLevel() + 1 && col.waterType() != WaterType.CREEK;
                        case SUBMERGED -> col.hasWater() && plant.y() == col.height() + 1 && depth >= 1;
                        case BED -> col.hasWater() && plant.y() == col.height() + 1 && depth <= 2;
                        case KELP -> col.hasWater() && depth >= 4 && plant.size() >= 2 && plant.y() + plant.size() - 1 <= col.waterLevel() - 1;
                    };
                    if (!ok) {
                        failures.add("bad position " + where);
                    }
                }
            }
            System.out.printf("seed %d: %s; tall margin plants on %.1f%% of pond and oxbow shore (%d), %.1f%% of river shore (%d)%n",
                seed, counts, 100.0 * stillTall / Math.max(1, stillShore), stillShore, 100.0 * riverTall / Math.max(1, riverShore), riverShore);
            assertTrue(failures.isEmpty(), failures.size() + " failures, e.g. " + failures.subList(0, Math.min(5, failures.size())));
            assertTrue(counts.size() >= 10, "only " + counts.keySet() + " in the test area");
        }
    }

    private boolean flushBeside(ColumnSample[] c, int w, int gx, int gz, ColumnSample col) {
        for (int[] s : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            ColumnSample n = c[(gz + s[1]) * w + gx + s[0]];
            if (n.hasWater() && n.waterLevel() == col.height()) {
                return true;
            }
        }
        return false;
    }

    @Test
    void plantsAreDeterministicAndChunkIndependent() {
        long seed = 12345L;
        AquaticPlants a = new AquaticPlants(new TerrainSampler(seed, TerrainSettings.DEFAULT));
        AquaticPlants b = new AquaticPlants(new TerrainSampler(seed, TerrainSettings.DEFAULT));
        int x0 = -128;
        int z0 = -128;
        AquaticPlants.Plant[] big = a.area(x0, z0, 256, 256);
        int found = 0;
        for (int cz = 0; cz < 256; cz += 16) {
            for (int cx = 0; cx < 256; cx += 16) {
                AquaticPlants.Plant[] chunk = b.area(x0 + cx, z0 + cz, 16, 16);
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        AquaticPlants.Plant expected = big[(cz + z) * 256 + cx + x];
                        assertEquals(expected, chunk[z * 16 + x], "at " + (x0 + cx + x) + "," + (z0 + cz + z));
                        found += expected != null ? 1 : 0;
                    }
                }
            }
        }
        for (int i = 0; i < 300; i++) {
            int x = (i * 7919) % 256;
            int z = (i * 104729) % 256;
            assertEquals(big[z * 256 + x], b.plantAt(x0 + x, z0 + z));
        }
        assertTrue(found > 50, "only " + found + " plants");
    }
}

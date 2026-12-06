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

/** Pebbly sand and grassy mud keep pebbles off sand and mud off turf (Handoff 04b). */
class ShoreBandsTest {
    private static final long[] SEEDS = {12345L, -7L, 0x5EED_CAFEL};
    private static final int SIZE = 2048;

    @Test
    void shoreRulesHold() {
        for (long seed : SEEDS) {
            TerrainSampler sampler = new TerrainSampler(seed, TerrainSettings.DEFAULT);
            int x0 = -SIZE / 2;
            int z0 = -SIZE / 2;
            ColumnSample[] area = sampler.sampleArea(x0, z0, SIZE, SIZE);
            SurfaceKind[] top = new SurfaceKind[area.length];
            for (int i = 0; i < area.length; i++) {
                top[i] = area[i].hasWater() ? area[i].surface().underWater() : area[i].surface();
            }
            List<String> pebbles = new ArrayList<>();
            List<String> mud = new ArrayList<>();
            int pebbly = 0;
            int grassy = 0;
            for (int z = 0; z < SIZE; z++) {
                for (int x = 0; x < SIZE; x++) {
                    SurfaceKind k = top[z * SIZE + x];
                    pebbly += k == SurfaceKind.PEBBLY_SAND ? 1 : 0;
                    grassy += k == SurfaceKind.GRASSY_MUD ? 1 : 0;
                    for (int[] d : new int[][] {{1, 0}, {0, 1}}) {
                        int nx = x + d[0];
                        int nz = z + d[1];
                        if (nx >= SIZE || nz >= SIZE) {
                            continue;
                        }
                        SurfaceKind n = top[nz * SIZE + nx];
                        String at = (x0 + x) + "," + (z0 + z) + " " + k + "/" + n;
                        if (k.isGravelly() && n.isSandy() || k.isSandy() && n.isGravelly()) {
                            pebbles.add(at);
                        }
                        if (k == SurfaceKind.MUD && n.isTurf() || k.isTurf() && n == SurfaceKind.MUD) {
                            mud.add(at);
                        }
                    }
                }
            }
            System.out.printf("seed %d: %d pebbly sand, %d grassy mud; %d pebble/sand and %d mud/turf contacts%n",
                seed, pebbly, grassy, pebbles.size(), mud.size());
            assertEquals(0, pebbles.size(), "pebbles touch sand: " + pebbles.subList(0, Math.min(5, pebbles.size())));
            assertEquals(0, mud.size(), "mud touches turf: " + mud.subList(0, Math.min(5, mud.size())));
            assertTrue(pebbly > 1000 && grassy > 1000, "too few band blocks");
            assertEquals(0, ContourMetrics.isolatedSurfaces(area, SIZE, SIZE), "isolated blocks, seed " + seed);
        }
    }
}

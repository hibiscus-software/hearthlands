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

/** Land plant placement rules, hedgerows, single-species stands, determinism and chunk independence. */
class LandPlantsTest {
    private static final long[] SEEDS = {12345L, -7L, -5402404715111498333L};
    private static final int AREA = 512;
    private static final int M = 6;

    private record Area(int x0, int z0, ColumnSample[] c, int w, LandPlants.Decoration d) {
        ColumnSample col(int x, int z) {
            return this.c[(z - this.z0 + M) * this.w + x - this.x0 + M];
        }

        LandPlants.Plant land(int x, int z) {
            if (x < this.x0 || z < this.z0 || x >= this.x0 + AREA || z >= this.z0 + AREA) {
                return null;
            }
            return this.d.land()[(z - this.z0) * AREA + x - this.x0];
        }

        double water(int x, int z, int reach) {
            double best = reach + 1.0;
            for (int dz = -reach; dz <= reach; dz++) {
                for (int dx = -reach; dx <= reach; dx++) {
                    double dist = Math.sqrt(dx * dx + dz * dz);
                    if (dist < best && this.col(x + dx, z + dz).hasWater()) {
                        best = dist;
                    }
                }
            }
            return best;
        }
    }

    private static Area area(long seed) {
        LandPlants plants = new LandPlants(new AquaticPlants(new TerrainSampler(seed, TerrainSettings.DEFAULT)));
        int x0 = -AREA / 2;
        int z0 = -AREA / 2;
        int w = AREA + 2 * M;
        ColumnSample[] c = plants.sampler().sampleArea(x0 - M, z0 - M, w, w);
        return new Area(x0, z0, c, w, plants.decorate(x0, z0, AREA, AREA));
    }

    @Test
    void plantsStandOnValidGround() {
        for (long seed : SEEDS) {
            Area a = area(seed);
            List<String> failures = new ArrayList<>();
            Map<LandPlantKind, Integer> counts = new EnumMap<>(LandPlantKind.class);
            for (int z = a.z0(); z < a.z0() + AREA; z++) {
                for (int x = a.x0(); x < a.x0() + AREA; x++) {
                    LandPlants.Plant p = a.land(x, z);
                    if (p == null) {
                        continue;
                    }
                    counts.merge(p.kind(), 1, Integer::sum);
                    ColumnSample col = a.col(x, z);
                    String where = x + "," + z + " " + p + " " + col;
                    if (col.hasWater() || p.y() != col.height() + 1) {
                        failures.add("not on the ground " + where);
                    }
                    if (a.d().aquatic()[(z - a.z0()) * AREA + x - a.x0()] != null) {
                        failures.add("in an aquatic column " + where);
                    }
                    SurfaceKind s = col.surface();
                    boolean turf = s == SurfaceKind.GRASS || s == SurfaceKind.SPARSE_GRASS || s == SurfaceKind.WET_TURF;
                    boolean shortGrass = p.kind() == LandPlantKind.RYEGRASS || p.kind() == LandPlantKind.FESCUE;
                    boolean low = p.kind().height() == 1 && p.kind().group() != LandPlantKind.Group.SHRUB;
                    boolean ok = p.kind() == LandPlantKind.SEDGE_TUFT ? turf || s == SurfaceKind.GRASSY_MUD || s.isPatchGrass() || s == SurfaceKind.TRAIL_EDGE
                        // Trail edges take short grass only, rock patch grass low plants only.
                        : turf || s == SurfaceKind.TRAIL_EDGE && shortGrass || s.isPatchGrass() && low;
                    if (!ok) {
                        failures.add("bad ground " + where);
                    }
                    if (p.kind() != LandPlantKind.SEDGE_TUFT && LandPlants.onStrip(a.c(), a.w(), x - a.x0() + M, z - a.z0() + M)) {
                        failures.add("on the waterline strip " + where);
                    }
                }
            }
            System.out.printf("seed %d: %s%n", seed, counts);
            assertTrue(failures.isEmpty(), failures.size() + " failures, e.g. " + failures.subList(0, Math.min(5, failures.size())));
            assertTrue(counts.size() >= 25, "only " + counts.keySet());
        }
    }

    @Test
    void hedgerowsJoinUpAndKeepClearOfWater() {
        int hedgerows = 0;
        for (long seed : SEEDS) {
            Area a = area(seed);
            LandPlants plants = new LandPlants(new AquaticPlants(new TerrainSampler(seed, TerrainSettings.DEFAULT)));
            List<String> failures = new ArrayList<>();
            for (int z = a.z0() + 1; z < a.z0() + AREA - 1; z++) {
                for (int x = a.x0() + 1; x < a.x0() + AREA - 1; x++) {
                    LandPlants.Plant p = a.land(x, z);
                    if (p == null || p.kind() != LandPlantKind.BLACKTHORN) {
                        continue;
                    }
                    int expected = (isBlackthorn(a.land(x, z - 1)) ? LandPlants.NORTH : 0) | (isBlackthorn(a.land(x + 1, z)) ? LandPlants.EAST : 0)
                        | (isBlackthorn(a.land(x, z + 1)) ? LandPlants.SOUTH : 0) | (isBlackthorn(a.land(x - 1, z)) ? LandPlants.WEST : 0);
                    if (p.joins() != expected) {
                        failures.add("joins " + x + "," + z + " " + p.joins() + " != " + expected);
                    }
                }
            }
            for (LandPlants.Hedgerow h : plants.hedgerowsIn(a.x0(), a.z0(), a.x0() + AREA - 1, a.z0() + AREA - 1)) {
                hedgerows++;
                int length = h.length() + 1;
                TerrainSettings.Hedgerows hs = TerrainSettings.DEFAULT.meadow().hedgerows();
                if (length < hs.minLength() || length > hs.maxLength()) {
                    failures.add("length " + length + " " + h);
                }
                for (int t = 0; t <= h.length(); t++) {
                    int[] span = plants.hedgerowSpan(h, t);
                    for (int v = span[0]; v <= span[1]; v++) {
                        int x = h.axis() == 0 ? h.x() + h.dir() * t : h.x() + v;
                        int z = h.axis() == 0 ? h.z() + v : h.z() + h.dir() * t;
                        if (x - a.x0() < M || z - a.z0() < M || x >= a.x0() + AREA - M || z >= a.z0() + AREA - M) {
                            continue;
                        }
                        LandPlants.Plant p = a.land(x, z);
                        if (p != null && p.kind().group() == LandPlantKind.Group.SHRUB && a.water(x, z, 4) <= 4.0) {
                            failures.add("hedgerow shrub near water " + x + "," + z);
                        }
                    }
                }
            }
            assertTrue(failures.isEmpty(), failures.size() + " failures, e.g. " + failures.subList(0, Math.min(5, failures.size())));
        }
        assertTrue(hedgerows > 3, "only " + hedgerows + " hedgerows");
    }

    private static boolean isBlackthorn(LandPlants.Plant p) {
        return p != null && p.kind() == LandPlantKind.BLACKTHORN;
    }

    @Test
    void flowersGrowInStands() {
        for (long seed : SEEDS) {
            Area a = area(seed);
            Map<LandPlantKind, int[]> stats = new EnumMap<>(LandPlantKind.class);
            for (int z = a.z0() + 3; z < a.z0() + AREA - 3; z++) {
                for (int x = a.x0() + 3; x < a.x0() + AREA - 3; x++) {
                    LandPlants.Plant p = a.land(x, z);
                    if (p == null || p.kind().group() != LandPlantKind.Group.FLOWER) {
                        continue;
                    }
                    LandPlantKind species = p.kind().species();
                    boolean near = false;
                    for (int dz = -4; dz <= 4 && !near; dz++) {
                        for (int dx = -4; dx <= 4 && !near; dx++) {
                            LandPlants.Plant q = (dx != 0 || dz != 0) ? a.land(x + dx, z + dz) : null;
                            near = q != null && q.kind().species() == species;
                        }
                    }
                    int[] s = stats.computeIfAbsent(species, k -> new int[2]);
                    s[0]++;
                    s[1] += near ? 1 : 0;
                }
            }
            StringBuilder b = new StringBuilder("seed " + seed + " stand share:");
            List<String> failures = new ArrayList<>();
            for (Map.Entry<LandPlantKind, int[]> e : stats.entrySet()) {
                double share = (double) e.getValue()[1] / e.getValue()[0];
                b.append(String.format(" %s %.0f%% (%d)", e.getKey(), 100.0 * share, e.getValue()[0]));
                if (e.getValue()[0] >= 20 && share < 0.75) {
                    failures.add(e.getKey() + " " + share);
                }
            }
            System.out.println(b);
            assertTrue(failures.isEmpty(), "loose flowers: " + failures);
        }
    }

    @Test
    void plantsAreDeterministicAndChunkIndependent() {
        long seed = 12345L;
        LandPlants a = new LandPlants(new AquaticPlants(new TerrainSampler(seed, TerrainSettings.DEFAULT)));
        LandPlants b = new LandPlants(new AquaticPlants(new TerrainSampler(seed, TerrainSettings.DEFAULT)));
        int x0 = -128;
        int z0 = -128;
        LandPlants.Plant[] big = a.area(x0, z0, 256, 256);
        int found = 0;
        for (int cz = 0; cz < 256; cz += 16) {
            for (int cx = 0; cx < 256; cx += 16) {
                LandPlants.Plant[] chunk = b.area(x0 + cx, z0 + cz, 16, 16);
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        LandPlants.Plant expected = big[(cz + z) * 256 + cx + x];
                        assertEquals(expected, chunk[z * 16 + x], "at " + (x0 + cx + x) + "," + (z0 + cz + z));
                        found += expected != null ? 1 : 0;
                    }
                }
            }
        }
        for (int i = 0; i < 200; i++) {
            int x = (i * 7919) % 256;
            int z = (i * 104729) % 256;
            assertEquals(big[z * 256 + x], b.plantAt(x0 + x, z0 + z));
        }
        assertTrue(found > 10000, "only " + found + " plants");
    }
}

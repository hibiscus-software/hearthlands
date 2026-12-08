/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import software.hibiscus.hearthlands.terrain.caves.CaveNetwork;
import software.hibiscus.hearthlands.terrain.caves.CaveShape;
import software.hibiscus.hearthlands.terrain.caves.CaveTag;
import software.hibiscus.hearthlands.terrain.caves.Cavern;
import software.hibiscus.hearthlands.terrain.caves.Tunnel;

class CaveSamplerTest {
    private static final long SEED = 12345L;
    private static final TerrainSampler SAMPLER = new TerrainSampler(SEED, TerrainSettings.DEFAULT);
    private static final int MIN_Y = TerrainSettings.DEFAULT.minY();
    /** Every cave level and its roof fit under this; entrances are cut off at it, which the checks allow for. */
    private static final int TOP = 64;

    static Cavern hugeCavern(TerrainSampler sampler) {
        CaveNetwork network = sampler.caves().network();
        for (int r = 512; r <= 8192; r *= 2) {
            for (int level = 0; level < network.levelCount(); level++) {
                for (CaveNetwork.Node node : network.nodesIn(level, -r, -r, r, r)) {
                    Cavern c = network.cavern(node);
                    if (c != null && c.huge()) {
                        return c;
                    }
                }
            }
        }
        return null;
    }

    static Tunnel longTunnel(TerrainSampler sampler) {
        CaveNetwork network = sampler.caves().network();
        for (int r = 512; r <= 4096; r *= 2) {
            for (CaveShape shape : network.shapesIn(-r, -r, r, r)) {
                if (shape instanceof Tunnel t && t.length() > 180.0 && t.tag() == CaveTag.TUNNEL) {
                    return t;
                }
            }
        }
        return null;
    }

    /** Samples a box in one call from one sampler and chunk by chunk, in reverse order, from a fresh one: the tags must agree. */
    private static void assertChunkIndependent(int x0, int z0, int size, int y0, int y1) {
        TerrainSampler other = new TerrainSampler(SEED, TerrainSettings.DEFAULT);
        CaveSampler.Volume whole = SAMPLER.caves().sample(x0, z0, size, size, y0, y1);
        assertTrue(!whole.empty(), "the box has caves");
        int open = 0;
        for (int cz = (size / 16) - 1; cz >= 0; cz--) {
            for (int cx = (size / 16) - 1; cx >= 0; cx--) {
                CaveSampler.Volume part = other.caves().sample(x0 + cx * 16, z0 + cz * 16, 16, 16, y0, y1);
                for (int dz = 0; dz < 16; dz++) {
                    for (int dx = 0; dx < 16; dx++) {
                        int x = x0 + cx * 16 + dx;
                        int z = z0 + cz * 16 + dz;
                        for (int y = y0; y <= y1; y++) {
                            byte expected = whole.at(x, y, z);
                            assertEquals(expected, part.at(x, y, z), "tag at " + x + " " + y + " " + z);
                            if (CaveTag.open(expected)) {
                                open++;
                            }
                        }
                    }
                }
            }
        }
        assertTrue(open > 1000, "the box is mostly cave: " + open);
    }

    @Test
    void hugeCavernIsDeterministicAndChunkIndependent() {
        Cavern c = hugeCavern(SAMPLER);
        assertNotNull(c, "a huge cavern exists");
        assertTrue(Math.max(c.radiusX(), c.radiusZ()) >= 35.0, "huge cavern is wide: " + c.radiusX() + " x " + c.radiusZ());
        int x0 = Math.floorDiv((int) c.x() - 48, 16) * 16;
        int z0 = Math.floorDiv((int) c.z() - 48, 16) * 16;
        assertChunkIndependent(x0, z0, 96, c.floorY() - 8, c.floorY() + (int) c.height() + 8);
    }

    @Test
    void longTunnelIsDeterministicAndChunkIndependent() {
        Tunnel t = longTunnel(SAMPLER);
        assertNotNull(t, "a long tunnel exists");
        int mid = t.vertices() / 2;
        int x0 = Math.floorDiv((int) t.x(mid) - 40, 16) * 16;
        int z0 = Math.floorDiv((int) t.z(mid) - 40, 16) * 16;
        int floor = (int) t.floor(mid);
        assertChunkIndependent(x0, z0, 80, floor - 20, floor + 30);
    }

    /** Entrances whose shapes reach a column: the roof rule does not hold there. */
    private static boolean underEntrance(List<CaveEntrances.Entrance> entrances, int x, int z) {
        for (CaveEntrances.Entrance e : entrances) {
            for (CaveShape s : e.shapes()) {
                if (x >= s.minX() - 2 && x <= s.maxX() + 2 && z >= s.minZ() - 2 && z <= s.maxZ() + 2) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Roof and bed seals, and no opening to the surface outside an entrance. */
    private static void assertSealed(int cx, int cz, int size) {
        int x0 = cx - size / 2;
        int z0 = cz - size / 2;
        CaveScan scan = CaveScan.of(SAMPLER, x0, z0, size, size, MIN_Y, TOP + 120);
        CaveSettings s = SAMPLER.settings().caves();
        List<CaveEntrances.Entrance> entrances = SAMPLER.caves().entrances().in(scan.x0 - 600, scan.z0 - 600, scan.x0 + scan.width + 600, scan.z0 + scan.depth + 600);
        int checked = 0;
        int caveColumns = 0;
        for (int z = scan.z0 + 3; z < scan.z0 + scan.depth - 3; z++) {
            for (int x = scan.x0 + 3; x < scan.x0 + scan.width - 3; x++) {
                int top = scan.topOpen(x, z);
                if (top == Integer.MIN_VALUE) {
                    continue;
                }
                caveColumns++;
                if (underEntrance(entrances, x, z)) {
                    continue;
                }
                checked++;
                ColumnSample c = scan.column(x, z);
                if (c.hasWater()) {
                    assertTrue(c.height() - top >= s.bedSeal(), "bed seal at " + x + " " + z + ": bed " + c.height() + ", cave to " + top);
                } else {
                    assertTrue(c.height() - top >= s.roofThickness(), "roof at " + x + " " + z + ": ground " + c.height() + ", cave to " + top);
                }
                // Nothing open within the seal of any water nearby, either.
                for (int dz = -3; dz <= 3; dz++) {
                    for (int dx = -3; dx <= 3; dx++) {
                        ColumnSample n = scan.column(x + dx, z + dz);
                        if (n.hasWater()) {
                            assertTrue(n.height() - top >= s.bedSeal(),
                                "bed seal near water at " + (x + dx) + " " + (z + dz) + " from cave at " + x + " " + top + " " + z);
                        }
                    }
                }
            }
        }
        // No opening anywhere outside an entrance: no open block level with or above a neighbouring surface.
        for (int z = scan.z0 + 1; z < scan.z0 + scan.depth - 1; z++) {
            for (int x = scan.x0 + 1; x < scan.x0 + scan.width - 1; x++) {
                int top = scan.topOpen(x, z);
                if (top == Integer.MIN_VALUE || SAMPLER.caves().entrances().near(x, z, 2.0)) {
                    continue;
                }
                for (int d = 0; d < 5; d++) {
                    int nx = x + (d == 1 ? 1 : d == 2 ? -1 : 0);
                    int nz = z + (d == 3 ? 1 : d == 4 ? -1 : 0);
                    assertTrue(top < scan.column(nx, nz).height(), "cave opens to the surface at " + x + " " + top + " " + z);
                }
            }
        }
        assertTrue(caveColumns > size * size / 50, "the area has caves: " + caveColumns);
        assertTrue(checked > caveColumns / 2, "most cave columns were checked: " + checked + " of " + caveColumns);
    }

    @Test
    void sealedAtSpawn() {
        assertSealed(0, 0, 640);
    }

    @Test
    void sealedAtRiverArea() {
        assertSealed(162, -1234, 640);
    }

    @Test
    void sealedAtMarsh() {
        assertSealed(-1300, -1300, 640);
    }

    /** No floating rock, no one-block hangers or loose blocks, and no sealed air pockets under 30 blocks. */
    private static void assertClean(int cx, int cz, int size, int y0, int y1) {
        CaveScan scan = CaveScan.of(SAMPLER, cx - size / 2, cz - size / 2, size, size, y0, y1);
        int[] labels = new int[scan.tags.length];
        for (CaveScan.Component c : scan.components(false, labels)) {
            int[] p = scan.position(c.seed());
            assertTrue(c.touchesEdge(), "floating rock of " + c.size() + " at " + p[0] + " " + p[1] + " " + p[2]);
        }
        int openCells = 0;
        for (CaveScan.Component c : scan.components(true, null)) {
            int[] p = scan.position(c.seed());
            assertTrue(c.touchesEdge() || c.size() >= 30, "air pocket of " + c.size() + " at " + p[0] + " " + p[1] + " " + p[2]);
            openCells += c.size();
        }
        assertTrue(openCells > 1000, "the box has caves: " + openCells);
        for (int z = scan.z0 + 1; z < scan.z0 + scan.depth - 1; z++) {
            for (int x = scan.x0 + 1; x < scan.x0 + scan.width - 1; x++) {
                for (int y = scan.y0 + 1; y < scan.y0 + scan.height - 1; y++) {
                    if (CaveTag.open(scan.at(x, y, z))) {
                        continue;
                    }
                    int open = 0;
                    boolean sides = true;
                    for (int d = 0; d < 6; d++) {
                        byte n = scan.at(x + (d == 0 ? 1 : d == 1 ? -1 : 0), y + (d == 4 ? 1 : d == 5 ? -1 : 0), z + (d == 2 ? 1 : d == 3 ? -1 : 0));
                        if (CaveTag.open(n)) {
                            open++;
                        } else if (d < 4) {
                            sides = false;
                        }
                    }
                    assertTrue(open < 5, "loose block at " + x + " " + y + " " + z);
                    boolean hangs = CaveTag.open(scan.at(x, y - 1, z)) && sides;
                    assertTrue(!hangs, "one-block hanger at " + x + " " + y + " " + z);
                }
            }
        }
    }

    @Test
    void hugeCavernIsClean() {
        Cavern c = hugeCavern(SAMPLER);
        assertNotNull(c);
        int r = (int) Math.ceil(Math.max(c.radiusX(), c.radiusZ())) + 24;
        assertClean((int) c.x(), (int) c.z(), 2 * r, MIN_Y, TOP);
    }

    @Test
    void spawnAreaIsClean() {
        assertClean(0, 0, 320, MIN_Y, TOP);
    }

    @Test
    void longTunnelIsClean() {
        Tunnel t = longTunnel(SAMPLER);
        assertNotNull(t);
        int mid = t.vertices() / 2;
        assertClean((int) t.x(mid), (int) t.z(mid), 192, MIN_Y, TOP);
    }

    /** Fluids sit in sealed basins: nothing open but the same fluid beside or under them. */
    @Test
    void poolsAreContained() {
        int fluids = 0;
        for (int[] centre : new int[][] {{0, 0}, {162, -1234}, {-1300, -1300}}) {
            CaveScan scan = CaveScan.of(SAMPLER, centre[0] - 256, centre[1] - 256, 512, 512, MIN_Y, TOP);
            for (int z = scan.z0 + 1; z < scan.z0 + scan.depth - 1; z++) {
                for (int x = scan.x0 + 1; x < scan.x0 + scan.width - 1; x++) {
                    for (int y = scan.y0 + 1; y < scan.y0 + scan.height - 1; y++) {
                        byte tag = scan.at(x, y, z);
                        if (!CaveTag.fluid(tag)) {
                            continue;
                        }
                        fluids++;
                        for (int d = 0; d < 5; d++) {
                            byte n = scan.at(x + (d == 0 ? 1 : d == 1 ? -1 : 0), y - (d == 4 ? 1 : 0), z + (d == 2 ? 1 : d == 3 ? -1 : 0));
                            assertTrue(!CaveTag.open(n) || n == tag, CaveTag.name(tag) + " can spill at " + x + " " + y + " " + z);
                        }
                        if (tag == CaveTag.LAVA) {
                            assertTrue(y <= SAMPLER.settings().caves().lavaLevel(), "lava above the lava level at " + x + " " + y + " " + z);
                        }
                    }
                }
            }
        }
        assertTrue(fluids > 0, "some pools exist");
    }

    /** Every kind of entrance opens into the cave network: its throat and its target node share one open component. */
    @Test
    void entrancesConnectToTheNetwork() {
        CaveEntrances entrances = SAMPLER.caves().entrances();
        CaveNetwork network = SAMPLER.caves().network();
        Map<CaveEntrances.Type, List<CaveEntrances.Entrance>> byType = new EnumMap<>(CaveEntrances.Type.class);
        for (int r = 0; r <= 12 && (byType.size() < CaveEntrances.Type.values().length
            || byType.values().stream().mapToInt(List::size).sum() < 5); r++) {
            for (int j = -r; j <= r; j++) {
                for (int i = -r; i <= r; i++) {
                    if (Math.max(Math.abs(i), Math.abs(j)) != r) {
                        continue;
                    }
                    CaveEntrances.Entrance e = entrances.at(i, j);
                    if (e != null) {
                        List<CaveEntrances.Entrance> list = byType.computeIfAbsent(e.type(), k -> new ArrayList<>());
                        if (list.size() < 2) {
                            list.add(e);
                        }
                    }
                }
            }
        }
        for (CaveEntrances.Type type : CaveEntrances.Type.values()) {
            assertTrue(byType.containsKey(type), "found a " + type);
        }
        for (List<CaveEntrances.Entrance> list : byType.values()) {
            for (CaveEntrances.Entrance e : list) {
                CaveNetwork.Node target = e.target();
                int minX = (int) Math.min(e.x(), target.x()) - 64;
                int minZ = (int) Math.min(e.z(), target.z()) - 64;
                int maxX = (int) Math.max(e.x(), target.x()) + 64;
                int maxZ = (int) Math.max(e.z(), target.z()) + 64;
                CaveScan scan = CaveScan.of(SAMPLER, minX, minZ, maxX - minX, maxZ - minZ, Math.max(MIN_Y, target.floor() - 12), e.surface() + 2);
                int[] labels = new int[scan.tags.length];
                scan.components(true, labels);
                int ex = (int) Math.floor(e.x());
                int ez = (int) Math.floor(e.z());
                int from = labelNear(scan, labels, ex, ez, scan.y0, scan.y0 + scan.height - 1, 3);
                assertTrue(from != 0, e.type() + " at " + ex + " " + ez + " has an open throat");
                int to = labelNear(scan, labels, (int) target.x(), (int) target.z(), target.floor(), target.floor() + 6, 4);
                assertTrue(to != 0, "node at " + (int) target.x() + " " + (int) target.z() + " is open");
                assertEquals(to, from, e.type() + " at " + ex + " " + ez + " reaches its node at " + (int) target.x() + " " + (int) target.z());
            }
        }
    }

    /** The label of the highest open cell near a column within a Y range (0 if none). */
    private static int labelNear(CaveScan scan, int[] labels, int x, int z, int y0, int y1, int r) {
        for (int y = y1; y >= y0; y--) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dx = -r; dx <= r; dx++) {
                    if (CaveTag.open(scan.at(x + dx, y, z + dz))) {
                        return labels[scan.index(x + dx, y, z + dz)];
                    }
                }
            }
        }
        return 0;
    }

    @Test
    void columnLookupsMatchTheVolume() {
        Tunnel t = longTunnel(SAMPLER);
        assertNotNull(t);
        int x = (int) t.x(1);
        int z = (int) t.z(1);
        int floor = (int) t.floor(1);
        CaveSampler.Volume v = SAMPLER.caves().sample(x - 8, z - 8, 16, 16, floor - 4, floor + 12);
        byte[] a = new byte[17];
        byte[] b = new byte[17];
        for (int y = 0; y < 17; y++) {
            a[y] = v.at(x, floor - 4 + y, z);
            b[y] = SAMPLER.caves().at(x, floor - 4 + y, z);
        }
        assertArrayEquals(a, b);
    }
}

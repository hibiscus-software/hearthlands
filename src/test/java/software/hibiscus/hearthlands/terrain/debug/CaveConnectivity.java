/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.debug;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import software.hibiscus.hearthlands.terrain.CaveEntrances;
import software.hibiscus.hearthlands.terrain.CaveSampler;
import software.hibiscus.hearthlands.terrain.TerrainSampler;
import software.hibiscus.hearthlands.terrain.TerrainSettings;
import software.hibiscus.hearthlands.terrain.caves.CaveNetwork;
import software.hibiscus.hearthlands.terrain.caves.CaveTag;
import software.hibiscus.hearthlands.terrain.caves.Cavern;

/**
 * Flood-fills every open cave block of a square, chunk by chunk as the
 * generator samples them, joining components across chunk faces, and
 * reports how connected the network is, whether every entrance reaches it,
 * entrance counts and spacing, and example coordinates.
 * Usage: {@code CaveConnectivity <seed> <centreX> <centreZ> <size>}.
 */
public final class CaveConnectivity {
    private static final int Y0 = -60;
    private static final int Y1 = 128;
    private static final int H = Y1 - Y0 + 1;

    private static int[] parent = new int[1 << 16];
    private static long[] size = new long[1 << 16];
    private static int count;

    private static int make(long n) {
        if (count == parent.length) {
            parent = Arrays.copyOf(parent, count * 2);
            size = Arrays.copyOf(size, count * 2);
        }
        parent[count] = count;
        size[count] = n;
        return count++;
    }

    private static int find(int a) {
        while (parent[a] != a) {
            parent[a] = parent[parent[a]];
            a = parent[a];
        }
        return a;
    }

    private static void union(int a, int b) {
        a = find(a);
        b = find(b);
        if (a == b) {
            return;
        }
        if (size[a] < size[b]) {
            int t = a;
            a = b;
            b = t;
        }
        parent[b] = a;
        size[a] += size[b];
    }

    /** One chunk's local labelling: labels per cell (-1 solid) and component sizes. */
    private record Local(int[] labels, long[] sizes) {
    }

    private static Local label(byte[] tags) {
        int[] labels = new int[16 * 16 * H];
        Arrays.fill(labels, -1);
        List<Long> sizes = new ArrayList<>();
        int[] stack = new int[labels.length];
        for (int s = 0; s < labels.length; s++) {
            if (labels[s] != -1 || !CaveTag.open(tags[s])) {
                continue;
            }
            int id = sizes.size();
            long n = 0;
            int sp = 0;
            stack[sp++] = s;
            labels[s] = id;
            while (sp > 0) {
                int i = stack[--sp];
                n++;
                int y = i % H;
                int x = (i / H) % 16;
                int z = i / (H * 16);
                int[] next = {y > 0 ? i - 1 : -1, y < H - 1 ? i + 1 : -1, x > 0 ? i - H : -1, x < 15 ? i + H : -1,
                    z > 0 ? i - 16 * H : -1, z < 15 ? i + 16 * H : -1};
                for (int j : next) {
                    if (j >= 0 && labels[j] == -1 && CaveTag.open(tags[j])) {
                        labels[j] = id;
                        stack[sp++] = j;
                    }
                }
            }
            sizes.add(n);
        }
        return new Local(labels, sizes.stream().mapToLong(Long::longValue).toArray());
    }

    public static void main(String[] args) {
        long seed = Long.parseLong(args[0]);
        int cx = Integer.parseInt(args[1]);
        int cz = Integer.parseInt(args[2]);
        int sizeBlocks = Integer.parseInt(args[3]);
        TerrainSampler sampler = new TerrainSampler(seed, TerrainSettings.DEFAULT);
        CaveSampler caves = sampler.caves();
        int n = sizeBlocks / 16;
        int chunkX0 = Math.floorDiv(cx - sizeBlocks / 2, 16);
        int chunkZ0 = Math.floorDiv(cz - sizeBlocks / 2, 16);
        int bx0 = chunkX0 * 16;
        int bz0 = chunkZ0 * 16;

        // Per row: global ids of each chunk's components; the previous row's south faces.
        int[][] prevSouth = null;
        long open = 0;
        long[] airPerY = new long[H];
        // Global id of the component at each entrance, filled as rows pass.
        List<CaveEntrances.Entrance> entrances = caves.entrances().in(bx0, bz0, bx0 + sizeBlocks - 1, bz0 + sizeBlocks - 1);
        entrances.removeIf(e -> e.x() < bx0 || e.z() < bz0 || e.x() >= bx0 + sizeBlocks || e.z() >= bz0 + sizeBlocks);
        int[] entranceIds = new int[entrances.size()];
        Arrays.fill(entranceIds, -1);
        long start = System.nanoTime();
        for (int row = 0; row < n; row++) {
            final int r = row;
            Local[] locals = new Local[n];
            byte[][] tagsOf = new byte[n][];
            IntStream.range(0, n).parallel().forEach(col -> {
                CaveSampler.Volume v = caves.sample(bx0 + col * 16, bz0 + r * 16, 16, 16, Y0, Y1);
                byte[] tags = new byte[16 * 16 * H];
                if (!v.empty()) {
                    for (int z = 0; z < 16; z++) {
                        for (int x = 0; x < 16; x++) {
                            for (int y = 0; y < H; y++) {
                                tags[(z * 16 + x) * H + y] = v.at(bx0 + col * 16 + x, Y0 + y, bz0 + r * 16 + z);
                            }
                        }
                    }
                }
                tagsOf[col] = tags;
                locals[col] = label(tags);
            });
            int[][] ids = new int[n][];
            for (int col = 0; col < n; col++) {
                long[] sizes = locals[col].sizes;
                ids[col] = new int[sizes.length];
                for (int k = 0; k < sizes.length; k++) {
                    ids[col][k] = make(sizes[k]);
                    open += sizes[k];
                }
                byte[] tags = tagsOf[col];
                for (int i = 0; i < tags.length; i++) {
                    if (CaveTag.air(tags[i])) {
                        airPerY[i % H]++;
                    }
                }
            }
            // Join across west/east faces within the row, and north faces to the previous row.
            int[][] south = new int[n][16 * H];
            for (int col = 0; col < n; col++) {
                int[] lab = locals[col].labels;
                for (int x = 0; x < 16; x++) {
                    for (int y = 0; y < H; y++) {
                        int l = lab[(15 * 16 + x) * H + y];
                        south[col][x * H + y] = l < 0 ? -1 : ids[col][l];
                        if (prevSouth != null) {
                            int north = lab[x * H + y];
                            int above = prevSouth[col][x * H + y];
                            if (north >= 0 && above >= 0) {
                                union(ids[col][north], above);
                            }
                        }
                    }
                }
                if (col > 0) {
                    int[] west = locals[col - 1].labels;
                    for (int z = 0; z < 16; z++) {
                        for (int y = 0; y < H; y++) {
                            int a = west[(z * 16 + 15) * H + y];
                            int b = lab[(z * 16) * H + y];
                            if (a >= 0 && b >= 0) {
                                union(ids[col - 1][a], ids[col][b]);
                            }
                        }
                    }
                }
            }
            prevSouth = south;
            // Entrances whose centre lies in this row: the component of the highest open block near the centre.
            for (int e = 0; e < entrances.size(); e++) {
                CaveEntrances.Entrance en = entrances.get(e);
                int ex = (int) Math.floor(en.x()) - bx0;
                int ez = (int) Math.floor(en.z()) - bz0;
                if (ez / 16 != row) {
                    continue;
                }
                search:
                for (int y = H - 1; y >= 0; y--) {
                    for (int dz = -3; dz <= 3; dz++) {
                        for (int dx = -3; dx <= 3; dx++) {
                            int px = ex + dx;
                            int pz = ez + dz;
                            if (pz / 16 != row || px < 0 || px >= sizeBlocks || pz < 0) {
                                continue;
                            }
                            int col = px / 16;
                            int l = locals[col].labels[((pz % 16) * 16 + px % 16) * H + y];
                            if (l >= 0) {
                                entranceIds[e] = ids[col][l];
                                break search;
                            }
                        }
                    }
                }
            }
            if (row % 32 == 31) {
                System.out.printf("row %d/%d, %.0f s%n", row + 1, n, (System.nanoTime() - start) / 1e9);
            }
        }

        // Components.
        long largest = 0;
        int largestRoot = -1;
        int components = 0;
        long[] bins = new long[8];
        long[] binCells = new long[8];
        long[] edges = {30, 300, 3_000, 30_000, 300_000, 3_000_000, 30_000_000, Long.MAX_VALUE};
        for (int i = 0; i < count; i++) {
            if (find(i) != i) {
                continue;
            }
            components++;
            if (size[i] > largest) {
                largest = size[i];
                largestRoot = i;
            }
            for (int b = 0; b < edges.length; b++) {
                if (size[i] < edges[b]) {
                    bins[b]++;
                    binCells[b] += size[i];
                    break;
                }
            }
        }
        System.out.printf("%nArea %d x %d at (%d, %d), Y %d..%d, %.0f s%n", sizeBlocks, sizeBlocks, cx, cz, Y0, Y1, (System.nanoTime() - start) / 1e9);
        System.out.printf("Open blocks %,d (%.2f%% of the volume)%n", open, 100.0 * open / ((double) sizeBlocks * sizeBlocks * H));
        System.out.printf("Components %,d; largest %,d blocks = %.1f%% of all open blocks%n", components, largest, 100.0 * largest / open);
        String[] names = {"< 30", "30-299", "300-2,999", "3,000-29,999", "30,000-299,999", "300,000-2,999,999", "3M-30M", ">= 30M"};
        for (int b = 0; b < bins.length; b++) {
            System.out.printf("  %-18s %,8d components, %,14d blocks%n", names[b], bins[b], binCells[b]);
        }
        System.out.println("(Components cut by the square's edge count as separate here.)");

        int joined = 0;
        Map<CaveEntrances.Type, Integer> types = new EnumMap<>(CaveEntrances.Type.class);
        for (int e = 0; e < entrances.size(); e++) {
            CaveEntrances.Entrance en = entrances.get(e);
            types.merge(en.type(), 1, Integer::sum);
            int id = entranceIds[e];
            long compSize = id < 0 ? 0 : size[find(id)];
            boolean inLargest = id >= 0 && find(id) == largestRoot;
            if (compSize >= 100_000) {
                joined++;
            }
            if (id < 0 || compSize < 100_000) {
                System.out.printf("  entrance %s at %d %d: component of %,d blocks%n", en.type(), (int) en.x(), (int) en.z(), compSize);
            } else if (!inLargest) {
                System.out.printf("  entrance %s at %d %d joins a network of %,d blocks (not the largest)%n", en.type(), (int) en.x(), (int) en.z(), compSize);
            }
        }
        System.out.printf("Entrances %d (%s); %d open into a network of 100,000+ blocks%n", entrances.size(), types, joined);
        double area = (double) sizeBlocks * sizeBlocks;
        System.out.printf("One entrance per %.0f x %.0f blocks%n", Math.sqrt(area / Math.max(1, entrances.size())), Math.sqrt(area / Math.max(1, entrances.size())));
        double nearest = 0;
        for (CaveEntrances.Entrance a : entrances) {
            double best = Double.MAX_VALUE;
            for (CaveEntrances.Entrance b : entrances) {
                if (a != b) {
                    best = Math.min(best, Math.hypot(a.x() - b.x(), a.z() - b.z()));
                }
            }
            nearest += best;
        }
        System.out.printf("Mean nearest-entrance distance %.0f blocks%n", nearest / Math.max(1, entrances.size()));
        System.out.println("Cave air per Y band:");
        for (int y = 0; y < H; y += 8) {
            long sum = 0;
            for (int k = y; k < Math.min(H, y + 8); k++) {
                sum += airPerY[k];
            }
            System.out.printf("  %4d..%-4d %6.2f%%%n", Y0 + y, Math.min(Y1, Y0 + y + 7), 100.0 * sum / (area * Math.min(8, H - y)));
        }

        // Examples.
        System.out.println("Examples (seed " + seed + "):");
        for (CaveEntrances.Type t : CaveEntrances.Type.values()) {
            CaveEntrances.Entrance best = null;
            for (CaveEntrances.Entrance e : entrances) {
                if (e.type() == t && (best == null || Math.hypot(e.x(), e.z()) < Math.hypot(best.x(), best.z()))) {
                    best = e;
                }
            }
            if (best != null) {
                System.out.printf("  %s: %d %d %d (rim radius %.0f, leads to the cave at %d %d %d)%n", t, (int) best.x(), best.surface(), (int) best.z(),
                    best.radius(), (int) best.target().x(), best.target().floor(), (int) best.target().z());
            }
        }
        CaveNetwork network = caves.network();
        Cavern huge = null;
        for (int level = 0; level < network.levelCount(); level++) {
            for (CaveNetwork.Node node : network.nodesIn(level, bx0, bz0, bx0 + sizeBlocks, bz0 + sizeBlocks)) {
                Cavern c = network.cavern(node);
                if (c != null && c.huge() && (huge == null || Math.hypot(c.x(), c.z()) < Math.hypot(huge.x(), huge.z()))) {
                    huge = c;
                }
            }
        }
        if (huge != null) {
            System.out.printf("  HUGE CAVERN: %d %d %d (%.0f x %.0f across, %.0f tall)%n", (int) huge.x(), huge.floorY() + 1, (int) huge.z(),
                2 * huge.radiusX(), 2 * huge.radiusZ(), huge.height());
        }
        int hugeCount = 0;
        int caverns = 0;
        for (int level = 0; level < network.levelCount(); level++) {
            for (CaveNetwork.Node node : network.nodesIn(level, bx0, bz0, bx0 + sizeBlocks, bz0 + sizeBlocks)) {
                Cavern c = network.cavern(node);
                if (c != null && !c.room()) {
                    caverns++;
                    hugeCount += c.huge() ? 1 : 0;
                }
            }
        }
        System.out.printf("Caverns %d, huge %d (1 in %.1f)%n", caverns, hugeCount, caverns / (double) Math.max(1, hugeCount));
    }
}

/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import software.hibiscus.hearthlands.terrain.caves.CaveTag;

/**
 * A block of cave tags assembled chunk by chunk, the way the generator sees
 * them, with the terrain heights under it, and the flood fills the cave tests
 * and reports run over it.
 */
public final class CaveScan {
    public final int x0;
    public final int z0;
    public final int y0;
    public final int width;
    public final int depth;
    public final int height;
    /** Tags, indexed {@code ((z * width) + x) * height + y}, all relative. */
    public final byte[] tags;
    public final ColumnSample[] columns;

    private CaveScan(int x0, int z0, int y0, int width, int depth, int height) {
        this.x0 = x0;
        this.z0 = z0;
        this.y0 = y0;
        this.width = width;
        this.depth = depth;
        this.height = height;
        this.tags = new byte[width * depth * height];
        this.columns = new ColumnSample[width * depth];
    }

    /** Samples whole chunks covering the box, in parallel; x0 and z0 are rounded down to chunks. */
    public static CaveScan of(TerrainSampler sampler, int x0, int z0, int width, int depth, int y0, int y1) {
        int cx0 = Math.floorDiv(x0, 16);
        int cz0 = Math.floorDiv(z0, 16);
        int cw = Math.floorDiv(x0 + width - 1, 16) - cx0 + 1;
        int cd = Math.floorDiv(z0 + depth - 1, 16) - cz0 + 1;
        CaveScan scan = new CaveScan(cx0 * 16, cz0 * 16, y0, cw * 16, cd * 16, y1 - y0 + 1);
        IntStream.range(0, cw * cd).parallel().forEach(k -> {
            int bx = (cx0 + k % cw) * 16;
            int bz = (cz0 + k / cw) * 16;
            CaveSampler.Volume v = sampler.caves().sample(bx, bz, 16, 16, y0, y1);
            ColumnSample[] area = sampler.sampleArea(bx, bz, 16, 16);
            for (int dz = 0; dz < 16; dz++) {
                for (int dx = 0; dx < 16; dx++) {
                    int lx = bx + dx - scan.x0;
                    int lz = bz + dz - scan.z0;
                    scan.columns[lz * scan.width + lx] = area[dz * 16 + dx];
                    if (v.empty()) {
                        continue;
                    }
                    int base = (lz * scan.width + lx) * scan.height;
                    for (int y = 0; y < scan.height; y++) {
                        scan.tags[base + y] = v.at(bx + dx, y0 + y, bz + dz);
                    }
                }
            }
        });
        return scan;
    }

    public byte at(int x, int y, int z) {
        int lx = x - this.x0;
        int lz = z - this.z0;
        int ly = y - this.y0;
        if (lx < 0 || lz < 0 || ly < 0 || lx >= this.width || lz >= this.depth || ly >= this.height) {
            return CaveTag.SOLID;
        }
        return this.tags[(lz * this.width + lx) * this.height + ly];
    }

    public ColumnSample column(int x, int z) {
        return this.columns[(z - this.z0) * this.width + x - this.x0];
    }

    /** Highest open block of a column, or {@link Integer#MIN_VALUE}. */
    public int topOpen(int x, int z) {
        int base = ((z - this.z0) * this.width + x - this.x0) * this.height;
        for (int y = this.height - 1; y >= 0; y--) {
            if (CaveTag.open(this.tags[base + y])) {
                return this.y0 + y;
            }
        }
        return Integer.MIN_VALUE;
    }

    /** A connected group of cells. */
    public record Component(int size, boolean touchesEdge, int seed) {
    }

    /**
     * Labels the 6-connected components of open cells ({@code open = true}) or
     * solid cells; returns them, and fills {@code labels} (index + 1, 0 for
     * cells of the other kind) if it is not null.
     */
    public List<Component> components(boolean open, int[] labels) {
        int n = this.tags.length;
        int[] label = labels != null ? labels : new int[n];
        List<Component> out = new ArrayList<>();
        int[] stack = new int[1 << 16];
        int hw = this.height * this.width;
        for (int start = 0; start < n; start++) {
            if (label[start] != 0 || CaveTag.open(this.tags[start]) != open) {
                continue;
            }
            int id = out.size() + 1;
            int size = 0;
            boolean edge = false;
            int sp = 0;
            stack[sp++] = start;
            label[start] = id;
            while (sp > 0) {
                int i = stack[--sp];
                size++;
                int y = i % this.height;
                int x = (i / this.height) % this.width;
                int z = i / hw;
                if (x == 0 || z == 0 || y == 0 || x == this.width - 1 || z == this.depth - 1 || y == this.height - 1) {
                    edge = true;
                }
                for (int d = 0; d < 6; d++) {
                    int j;
                    switch (d) {
                        case 0 -> j = y > 0 ? i - 1 : -1;
                        case 1 -> j = y < this.height - 1 ? i + 1 : -1;
                        case 2 -> j = x > 0 ? i - this.height : -1;
                        case 3 -> j = x < this.width - 1 ? i + this.height : -1;
                        case 4 -> j = z > 0 ? i - hw : -1;
                        default -> j = z < this.depth - 1 ? i + hw : -1;
                    }
                    if (j >= 0 && label[j] == 0 && CaveTag.open(this.tags[j]) == open) {
                        label[j] = id;
                        if (sp == stack.length) {
                            stack = java.util.Arrays.copyOf(stack, stack.length * 2);
                        }
                        stack[sp++] = j;
                    }
                }
            }
            out.add(new Component(size, edge, start));
        }
        return out;
    }

    /** World position of a cell index, as {x, y, z}. */
    public int[] position(int i) {
        int y = i % this.height;
        int x = (i / this.height) % this.width;
        int z = i / (this.height * this.width);
        return new int[] {this.x0 + x, this.y0 + y, this.z0 + z};
    }

    /** Cell index of a world position. */
    public int index(int x, int y, int z) {
        return ((z - this.z0) * this.width + x - this.x0) * this.height + y - this.y0;
    }
}

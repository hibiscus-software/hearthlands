/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.ArrayDeque;

/**
 * Measures how clean the land's 1-block ledges are, on an integer height
 * map given row by row, with {@link #WATER} marking water columns.
 */
public final class ContourMetrics {
    public static final int WATER = Integer.MIN_VALUE;

    /** Columns this close to water (Manhattan) are left out of {@link #smallPatches}. */
    private static final int WATER_MARGIN = 3;

    private ContourMetrics() {
    }

    /** Land heights of an area, with water columns set to {@link #WATER}. */
    public static int[] heights(ColumnSample[] area) {
        int[] h = new int[area.length];
        for (int i = 0; i < area.length; i++) {
            h[i] = area[i].hasWater() ? WATER : area[i].height();
        }
        return h;
    }

    /**
     * Small same-height land patches away from water.
     *
     * @param closed patches that are islands (every neighbor lower) or pits (every neighbor higher)
     * @param small  every patch below the size limit, closed or not
     */
    public record Patches(int closed, int small) {
        @Override
        public String toString() {
            return this.closed + " closed (" + this.small + " small patches in all)";
        }
    }

    /**
     * Counts 4-connected same-height land patches smaller than
     * {@code maxArea} columns that touch neither the area's edge nor come
     * within a few blocks of water.
     */
    public static Patches smallPatches(int[] h, int width, int depth, int maxArea) {
        boolean[] wet = nearWater(h, width, depth, WATER_MARGIN);
        int[] label = new int[h.length];
        int closed = 0;
        int small = 0;
        int next = 1;
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        int[] members = new int[maxArea];
        for (int start = 0; start < h.length; start++) {
            if (h[start] == WATER || label[start] != 0) {
                continue;
            }
            int id = next++;
            int height = h[start];
            int size = 0;
            boolean excluded = false;
            boolean higher = false;
            boolean lower = false;
            label[start] = id;
            queue.add(start);
            while (!queue.isEmpty()) {
                int i = queue.poll();
                if (size < maxArea) {
                    members[size] = i;
                }
                size++;
                int x = i % width;
                int z = i / width;
                excluded |= wet[i] || x == 0 || z == 0 || x == width - 1 || z == depth - 1;
                for (int k = 0; k < 4; k++) {
                    int nx = x + (k == 0 ? -1 : k == 1 ? 1 : 0);
                    int nz = z + (k == 2 ? -1 : k == 3 ? 1 : 0);
                    if (nx < 0 || nz < 0 || nx >= width || nz >= depth) {
                        continue;
                    }
                    int n = nz * width + nx;
                    if (h[n] == WATER) {
                        continue;
                    }
                    if (h[n] == height) {
                        if (label[n] == 0) {
                            label[n] = id;
                            queue.add(n);
                        }
                    } else if (h[n] > height) {
                        higher = true;
                    } else {
                        lower = true;
                    }
                }
            }
            if (size < maxArea && !excluded) {
                small++;
                closed += higher != lower ? 1 : 0;
            }
        }
        return new Patches(closed, small);
    }

    /**
     * How ragged the ledges are.
     *
     * @param length    total ledge length in blocks
     * @param turns     corners per 100 blocks of ledge (a staircase along a smooth diagonal has many)
     * @param reversals direction changes per 100 blocks: two corners in a row that turn the same way,
     *                  so the ledge doubles back. A smooth curve only has a few, where its heading
     *                  passes an axis direction; tongues, notches and bumps add two each.
     */
    public record Raggedness(long length, double turns, double reversals) {
        @Override
        public String toString() {
            return String.format("%.2f direction changes and %.1f corners per 100 blocks of ledge (%d blocks)", this.reversals, this.turns, this.length);
        }
    }

    /**
     * Follows every ledge as an oriented line of unit segments (higher land
     * on the left) and counts its corners. Saddle corners, water and the
     * area edge end a line.
     */
    public static Raggedness raggedness(int[] h, int width, int depth) {
        // Segment ids: 2 * cell + 0 for the edge to the +x neighbor, 2 * cell + 1 for the edge to the +z neighbor.
        boolean[] visited = new boolean[h.length * 2];
        long length = 0;
        long turns = 0;
        long reversals = 0;
        int[] seg = new int[4];
        // First lines with a start, then closed loops.
        for (int pass = 0; pass < 2; pass++) {
            for (int id = 0; id < visited.length; id++) {
                if (visited[id] || !segment(h, width, depth, id, seg)) {
                    continue;
                }
                if (pass == 0 && step(h, width, depth, seg, false) != null) {
                    continue;
                }
                int[] s = seg.clone();
                int firstTurn = 0;
                int lastTurn = 0;
                int corners = 0;
                while (true) {
                    visited[segmentId(width, s)] = true;
                    length++;
                    int[] n = step(h, width, depth, s, true);
                    if (n == null) {
                        break;
                    }
                    int turn = s[2] * n[3] - s[3] * n[2];
                    if (turn != 0) {
                        turns++;
                        corners++;
                        if (lastTurn == turn) {
                            reversals++;
                        }
                        if (firstTurn == 0) {
                            firstTurn = turn;
                        }
                        lastTurn = turn;
                    }
                    if (visited[segmentId(width, n)]) {
                        // Closed loop: the last corner and the first are consecutive too.
                        if (corners >= 2 && lastTurn == firstTurn) {
                            reversals++;
                        }
                        break;
                    }
                    s = n;
                }
            }
        }
        double per = length == 0 ? 0.0 : 100.0 / length;
        return new Raggedness(length, turns * per, reversals * per);
    }

    /** Mean absolute discrete Laplacian over land columns whose four neighbors are land. */
    public static double roughness(int[] h, int width, int depth) {
        long sum = 0;
        long count = 0;
        for (int z = 1; z + 1 < depth; z++) {
            for (int x = 1; x + 1 < width; x++) {
                int i = z * width + x;
                int c = h[i];
                int a = h[i - 1];
                int b = h[i + 1];
                int d = h[i - width];
                int e = h[i + width];
                if (c == WATER || a == WATER || b == WATER || d == WATER || e == WATER) {
                    continue;
                }
                sum += Math.abs(a + b + d + e - 4 * c);
                count++;
            }
        }
        return count == 0 ? 0.0 : (double) sum / count;
    }

    /**
     * Land columns whose surface differs from that of all their land
     * neighbors, which share one other surface (at least three of them).
     */
    public static int isolatedSurfaces(ColumnSample[] area, int width, int depth) {
        int count = 0;
        for (int z = 1; z + 1 < depth; z++) {
            for (int x = 1; x + 1 < width; x++) {
                ColumnSample c = area[z * width + x];
                if (c.hasWater()) {
                    continue;
                }
                SurfaceKind other = null;
                int land = 0;
                boolean same = true;
                for (ColumnSample n : new ColumnSample[] {area[z * width + x - 1], area[z * width + x + 1], area[(z - 1) * width + x], area[(z + 1) * width + x]}) {
                    if (n.hasWater()) {
                        continue;
                    }
                    land++;
                    if (other == null) {
                        other = n.surface();
                    } else if (other != n.surface()) {
                        same = false;
                    }
                }
                if (land >= 3 && same && other != c.surface()) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * Share of land columns, in percent, that stand one or more blocks above
     * or below all four neighbors: single-block bumps and pits.
     */
    public static double specklePercent(int[] area, int width, int depth) {
        long land = 0;
        long speckles = 0;
        for (int z = 1; z + 1 < depth; z++) {
            for (int x = 1; x + 1 < width; x++) {
                int h = area[z * width + x];
                if (h == WATER) {
                    continue;
                }
                land++;
                int above = 0;
                int below = 0;
                for (int n : new int[] {area[z * width + x - 1], area[z * width + x + 1], area[(z - 1) * width + x], area[(z + 1) * width + x]}) {
                    if (n != WATER && n > h) {
                        above++;
                    } else if (n != WATER && n < h) {
                        below++;
                    }
                }
                if (above == 4 || below == 4) {
                    speckles++;
                }
            }
        }
        return land == 0 ? 0.0 : 100.0 * speckles / land;
    }

    /** Copies the centered {@code size} x {@code size} square out of a larger map. */
    public static int[] middle(int[] h, int width, int size) {
        int[] out = new int[size * size];
        int off = (width - size) / 2;
        for (int z = 0; z < size; z++) {
            System.arraycopy(h, (z + off) * width + off, out, z * size, size);
        }
        return out;
    }

    private static boolean[] nearWater(int[] h, int width, int depth, int reach) {
        boolean[] near = new boolean[h.length];
        for (int z = 0; z < depth; z++) {
            for (int x = 0; x < width; x++) {
                if (h[z * width + x] != WATER) {
                    continue;
                }
                for (int dz = -reach; dz <= reach; dz++) {
                    int r = reach - Math.abs(dz);
                    for (int dx = -r; dx <= r; dx++) {
                        int nx = x + dx;
                        int nz = z + dz;
                        if (nx >= 0 && nz >= 0 && nx < width && nz < depth) {
                            near[nz * width + nx] = true;
                        }
                    }
                }
            }
        }
        return near;
    }

    private static int segmentId(int width, int[] s) {
        return s[0] * 2 + s[1];
    }

    /**
     * Fills {@code out} with {cell, axis, dirX, dirZ} for segment {@code id}
     * if it is a ledge between two land columns, oriented so the higher one
     * is on the left.
     */
    private static boolean segment(int[] h, int width, int depth, int id, int[] out) {
        int cell = id >> 1;
        int axis = id & 1;
        int x = cell % width;
        int z = cell / width;
        int other;
        if (axis == 0) {
            if (x + 1 >= width) {
                return false;
            }
            other = cell + 1;
        } else {
            if (z + 1 >= depth) {
                return false;
            }
            other = cell + width;
        }
        int a = h[cell];
        int b = h[other];
        if (a == WATER || b == WATER || a == b) {
            return false;
        }
        // Left of direction (dx, dz) is (-dz, dx). The normal points from the cell to the other one if that is higher.
        int nx = axis == 0 ? (b > a ? 1 : -1) : 0;
        int nz = axis == 1 ? (b > a ? 1 : -1) : 0;
        out[0] = cell;
        out[1] = axis;
        out[2] = nz;
        out[3] = -nx;
        return true;
    }

    /** The two heights a segment separates, as one key. */
    private static long key(int[] h, int width, int[] s) {
        int other = s[1] == 0 ? s[0] + 1 : s[0] + width;
        int a = h[s[0]];
        int b = h[other];
        return ((long) Math.min(a, b) << 32) ^ (Math.max(a, b) & 0xFFFFFFFFL);
    }

    /**
     * The segment after {@code s} along its ledge ({@code forward}), or the
     * one before it. Null if the ledge ends or splits there.
     */
    private static int[] step(int[] h, int width, int depth, int[] s, boolean forward) {
        long key = key(h, width, s);
        // Corners in doubled coordinates. A segment's corners are its edge's two ends.
        int cx = s[0] % width;
        int cz = s[0] / width;
        // Edge to +x: corners (cx+1, cz) and (cx+1, cz+1). Edge to +z: corners (cx, cz+1) and (cx+1, cz+1).
        int ax = s[1] == 0 ? cx + 1 : cx;
        int az = s[1] == 0 ? cz : cz + 1;
        int bx = cx + 1;
        int bz = cz + 1;
        int dx = s[2];
        int dz = s[3];
        // Start and end corner along the direction.
        boolean aFirst = (bx - ax) * dx + (bz - az) * dz > 0;
        int ex = forward ? (aFirst ? bx : ax) : (aFirst ? ax : bx);
        int ez = forward ? (aFirst ? bz : az) : (aFirst ? az : bz);
        int[] found = null;
        int[] candidate = new int[4];
        int[][] dirs = {{-dz, dx}, {dx, dz}, {dz, -dx}};
        for (int[] d : dirs) {
            // Forward: segment leaving the end corner in direction d. Backward: segment arriving at the start corner in direction d.
            int sx = forward ? ex : ex - d[0];
            int sz = forward ? ez : ez - d[1];
            if (!segmentFrom(h, width, depth, sx, sz, d[0], d[1], candidate) || key(h, width, candidate) != key) {
                continue;
            }
            if (found != null) {
                return null;
            }
            found = candidate.clone();
        }
        return found;
    }

    /** The oriented segment from corner (x, z) in direction (dx, dz), if there is one going that way. */
    private static boolean segmentFrom(int[] h, int width, int depth, int x, int z, int dx, int dz, int[] out) {
        // Cells on the left and right, from doubled coordinates.
        int lx = Math.floorDiv(2 * x + dx - dz - 1, 2);
        int lz = Math.floorDiv(2 * z + dz + dx - 1, 2);
        int rx = Math.floorDiv(2 * x + dx + dz - 1, 2);
        int rz = Math.floorDiv(2 * z + dz - dx - 1, 2);
        if (lx < 0 || lz < 0 || rx < 0 || rz < 0 || lx >= width || rx >= width || lz >= depth || rz >= depth) {
            return false;
        }
        int left = h[lz * width + lx];
        int right = h[rz * width + rx];
        if (left == WATER || right == WATER || left <= right) {
            return false;
        }
        int cell = Math.min(lz * width + lx, rz * width + rx);
        out[0] = cell;
        out[1] = lz == rz ? 0 : 1;
        out[2] = dx;
        out[3] = dz;
        return true;
    }
}

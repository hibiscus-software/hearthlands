/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/**
 * Measures how straight the 1-block land ledges are. A ledge segment is the
 * boundary between two neighboring land columns of different height. A
 * straight run is a line of such segments, one after another along the
 * x or z axis, that all join the same two heights in the same direction.
 * Long runs are the "ruler-straight terrace" look.
 */
public final class ContourMetrics {
    /**
     * @param longest longest straight run, in blocks
     * @param over12  number of runs longer than 12 blocks
     * @param runs    number of runs of length 2 or more
     * @param where   {x, z} block offset of the start of the longest run, inside the area
     */
    public record Result(int longest, int over12, int runs, int[] where) {
        @Override
        public String toString() {
            return "longest " + this.longest + " (at +" + this.where[0] + ",+" + this.where[1] + "), runs > 12: " + this.over12 + " of " + this.runs;
        }
    }

    public static final int WATER = Integer.MIN_VALUE;

    private ContourMetrics() {
    }

    public static Result measure(ColumnSample[] area, int width, int depth) {
        int[] heights = new int[area.length];
        for (int i = 0; i < area.length; i++) {
            heights[i] = area[i].hasWater() ? WATER : area[i].height();
        }
        return measure(heights, width, depth);
    }

    /** Land heights, row by row; {@link #WATER} marks water columns. */
    public static Result measure(int[] area, int width, int depth) {
        int longest = 0;
        int over12 = 0;
        int runs = 0;
        int[] where = {0, 0};
        // Segments between (x, z) and (x + 1, z), running along z.
        for (int x = 0; x + 1 < width; x++) {
            int run = 0;
            long key = Long.MIN_VALUE;
            for (int z = 0; z <= depth; z++) {
                long k = z < depth ? edgeKey(area[z * width + x], area[z * width + x + 1]) : Long.MIN_VALUE;
                if (k != Long.MIN_VALUE && k == key) {
                    run++;
                } else {
                    if (run >= 2) {
                        runs++;
                        over12 += run > 12 ? 1 : 0;
                    }
                    if (run > longest) {
                        longest = run;
                        where = new int[] {x, z - run};
                    }
                    run = k == Long.MIN_VALUE ? 0 : 1;
                    key = k;
                }
            }
        }
        // Segments between (x, z) and (x, z + 1), running along x.
        for (int z = 0; z + 1 < depth; z++) {
            int run = 0;
            long key = Long.MIN_VALUE;
            for (int x = 0; x <= width; x++) {
                long k = x < width ? edgeKey(area[z * width + x], area[(z + 1) * width + x]) : Long.MIN_VALUE;
                if (k != Long.MIN_VALUE && k == key) {
                    run++;
                } else {
                    if (run >= 2) {
                        runs++;
                        over12 += run > 12 ? 1 : 0;
                    }
                    if (run > longest) {
                        longest = run;
                        where = new int[] {x - run, z};
                    }
                    run = k == Long.MIN_VALUE ? 0 : 1;
                    key = k;
                }
            }
        }
        return new Result(longest, over12, runs, where);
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

    /** Identifies a ledge segment by its two heights in order, or MIN_VALUE if there is none. */
    private static long edgeKey(int a, int b) {
        if (a == WATER || b == WATER || a == b) {
            return Long.MIN_VALUE;
        }
        return ((long) a << 32) ^ (b & 0xFFFFFFFFL);
    }
}

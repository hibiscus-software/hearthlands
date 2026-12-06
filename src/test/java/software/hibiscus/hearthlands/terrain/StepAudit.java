/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.PriorityQueue;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.stream.IntStream;

/**
 * Checks the water-level step rules on a sampled area:
 * <ul>
 * <li>{@code pairs}: water columns side by side at different levels that are not the end of a
 * ramp (flowing water of amount 1) one block above the lower water, or where the higher
 * column's water reaches down beside a lower ramp block;</li>
 * <li>{@code ramp}: ramp blocks not fed by exactly one more from the row behind (a source
 * behind amount 7), or beside two sources (vanilla would make them a source), so vanilla
 * water would not stay as placed;</li>
 * <li>{@code spacing}: steps closer than 24 blocks along a river or 12 along a creek;</li>
 * <li>{@code arms}: channel arms at different levels within 12 blocks of each other that are not
 * joined through a step (puddles of fewer than {@link #ARM_MIN} columns at a drying creek head
 * are not arms);</li>
 * <li>{@code junction}: creek steps within 16 blocks of river water;</li>
 * <li>{@code still}: steps within 8 blocks of an oxbow or a pond;</li>
 * <li>{@code far arms}: like {@code arms}, but three or more levels apart: mostly separate
 * channels on different ground rather than arms of one channel.</li>
 * </ul>
 * Rules are checked for columns at least {@link #MARGIN} blocks inside the area.
 */
public final class StepAudit {
    public static final int MARGIN = 40;
    static final int ARM_MIN = 12;
    static final String[] RULES = {"pairs", "spacing", "arms", "junction", "still", "far arms", "ramp"};

    private final ColumnSample[] area;
    private final int width;
    private final int depth;
    final long[] counts = new long[RULES.length];
    long steps;
    final List<String> examples = new ArrayList<>();
    private final int x0;
    private final int z0;

    private StepAudit(ColumnSample[] area, int x0, int z0, int width, int depth) {
        this.area = area;
        this.x0 = x0;
        this.z0 = z0;
        this.width = width;
        this.depth = depth;
    }

    public static StepAudit run(ColumnSample[] area, int x0, int z0, int width, int depth) {
        StepAudit audit = new StepAudit(area, x0, z0, width, depth);
        audit.check();
        return audit;
    }

    public long violations() {
        return Arrays.stream(this.counts).sum();
    }

    @Override
    public String toString() {
        StringBuilder b = new StringBuilder(this.steps + " step columns");
        for (int i = 0; i < RULES.length; i++) {
            b.append(", ").append(RULES[i]).append(' ').append(this.counts[i]);
        }
        return b.append(this.examples.isEmpty() ? "" : " e.g. " + this.examples).toString();
    }

    private ColumnSample at(int x, int z) {
        return this.area[z * this.width + x];
    }

    private static boolean flowing(ColumnSample c) {
        return c.waterType() == WaterType.RIVER || c.waterType() == WaterType.CREEK;
    }

    private void fail(int rule, int x, int z, String what) {
        this.counts[rule]++;
        if (this.examples.size() < 8) {
            this.examples.add(RULES[rule] + " " + (this.x0 + x) + "," + (this.z0 + z) + " " + what);
        }
    }

    private void check() {
        for (int z = MARGIN; z < this.depth - MARGIN; z++) {
            for (int x = MARGIN; x < this.width - MARGIN; x++) {
                ColumnSample c = this.at(x, z);
                if (!c.hasWater()) {
                    continue;
                }
                // A ramp's end, beside the lower water, is where the step is.
                boolean step = false;
                for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    ColumnSample n = this.at(x + d[0], z + d[1]);
                    step |= n.hasWater() && n.waterLevel() < c.waterLevel();
                }
                if (step) {
                    this.steps++;
                }
                // Neighbors to the east and south, so each pair is seen once.
                for (int k = 0; k < 2; k++) {
                    ColumnSample n = this.at(x + (k == 0 ? 1 : 0), z + (k == 0 ? 0 : 1));
                    if (!n.hasWater() || n.waterLevel() == c.waterLevel()) {
                        continue;
                    }
                    ColumnSample hi = n.waterLevel() > c.waterLevel() ? n : c;
                    ColumnSample lo = hi == n ? c : n;
                    boolean lowFlowing = lo.flow() < ColumnSample.SOURCE && hi.height() < lo.waterLevel();
                    if (hi.waterLevel() != lo.waterLevel() + 1 || hi.flow() != 1 || lowFlowing) {
                        this.fail(0, x, z, c + " beside " + n);
                    }
                }
                if (c.step() == StepRole.RAMP) {
                    this.checkRamp(x, z, c);
                }
                if (!flowing(c)) {
                    continue;
                }
                if (step) {
                    this.checkStepClearance(x, z, c);
                }
                if (step) {
                    this.checkSpacing(x, z, c);
                }
                this.checkArms(x, z, c);
            }
        }
    }

    /**
     * A ramp block's amount is what vanilla would give it: one less than the
     * most its neighbours at the same level hold (a source holds 8).
     */
    private void checkRamp(int x, int z, ColumnSample c) {
        int most = 0;
        int sources = 0;
        for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            ColumnSample n = this.at(x + d[0], z + d[1]);
            if (n.hasWater() && n.waterLevel() == c.waterLevel()) {
                most = Math.max(most, n.flow());
                sources += n.flow() == ColumnSample.SOURCE ? 1 : 0;
            } else if (n.hasWater() && n.waterLevel() > c.waterLevel() && n.height() < c.waterLevel()) {
                most = ColumnSample.SOURCE;
                sources++;
            }
        }
        if (most - 1 != c.flow() || sources >= 2) {
            this.fail(6, x, z, c + " fed by " + most + ", " + sources + " sources beside it");
        }
    }

    private void checkStepClearance(int x, int z, ColumnSample c) {
        boolean creek = c.waterType() == WaterType.CREEK;
        int r = creek ? 16 : 8;
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                int d2 = dx * dx + dz * dz;
                if (d2 > r * r) {
                    continue;
                }
                ColumnSample n = this.at(x + dx, z + dz);
                WaterType t = n.waterType();
                if (creek && t == WaterType.RIVER) {
                    this.fail(3, x, z, c + " near river");
                    return;
                }
                if (d2 <= 64 && (t == WaterType.OXBOW || t == WaterType.POND)) {
                    this.fail(4, x, z, c + " near " + t);
                    return;
                }
            }
        }
    }

    /**
     * From a ramp's end, the nearest ramp end of another level of the same water
     * family, measured along the water.
     */
    private void checkSpacing(int x, int z, ColumnSample c) {
        int min = c.waterType() == WaterType.RIVER ? 24 : 12;
        double found = this.pathTo(x, z, min, c.waterType(), n -> n.flow() == 1 && n.waterLevel() != c.waterLevel());
        if (found < min - 1.5) {
            this.fail(1, x, z, c + " next step " + String.format("%.1f", found));
        }
    }

    /**
     * Water within 12 blocks at another level must be reachable along the
     * water within a short path; otherwise it is a separate arm.
     */
    private void checkArms(int x, int z, ColumnSample c) {
        int r = 12;
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                int d2 = dx * dx + dz * dz;
                if (d2 > r * r) {
                    continue;
                }
                ColumnSample n = this.at(x + dx, z + dz);
                if (!flowing(n) || n.waterType() != c.waterType() || n.waterLevel() == c.waterLevel()) {
                    continue;
                }
                if (this.puddle(x, z) || this.puddle(x + dx, z + dz)) {
                    continue;
                }
                double e = Math.sqrt(d2);
                int tx = x + dx;
                int tz = z + dz;
                double path = this.pathTo(x, z, 2.0 * e + 10.0, c.waterType(), null, tx, tz);
                if (Double.isInfinite(path)) {
                    this.fail(Math.abs(n.waterLevel() - c.waterLevel()) > 2 ? 5 : 2, x, z, c + " vs " + n + " at " + (this.x0 + tx) + "," + (this.z0 + tz));
                    return;
                }
            }
        }
    }

    /** Whether a water column belongs to a patch of fewer than {@link #ARM_MIN} connected columns. */
    private boolean puddle(int x, int z) {
        WaterType type = this.at(x, z).waterType();
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        queue.add(new int[] {x, z});
        seen.add(((long) x << 32) | (z & 0xFFFFFFFFL));
        while (!queue.isEmpty() && seen.size() < ARM_MIN) {
            int[] p = queue.poll();
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = p[0] + dx;
                    int nz = p[1] + dz;
                    if (nx < 0 || nz < 0 || nx >= this.width || nz >= this.depth || this.at(nx, nz).waterType() != type) {
                        continue;
                    }
                    if (seen.add(((long) nx << 32) | (nz & 0xFFFFFFFFL))) {
                        queue.add(new int[] {nx, nz});
                    }
                }
            }
        }
        return seen.size() < ARM_MIN;
    }

    private double pathTo(int x, int z, double limit, WaterType type, java.util.function.Predicate<ColumnSample> goal) {
        return this.pathTo(x, z, limit, type, goal, -1, -1);
    }

    /** Octile shortest path through water of one type, up to {@code limit}; infinite if not found. */
    private double pathTo(int x, int z, double limit, WaterType type, java.util.function.Predicate<ColumnSample> goal, int tx, int tz) {
        int r = (int) Math.ceil(limit) + 1;
        int side = 2 * r + 1;
        double[] dist = new double[side * side];
        Arrays.fill(dist, Double.POSITIVE_INFINITY);
        PriorityQueue<double[]> queue = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
        dist[r * side + r] = 0.0;
        queue.add(new double[] {0.0, x, z});
        while (!queue.isEmpty()) {
            double[] e = queue.poll();
            int cx = (int) e[1];
            int cz = (int) e[2];
            if (e[0] > dist[(cz - z + r) * side + cx - x + r]) {
                continue;
            }
            ColumnSample here = this.at(cx, cz);
            if (goal != null ? goal.test(here) : cx == tx && cz == tz) {
                return e[0];
            }
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = cx + dx;
                    int nz = cz + dz;
                    if ((dx == 0 && dz == 0) || Math.abs(nx - x) > r || Math.abs(nz - z) > r || nx < 0 || nz < 0 || nx >= this.width || nz >= this.depth) {
                        continue;
                    }
                    ColumnSample n = this.at(nx, nz);
                    if (n.waterType() != type) {
                        continue;
                    }
                    double d = e[0] + (dx != 0 && dz != 0 ? Math.sqrt(2.0) : 1.0);
                    int i = (nz - z + r) * side + nx - x + r;
                    if (d <= limit && d < dist[i]) {
                        dist[i] = d;
                        queue.add(new double[] {d, nx, nz});
                    }
                }
            }
        }
        return Double.POSITIVE_INFINITY;
    }

    /**
     * Audits a large square on several seeds, in parallel tiles:
     * {@code seed... [-size N]}, default 4096 blocks around the origin and five seeds.
     */
    public static void main(String[] args) {
        int size = 4096;
        List<Long> seeds = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("-size")) {
                size = Integer.parseInt(args[++i]);
            } else {
                seeds.add(Long.parseLong(args[i]));
            }
        }
        if (seeds.isEmpty()) {
            seeds.addAll(List.of(12345L, -7L, 0x5EED_CAFEL, 1L, 987654321L));
        }
        int tile = 512;
        int tiles = size / tile;
        for (long seed : seeds) {
            TerrainSampler sampler = new TerrainSampler(seed, TerrainSettings.DEFAULT);
            AtomicLongArray totals = new AtomicLongArray(RULES.length + 1);
            List<String> examples = java.util.Collections.synchronizedList(new ArrayList<>());
            long start = System.nanoTime();
            int half = size / 2;
            IntStream.range(0, tiles * tiles).parallel().forEach(t -> {
                int tx0 = -half + (t % tiles) * tile - MARGIN;
                int tz0 = -half + (t / tiles) * tile - MARGIN;
                int s = tile + 2 * MARGIN;
                StepAudit a = run(sampler.sampleArea(tx0, tz0, s, s), tx0, tz0, s, s);
                for (int i = 0; i < RULES.length; i++) {
                    totals.addAndGet(i, a.counts[i]);
                }
                totals.addAndGet(RULES.length, a.steps);
                if (examples.size() < 12) {
                    examples.addAll(a.examples.subList(0, Math.min(3, a.examples.size())));
                }
            });
            StringBuilder b = new StringBuilder("seed " + seed + " " + size + "^2: " + totals.get(RULES.length) + " step columns");
            for (int i = 0; i < RULES.length; i++) {
                b.append(", ").append(RULES[i]).append(' ').append(totals.get(i));
            }
            System.out.println(b + String.format(" (%.0f s)", (System.nanoTime() - start) / 1e9));
            examples.stream().limit(12).forEach(e -> System.out.println("  " + e));
        }
    }
}

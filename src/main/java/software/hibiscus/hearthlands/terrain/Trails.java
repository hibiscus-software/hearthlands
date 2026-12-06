/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.ArrayList;
import java.util.List;

import software.hibiscus.hearthlands.terrain.noise.CellCache;
import software.hibiscus.hearthlands.terrain.noise.Hashing;
import software.hibiscus.hearthlands.terrain.noise.SimplexNoise;

/**
 * Animal trails: narrow worn paths that wind across the grassland, most of
 * them toward water. A pure function of the seed and position.
 *
 * <p>Each cell of a jittered grid holds at most one trail. It starts at a
 * point in the cell and is traced in short steps, each turning a little
 * toward lower water distance, away from steep ground and along a slow
 * meander noise, until it reaches a shore or its length runs out. Some
 * trails fork: a second line leaves the first part-way along at an angle
 * and finds its own way. A trail never leaves the 3x3 cells around its own,
 * so a column only looks at those.
 *
 * <p>Across a trail: a centre of coarse dirt, rooted dirt and granite in
 * short irregular runs, one or two blocks wide, and a block of sparse grass
 * on each side with a few centre blocks breaking into it. Width and line
 * wobble a little along the trail. Trails only change the top of turf
 * columns, so where one reaches water the shore materials take over.
 */
public final class Trails {
    /**
     * A trail's centre line as points, for the preview and tests.
     *
     * @param xs          x of each point
     * @param zs          z of each point
     * @param endsAtWater whether the trail ends at a shore
     * @param fork        whether this line forks off another trail
     */
    public record Trail(int[] xs, int[] zs, boolean endsAtWater, boolean fork) {
        /** Length along the line, in blocks. */
        public double length() {
            double total = 0.0;
            for (int i = 1; i < this.xs.length; i++) {
                total += Math.hypot(this.xs[i] - this.xs[i - 1], this.zs[i] - this.zs[i - 1]);
            }
            return total;
        }
    }

    /** Distance between route points. */
    private static final double STEP = 4.0;
    /** Candidate turns per step, in degrees. */
    private static final double[] TURNS = {-32.0, -16.0, 0.0, 16.0, 32.0};
    /** A route has reached the shore when water is this near. */
    private static final double SHORE = 1.5;
    /** Narrowest and widest centre half-width; the narrowest still joins on diagonals. */
    private static final double MIN_HALF = 0.72;
    private static final double MAX_HALF = 1.15;
    /** Width of the sparse grass edge. */
    private static final double EDGE = 1.0;
    /** Sideways wobble of the line, in blocks. */
    private static final double WOBBLE = 0.45;
    /** Bucket size of the segment index, in blocks. */
    private static final int BUCKET = 16;
    /** Passes of the single-block filter. */
    private static final int PASSES = 4;
    /** Segments are listed in every bucket they come this near. */
    private static final double BUCKET_REACH = MAX_HALF + EDGE + WOBBLE + 0.5;

    /** One piece of a trail's line, with its distance along the trail at the start. */
    private record Segment(double x0, double z0, double x1, double z1, double s0, long hash) {
    }

    /** One traced line (a trail or a fork). */
    private record Line(double[] xs, double[] zs, boolean water, boolean fork, long hash) {
    }

    private final TerrainSampler sampler;
    private final HeightLayers layers;
    private final TerrainSettings.Trails t;
    private final long seed;
    private final SimplexNoise meander;
    private final SimplexNoise along;
    private final SimplexNoise material;
    private final SimplexNoise speckle;
    private final CellCache<Line[]> cells;
    private final CellCache<Segment[]> buckets;

    Trails(TerrainSampler sampler) {
        this.sampler = sampler;
        this.layers = sampler.layers();
        this.t = sampler.settings().features().trails();
        this.seed = Hashing.derive(sampler.seed(), "trails");
        this.meander = new SimplexNoise(Hashing.derive(this.seed, "meander"));
        this.along = new SimplexNoise(Hashing.derive(this.seed, "along"));
        this.material = new SimplexNoise(Hashing.derive(this.seed, "material"));
        this.speckle = new SimplexNoise(Hashing.derive(this.seed, "speckle"));
        this.cells = new CellCache<>(256, this::linesIn);
        this.buckets = new CellCache<>(4096, this::bucket);
    }

    // Columns.

    /**
     * The trail surface of a column (centre material or edge), or null off
     * trails. {@code current} is the column's own turf (grass, sparse grass or wet turf).
     */
    public SurfaceKind surfaceAt(int x, int z, SurfaceKind current) {
        int bx = Math.floorDiv(x, BUCKET);
        int bz = Math.floorDiv(z, BUCKET);
        int lx = x - bx * BUCKET;
        int lz = z - bz * BUCKET;
        if (lx >= PASSES && lx < BUCKET - PASSES && lz >= PASSES && lz < BUCKET - PASSES && this.buckets.get(bx, bz).length == 0) {
            return null;
        }
        // No single block of one material: a column three of its four neighbours
        // outvote takes theirs, in passes until none is left nearby.
        int n = 2 * PASSES + 1;
        SurfaceKind[] grid = new SurfaceKind[n * n];
        for (int dz = -PASSES; dz <= PASSES; dz++) {
            for (int dx = -PASSES; dx <= PASSES; dx++) {
                if (Math.abs(dx) + Math.abs(dz) <= PASSES) {
                    grid[(dz + PASSES) * n + dx + PASSES] = this.raw(x + dx, z + dz);
                }
            }
        }
        for (int pass = 1; pass <= PASSES; pass++) {
            SurfaceKind[] next = new SurfaceKind[n * n];
            int reach = PASSES - pass;
            for (int dz = -reach; dz <= reach; dz++) {
                for (int dx = -reach; dx <= reach; dx++) {
                    if (Math.abs(dx) + Math.abs(dz) <= reach) {
                        int i = (dz + PASSES) * n + dx + PASSES;
                        next[i] = vote(grid[i], grid[i - 1], grid[i + 1], grid[i - n], grid[i + n]);
                    }
                }
            }
            grid = next;
        }
        return grid[PASSES * n + PASSES];
    }

    /** A column's surface, or the one three or four of its neighbours share if that differs. */
    private static SurfaceKind vote(SurfaceKind own, SurfaceKind w, SurfaceKind e, SurfaceKind n, SurfaceKind s) {
        SurfaceKind[] all = {w, e, n, s};
        for (int i = 0; i < 2; i++) {
            int votes = 0;
            for (SurfaceKind m : all) {
                votes += m == all[i] ? 1 : 0;
            }
            if (votes >= 3) {
                return all[i];
            }
        }
        return own;
    }

    /** The trail surface of a column before single blocks are filtered out. */
    private SurfaceKind raw(int x, int z) {
        Segment[] near = this.buckets.get(Math.floorDiv(x, BUCKET), Math.floorDiv(z, BUCKET));
        if (near.length == 0) {
            return null;
        }
        double px = x + 0.5;
        double pz = z + 0.5;
        double best = Double.POSITIVE_INFINITY;
        double bestS = 0.0;
        long bestHash = 0L;
        double[] out = new double[2];
        for (Segment seg : near) {
            double d = this.offsetDistance(seg, px, pz, out);
            if (d < best) {
                best = d;
                bestS = out[1];
                bestHash = seg.hash();
            }
        }
        double half = this.halfWidth(bestS, bestHash);
        if (best < half) {
            return this.centre(x, z, bestS, bestHash);
        }
        if (best < half + EDGE) {
            // A few centre blocks break into the edge.
            double u = Hashing.unit(Hashing.hash(this.seed ^ 0xED6EL, x, z));
            return u < 0.12 ? this.centre(x, z, bestS, bestHash) : SurfaceKind.TRAIL_EDGE;
        }
        return null;
    }

    /** Whether any part of a trail is within {@code margin} blocks of a column. */
    public boolean near(int x, int z, double margin) {
        double reach = margin + MAX_HALF + EDGE + WOBBLE;
        int r = (int) Math.ceil(reach);
        double px = x + 0.5;
        double pz = z + 0.5;
        for (int bz = Math.floorDiv(z - r, BUCKET); bz <= Math.floorDiv(z + r, BUCKET); bz++) {
            for (int bx = Math.floorDiv(x - r, BUCKET); bx <= Math.floorDiv(x + r, BUCKET); bx++) {
                for (Segment seg : this.buckets.get(bx, bz)) {
                    if (segmentDistance(seg, px, pz, null) <= reach) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Trails that pass through a rectangle. */
    public List<Trail> trailsIn(int minX, int minZ, int maxX, int maxZ) {
        double c = this.t.cellSize();
        List<Trail> out = new ArrayList<>();
        for (int j = TerrainMath.floor(minZ / c) - 1; j <= TerrainMath.floor(maxZ / c) + 1; j++) {
            for (int i = TerrainMath.floor(minX / c) - 1; i <= TerrainMath.floor(maxX / c) + 1; i++) {
                for (Line line : this.cells.get(i, j)) {
                    boolean inside = false;
                    for (int k = 0; k < line.xs().length && !inside; k++) {
                        inside = line.xs()[k] >= minX && line.xs()[k] <= maxX && line.zs()[k] >= minZ && line.zs()[k] <= maxZ;
                    }
                    if (inside) {
                        int[] xs = new int[line.xs().length];
                        int[] zs = new int[line.zs().length];
                        for (int k = 0; k < xs.length; k++) {
                            xs[k] = (int) Math.floor(line.xs()[k]);
                            zs[k] = (int) Math.floor(line.zs()[k]);
                        }
                        out.add(new Trail(xs, zs, line.water(), line.fork()));
                    }
                }
            }
        }
        return out;
    }

    /** Centre half-width at a distance along a trail: one or two blocks across, changing slowly. */
    private double halfWidth(double s, long hash) {
        double n = this.along.sample(s / 30.0, (hash & 0xFFFF) * 0.37);
        return TerrainMath.lerp(MIN_HALF, MAX_HALF, TerrainMath.smoothstep(-0.35, 0.35, n));
    }

    /** Centre material in short irregular runs along the trail; granite is the least common. */
    private SurfaceKind centre(int x, int z, double s, long hash) {
        double v = 0.8 * this.material.sample(s / 7.0, (hash & 0xFFFF) * 0.53) + 0.35 * this.speckle.sample(x / 2.3, z / 2.3);
        if (v < -0.42) {
            return SurfaceKind.TRAIL_GRANITE;
        }
        return v < 0.12 ? SurfaceKind.TRAIL_COARSE_DIRT : SurfaceKind.TRAIL_ROOTED_DIRT;
    }

    /**
     * Distance from a point to a segment's line after the line's sideways
     * wobble; {@code out[1]} gets the distance along the trail.
     */
    private double offsetDistance(Segment seg, double px, double pz, double[] out) {
        double d = segmentDistance(seg, px, pz, out);
        double wobble = WOBBLE * this.along.sample(out[1] / 23.0, (seg.hash() & 0xFFFF) * 0.71 + 40.0);
        // Signed side of the line, so the wobble shifts the whole trail sideways.
        double dx = seg.x1() - seg.x0();
        double dz = seg.z1() - seg.z0();
        double side = Math.signum(dx * (pz - seg.z0()) - dz * (px - seg.x0()));
        return Math.abs(d * (side == 0.0 ? 1.0 : side) - wobble);
    }

    /** Distance from a point to a segment; {@code out[1]}, if given, gets the distance along the trail. */
    private static double segmentDistance(Segment seg, double px, double pz, double[] out) {
        double dx = seg.x1() - seg.x0();
        double dz = seg.z1() - seg.z0();
        double len2 = dx * dx + dz * dz;
        double u = len2 == 0.0 ? 0.0 : TerrainMath.clamp01(((px - seg.x0()) * dx + (pz - seg.z0()) * dz) / len2);
        double cx = seg.x0() + u * dx;
        double cz = seg.z0() + u * dz;
        if (out != null) {
            out[1] = seg.s0() + u * Math.sqrt(len2);
        }
        return Math.hypot(px - cx, pz - cz);
    }

    /** Segments of every trail that come near a bucket. */
    private Segment[] bucket(int bx, int bz) {
        double x0 = bx * BUCKET - BUCKET_REACH;
        double z0 = bz * BUCKET - BUCKET_REACH;
        double x1 = (bx + 1) * BUCKET + BUCKET_REACH;
        double z1 = (bz + 1) * BUCKET + BUCKET_REACH;
        double c = this.t.cellSize();
        List<Segment> out = new ArrayList<>();
        for (int j = TerrainMath.floor(z0 / c) - 1; j <= TerrainMath.floor(z1 / c) + 1; j++) {
            for (int i = TerrainMath.floor(x0 / c) - 1; i <= TerrainMath.floor(x1 / c) + 1; i++) {
                for (Line line : this.cells.get(i, j)) {
                    double s = 0.0;
                    for (int k = 1; k < line.xs().length; k++) {
                        double ax = line.xs()[k - 1];
                        double az = line.zs()[k - 1];
                        double bxp = line.xs()[k];
                        double bzp = line.zs()[k];
                        if (Math.max(ax, bxp) >= x0 && Math.min(ax, bxp) <= x1 && Math.max(az, bzp) >= z0 && Math.min(az, bzp) <= z1) {
                            out.add(new Segment(ax, az, bxp, bzp, s, line.hash()));
                        }
                        s += Math.hypot(bxp - ax, bzp - az);
                    }
                }
            }
        }
        return out.toArray(new Segment[0]);
    }

    // Routes.

    private double height(double x, double z) {
        return this.layers.base(x, z) + this.layers.swells(x, z, this.layers.swellShape(x, z));
    }

    /** The trail of a cell and its fork, if any. */
    private Line[] linesIn(int i, int j) {
        long h = Hashing.hash(this.seed, i, j);
        if (Hashing.unit(h) >= this.t.chance()) {
            return new Line[0];
        }
        double c = this.t.cellSize();
        // Bounds: the 3x3 cells around this one, less a margin, so a column only looks at its neighbour cells.
        double[] bounds = {(i - 1) * c + 4.0, (j - 1) * c + 4.0, (i + 2) * c - 4.0, (j + 2) * c - 4.0};
        long bits = Hashing.mix(h ^ 1L);
        for (int attempt = 0; attempt < 6; attempt++) {
            bits = Hashing.mix(bits + attempt);
            double sx = (i + 0.2 + 0.6 * Hashing.unit(bits)) * c;
            double sz = (j + 0.2 + 0.6 * Hashing.unit(Hashing.mix(bits ^ 7L))) * c;
            double water = this.sampler.waterDistance(sx, sz);
            if (water < 16.0) {
                continue;
            }
            // Far from any water: some trails just wander and fade out.
            boolean wander = water > this.t.maxLength() * 0.85;
            if (wander && Hashing.unit(Hashing.mix(bits ^ 9L)) > 0.3) {
                continue;
            }
            Line main = this.trace(sx, sz, Double.NaN, Hashing.mix(h ^ 2L), false, bounds, this.t.maxLength());
            if (main == null) {
                continue;
            }
            if (Hashing.unit(Hashing.mix(h ^ 3L)) >= this.t.forkChance() || main.xs().length < 20) {
                return new Line[] {main};
            }
            // A fork leaves the trail a third to two thirds along, at 45 to 80 degrees.
            long fb = Hashing.mix(h ^ 4L);
            int at = (int) (main.xs().length * (0.33 + 0.33 * Hashing.unit(fb)));
            double hx = main.xs()[at + 1] - main.xs()[at - 1];
            double hz = main.zs()[at + 1] - main.zs()[at - 1];
            double angle = Math.atan2(hz, hx) + Math.toRadians(45.0 + 35.0 * Hashing.unit(Hashing.mix(fb ^ 1L)))
                * ((fb & 0x100L) == 0L ? 1.0 : -1.0);
            double rest = this.t.maxLength() - at * STEP;
            Line fork = this.trace(main.xs()[at], main.zs()[at], angle, Hashing.mix(h ^ 5L), true, bounds, Math.max(rest, this.t.minLength()));
            return fork == null ? new Line[] {main} : new Line[] {main, fork};
        }
        return new Line[0];
    }

    /**
     * Traces a line from a point, toward water when there is any within
     * reach. {@code heading} (radians) is the first direction, or NaN to
     * start straight toward lower water distance. Null if the line comes out
     * shorter than the shortest trail.
     */
    private Line trace(double sx, double sz, double heading, long hash, boolean fork, double[] bounds, double maxLength) {
        List<double[]> points = new ArrayList<>();
        points.add(new double[] {sx, sz});
        double x = sx;
        double z = sz;
        double h = this.height(x, z);
        double water = this.sampler.waterDistance(x, z);
        if (Double.isNaN(heading)) {
            double e = 6.0;
            double gx = this.sampler.waterDistance(x + e, z) - this.sampler.waterDistance(x - e, z);
            double gz = this.sampler.waterDistance(x, z + e) - this.sampler.waterDistance(x, z - e);
            heading = Double.isFinite(gx) && Double.isFinite(gz) && (gx != 0.0 || gz != 0.0)
                ? Math.atan2(-gz, -gx) : 2.0 * Math.PI * Hashing.unit(hash);
        }
        // A fork first holds its own heading for a while, so it does not fold back onto its trail.
        int hold = fork ? 6 : 0;
        boolean reached = false;
        int steps = (int) (maxLength / STEP);
        double phase = (hash & 0xFFFF) * 0.13;
        for (int k = 0; k < steps; k++) {
            double bestCost = Double.POSITIVE_INFINITY;
            double bx = 0.0;
            double bz = 0.0;
            double bh = 0.0;
            double bw = 0.0;
            double bHeading = heading;
            for (double turn : TURNS) {
                double a = heading + Math.toRadians(turn);
                double nx = x + Math.cos(a) * STEP;
                double nz = z + Math.sin(a) * STEP;
                if (nx < bounds[0] || nz < bounds[1] || nx > bounds[2] || nz > bounds[3]) {
                    continue;
                }
                double nh = this.height(nx, nz);
                double nw = this.sampler.waterDistance(nx, nz);
                double slope = Math.abs(nh - h) / STEP;
                double cost = 0.0;
                if (k >= hold && Double.isFinite(nw) && Double.isFinite(water)) {
                    cost += nw - water;
                }
                cost += 40.0 * Math.max(0.0, slope - this.t.maxSlope()) + 3.0 * slope;
                cost += 0.02 * Math.abs(turn);
                // A slow meander noise leans the trail one way or the other.
                cost += 1.6 * turn / 32.0 * this.meander.sample((x + nx) / 2.0 / 70.0 + phase, (z + nz) / 2.0 / 70.0);
                if (cost < bestCost) {
                    bestCost = cost;
                    bx = nx;
                    bz = nz;
                    bh = nh;
                    bw = nw;
                    bHeading = a;
                }
            }
            if (bestCost == Double.POSITIVE_INFINITY) {
                break;
            }
            x = bx;
            z = bz;
            h = bh;
            water = bw;
            heading = bHeading;
            points.add(new double[] {x, z});
            if (water < SHORE) {
                // The overlay stops where turf ends, so the shore materials take over from here.
                reached = true;
                break;
            }
        }
        double length = (points.size() - 1) * STEP;
        if (!fork && reached && length < this.t.minLength() && points.size() >= 2) {
            // Too short: the trail comes from further back, traced away from the water and joined on.
            double[] p0 = points.get(0);
            double[] p1 = points.get(1);
            double back = Math.atan2(p0[1] - p1[1], p0[0] - p1[0]);
            List<double[]> tail = this.wander(p0[0], p0[1], back, hash ^ 0xBAC4L, bounds, this.t.minLength() - length + 12.0);
            for (double[] q : tail) {
                points.add(0, q);
            }
            length = (points.size() - 1) * STEP;
        }
        if (length < (fork ? this.t.minLength() * 0.5 : this.t.minLength())) {
            return null;
        }
        double[] xs = new double[points.size()];
        double[] zs = new double[points.size()];
        for (int k = 0; k < xs.length; k++) {
            xs[k] = points.get(k)[0];
            zs[k] = points.get(k)[1];
        }
        return new Line(xs, zs, reached, fork, hash);
    }

    /** Points of a line that follows the land and the meander only, not including the start. */
    private List<double[]> wander(double x, double z, double heading, long hash, double[] bounds, double length) {
        List<double[]> out = new ArrayList<>();
        double h = this.height(x, z);
        double phase = (hash & 0xFFFF) * 0.13;
        for (int k = 0; k < (int) Math.ceil(length / STEP); k++) {
            double bestCost = Double.POSITIVE_INFINITY;
            double[] best = null;
            double bh = h;
            double bHeading = heading;
            for (double turn : TURNS) {
                double a = heading + Math.toRadians(turn);
                double nx = x + Math.cos(a) * STEP;
                double nz = z + Math.sin(a) * STEP;
                if (nx < bounds[0] || nz < bounds[1] || nx > bounds[2] || nz > bounds[3] || this.sampler.waterDistance(nx, nz) < 8.0) {
                    continue;
                }
                double nh = this.height(nx, nz);
                double slope = Math.abs(nh - h) / STEP;
                double cost = 40.0 * Math.max(0.0, slope - this.t.maxSlope()) + 3.0 * slope + 0.02 * Math.abs(turn)
                    + 1.6 * turn / 32.0 * this.meander.sample((x + nx) / 2.0 / 70.0 + phase, (z + nz) / 2.0 / 70.0);
                if (cost < bestCost) {
                    bestCost = cost;
                    best = new double[] {nx, nz};
                    bh = nh;
                    bHeading = a;
                }
            }
            if (best == null) {
                break;
            }
            out.add(best);
            x = best[0];
            z = best[1];
            h = bh;
            heading = bHeading;
        }
        return out;
    }

    /** For tests: lines of a cell, as trails. */
    List<Trail> cellTrails(int i, int j) {
        List<Trail> out = new ArrayList<>();
        for (Line line : this.cells.get(i, j)) {
            int[] xs = new int[line.xs().length];
            int[] zs = new int[line.zs().length];
            for (int k = 0; k < xs.length; k++) {
                xs[k] = (int) Math.floor(line.xs()[k]);
                zs[k] = (int) Math.floor(line.zs()[k]);
            }
            out.add(new Trail(xs, zs, line.water(), line.fork()));
        }
        return out;
    }
}

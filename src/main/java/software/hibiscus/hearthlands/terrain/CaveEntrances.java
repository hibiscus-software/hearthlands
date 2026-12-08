/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.ArrayList;
import java.util.List;

import software.hibiscus.hearthlands.terrain.caves.CaveNetwork;
import software.hibiscus.hearthlands.terrain.caves.CaveShape;
import software.hibiscus.hearthlands.terrain.caves.Cavern;
import software.hibiscus.hearthlands.terrain.caves.EntranceShapes;
import software.hibiscus.hearthlands.terrain.caves.Tunnel;
import software.hibiscus.hearthlands.terrain.noise.CellCache;
import software.hibiscus.hearthlands.terrain.noise.Hashing;

/**
 * Cave entrances: sinkholes, hillside openings and collapse windows, at most
 * one per jittered cell. Each one lowers the surface around it (a funnel or
 * a cut into the hillside) and leads into the cave network by a passage or a
 * drop. Placement looks only at the terrain without entrances, so the
 * sampler can apply them to every column it hands out.
 */
public final class CaveEntrances {
    public enum Type {
        SINKHOLE, HILLSIDE, COLLAPSE
    }

    /**
     * One entrance.
     *
     * @param type     kind
     * @param x        funnel centre, or the mouth of a hillside opening
     * @param z        funnel centre, or the mouth of a hillside opening
     * @param surface  ground height at the centre before the entrance
     * @param radius   funnel rim radius (half the length of a hillside cut)
     * @param depth    funnel depth at the centre
     * @param throat   throat radius
     * @param ux       hillside cut direction (into the hill)
     * @param uz       hillside cut direction (into the hill)
     * @param cutStart hillside cut start, along the direction from the mouth (negative)
     * @param cutFloor floor height of the hillside cut at its start
     * @param cutHalf  half-width of the hillside cut floor
     * @param shapes   the open shapes: throat, passage or drop
     * @param passage  the passage into the network, or null for a collapse window
     * @param target   the cave node it leads to
     */
    public record Entrance(Type type, double x, double z, int surface, double radius, double depth, double throat, double ux, double uz,
                           double cutStart, double cutFloor, double cutHalf, List<CaveShape> shapes, Tunnel passage, CaveNetwork.Node target) {
        /** Footprint of the surface change: the bounding circle. */
        public double reach() {
            return this.type == Type.HILLSIDE ? Math.max(-this.cutStart, 4.0) + this.cutHalf + 6.0 : this.radius + 1.0;
        }

        public int minX() {
            return (int) Math.floor(this.x - this.reach());
        }

        public int maxX() {
            return (int) Math.ceil(this.x + this.reach());
        }

        public int minZ() {
            return (int) Math.floor(this.z - this.reach());
        }

        public int maxZ() {
            return (int) Math.ceil(this.z + this.reach());
        }
    }

    private static final double STEP_SLOPE = 0.4;
    private static final double RAMP_SLOPE = 0.6;

    private final TerrainSampler sampler;
    private final CaveNetwork network;
    private final CaveSettings caves;
    private final CaveSettings.Entrances s;
    private final long seed;
    private final CellCache<Entrance> cells;

    CaveEntrances(TerrainSampler sampler, CaveNetwork network) {
        this.sampler = sampler;
        this.network = network;
        this.caves = sampler.settings().caves();
        this.s = this.caves.entrances();
        this.seed = Hashing.derive(sampler.seed(), "caves/entrances");
        this.cells = new CellCache<>(256, this::make);
    }

    /** Entrances whose surface change reaches a rectangle. */
    public List<Entrance> in(int minX, int minZ, int maxX, int maxZ) {
        List<Entrance> out = new ArrayList<>();
        if (!this.active()) {
            return out;
        }
        double cell = this.s.cellSize();
        for (int j = (int) Math.floor((minZ - 60.0) / cell); j <= (int) Math.floor((maxZ + 60.0) / cell); j++) {
            for (int i = (int) Math.floor((minX - 60.0) / cell); i <= (int) Math.floor((maxX + 60.0) / cell); i++) {
                Entrance e = this.cells.get(i, j);
                if (e != null && e.minX() <= maxX && e.maxX() >= minX && e.minZ() <= maxZ && e.maxZ() >= minZ) {
                    out.add(e);
                }
            }
        }
        return out;
    }

    /** Every entrance shape (throat, passage, drop) that may open a block in a rectangle. */
    public List<CaveShape> shapesIn(int minX, int minZ, int maxX, int maxZ) {
        List<CaveShape> out = new ArrayList<>();
        if (!this.active()) {
            return out;
        }
        double cell = this.s.cellSize();
        double reach = 420.0;
        for (int j = (int) Math.floor((minZ - reach) / cell); j <= (int) Math.floor((maxZ + reach) / cell); j++) {
            for (int i = (int) Math.floor((minX - reach) / cell); i <= (int) Math.floor((maxX + reach) / cell); i++) {
                Entrance e = this.cells.get(i, j);
                if (e != null) {
                    for (CaveShape shape : e.shapes()) {
                        if (shape.overlaps(minX, minZ, maxX, maxZ)) {
                            out.add(shape);
                        }
                    }
                }
            }
        }
        return out;
    }

    /** The entrance of a cell, or null. */
    public Entrance at(int i, int j) {
        return this.active() ? this.cells.get(i, j) : null;
    }

    /** Whether a column lies within {@code margin} blocks of an entrance's surface change. */
    public boolean near(int x, int z, double margin) {
        for (Entrance e : this.in(x - (int) Math.ceil(margin), z - (int) Math.ceil(margin), x + (int) Math.ceil(margin), z + (int) Math.ceil(margin))) {
            if (this.footprintDistance(e, x + 0.5, z + 0.5) < margin) {
                return true;
            }
        }
        return false;
    }

    /** Distance outside an entrance's surface change (0 or less inside). */
    public double footprintDistance(Entrance e, double px, double pz) {
        if (e.type() == Type.HILLSIDE) {
            double along = (px - e.x()) * e.ux() + (pz - e.z()) * e.uz();
            double across = Math.abs(-(px - e.x()) * e.uz() + (pz - e.z()) * e.ux());
            double da = along < e.cutStart() ? e.cutStart() - along : along > 3.0 ? along - 3.0 : 0.0;
            double dc = Math.max(0.0, across - e.cutHalf() - 4.0);
            return Math.hypot(da, dc);
        }
        return Math.hypot(px - e.x(), pz - e.z()) - e.radius();
    }

    private boolean active() {
        return this.caves.enabled() && this.network.levelCount() > 0 && this.s.chance() > 0.0;
    }

    // Changing the surface.

    /** Lowers and reclads the columns of a sampled area (row by row) that lie in an entrance, in place. */
    void overlay(int x0, int z0, int width, int depth, ColumnSample[] columns) {
        for (Entrance e : this.in(x0, z0, x0 + width - 1, z0 + depth - 1)) {
            for (int z = Math.max(z0, e.minZ()); z <= Math.min(z0 + depth - 1, e.maxZ()); z++) {
                for (int x = Math.max(x0, e.minX()); x <= Math.min(x0 + width - 1, e.maxX()); x++) {
                    int i = (z - z0) * width + (x - x0);
                    columns[i] = this.adjust(e, columns[i], x, z);
                }
            }
        }
    }

    /** A column with the entrance's surface change applied. */
    ColumnSample adjust(Entrance e, ColumnSample c, int x, int z) {
        if (c.hasWater()) {
            return c;
        }
        double px = x + 0.5;
        double pz = z + 0.5;
        int height = c.height();
        boolean stone = false;
        if (e.type() == Type.HILLSIDE) {
            double along = (px - e.x()) * e.ux() + (pz - e.z()) * e.uz();
            double across = Math.abs(-(px - e.x()) * e.uz() + (pz - e.z()) * e.ux());
            if (along < e.cutStart() - 1.0 || along > 3.0 || across > e.cutHalf() + 5.0) {
                return c;
            }
            if (along <= 0.5) {
                // The cut: its floor drops gently into the hill, its sides rise one block per block.
                double floor = e.cutFloor() - STEP_SLOPE * (Math.max(along, e.cutStart()) - e.cutStart());
                double target = floor - 1.0 + Math.max(0.0, across - e.cutHalf()) * 1.0;
                int lowered = (int) Math.round(target);
                if (lowered < height) {
                    stone = height - lowered >= 3;
                    height = lowered;
                }
            } else if (across < e.cutHalf() + 2.0) {
                // The face above the mouth shows bare stone.
                stone = true;
            }
        } else {
            double r = Math.hypot(px - e.x(), pz - e.z()) / e.radius();
            if (r >= 1.0) {
                return c;
            }
            double profile = e.type() == Type.COLLAPSE ? Math.pow(1.0 - r * r, 1.3) : (1.0 - r * r) * (1.0 - r * r);
            // The funnel follows a level surface from the rim height, so it does not tilt with the slope.
            double rim = TerrainMath.lerp(e.surface(), height, r * r);
            int lowered = (int) Math.round(rim - e.depth() * profile);
            if (lowered < height) {
                height = lowered;
            }
            double slope = e.depth() * 4.0 * r * (1.0 - r * r) / e.radius();
            double throatEdge = (e.throat() + 1.5) / e.radius();
            stone = r < throatEdge || slope > (e.type() == Type.COLLAPSE ? 0.9 : 1.2);
        }
        if (height == c.height() && !stone) {
            return c;
        }
        SurfaceKind surface = stone ? SurfaceKind.CAVE_STONE : c.surface().isTrail() || c.surface().isRock() ? SurfaceKind.GRASS : c.surface();
        return new ColumnSample(height, c.waterLevel(), c.waterType(), surface, c.step(), c.flow());
    }

    // Placement.

    private Entrance make(int i, int j) {
        long h = Hashing.hash(this.seed, i, j);
        if (Hashing.unit(h) >= this.s.chance()) {
            return null;
        }
        double t = Hashing.unit(Hashing.mix(h ^ 1L));
        Type type = t < this.s.sinkholeShare() ? Type.SINKHOLE : t < this.s.sinkholeShare() + this.s.hillsideShare() ? Type.HILLSIDE : Type.COLLAPSE;
        // A cell whose drawn type has no room falls back: sinkholes and hillsides to each other, a collapse window to either.
        Type[] order = switch (type) {
            case SINKHOLE -> new Type[] {Type.SINKHOLE, Type.HILLSIDE};
            case HILLSIDE -> new Type[] {Type.HILLSIDE, Type.SINKHOLE};
            case COLLAPSE -> new Type[] {Type.COLLAPSE, Type.SINKHOLE, Type.HILLSIDE};
        };
        for (Type t2 : order) {
            Entrance e = switch (t2) {
                case SINKHOLE -> this.sinkhole(i, j, h);
                case HILLSIDE -> this.hillside(i, j, h);
                case COLLAPSE -> this.collapse(i, j, h);
            };
            if (e != null) {
                return e;
            }
        }
        return null;
    }

    private static final int CANDIDATES = 24;

    private double[] candidate(int i, int j, long h, int k) {
        double cell = this.s.cellSize();
        long hk = Hashing.mix(h ^ (100L + k));
        return new double[] {(i + 0.15 + 0.7 * Hashing.unit(hk)) * cell, (j + 0.15 + 0.7 * Hashing.unit(Hashing.mix(hk ^ 1L))) * cell};
    }

    /** Open-land height without channels or ponds: close to the real surface away from water. */
    private double land(double x, double z) {
        HeightLayers l = this.sampler.layers();
        return l.base(x, z) + l.swells(x, z, l.swellShape(x, z));
    }

    private double[] gradient(double x, double z) {
        double e = 3.0;
        return new double[] {(this.land(x + e, z) - this.land(x - e, z)) / (2.0 * e), (this.land(x, z + e) - this.land(x, z - e)) / (2.0 * e)};
    }

    private Entrance sinkhole(int i, int j, long h) {
        double rim = this.s.minRim() + (this.s.maxRim() - this.s.minRim()) * Hashing.unit(Hashing.mix(h ^ 2L));
        double radius = rim * 0.5;
        double depth = Math.max(3.0, Math.min(7.0, 0.55 * radius + 1.5 * Hashing.unit(Hashing.mix(h ^ 3L))));
        double throat = 1.5 + 1.5 * Hashing.unit(Hashing.mix(h ^ 4L));
        for (int k = 0; k < CANDIDATES; k++) {
            double[] p = this.candidate(i, j, h, k);
            double[] g = this.gradient(p[0], p[1]);
            if (Math.hypot(g[0], g[1]) > 0.2 || !this.clear(p[0], p[1], radius)) {
                continue;
            }
            Footprint f = this.footprint(p[0], p[1], radius + 2.0, null);
            if (f == null || f.max - f.min > Math.max(2, (int) Math.round(0.3 * 2.0 * radius))) {
                continue;
            }
            int surface = f.centre;
            double bottom = surface - depth;
            // The passage starts under the funnel floor and leaves toward its target; its roof breaks through the
            // funnel bottom, which is the throat.
            double y0 = Math.floor(bottom) - 1.0;
            double width = 2.0 * throat + 0.5;
            Entrance e = this.connect(Type.SINKHOLE, p[0], p[1], surface, radius, depth, throat, y0, width, Double.NaN, Double.NaN, 0.0, 0.0, 0.0,
                Hashing.mix(h ^ 5L));
            if (e != null) {
                return e;
            }
        }
        return null;
    }

    private Entrance hillside(int i, int j, long h) {
        double width = 4.0 + 4.0 * Hashing.unit(Hashing.mix(h ^ 2L));
        double mouth = 4.0 + 2.0 * Hashing.unit(Hashing.mix(h ^ 3L));
        // The steepest few open candidates, steepest first.
        List<double[]> slopes = new ArrayList<>();
        for (int k = 0; k < CANDIDATES; k++) {
            double[] p = this.candidate(i, j, h, k);
            double[] g = this.gradient(p[0], p[1]);
            double slope = Math.hypot(g[0], g[1]);
            if (slope > MIN_HILLSIDE_SLOPE && this.clear(p[0], p[1], 20.0)) {
                slopes.add(new double[] {p[0], p[1], g[0] / slope, g[1] / slope, slope});
            }
        }
        slopes.sort((a, b) -> Double.compare(b[4], a[4]));
        for (int c = 0; c < Math.min(HILLSIDE_TRIES, slopes.size()); c++) {
            Entrance e = this.hillside(slopes.get(c), width, mouth, h);
            if (e != null) {
                return e;
            }
        }
        return null;
    }

    private static final double MIN_HILLSIDE_SLOPE = 0.08;
    private static final int HILLSIDE_TRIES = 4;
    private static final double MAX_CUT = 28.0;

    /** A hillside opening at one candidate, or null. */
    private Entrance hillside(double[] best, double width, double mouth, long h) {
        double ux = best[2];
        double uz = best[3];
        double slope = best[4];
        double mx = best[0];
        double mz = best[1];
        int surface = this.exactHeight(mx, mz);
        if (surface == Integer.MIN_VALUE) {
            return null;
        }
        // The cut starts where its floor meets the ground and runs uphill until there is room for the mouth and a
        // roof over it; on gentle slopes it runs further.
        for (double cutLength = Math.min(20.0, (mouth + 3.0) / (slope + STEP_SLOPE)); cutLength <= MAX_CUT; cutLength += 2.0) {
            double sx = mx - ux * cutLength;
            double sz = mz - uz * cutLength;
            int startHeight = this.exactHeight(sx, sz);
            if (startHeight == Integer.MIN_VALUE) {
                return null;
            }
            double cutFloor = startHeight + 1.0;
            double y0 = cutFloor - STEP_SLOPE * cutLength;
            if (surface - (y0 + mouth) < 2.0) {
                continue;
            }
            Footprint f = this.footprint(mx - ux * cutLength * 0.5, mz - uz * cutLength * 0.5, cutLength * 0.5 + width + 6.0, null);
            if (f == null) {
                return null;
            }
            return this.connect(Type.HILLSIDE, mx, mz, surface, cutLength * 0.5, 0.0, 0.0, y0, width, ux, uz, -cutLength, cutFloor, width * 0.5 + 0.5,
                Hashing.mix(h ^ 5L));
        }
        return null;
    }

    private Entrance collapse(int i, int j, long h) {
        double cell = this.s.cellSize();
        double radius = 3.0 + 2.5 * Hashing.unit(Hashing.mix(h ^ 2L));
        double depth = 4.0 + 3.0 * Hashing.unit(Hashing.mix(h ^ 3L));
        double throat = 1.5 + 1.0 * Hashing.unit(Hashing.mix(h ^ 4L));
        for (int level = 0; level < Math.min(2, this.network.levelCount()); level++) {
            for (CaveNetwork.Node node : this.network.nodesIn(level, i * cell, j * cell, (i + 1) * cell, (j + 1) * cell)) {
                if (!node.cavern()) {
                    continue;
                }
                Cavern c = this.network.cavern(node);
                double angle = 2.0 * Math.PI * Hashing.unit(Hashing.mix(h ^ node.hash()));
                double off = 0.15 * Math.min(c.radiusX(), c.radiusZ());
                double x = node.x() + off * Math.cos(angle);
                double z = node.z() + off * Math.sin(angle);
                if (!this.clear(x, z, radius)) {
                    continue;
                }
                Footprint f = this.footprint(x, z, radius + 2.0, null);
                if (f == null || f.max - f.min > 3) {
                    continue;
                }
                int surface = f.centre;
                double bottom = surface - depth;
                double roof = c.floorY() + c.height();
                if (bottom - roof < 4.0) {
                    continue;
                }
                List<CaveShape> shapes = new ArrayList<>();
                shapes.add(EntranceShapes.drop(x, z, throat, c.floorY() + 0.5 * c.height(), Math.floor(bottom) + 2.0, radius + 2.0,
                    3.0 + 2.0 * Hashing.unit(Hashing.mix(h ^ 6L)), c.floorY(), this.network.noise()));
                return new Entrance(Type.COLLAPSE, x, z, surface, radius, depth, throat, 0.0, 0.0, 0.0, 0.0, 0.0, List.copyOf(shapes), null, node);
            }
        }
        return null;
    }

    /**
     * Joins an entrance to the network: a passage that leaves the start at
     * no more than 1 in 2.5 for the walk-in stretch, then runs to the nearest
     * suitable node of the upper (or middle) level at no more than 1 in 1.67.
     */
    private Entrance connect(Type type, double x, double z, int surface, double radius, double depth, double throat, double y0, double width,
                             double ux, double uz, double cutStart, double cutFloor, double cutHalf, long h) {
        double walk = this.s.walkIn();
        double y1 = y0 - STEP_SLOPE * walk;
        for (int level = 0; level < Math.min(2, this.network.levelCount()); level++) {
            CaveNetwork.Node best = null;
            double bestScore = Double.MAX_VALUE;
            for (CaveNetwork.Node n : this.network.nodesIn(level, x - 320.0, z - 320.0, x + 320.0, z + 320.0)) {
                double d = Math.hypot(n.x() - x, n.z() - z);
                double need = walk + (y1 - n.floor()) / RAMP_SLOPE + 12.0;
                if (d < need || d > 320.0) {
                    continue;
                }
                if (type == Type.HILLSIDE && ((n.x() - x) * ux + (n.z() - z) * uz) < 0.0) {
                    continue;
                }
                if (d < bestScore) {
                    bestScore = d;
                    best = n;
                }
            }
            if (best == null) {
                continue;
            }
            double dirX;
            double dirZ;
            if (type == Type.HILLSIDE) {
                dirX = ux;
                dirZ = uz;
            } else {
                dirX = (best.x() - x) / bestScore;
                dirZ = (best.z() - z) / bestScore;
            }
            double px = x + dirX * walk;
            double pz = z + dirZ * walk;
            double total = walk + Math.hypot(best.x() - px, best.z() - pz) * 1.03;
            double fy = best.floor();
            double ty = y1;
            double walkShare = walk / total;
            CaveNetwork.FloorProfile profile = t -> t <= walkShare ? y0 - STEP_SLOPE * t * total
                : ty + (fy - ty) * ((t - walkShare) / (1.0 - walkShare));
            Tunnel passage = EntranceShapes.passage(this.network, x, z, px, pz, best, width, h, profile, walk + 8.0);
            if (passage == null || !this.covered(passage, type, x, z, radius, surface)) {
                continue;
            }
            List<CaveShape> shapes = new ArrayList<>();
            shapes.add(passage);
            if (type == Type.SINKHOLE) {
                shapes.add(EntranceShapes.throat(x, z, throat, y0, Math.floor(surface - depth) + 2.0, this.network.noise()));
            }
            return new Entrance(type, x, z, surface, radius, depth, throat, ux, uz, cutStart, cutFloor, cutHalf, List.copyOf(shapes), passage, best);
        }
        return null;
    }

    /**
     * Whether a passage stays under the ground: at least two blocks of rock
     * over it outside the entrance, the full roof once past the walk-in
     * stretch, and well away from water all the way.
     */
    private boolean covered(Tunnel passage, Type type, double x, double z, double radius, int surface) {
        int roof = this.caves.roofThickness();
        double free = type == Type.HILLSIDE ? 3.0 : radius;
        double zone = this.s.walkIn() + 8.0;
        for (int i = 0; i < passage.vertices(); i += 3) {
            double a = passage.arc(i);
            double px = passage.x(i);
            double pz = passage.z(i);
            if (Math.hypot(px - x, pz - z) < free) {
                continue;
            }
            if (this.sampler.waterDistance(px, pz) < 12.0 + passage.width(i)) {
                return false;
            }
            double top = passage.floor(i) + passage.height(i) + 1.0;
            if (a > zone + 120.0) {
                if (top > this.land(px, pz) - roof - 12.0) {
                    return false;
                }
                continue;
            }
            if (i % 6 != 0 && a > zone) {
                continue;
            }
            int ground = this.exactHeight(px, pz);
            if (ground == Integer.MIN_VALUE || top > ground - (a > zone ? roof : 2.0)) {
                return false;
            }
        }
        return true;
    }

    // Terrain checks, all on the terrain without entrances.

    /** Cheap rejection: far from water, trails and erratics. */
    private boolean clear(double x, double z, double radius) {
        if (this.sampler.waterDistance(x, z) < this.s.waterClearance() + radius) {
            return false;
        }
        GroundFeatures f = this.sampler.features();
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        return !f.trails().near(bx, bz, radius + 3.0) && !f.erratics().near(bx, bz, radius + 3.0);
    }

    private record Footprint(int min, int max, int centre) {
    }

    /** Heights over a disc; null if any column there is water, a trail, a rock patch, a bar or a cut bank. */
    private Footprint footprint(double x, double z, double radius, int[] unused) {
        int r = (int) Math.ceil(radius) + 1;
        int x0 = (int) Math.floor(x) - r;
        int z0 = (int) Math.floor(z) - r;
        int w = 2 * r + 1;
        ColumnSample[] c = this.sampler.sampleAreaPlain(x0, z0, w, w);
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (int dz = 0; dz < w; dz++) {
            for (int dx = 0; dx < w; dx++) {
                double ddx = x0 + dx + 0.5 - x;
                double ddz = z0 + dz + 0.5 - z;
                if (ddx * ddx + ddz * ddz > radius * radius) {
                    continue;
                }
                ColumnSample col = c[dz * w + dx];
                SurfaceKind s = col.surface();
                if (col.hasWater() || s.isTrail() || s.isRock() || s == SurfaceKind.CUT_BANK || s == SurfaceKind.SAND_BAR || s == SurfaceKind.GRAVEL_BAR
                    || !(s.isTurf() || s.isPatchGrass())) {
                    return null;
                }
                min = Math.min(min, col.height());
                max = Math.max(max, col.height());
            }
        }
        return new Footprint(min, max, c[r * w + r].height());
    }

    private int exactHeight(double x, double z) {
        ColumnSample c = this.sampler.sampleAreaPlain((int) Math.floor(x), (int) Math.floor(z), 1, 1)[0];
        return c.hasWater() ? Integer.MIN_VALUE : c.height();
    }
}

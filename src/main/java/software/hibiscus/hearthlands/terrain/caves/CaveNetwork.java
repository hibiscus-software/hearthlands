/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.caves;

import java.util.ArrayList;
import java.util.List;

import software.hibiscus.hearthlands.terrain.CaveSettings;
import software.hibiscus.hearthlands.terrain.noise.CellCache;
import software.hibiscus.hearthlands.terrain.noise.Hashing;
import software.hibiscus.hearthlands.terrain.noise.SimplexNoise;

/**
 * The cave network: on each level a jittered grid of nodes (caverns and
 * plain junction rooms) joined by tunnels. A node's tunnels are the edges of
 * the relative neighbourhood graph of the nodes on its level: it holds the
 * minimum spanning tree, so everything within reach is connected, plus about
 * a quarter more edges, which make loops. Ramps lead down to the next level,
 * shafts up to the one above, and some nodes have a dead-end side passage.
 *
 * <p>Every shape belongs to exactly one node (an edge to the node with the
 * smaller cell key), and a node only ever looks at its neighbours' positions,
 * so any chunk finds every shape that reaches it by looking at the cells
 * around it. Nothing depends on what was generated before.
 */
public final class CaveNetwork {
    /** A cave node. {@code floor} is the lowest open block of its floor. */
    public record Node(int level, int i, int j, double x, double z, int floor, boolean cavern, long hash) {
        long key() {
            return CaveNetwork.key(this.i, this.j);
        }
    }

    /** A connection between two nodes, for reports and tests: tunnels, ramps, shafts. */
    public record Link(Node from, Node to, String kind) {
    }

    private record Owned(Node node, Cavern cavern, List<CaveShape> shapes, List<Link> links) {
    }

    private final class Level {
        final int index;
        final CaveSettings.Level s;
        final long seed;
        final SimplexNoise drift;
        final CellCache<Node> nodes;
        final CellCache<Owned> owned;

        Level(int index, CaveSettings.Level s) {
            this.index = index;
            this.s = s;
            this.seed = Hashing.derive(CaveNetwork.this.seed, "caves/level" + index);
            this.drift = new SimplexNoise(Hashing.derive(this.seed, "drift"));
            this.nodes = new CellCache<>(4096, this::makeNode);
            this.owned = new CellCache<>(1024, (i, j) -> CaveNetwork.this.own(this, i, j));
        }

        double floorAt(double x, double z) {
            return this.s.floorY() + this.s.floorVariation() * this.drift.sample(x / this.s.floorWavelength(), z / this.s.floorWavelength());
        }

        private Node makeNode(int i, int j) {
            long h = Hashing.hash(this.seed, i, j);
            double u = unit(h);
            boolean cavern = u < this.s.cavernShare();
            if (!cavern && u >= this.s.cavernShare() + this.s.junctionShare()) {
                return null;
            }
            double cell = this.s.cellSize();
            double x = (i + 0.15 + 0.7 * unit(Hashing.mix(h ^ 1L))) * cell;
            double z = (j + 0.15 + 0.7 * unit(Hashing.mix(h ^ 2L))) * cell;
            int floor = (int) Math.round(this.floorAt(x, z) + 4.0 * (unit(Hashing.mix(h ^ 3L)) - 0.5));
            floor = Math.max(floor, CaveNetwork.this.settings.lavaLevel() + 1);
            if (cavern && this.index == CaveNetwork.this.deepest && unit(Hashing.mix(h ^ 7L)) < this.s.poolChance()) {
                // Lava basin caverns sit right on the lava level.
                floor = CaveNetwork.this.settings.lavaLevel() + 1;
            }
            return new Node(this.index, i, j, x, z, floor, cavern, h);
        }
    }

    private final long seed;
    private final CaveSettings settings;
    private final CaveNoise noise;
    private final Level[] levels;
    private final int deepest;
    private final double reach;

    public CaveNetwork(long seed, CaveSettings settings) {
        this.seed = seed;
        this.settings = settings;
        this.noise = new CaveNoise(seed);
        List<CaveSettings.Level> list = settings.enabled() ? settings.levels() : List.of();
        this.levels = new Level[list.size()];
        this.deepest = list.size() - 1;
        double maxCell = 1.0;
        for (int i = 0; i < list.size(); i++) {
            this.levels[i] = new Level(i, list.get(i));
            maxCell = Math.max(maxCell, list.get(i).cellSize());
        }
        this.reach = settings.maxEdgeCells() * maxCell + settings.huge().radius() + 40.0;
    }

    public CaveSettings settings() {
        return this.settings;
    }

    public CaveNoise noise() {
        return this.noise;
    }

    public int levelCount() {
        return this.levels.length;
    }

    public double cellSize(int level) {
        return this.levels[level].s.cellSize();
    }

    /** Mean floor of a level at a position. */
    public double levelFloor(int level, double x, double z) {
        return this.levels[level].floorAt(x, z);
    }

    /** The node in a cell, or null. */
    public Node node(int level, int i, int j) {
        return this.levels[level].nodes.get(i, j);
    }

    /** The cavern or junction room of a node. */
    public Cavern cavern(Node node) {
        return this.levels[node.level()].owned.get(node.i(), node.j()).cavern();
    }

    /** Every link a node owns. */
    public List<Link> links(Node node) {
        return this.levels[node.level()].owned.get(node.i(), node.j()).links();
    }

    /** Nodes of a level whose position lies in a rectangle. */
    public List<Node> nodesIn(int level, double minX, double minZ, double maxX, double maxZ) {
        Level l = this.levels[level];
        double cell = l.s.cellSize();
        List<Node> out = new ArrayList<>();
        for (int j = (int) Math.floor(minZ / cell); j <= (int) Math.floor(maxZ / cell); j++) {
            for (int i = (int) Math.floor(minX / cell); i <= (int) Math.floor(maxX / cell); i++) {
                Node n = l.nodes.get(i, j);
                if (n != null && n.x() >= minX && n.x() <= maxX && n.z() >= minZ && n.z() <= maxZ) {
                    out.add(n);
                }
            }
        }
        return out;
    }

    /** Every shape that may open a block in a rectangle. */
    public List<CaveShape> shapesIn(int minX, int minZ, int maxX, int maxZ) {
        List<CaveShape> out = new ArrayList<>();
        for (Level l : this.levels) {
            double cell = l.s.cellSize();
            int i0 = (int) Math.floor((minX - this.reach) / cell);
            int i1 = (int) Math.floor((maxX + this.reach) / cell);
            int j0 = (int) Math.floor((minZ - this.reach) / cell);
            int j1 = (int) Math.floor((maxZ + this.reach) / cell);
            for (int j = j0; j <= j1; j++) {
                for (int i = i0; i <= i1; i++) {
                    if (l.nodes.get(i, j) == null) {
                        continue;
                    }
                    for (CaveShape shape : l.owned.get(i, j).shapes()) {
                        if (shape.overlaps(minX, minZ, maxX, maxZ)) {
                            out.add(shape);
                        }
                    }
                }
            }
        }
        return out;
    }

    // Building a node's shapes.

    private Owned own(Level l, int i, int j) {
        Node node = l.nodes.get(i, j);
        if (node == null) {
            return new Owned(null, null, List.of(), List.of());
        }
        List<CaveShape> shapes = new ArrayList<>();
        List<Link> links = new ArrayList<>();
        Cavern cavern = this.cavernOf(l, node);
        shapes.add(cavern);
        for (Node other : this.neighbours(l, node)) {
            if (node.key() < other.key() || (node.key() == other.key())) {
                continue;
            }
            Tunnel t = this.tunnel(l, node, cavern, other, this.cavernOf(l, other));
            if (t != null) {
                shapes.add(t);
                links.add(new Link(node, other, "tunnel"));
            }
        }
        long h = node.hash();
        if (unit(Hashing.mix(h ^ 11L)) < this.settings.deadEndChance()) {
            shapes.add(this.deadEnd(l, node, cavern));
        }
        if (l.index < this.deepest && unit(Hashing.mix(h ^ 12L)) < this.settings.rampChance()) {
            Level below = this.levels[l.index + 1];
            Node target = this.rampTarget(l, below, node);
            if (target != null) {
                Tunnel ramp = this.ramp(l, node, cavern, target, this.cavernOf(below, target));
                if (ramp != null) {
                    shapes.add(ramp);
                    links.add(new Link(node, target, "ramp"));
                }
            }
        }
        if (l.index > 0 && node.cavern() && unit(Hashing.mix(h ^ 13L)) < this.settings.shaftChance()) {
            this.shaft(l, this.levels[l.index - 1], node, cavern, shapes, links);
        }
        return new Owned(node, cavern, List.copyOf(shapes), List.copyOf(links));
    }

    /** The cavern or junction room at a node; a pure function of the node. */
    private Cavern cavernOf(Level l, Node node) {
        CaveSettings.Level s = l.s;
        long h = node.hash();
        double angle = Math.PI * unit(Hashing.mix(h ^ 20L));
        if (!node.cavern()) {
            double r = 5.0 + 3.0 * unit(Hashing.mix(h ^ 21L));
            double height = s.maxTunnelHeight() + 1.0 + 3.0 * unit(Hashing.mix(h ^ 22L));
            return new Cavern(node.x(), node.z(), node.floor(), r, r * (0.8 + 0.2 * unit(Hashing.mix(h ^ 23L))), angle, height, false, true, this.noise);
        }
        boolean huge = unit(Hashing.mix(h ^ 24L)) < this.settings.huge().chance();
        double size = Math.pow(unit(Hashing.mix(h ^ 25L)), 1.3);
        double rx;
        double height;
        if (huge) {
            rx = this.settings.huge().radius() * (0.8 + 0.2 * unit(Hashing.mix(h ^ 26L)));
            height = this.settings.huge().height() * (0.85 + 0.15 * unit(Hashing.mix(h ^ 27L)));
        } else {
            rx = s.minCavernRadius() + (s.maxCavernRadius() - s.minCavernRadius()) * size;
            double hs = 0.6 * size + 0.4 * unit(Hashing.mix(h ^ 27L));
            height = s.minCavernHeight() + (s.maxCavernHeight() - s.minCavernHeight()) * hs;
        }
        if (l.index > 0) {
            // Keep the dome under the level above's floor (a huge one may reach into it a little).
            double ceiling = this.levels[l.index - 1].s.floorY() + (huge ? 14.0 : 0.0);
            height = Math.max(Math.min(height, ceiling - node.floor()), 0.6 * height);
        }
        height = Math.max(height, 0.32 * rx);
        double rz = rx * (0.62 + 0.38 * unit(Hashing.mix(h ^ 28L)));
        Cavern c = new Cavern(node.x(), node.z(), node.floor(), rx, rz, angle, height, huge, false, this.noise);
        // Pool: water on the upper and middle levels, lava on the deep level when the floor sits on the lava level.
        boolean lava = node.floor() <= this.settings.lavaLevel() + 1;
        double poolChance = lava ? 1.0 : (l.index == this.deepest ? 0.0 : s.poolChance());
        boolean pool = unit(Hashing.mix(h ^ 29L)) < poolChance;
        double poolAngle = 2.0 * Math.PI * unit(Hashing.mix(h ^ 30L));
        double poolR = 0.0;
        double poolX = 0.0;
        double poolZ = 0.0;
        if (pool) {
            double off = 0.25 * Math.min(rx, rz);
            poolX = node.x() + off * Math.cos(poolAngle);
            poolZ = node.z() + off * Math.sin(poolAngle);
            poolR = lava ? 0.5 * Math.min(rx, rz) : Math.min(3.0 + 5.0 * unit(Hashing.mix(h ^ 31L)), 0.35 * Math.min(rx, rz));
            double depth = lava ? 2.0 + 2.0 * unit(Hashing.mix(h ^ 32L)) : 1.0 + 2.0 * unit(Hashing.mix(h ^ 32L));
            c.pool(poolX, poolZ, poolR, depth, !lava);
        }
        // Pillars in larger caverns, away from the pool.
        if (Math.min(rx, rz) >= 22.0 && unit(Hashing.mix(h ^ 33L)) < this.settings.pillarChance()) {
            int count = 1 + (int) (unit(Hashing.mix(h ^ 34L)) * (huge ? 4 : 2));
            List<Double> list = new ArrayList<>();
            for (int k = 0; k < count; k++) {
                long hk = Hashing.mix(h ^ (40L + k));
                double a = 2.0 * Math.PI * unit(hk);
                double d = 0.3 + 0.3 * unit(Hashing.mix(hk ^ 1L));
                double px = node.x() + d * rx * Math.cos(a) * Math.cos(angle) - d * rz * Math.sin(a) * Math.sin(angle);
                double pz = node.z() + d * rx * Math.cos(a) * Math.sin(angle) + d * rz * Math.sin(a) * Math.cos(angle);
                double pr = 2.0 + 2.5 * unit(Hashing.mix(hk ^ 2L));
                if (pool && Math.hypot(px - poolX, pz - poolZ) < poolR + pr * 1.6 + 3.0) {
                    continue;
                }
                list.add(px);
                list.add(pz);
                list.add(pr);
            }
            c.pillars(list.stream().mapToDouble(Double::doubleValue).toArray());
        }
        // Breakdown under the highest part of the dome: a few mounds and boulders near the centre.
        int mounds = 2 + (int) (unit(Hashing.mix(h ^ 50L)) * (huge ? 6 : 4));
        int boulders = 2 + (int) (unit(Hashing.mix(h ^ 51L)) * (huge ? 8 : 5));
        List<Double> piles = new ArrayList<>();
        double scale = Math.min(rx, rz);
        for (int k = 0; k < mounds + boulders; k++) {
            boolean mound = k < mounds;
            long hk = Hashing.mix(h ^ (60L + k));
            double a = 2.0 * Math.PI * unit(hk);
            double d = (mound ? 0.35 : 0.5) * Math.sqrt(unit(Hashing.mix(hk ^ 1L)));
            double px = node.x() + d * scale * Math.cos(a);
            double pz = node.z() + d * scale * Math.sin(a);
            double r = mound ? 3.0 + Math.min(6.0, 0.18 * scale) * unit(Hashing.mix(hk ^ 2L)) : 1.2 + 1.3 * unit(Hashing.mix(hk ^ 2L));
            double ph = mound ? 1.5 + Math.min(3.0, 0.08 * height) * unit(Hashing.mix(hk ^ 3L)) : 2.0 * r * (0.8 + 0.3 * unit(Hashing.mix(hk ^ 3L)));
            if (pool && Math.hypot(px - poolX, pz - poolZ) < poolR + r + 2.0) {
                continue;
            }
            piles.add(px);
            piles.add(pz);
            piles.add(r);
            piles.add(ph);
        }
        c.piles(piles.stream().mapToDouble(Double::doubleValue).toArray());
        return c;
    }

    /** Nodes of the same level near enough to be joined by a tunnel, joined when nothing lies in their lune. */
    private List<Node> neighbours(Level l, Node node) {
        double cell = l.s.cellSize();
        double max = this.settings.maxEdgeCells() * cell;
        int r = (int) Math.ceil(this.settings.maxEdgeCells()) + 1;
        List<Node> near = new ArrayList<>();
        for (int j = node.j() - r; j <= node.j() + r; j++) {
            for (int i = node.i() - r; i <= node.i() + r; i++) {
                Node n = l.nodes.get(i, j);
                if (n != null && n != node && !(n.i() == node.i() && n.j() == node.j()) && dist(n, node) <= max) {
                    near.add(n);
                }
            }
        }
        List<Node> out = new ArrayList<>();
        for (Node b : near) {
            double ab = dist(node, b);
            boolean blocked = false;
            for (Node c : near) {
                if (c != b && Math.max(dist(node, c), dist(b, c)) < ab) {
                    blocked = true;
                    break;
                }
            }
            if (!blocked) {
                out.add(b);
            }
        }
        return out;
    }

    /** The node of the level below a ramp from {@code node} leads to: the nearest far enough away for a walkable slope. */
    private Node rampTarget(Level l, Level below, Node node) {
        double cell = below.s.cellSize();
        double max = this.settings.maxEdgeCells() * cell;
        int r = (int) Math.ceil(this.settings.maxEdgeCells()) + 1;
        int ci = (int) Math.floor(node.x() / cell);
        int cj = (int) Math.floor(node.z() / cell);
        Node best = null;
        double bestD = Double.MAX_VALUE;
        for (int j = cj - r; j <= cj + r; j++) {
            for (int i = ci - r; i <= ci + r; i++) {
                Node n = below.nodes.get(i, j);
                if (n == null) {
                    continue;
                }
                double d = dist(n, node);
                double drop = node.floor() - n.floor();
                if (d <= max && d >= RAMP_LENGTH * drop && d < bestD) {
                    bestD = d;
                    best = n;
                }
            }
        }
        return best;
    }

    /** A ramp may be at most 1 in 1.5; the profile is steepest (1.25 times the mean) in the middle. */
    private static final double RAMP_LENGTH = 1.9;

    // Tunnels.

    private Tunnel tunnel(Level l, Node a, Cavern ca, Node b, Cavern cb) {
        long h = Hashing.hash(l.seed ^ 0x7E11L, (int) (a.key() ^ (a.key() >>> 32)), (int) (b.key() ^ (b.key() >>> 32)));
        double[][] path = this.wander(a.x(), a.z(), b.x(), b.z(), h, 0.15);
        double fa = a.floor();
        double fb = b.floor();
        double length = Math.hypot(b.x() - a.x(), b.z() - a.z());
        // Smoothstep keeps the floor level where it meets the caverns; its steepest slope is 1.5 times the mean.
        boolean smooth = Math.abs(fb - fa) * 1.5 <= 0.25 * length;
        return this.build(l.s, path, t -> fa + (fb - fa) * (smooth ? t * t * (3.0 - 2.0 * t) : t), h, ca, cb, CaveTag.TUNNEL, 0.0, true);
    }

    private Tunnel ramp(Level l, Node a, Cavern ca, Node b, Cavern cb) {
        long h = Hashing.hash(l.seed ^ 0x2A3BL, a.i(), a.j());
        double[][] path = this.wander(a.x(), a.z(), b.x(), b.z(), h, 0.1);
        double fa = a.floor();
        double fb = b.floor();
        return this.build(l.s, path, t -> fa + (fb - fa) * 0.5 * (t + t * t * (3.0 - 2.0 * t)), h, ca, cb, CaveTag.TUNNEL, 0.0, false);
    }

    private Tunnel deadEnd(Level l, Node a, Cavern ca) {
        long h = Hashing.mix(a.hash() ^ 0xDEADL);
        double angle = 2.0 * Math.PI * unit(h);
        double length = 30.0 + 40.0 * unit(Hashing.mix(h ^ 1L)) + (ca.room ? 0.0 : Math.max(ca.rx, ca.rz));
        double ex = a.x() + length * Math.cos(angle);
        double ez = a.z() + length * Math.sin(angle);
        double[][] path = this.wander(a.x(), a.z(), ex, ez, h, 0.2);
        double fa = a.floor();
        double rise = 3.0 * (unit(Hashing.mix(h ^ 2L)) - 0.5);
        return this.build(l.s, path, t -> fa + rise * t * t, h, ca, null, CaveTag.TUNNEL, 0.0, false);
    }

    private void shaft(Level l, Level above, Node node, Cavern cavern, List<CaveShape> shapes, List<Link> links) {
        long h = Hashing.mix(node.hash() ^ 0x5AF7L);
        double cell = above.s.cellSize();
        double max = this.settings.maxEdgeCells() * cell;
        int r = (int) Math.ceil(this.settings.maxEdgeCells()) + 1;
        int ci = (int) Math.floor(node.x() / cell);
        int cj = (int) Math.floor(node.z() / cell);
        Node target = null;
        double bestD = Double.MAX_VALUE;
        for (int j = cj - r; j <= cj + r; j++) {
            for (int i = ci - r; i <= ci + r; i++) {
                Node n = above.nodes.get(i, j);
                if (n != null) {
                    double d = dist(n, node);
                    if (d <= max && d >= 30.0 && d < bestD) {
                        bestD = d;
                        target = n;
                    }
                }
            }
        }
        if (target == null) {
            return;
        }
        // The shaft rises from the cavern on the side facing the target, into a small room on the level above.
        double dx = (target.x() - node.x()) / bestD;
        double dz = (target.z() - node.z()) / bestD;
        double off = 0.3 * Math.min(cavern.rx, cavern.rz);
        double sx = node.x() + dx * off;
        double sz = node.z() + dz * off;
        int roomFloor = (int) Math.round(above.floorAt(sx, sz));
        double bottom = node.floor() + 0.5 * cavern.dome(cavern.q(sx, sz));
        if (roomFloor - bottom < 8.0) {
            return;
        }
        double radius = 1.5 + 2.5 * unit(Hashing.mix(h ^ 1L));
        shapes.add(new Shaft(sx, sz, radius, bottom, roomFloor + 1.5, CaveTag.SHAFT, 0, this.noise));
        double room = Math.max(radius + 3.0, 5.0);
        Cavern top = new Cavern(sx, sz, roomFloor, room, room, 0.0, above.s.maxTunnelHeight() + 1.0, false, true, this.noise);
        shapes.add(top);
        double fa = roomFloor;
        double fb = target.floor();
        double[][] path = this.wander(sx, sz, target.x(), target.z(), h, 0.12);
        double length = Math.hypot(target.x() - sx, target.z() - sz);
        boolean smooth = Math.abs(fb - fa) * 1.5 <= 0.25 * length;
        Tunnel t = this.build(above.s, path, t2 -> fa + (fb - fa) * (smooth ? t2 * t2 * (3.0 - 2.0 * t2) : t2), h, top, this.cavernOf(above, target),
            CaveTag.TUNNEL, 0.0, false);
        if (t != null) {
            shapes.add(t);
        }
        links.add(new Link(node, target, "shaft"));
    }

    /** Control points of a gently wandering path: the ends, and two points a little off the straight line between them. */
    double[][] wander(double ax, double az, double bx, double bz, long h, double amount) {
        double dx = bx - ax;
        double dz = bz - az;
        double length = Math.hypot(dx, dz);
        double px = -dz / Math.max(length, 1e-6);
        double pz = dx / Math.max(length, 1e-6);
        double o1 = (unit(Hashing.mix(h ^ 101L)) * 2.0 - 1.0) * amount * length;
        double o2 = (unit(Hashing.mix(h ^ 102L)) * 2.0 - 1.0) * amount * length;
        double s1 = 0.33 + 0.06 * (unit(Hashing.mix(h ^ 103L)) - 0.5);
        double s2 = 0.67 + 0.06 * (unit(Hashing.mix(h ^ 104L)) - 0.5);
        return new double[][] {
            {ax, az},
            {ax + dx * s1 + px * o1, az + dz * s1 + pz * o1},
            {ax + dx * s2 + px * o2, az + dz * s2 + pz * o2},
            {bx, bz}
        };
    }

    /** Floor height along a tunnel, by the share of its length. */
    public interface FloorProfile {
        double at(double t);
    }

    /**
     * Builds a tunnel along a Catmull-Rom curve through the control points.
     * Width and height wander slowly along it and flare where it meets a
     * cavern; the stretch inside a cavern is dropped. Keyhole, canyon and sump
     * stretches are picked from the hash.
     */
    Tunnel build(CaveSettings.Level s, double[][] controls, FloorProfile profile, long h, Cavern start, Cavern end, byte tag, double exemptArc,
                 boolean features) {
        List<double[]> pts = catmullRom(controls, 1.5);
        int n = pts.size();
        double[] arc = new double[n];
        for (int i = 1; i < n; i++) {
            arc[i] = arc[i - 1] + Math.hypot(pts.get(i)[0] - pts.get(i - 1)[0], pts.get(i)[1] - pts.get(i - 1)[1]);
        }
        double total = Math.max(arc[n - 1], 1e-6);
        double width = s.minTunnelWidth() + (s.maxTunnelWidth() - s.minTunnelWidth()) * unit(Hashing.mix(h ^ 201L));
        double height = s.minTunnelHeight() + (s.maxTunnelHeight() - s.minTunnelHeight()) * unit(Hashing.mix(h ^ 202L));
        height = Math.min(height, width + 1.0);
        double phase = 1000.0 * unit(Hashing.mix(h ^ 203L));
        // Keyhole and canyon stretches, as arc ranges.
        double keyStart = -1.0;
        double keyEnd = -1.0;
        double keyDepth = 0.0;
        double keyWidth = 0.0;
        double canStart = -1.0;
        double canEnd = -1.0;
        double canWidth = 0.0;
        double canHeight = 0.0;
        boolean keyhole = features && total > 60.0 && unit(Hashing.mix(h ^ 210L)) < this.settings.keyholeChance();
        if (keyhole) {
            keyStart = total * (0.25 + 0.25 * unit(Hashing.mix(h ^ 211L)));
            keyEnd = Math.min(total * 0.8, keyStart + 20.0 + 0.25 * total * unit(Hashing.mix(h ^ 212L)));
            keyDepth = 4.0 + 8.0 * unit(Hashing.mix(h ^ 213L));
            keyWidth = 2.0 + 2.0 * unit(Hashing.mix(h ^ 214L));
        }
        if (features && total > 70.0 && unit(Hashing.mix(h ^ 220L)) < this.settings.canyonChance()) {
            double len = 20.0 + 20.0 * unit(Hashing.mix(h ^ 221L));
            canStart = total * 0.3 + (total * 0.4 - len) * unit(Hashing.mix(h ^ 222L));
            canStart = Math.max(total * 0.2, canStart);
            canEnd = canStart + len;
            canWidth = 3.0 + 3.0 * unit(Hashing.mix(h ^ 223L));
            canHeight = 10.0 + 15.0 * unit(Hashing.mix(h ^ 224L));
        }
        double[] xs = new double[n];
        double[] zs = new double[n];
        double[] floors = new double[n];
        double[] widths = new double[n];
        double[] heights = new double[n];
        double[] trenchDepths = new double[n];
        double[] trenchWidths = new double[n];
        double[] canyons = new double[n];
        int lavaFloor = this.settings.lavaLevel() + 1;
        for (int i = 0; i < n; i++) {
            double[] p = pts.get(i);
            xs[i] = p[0];
            zs[i] = p[1];
            double t = arc[i] / total;
            floors[i] = Math.max(profile.at(t), lavaFloor);
            double wander = this.noise.size.sample(arc[i] / 45.0 + phase, phase);
            double w = width * (1.0 + 0.18 * wander);
            double ht = height * (1.0 + 0.15 * wander);
            double flare = Math.max(flare(start, p), flare(end, p));
            w *= 1.0 + 0.45 * flare;
            ht *= 1.0 + 0.35 * flare;
            if (end == null && tag == CaveTag.TUNNEL) {
                // Dead ends narrow toward their end.
                double taper = smooth((t - 0.7) / 0.3);
                w *= 1.0 - 0.4 * taper;
                ht *= 1.0 - 0.3 * taper;
            }
            double c = canStart >= 0.0 ? stretch(arc[i], canStart, canEnd, 6.0) : 0.0;
            widths[i] = w + (canWidth - w) * c;
            heights[i] = ht + (canHeight - ht) * c;
            canyons[i] = c;
            if (keyStart >= 0.0) {
                double k = stretch(arc[i], keyStart, keyEnd, 5.0);
                trenchDepths[i] = Math.min(keyDepth * k, floors[i] - lavaFloor - 1.0);
                trenchWidths[i] = keyWidth * Math.min(1.0, k * 2.0);
            }
        }
        // Drop the stretch inside each end cavern, keeping one vertex there so the tunnel still reaches in.
        int first = 0;
        int last = n - 1;
        if (start != null) {
            double inside = start.room ? 0.4 : 0.6;
            while (first < last - 2 && start.q(xs[first + 1], zs[first + 1]) < inside) {
                first++;
            }
        }
        if (end != null) {
            double inside = end.room ? 0.4 : 0.6;
            while (last > first + 2 && end.q(xs[last - 1], zs[last - 1]) < inside) {
                last--;
            }
        }
        int m = last - first + 1;
        if (m < 2) {
            return null;
        }
        Tunnel tunnel = new Tunnel(
            slice(xs, first, m), slice(zs, first, m), slice(floors, first, m), slice(widths, first, m), slice(heights, first, m),
            slice(trenchDepths, first, m), slice(trenchWidths, first, m), slice(canyons, first, m), tag, exemptArc - arc[first], this.noise
        );
        if (features && !keyhole && s.poolChance() > 0.0 && floors[first] > lavaFloor + 4 && tunnel.length() > 50.0
            && unit(Hashing.mix(h ^ 230L)) < s.poolChance() * 0.5) {
            double len = 10.0 + 6.0 * unit(Hashing.mix(h ^ 231L));
            double at = tunnel.length() * (0.3 + 0.3 * unit(Hashing.mix(h ^ 232L)));
            tunnel.sump(at, at + len, 1.5 + 2.0 * unit(Hashing.mix(h ^ 233L)));
        }
        return tunnel;
    }

    /** 1 well inside a cavern's rim, fading to 0 about half a radius outside it. */
    private static double flare(Cavern c, double[] p) {
        if (c == null) {
            return 0.0;
        }
        double q = c.q(p[0], p[1]);
        return c.room ? 0.5 * (1.0 - smooth((q - 0.8) / 0.6)) : 1.0 - smooth((q - 0.85) / 0.65);
    }

    private static double stretch(double a, double start, double end, double ramp) {
        if (a <= start || a >= end) {
            return 0.0;
        }
        return smooth(Math.min(a - start, end - a) / ramp);
    }

    private static float[] slice(double[] values, int from, int count) {
        float[] out = new float[count];
        for (int i = 0; i < count; i++) {
            out[i] = (float) values[from + i];
        }
        return out;
    }

    /** Points along a Catmull-Rom curve through the control points, about {@code step} apart. */
    static List<double[]> catmullRom(double[][] c, double step) {
        List<double[]> out = new ArrayList<>();
        int n = c.length;
        for (int k = 0; k < n - 1; k++) {
            double[] p0 = c[Math.max(k - 1, 0)];
            double[] p1 = c[k];
            double[] p2 = c[k + 1];
            double[] p3 = c[Math.min(k + 2, n - 1)];
            double len = Math.hypot(p2[0] - p1[0], p2[1] - p1[1]);
            int steps = Math.max(1, (int) Math.ceil(len / step));
            for (int s = 0; s < steps; s++) {
                double t = (double) s / steps;
                out.add(new double[] {cr(p0[0], p1[0], p2[0], p3[0], t), cr(p0[1], p1[1], p2[1], p3[1], t)});
            }
        }
        out.add(new double[] {c[n - 1][0], c[n - 1][1]});
        return out;
    }

    private static double cr(double p0, double p1, double p2, double p3, double t) {
        double t2 = t * t;
        double t3 = t2 * t;
        return 0.5 * (2.0 * p1 + (-p0 + p2) * t + (2.0 * p0 - 5.0 * p1 + 4.0 * p2 - p3) * t2 + (-p0 + 3.0 * p1 - 3.0 * p2 + p3) * t3);
    }

    static double smooth(double t) {
        t = Math.max(0.0, Math.min(1.0, t));
        return t * t * (3.0 - 2.0 * t);
    }

    static double unit(long h) {
        return Hashing.unit(h);
    }

    private static double dist(Node a, Node b) {
        return Math.hypot(a.x() - b.x(), a.z() - b.z());
    }

    static long key(int i, int j) {
        return ((long) i << 32) ^ (j & 0xFFFFFFFFL);
    }
}

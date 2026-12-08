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
import software.hibiscus.hearthlands.terrain.caves.CaveTag;
import software.hibiscus.hearthlands.terrain.caves.Spans;
import software.hibiscus.hearthlands.terrain.noise.CellCache;

/**
 * Answers, for any block, whether it is solid rock or open cave and what
 * kind of cave ({@link CaveTag}). Pure and Minecraft-free like
 * {@link TerrainSampler}: the chunk generator only asks it and places blocks.
 *
 * <p>A box is sampled in five steps, all on a grid padded well past the box,
 * so the answer for a block never depends on which box it was asked in:
 * <ol>
 * <li>every cave shape near the box adds its open spans, column by column;</li>
 * <li>the roof rule cuts spans that come within {@code roofThickness} of the
 * land surface or within {@code bedSeal} of any water (entrances excepted);</li>
 * <li>cleanup: walls under three blocks thick between two passages are
 * opened, lone blocks and one-block hangers on walls and ceilings are
 * removed, and one-block pits are filled;</li>
 * <li>open blocks at or below the lava level become lava, and any air beside
 * or under a fluid is sealed with rock, so pools never spill;</li>
 * <li>breakdown piles are laid on cavern floors.</li>
 * </ol>
 */
public final class CaveSampler {
    /** A sampled box of tags, indexed {@code ((z - z0) * width + (x - x0)) * height + (y - y0)}; null tags means all solid. */
    public record Volume(int x0, int z0, int y0, int width, int depth, int height, byte[] tags) {
        public byte at(int x, int y, int z) {
            if (this.tags == null || y < this.y0 || y >= this.y0 + this.height) {
                return CaveTag.SOLID;
            }
            return this.tags[((z - this.z0) * this.width + (x - this.x0)) * this.height + (y - this.y0)];
        }

        public boolean empty() {
            return this.tags == null;
        }

        /** Highest open block of a column, or {@link Integer#MIN_VALUE}. */
        public int topOpen(int x, int z) {
            if (this.tags == null) {
                return Integer.MIN_VALUE;
            }
            int base = ((z - this.z0) * this.width + (x - this.x0)) * this.height;
            for (int i = this.height - 1; i >= 0; i--) {
                if (CaveTag.open(this.tags[base + i])) {
                    return this.y0 + i;
                }
            }
            return Integer.MIN_VALUE;
        }
    }

    /** Cleanup and sealing reach this far; the box is padded by it. */
    private static final int PAD = 7;
    private static final byte EXEMPT = 0x40;
    private static final byte TAG_MASK = 0x0F;

    private final TerrainSampler terrain;
    private final CaveNetwork network;
    private final CaveEntrances entrances;
    private final CaveSettings s;
    private final int minCaveY;
    /** Spans whose top is at or below this never need the roof rule. */
    private final int safeY;
    /** Per 16 x 16 tile: for each column the highest Y a cave may open to, and whether it is water. */
    private final CellCache<int[]> tiles;

    CaveSampler(TerrainSampler terrain, CaveNetwork network, CaveEntrances entrances) {
        this.terrain = terrain;
        this.network = network;
        this.entrances = entrances;
        TerrainSettings settings = terrain.settings();
        this.s = settings.caves();
        this.minCaveY = Math.max(settings.minY() + 5, this.s.lavaLevel() - 5);
        double lowestBed = settings.base().minHeight() - Math.max(settings.rivers().maxDepth(), 8.0) - 6.0;
        this.safeY = (int) Math.floor(lowestBed) - Math.max(this.s.roofThickness(), this.s.bedSeal() + 1) - 8;
        this.tiles = new CellCache<>(1024, this::tile);
    }

    public CaveNetwork network() {
        return this.network;
    }

    public CaveEntrances entrances() {
        return this.entrances;
    }

    public CaveSettings settings() {
        return this.s;
    }

    /** Tag of one block. */
    public byte at(int x, int y, int z) {
        return this.sample(x, z, 1, 1, y, y).at(x, y, z);
    }

    /** Samples a box from {@code (x0, y0, z0)}, {@code width} by {@code depth} columns, Y from {@code y0} to {@code y1} inclusive. */
    public Volume sample(int x0, int z0, int width, int depth, int y0, int y1) {
        int height = y1 - y0 + 1;
        if (!this.s.enabled() || this.network.levelCount() == 0 || y1 < this.minCaveY) {
            return new Volume(x0, z0, y0, width, depth, height, null);
        }
        int gx0 = x0 - PAD;
        int gz0 = z0 - PAD;
        int gw = width + 2 * PAD;
        int gd = depth + 2 * PAD;
        List<CaveShape> shapes = new ArrayList<>(this.network.shapesIn(gx0, gz0, gx0 + gw - 1, gz0 + gd - 1));
        shapes.addAll(this.entrances.shapesIn(gx0, gz0, gx0 + gw - 1, gz0 + gd - 1));
        if (shapes.isEmpty()) {
            return new Volume(x0, z0, y0, width, depth, height, null);
        }

        // 1 and 2: spans, cut by the roof rule.
        Spans spans = new Spans();
        int columns = gw * gd;
        float[][] los = new float[columns][];
        float[][] his = new float[columns][];
        byte[][] tagsOf = new byte[columns][];
        int[] limits = new int[columns];
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        CaveShape[] here = new CaveShape[shapes.size()];
        for (int dz = 0; dz < gd; dz++) {
            int z = gz0 + dz;
            for (int dx = 0; dx < gw; dx++) {
                int x = gx0 + dx;
                int c = dz * gw + dx;
                limits[c] = Integer.MAX_VALUE;
                spans.clear();
                for (CaveShape shape : shapes) {
                    if (x >= shape.minX() && x <= shape.maxX() && z >= shape.minZ() && z <= shape.maxZ()) {
                        shape.spans(x, z, spans);
                    }
                }
                int n = spans.size();
                if (n == 0) {
                    continue;
                }
                if (spans.maxClippable() > this.safeY + 1) {
                    limits[c] = this.limit(x, z);
                    spans.clip(limits[c]);
                }
                float[] lo = new float[n];
                float[] hi = new float[n];
                byte[] tg = new byte[n];
                for (int i = 0; i < n; i++) {
                    lo[i] = Math.max(spans.lo(i), this.minCaveY);
                    hi[i] = spans.hi(i);
                    tg[i] = (byte) (spans.tag(i) | (spans.exempt(i) ? EXEMPT : 0));
                    if (hi[i] > lo[i]) {
                        low = Math.min(low, (int) Math.ceil(lo[i] - 0.5));
                        high = Math.max(high, (int) Math.ceil(hi[i] - 0.5) - 1);
                    }
                }
                los[c] = lo;
                his[c] = hi;
                tagsOf[c] = tg;
            }
        }
        if (high < low || high < y0 - PAD || low > y1 + PAD) {
            return new Volume(x0, z0, y0, width, depth, height, null);
        }
        int gy0 = Math.max(low - 2, y0 - PAD);
        int gy1 = Math.min(high + 2, y1 + PAD);
        int gh = gy1 - gy0 + 1;
        Grid g = new Grid(gx0, gz0, gy0, gw, gd, gh, limits);
        for (int c = 0; c < columns; c++) {
            if (los[c] == null) {
                continue;
            }
            int base = c * gh;
            for (int i = 0; i < los[c].length; i++) {
                int a = Math.max((int) Math.ceil(los[c][i] - 0.5), gy0);
                int b = Math.min((int) Math.ceil(his[c][i] - 0.5) - 1, gy1);
                byte tag = (byte) (tagsOf[c][i] & TAG_MASK);
                byte exempt = (byte) (tagsOf[c][i] & EXEMPT);
                for (int y = a; y <= b; y++) {
                    int k = base + y - gy0;
                    byte old = g.cells[k];
                    byte merged = (byte) (Math.max(old & TAG_MASK, tag) | ((old | exempt) & EXEMPT));
                    g.cells[k] = merged;
                }
            }
        }

        // 3: cleanup.
        g.bounds();
        g.thinWalls();
        g.reclip();
        g.loose();
        g.loose();
        g.reclip();
        g.pits();

        // 4: fluids.
        g.fluids(this.s.lavaLevel());

        // 5: breakdown.
        for (int dz = 0; dz < gd; dz++) {
            for (int dx = 0; dx < gw; dx++) {
                int x = gx0 + dx;
                int z = gz0 + dz;
                double rubble = 0.0;
                int base = Integer.MIN_VALUE;
                for (CaveShape shape : shapes) {
                    if (x >= shape.minX() && x <= shape.maxX() && z >= shape.minZ() && z <= shape.maxZ()) {
                        double r = shape.rubble(x, z);
                        if (r > rubble) {
                            rubble = r;
                            base = shape.rubbleBase();
                        }
                    }
                }
                if (rubble >= 0.5) {
                    g.rubble(dx, dz, base, (int) Math.floor(rubble + 0.5));
                }
            }
        }
        g.trimRubble();
        g.trimRubble();

        // Crop.
        byte[] out = new byte[width * depth * height];
        boolean any = false;
        for (int dz = 0; dz < depth; dz++) {
            for (int dx = 0; dx < width; dx++) {
                int src = ((dz + PAD) * gw + dx + PAD) * gh;
                int dst = (dz * width + dx) * height;
                for (int y = Math.max(y0, gy0); y <= Math.min(y1, gy1); y++) {
                    byte t = (byte) (g.cells[src + y - gy0] & TAG_MASK);
                    out[dst + y - y0] = t;
                    any |= t != CaveTag.SOLID;
                }
            }
        }
        return new Volume(x0, z0, y0, width, depth, height, any ? out : null);
    }

    /** Highest Y a cave may open to in a column: under the roof, and sealed under and beside every water column. */
    private int limit(int x, int z) {
        int[] own = this.cell(x, z);
        int limit = own[0];
        int r = this.s.bedSeal();
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                if (dx * dx + dz * dz > r * r || (dx == 0 && dz == 0)) {
                    continue;
                }
                int[] c = this.cell(x + dx, z + dz);
                if (c[1] != 0) {
                    limit = Math.min(limit, c[0]);
                }
            }
        }
        return limit;
    }

    private int[] cell(int x, int z) {
        int[] tile = this.tiles.get(x >> 4, z >> 4);
        int i = ((z & 15) * 16 + (x & 15)) * 2;
        return new int[] {tile[i], tile[i + 1]};
    }

    private int[] tile(int tx, int tz) {
        ColumnSample[] columns = this.terrain.sampleArea(tx << 4, tz << 4, 16, 16);
        int[] out = new int[512];
        for (int i = 0; i < 256; i++) {
            ColumnSample c = columns[i];
            boolean water = c.hasWater();
            out[2 * i] = water ? c.height() - this.s.bedSeal() - 1 : c.height() - this.s.roofThickness();
            out[2 * i + 1] = water ? 1 : 0;
        }
        return out;
    }

    /** The working grid of one sample: tags with the exempt bit, plus the roof limit of every column. */
    private static final class Grid {
        final int x0;
        final int z0;
        final int y0;
        final int w;
        final int d;
        final int h;
        final byte[] cells;
        final int[] limits;
        /** Per column, the lowest and highest Y index to look at (inclusive); lo > hi for none. */
        final int[] lo;
        final int[] hi;

        Grid(int x0, int z0, int y0, int w, int d, int h, int[] limits) {
            this.x0 = x0;
            this.z0 = z0;
            this.y0 = y0;
            this.w = w;
            this.d = d;
            this.h = h;
            this.cells = new byte[w * d * h];
            this.limits = limits;
            this.lo = new int[w * d];
            this.hi = new int[w * d];
        }

        private byte tag(int k) {
            return (byte) (this.cells[k] & TAG_MASK);
        }

        private boolean open(int dx, int dz, int yi) {
            if (dx < 0 || dz < 0 || dx >= this.w || dz >= this.d || yi < 0 || yi >= this.h) {
                return false;
            }
            return CaveTag.open(this.tag((dz * this.w + dx) * this.h + yi));
        }

        private byte tagAt(int dx, int dz, int yi) {
            if (dx < 0 || dz < 0 || dx >= this.w || dz >= this.d || yi < 0 || yi >= this.h) {
                return CaveTag.SOLID;
            }
            return this.tag((dz * this.w + dx) * this.h + yi);
        }

        /** Per-column Y ranges to visit: the open blocks of the 5 x 5 columns around, plus three. */
        void bounds() {
            int n = this.w * this.d;
            int[] cmin = new int[n];
            int[] cmax = new int[n];
            for (int c = 0; c < n; c++) {
                cmin[c] = Integer.MAX_VALUE;
                cmax[c] = Integer.MIN_VALUE;
                int base = c * this.h;
                for (int yi = 0; yi < this.h; yi++) {
                    if (CaveTag.open(this.tag(base + yi))) {
                        cmin[c] = Math.min(cmin[c], yi);
                        cmax[c] = yi;
                    }
                }
            }
            for (int dz = 0; dz < this.d; dz++) {
                for (int dx = 0; dx < this.w; dx++) {
                    int mn = Integer.MAX_VALUE;
                    int mx = Integer.MIN_VALUE;
                    for (int oz = Math.max(0, dz - 2); oz <= Math.min(this.d - 1, dz + 2); oz++) {
                        for (int ox = Math.max(0, dx - 2); ox <= Math.min(this.w - 1, dx + 2); ox++) {
                            int c = oz * this.w + ox;
                            mn = Math.min(mn, cmin[c]);
                            mx = Math.max(mx, cmax[c]);
                        }
                    }
                    int c = dz * this.w + dx;
                    if (mx < mn) {
                        this.lo[c] = 1;
                        this.hi[c] = 0;
                    } else {
                        this.lo[c] = Math.max(0, mn - 3);
                        this.hi[c] = Math.min(this.h - 1, mx + 3);
                    }
                }
            }
        }

        private boolean fluidNear(int dx, int dz, int yi) {
            return CaveTag.fluid(this.tagAt(dx - 1, dz, yi)) || CaveTag.fluid(this.tagAt(dx + 1, dz, yi)) || CaveTag.fluid(this.tagAt(dx, dz - 1, yi))
                || CaveTag.fluid(this.tagAt(dx, dz + 1, yi)) || CaveTag.fluid(this.tagAt(dx, dz, yi - 1)) || CaveTag.fluid(this.tagAt(dx, dz, yi + 1));
        }

        /** Run of rock along one axis through a block, bounded by air on both sides within three blocks: the tag to open it with, or -1. */
        private int thinAlong(int dx, int dz, int yi, int ax, int az, int ay) {
            int before = -1;
            for (int s = 1; s <= 2; s++) {
                byte t = this.tagAt(dx - ax * s, dz - az * s, yi - ay * s);
                if (CaveTag.open(t)) {
                    if (!CaveTag.air(t)) {
                        return -1;
                    }
                    before = s - 1;
                    break;
                }
            }
            if (before < 0) {
                return -1;
            }
            for (int s = 1; s <= 2 - before; s++) {
                byte t = this.tagAt(dx + ax * s, dz + az * s, yi + ay * s);
                if (CaveTag.open(t)) {
                    if (!CaveTag.air(t)) {
                        return -1;
                    }
                    byte other = this.tagAt(dx - ax * (before + 1), dz - az * (before + 1), yi - ay * (before + 1));
                    return Math.max(t, other);
                }
            }
            return -1;
        }

        /** Opens walls, floors and ceilings under three blocks thick between two open spaces: they join on purpose. */
        void thinWalls() {
            List<int[]> marks = new ArrayList<>();
            for (int dz = 0; dz < this.d; dz++) {
                for (int dx = 0; dx < this.w; dx++) {
                    int c = dz * this.w + dx;
                    for (int yi = this.lo[c]; yi <= this.hi[c]; yi++) {
                        int k = c * this.h + yi;
                        if (this.tag(k) != CaveTag.SOLID || this.fluidNear(dx, dz, yi)) {
                            continue;
                        }
                        int t = Math.max(this.thinAlong(dx, dz, yi, 1, 0, 0), this.thinAlong(dx, dz, yi, 0, 1, 0));
                        t = Math.max(t, this.thinAlong(dx, dz, yi, 0, 0, 1));
                        if (t >= 0) {
                            marks.add(new int[] {k, t});
                        }
                    }
                }
            }
            for (int[] m : marks) {
                this.cells[m[0]] = (byte) (m[1] | (this.cells[m[0]] & EXEMPT));
            }
        }

        /** Removes lone blocks on walls and ceilings and one-block hangers: rock with four open sides, or open below and on three sides. */
        void loose() {
            List<int[]> marks = new ArrayList<>();
            for (int dz = 0; dz < this.d; dz++) {
                for (int dx = 0; dx < this.w; dx++) {
                    int c = dz * this.w + dx;
                    for (int yi = this.lo[c]; yi <= this.hi[c]; yi++) {
                        int k = c * this.h + yi;
                        if (this.tag(k) != CaveTag.SOLID || this.fluidNear(dx, dz, yi)) {
                            continue;
                        }
                        int sides = 0;
                        byte best = CaveTag.SOLID;
                        int[][] around = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
                        for (int[] o : around) {
                            byte t = this.tagAt(dx + o[0], dz + o[1], yi);
                            if (CaveTag.open(t)) {
                                sides++;
                                best = (byte) Math.max(best, t);
                            }
                        }
                        byte below = this.tagAt(dx, dz, yi - 1);
                        byte above = this.tagAt(dx, dz, yi + 1);
                        int open = sides + (CaveTag.open(below) ? 1 : 0) + (CaveTag.open(above) ? 1 : 0);
                        if (open >= 4 || (CaveTag.open(below) && sides >= 3)) {
                            best = (byte) Math.max(best, Math.max(CaveTag.open(below) ? below : 0, CaveTag.open(above) ? above : 0));
                            marks.add(new int[] {k, best});
                        }
                    }
                }
            }
            for (int[] m : marks) {
                this.cells[m[0]] = (byte) (m[1] | (this.cells[m[0]] & EXEMPT));
            }
        }

        /** Fills one-block pits and pockets: air with rock on five of six sides. */
        void pits() {
            List<Integer> marks = new ArrayList<>();
            for (int dz = 0; dz < this.d; dz++) {
                for (int dx = 0; dx < this.w; dx++) {
                    int c = dz * this.w + dx;
                    for (int yi = this.lo[c]; yi <= this.hi[c]; yi++) {
                        int k = c * this.h + yi;
                        if (!CaveTag.air(this.tag(k))) {
                            continue;
                        }
                        int solid = 0;
                        solid += this.open(dx + 1, dz, yi) ? 0 : 1;
                        solid += this.open(dx - 1, dz, yi) ? 0 : 1;
                        solid += this.open(dx, dz + 1, yi) ? 0 : 1;
                        solid += this.open(dx, dz - 1, yi) ? 0 : 1;
                        solid += this.open(dx, dz, yi + 1) ? 0 : 1;
                        solid += this.open(dx, dz, yi - 1) ? 0 : 1;
                        if (solid >= 5) {
                            marks.add(k);
                        }
                    }
                }
            }
            for (int k : marks) {
                this.cells[k] = CaveTag.SOLID;
            }
        }

        /** Closes anything the cleanup opened above a column's roof limit (entrance blocks excepted). */
        void reclip() {
            for (int c = 0; c < this.w * this.d; c++) {
                int limit = this.limits[c];
                if (limit == Integer.MAX_VALUE) {
                    // Columns that had no span never got a limit: nothing the cleanup opens there may rise past the neighbours'.
                    limit = Integer.MAX_VALUE;
                    int dx = c % this.w;
                    int dz = c / this.w;
                    for (int oz = Math.max(0, dz - 1); oz <= Math.min(this.d - 1, dz + 1); oz++) {
                        for (int ox = Math.max(0, dx - 1); ox <= Math.min(this.w - 1, dx + 1); ox++) {
                            limit = Math.min(limit, this.limits[oz * this.w + ox]);
                        }
                    }
                    if (limit == Integer.MAX_VALUE) {
                        continue;
                    }
                }
                int from = Math.max(0, limit + 1 - this.y0);
                int base = c * this.h;
                for (int yi = from; yi < this.h; yi++) {
                    if ((this.cells[base + yi] & EXEMPT) == 0 && CaveTag.open(this.tag(base + yi))) {
                        this.cells[base + yi] = CaveTag.SOLID;
                    }
                }
            }
        }

        /** Lava below the lava level; then any air beside or under a fluid becomes rock, so nothing spills. */
        void fluids(int lavaLevel) {
            int top = Math.min(this.h - 1, lavaLevel - this.y0);
            for (int c = 0; c < this.w * this.d; c++) {
                int base = c * this.h;
                for (int yi = 0; yi <= top; yi++) {
                    if (CaveTag.open(this.tag(base + yi))) {
                        this.cells[base + yi] = (byte) (CaveTag.LAVA | (this.cells[base + yi] & EXEMPT));
                    }
                }
            }
            List<Integer> plugs = new ArrayList<>();
            for (int dz = 0; dz < this.d; dz++) {
                for (int dx = 0; dx < this.w; dx++) {
                    int c = dz * this.w + dx;
                    int base = c * this.h;
                    for (int yi = 0; yi < this.h; yi++) {
                        byte t = this.tag(base + yi);
                        if (!CaveTag.fluid(t)) {
                            continue;
                        }
                        int[][] around = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, -1}};
                        for (int[] o : around) {
                            int nx = dx + o[0];
                            int nz = dz + o[1];
                            int ny = yi + o[2];
                            if (nx < 0 || nz < 0 || nx >= this.w || nz >= this.d || ny < 0) {
                                continue;
                            }
                            int k = (nz * this.w + nx) * this.h + ny;
                            byte n = this.tag(k);
                            if (CaveTag.air(n) || (CaveTag.fluid(n) && n != t && t == CaveTag.WATER)) {
                                plugs.add(CaveTag.air(n) ? k : base + yi);
                            }
                        }
                    }
                }
            }
            for (int k : plugs) {
                this.cells[k] = CaveTag.SOLID;
            }
        }

        /** Knocks the spikes off breakdown piles: rubble with open space on five or six sides goes back to air. */
        void trimRubble() {
            List<int[]> marks = new ArrayList<>();
            for (int dz = 0; dz < this.d; dz++) {
                for (int dx = 0; dx < this.w; dx++) {
                    int base = (dz * this.w + dx) * this.h;
                    for (int yi = 1; yi < this.h - 1; yi++) {
                        if (this.tag(base + yi) != CaveTag.BREAKDOWN) {
                            continue;
                        }
                        int open = 0;
                        byte best = CaveTag.SOLID;
                        int[][] around = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
                        for (int[] o : around) {
                            byte t = this.tagAt(dx + o[0], dz + o[1], yi + o[2]);
                            if (CaveTag.air(t)) {
                                open++;
                                best = (byte) Math.max(best, t);
                            }
                        }
                        if (open >= 5) {
                            marks.add(new int[] {base + yi, best});
                        }
                    }
                }
            }
            for (int[] m : marks) {
                this.cells[m[0]] = (byte) (m[1] | (this.cells[m[0]] & EXEMPT));
            }
        }

        /** Lays a breakdown pile of {@code count} blocks on the first air with rock under it, at or above the floor. */
        void rubble(int dx, int dz, int floor, int count) {
            int base = (dz * this.w + dx) * this.h;
            int start = Math.max(1, floor - 1 - this.y0);
            for (int yi = start; yi < Math.min(this.h, start + 10); yi++) {
                byte t = this.tag(base + yi);
                if (!CaveTag.open(t)) {
                    continue;
                }
                if (!CaveTag.air(t) || !CaveTag.solid(this.tag(base + yi - 1))) {
                    return;
                }
                for (int k = 0; k < count && yi + k < this.h; k++) {
                    if (!CaveTag.air(this.tag(base + yi + k))) {
                        return;
                    }
                    this.cells[base + yi + k] = CaveTag.BREAKDOWN;
                }
                return;
            }
        }
    }
}

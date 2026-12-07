/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.trees;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * A tree template as the placement code sees it, read from the same
 * structure file the game places: which cells it fills, relative to its
 * ground anchor (the first block above the ground, at the trunk), and what
 * that means for the columns under it. Minecraft-free.
 *
 * <p>Relative y is 0 at the ground anchor, -1 in the ground's top block;
 * upright trees bury three more layers of roots below that.
 */
public final class TreeTemplate {
    /** What a template cell holds. */
    public enum Part {
        WOOD, BRANCH, LEAVES, OTHER
    }

    /** Sizes, for the placement rules. */
    public enum Size {
        YOUNG, SMALL, MEDIUM, BIG, HUGE, SNAG, FALLEN;

        /** Big and huge trees keep further from water. */
        public boolean large() {
            return this == BIG || this == HUGE;
        }
    }

    /** Low cells (relative y up to this) clear the plants under them. */
    public static final int LOW_LIMB = 2;

    private final String path;
    private final TreeKind kind;
    private final Size size;
    /** Cells as {dx, dy, dz, part ordinal}, relative to the anchor. */
    private final int[][] cells;
    private final int minDx;
    private final int maxDx;
    private final int minDz;
    private final int maxDz;
    /** Per column (index {@link #column}): lowest relative y at or above 0, or {@link Integer#MAX_VALUE}. */
    private final int[] low;
    /** Per column: 1 trunk (wood at y 0), 2 cleared (any cell from y -1 to {@link #LOW_LIMB}), 4 crown (any cell at y 0 or above). */
    private final byte[] flags;
    private final int[][] trunk;
    private final double reach;
    private final int[] anchor;
    private final Wood wood;

    private static final int TRUNK = 1;
    private static final int CLEAR = 2;
    private static final int CROWN = 4;

    private TreeTemplate(String path, TreeKind kind, Size size, Wood wood, int[] anchor, int[][] cells) {
        this.path = path;
        this.wood = wood;
        this.anchor = anchor;
        this.kind = kind;
        this.size = size;
        this.cells = cells;
        int x0 = Integer.MAX_VALUE;
        int x1 = Integer.MIN_VALUE;
        int z0 = Integer.MAX_VALUE;
        int z1 = Integer.MIN_VALUE;
        for (int[] c : cells) {
            x0 = Math.min(x0, c[0]);
            x1 = Math.max(x1, c[0]);
            z0 = Math.min(z0, c[2]);
            z1 = Math.max(z1, c[2]);
        }
        this.minDx = x0;
        this.maxDx = x1;
        this.minDz = z0;
        this.maxDz = z1;
        int w = x1 - x0 + 1;
        int d = z1 - z0 + 1;
        this.low = new int[w * d];
        java.util.Arrays.fill(this.low, Integer.MAX_VALUE);
        this.flags = new byte[w * d];
        List<int[]> trunkCells = new ArrayList<>();
        double r = 0.0;
        for (int[] c : cells) {
            int i = (c[2] - z0) * w + c[0] - x0;
            int y = c[1];
            if (y >= 0) {
                this.low[i] = Math.min(this.low[i], y);
                this.flags[i] |= CROWN;
                r = Math.max(r, Math.sqrt(c[0] * c[0] + c[2] * c[2]));
            }
            if (y >= -1 && y <= LOW_LIMB) {
                this.flags[i] |= CLEAR;
            }
            if (y == 0 && c[3] == Part.WOOD.ordinal() && (this.flags[i] & TRUNK) == 0) {
                this.flags[i] |= TRUNK;
                trunkCells.add(new int[] {c[0], c[2]});
            }
        }
        this.trunk = trunkCells.toArray(new int[0][]);
        this.reach = r;
    }

    public String path() {
        return this.path;
    }

    public TreeKind kind() {
        return this.kind;
    }

    public Size size() {
        return this.size;
    }

    /** Cells as {dx, dy, dz, part ordinal} relative to the anchor; do not modify. */
    public int[][] cells() {
        return this.cells;
    }

    /** The oak its wood is of. */
    public Wood wood() {
        return this.wood;
    }

    /** The ground anchor in the structure file's own coordinates, {x, y, z}; do not modify. */
    public int[] anchor() {
        return this.anchor;
    }

    /** Horizontal distance from the anchor to the furthest column above ground. */
    public double reach() {
        return this.reach;
    }

    /** Columns (dx, dz) with wood right above the ground: the trunk and its flare. */
    public int[][] trunk() {
        return this.trunk;
    }

    public int minDx() {
        return this.minDx;
    }

    public int maxDx() {
        return this.maxDx;
    }

    public int minDz() {
        return this.minDz;
    }

    public int maxDz() {
        return this.maxDz;
    }

    private int column(int dx, int dz) {
        if (dx < this.minDx || dx > this.maxDx || dz < this.minDz || dz > this.maxDz) {
            return -1;
        }
        return (dz - this.minDz) * (this.maxDx - this.minDx + 1) + dx - this.minDx;
    }

    /** Lowest relative y at or above the ground anchor in a column, or {@link Integer#MAX_VALUE}. */
    public int lowAt(int dx, int dz) {
        int i = this.column(dx, dz);
        return i < 0 ? Integer.MAX_VALUE : this.low[i];
    }

    /** Whether a trunk, root at the surface or low limb is in a column: nothing else grows there. */
    public boolean clearsAt(int dx, int dz) {
        int i = this.column(dx, dz);
        return i >= 0 && (this.flags[i] & CLEAR) != 0;
    }

    /** Whether any part of the tree above ground is in a column (it is under the crown). */
    public boolean crownAt(int dx, int dz) {
        int i = this.column(dx, dz);
        return i >= 0 && (this.flags[i] & CROWN) != 0;
    }

    // Loading.

    /** Every template, by kind. */
    private static volatile Map<TreeKind, List<TreeTemplate>> all;

    /**
     * Ground anchors from the bundle's manifest: name, size, anchor x, y, z
     * in template coordinates.
     */
    private static final Object[][] MANIFEST = {
        {"white_oak/small_01", Size.SMALL, 3, 4, 2},
        {"white_oak/small_02", Size.SMALL, 4, 4, 4},
        {"white_oak/small_03", Size.SMALL, 3, 4, 2},
        {"white_oak/medium_01", Size.MEDIUM, 5, 4, 5},
        {"white_oak/medium_02", Size.MEDIUM, 6, 4, 6},
        {"white_oak/medium_03", Size.MEDIUM, 6, 4, 7},
        {"white_oak/big_01", Size.BIG, 7, 4, 8},
        {"white_oak/big_02", Size.BIG, 7, 4, 8},
        {"white_oak/big_03", Size.BIG, 7, 4, 8},
        {"white_oak/huge_01", Size.HUGE, 10, 4, 10},
        {"white_oak/huge_02", Size.HUGE, 9, 4, 10},
        {"bur_oak/medium_01", Size.MEDIUM, 6, 4, 5},
        {"bur_oak/medium_02", Size.MEDIUM, 6, 4, 6},
        {"bur_oak/big_01", Size.BIG, 8, 4, 9},
        {"bur_oak/big_02", Size.BIG, 8, 4, 9},
        {"bur_oak/big_03", Size.BIG, 9, 4, 9},
        {"bur_oak/huge_01", Size.HUGE, 11, 4, 12},
        {"bur_oak/huge_02", Size.HUGE, 10, 4, 12},
        {"field_oak/big_01", Size.BIG, 9, 4, 10},
        {"field_oak/big_02", Size.BIG, 10, 4, 10},
        {"field_oak/huge_01", Size.HUGE, 13, 4, 13},
        {"field_oak/huge_02", Size.HUGE, 13, 4, 15},
        {"field_oak/huge_03", Size.HUGE, 14, 4, 14},
        {"young_oak/young_01", Size.YOUNG, 1, 4, 1},
        {"young_oak/young_02", Size.YOUNG, 2, 4, 1},
        {"young_oak/young_03", Size.YOUNG, 1, 4, 2},
        {"dead_oak/snag_01", Size.SNAG, 2, 4, 2},
        {"dead_oak/snag_02", Size.SNAG, 3, 4, 3},
        {"fallen_oak/fallen_01", Size.FALLEN, 1, 2, 2},
        {"fallen_oak/fallen_02", Size.FALLEN, 1, 2, 2},
    };

    /** The templates of a kind, in manifest order. */
    public static List<TreeTemplate> of(TreeKind kind) {
        return all().get(kind);
    }

    /** The templates of a kind and size, in manifest order. */
    public static List<TreeTemplate> of(TreeKind kind, Size size) {
        List<TreeTemplate> out = new ArrayList<>();
        for (TreeTemplate t : of(kind)) {
            if (t.size == size) {
                out.add(t);
            }
        }
        return out;
    }

    public static Map<TreeKind, List<TreeTemplate>> all() {
        Map<TreeKind, List<TreeTemplate>> loaded = all;
        if (loaded == null) {
            synchronized (TreeTemplate.class) {
                loaded = all;
                if (loaded == null) {
                    loaded = load();
                    all = loaded;
                }
            }
        }
        return loaded;
    }

    private static Map<TreeKind, List<TreeTemplate>> load() {
        Map<TreeKind, List<TreeTemplate>> out = new EnumMap<>(TreeKind.class);
        for (TreeKind kind : TreeKind.values()) {
            out.put(kind, new ArrayList<>());
        }
        for (Object[] row : MANIFEST) {
            String name = (String) row[0];
            TreeKind kind = null;
            for (TreeKind k : TreeKind.values()) {
                if (name.startsWith(k.folder() + "/")) {
                    kind = k;
                }
            }
            String path = "oaks/" + name;
            out.get(kind).add(read(path, kind, (Size) row[1], (int) row[2], (int) row[3], (int) row[4]));
        }
        for (Map.Entry<TreeKind, List<TreeTemplate>> e : out.entrySet()) {
            e.setValue(List.copyOf(e.getValue()));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static TreeTemplate read(String path, TreeKind kind, Size size, int ax, int ay, int az) {
        String resource = "/data/hearthlands/structure/" + path + ".nbt";
        try (InputStream stream = TreeTemplate.class.getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IOException("Missing tree template " + resource);
            }
            Map<String, Object> root = NbtReader.readGzipped(stream);
            List<Object> palette = (List<Object>) root.get("palette");
            Part[] parts = new Part[palette.size()];
            Wood[] woods = new Wood[palette.size()];
            for (int i = 0; i < parts.length; i++) {
                String name = (String) ((Map<String, Object>) palette.get(i)).get("Name");
                for (Wood w : Wood.values()) {
                    if (name.contains(w.name().toLowerCase(java.util.Locale.ROOT))) {
                        woods[i] = w;
                    }
                }
                parts[i] = name.endsWith("_leaves") ? Part.LEAVES
                    : name.endsWith("_branch") ? Part.BRANCH
                    : name.endsWith("_wood") || name.endsWith("_log") ? Part.WOOD
                    : Part.OTHER;
            }
            List<Object> blocks = (List<Object>) root.get("blocks");
            int[][] cells = new int[blocks.size()][];
            int[] woodCount = new int[Wood.values().length];
            for (int i = 0; i < cells.length; i++) {
                Map<String, Object> block = (Map<String, Object>) blocks.get(i);
                List<Object> pos = (List<Object>) block.get("pos");
                int state = (Integer) block.get("state");
                if (woods[state] != null && parts[state] != Part.LEAVES) {
                    woodCount[woods[state].ordinal()]++;
                }
                cells[i] = new int[] {(Integer) pos.get(0) - ax, (Integer) pos.get(1) - ay, (Integer) pos.get(2) - az, parts[state].ordinal()};
            }
            Wood wood = Wood.WHITE_OAK;
            for (Wood w : Wood.values()) {
                if (woodCount[w.ordinal()] > woodCount[wood.ordinal()]) {
                    wood = w;
                }
            }
            return new TreeTemplate(path, kind, size, wood, new int[] {ax, ay, az}, cells);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public String toString() {
        return this.path;
    }
}

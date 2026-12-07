/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import software.hibiscus.hearthlands.terrain.trees.TreeKind;
import software.hibiscus.hearthlands.terrain.trees.TreeTemplate;

/** Forest floor rules, determinism and chunk independence. */
class ForestFloorTest {
    private static final long SEED = 12345L;
    private static final int AREA = 256;

    private static LandPlants plants() {
        return new LandPlants(new AquaticPlants(new TerrainSampler(SEED, TerrainSettings.DEFAULT)));
    }

    /** Everything the floor puts in a rectangle, as decided for that rectangle on its own. */
    private static Set<ForestFloor.Scatter> floor(LandPlants plants, int x0, int z0, int w, int d) {
        LandPlants.Decoration dec = plants.decorate(x0, z0, w, d);
        ForestFloor.Floor f = plants.forestFloor().decorate(x0, z0, w, d, dec.columns(), dec.stride(w), dec.margin());
        Set<ForestFloor.Scatter> out = new HashSet<>(f.brackets());
        for (ForestFloor.Scatter s : f.ground()) {
            if (s != null) {
                out.add(s);
            }
        }
        return out;
    }

    @Test
    void deterministicAndChunkIndependent() {
        int x0 = -AREA / 2;
        Set<ForestFloor.Scatter> whole = floor(plants(), x0, x0, AREA, AREA);
        assertTrue(whole.size() > 500, "too little floor: " + whole.size());
        assertEquals(whole, floor(plants(), x0, x0, AREA, AREA));
        LandPlants fresh = plants();
        Set<ForestFloor.Scatter> chunked = new HashSet<>();
        for (int cz = AREA / 16 - 1; cz >= 0; cz--) {
            for (int cx = AREA / 16 - 1; cx >= 0; cx--) {
                chunked.addAll(floor(fresh, x0 + cx * 16, x0 + cz * 16, 16, 16));
            }
        }
        assertEquals(whole, chunked);
    }

    /** The floor under a huge field oak, each overlapping chunk sampled alone in a fresh generator, matches the floor sampled whole. */
    @Test
    void hugeTreeFloorIsChunkIndependent() {
        LandPlants plants = plants();
        OakTrees.Tree huge = null;
        for (OakTrees.Tree t : plants.trees().treesNear(-2048, -2048, 2047, 2047)) {
            if (t.kind() == TreeKind.FIELD_OAK && t.template().size() == TreeTemplate.Size.HUGE) {
                huge = t;
                break;
            }
        }
        assertNotNull(huge);
        int r = (int) Math.ceil(huge.reach()) + 4;
        int x0 = Math.floorDiv(huge.x() - r, 16) * 16;
        int z0 = Math.floorDiv(huge.z() - r, 16) * 16;
        int x1 = Math.floorDiv(huge.x() + r, 16) * 16 + 16;
        int z1 = Math.floorDiv(huge.z() + r, 16) * 16 + 16;
        Set<ForestFloor.Scatter> whole = floor(plants(), x0, z0, x1 - x0, z1 - z0);
        Set<ForestFloor.Scatter> chunked = new HashSet<>();
        for (int z = z0; z < z1; z += 16) {
            for (int x = x0; x < x1; x += 16) {
                chunked.addAll(floor(plants(), x, z, 16, 16));
            }
        }
        assertEquals(whole, chunked);
        long under = whole.stream().filter(s -> s.kind() == ForestFloor.Kind.LITTER).count();
        assertTrue(under > 50, "little litter under " + huge + ": " + under);
    }

    @Test
    void floorKeepsTheRules() {
        LandPlants plants = plants();
        int x0 = -AREA / 2;
        LandPlants.Decoration dec = plants.decorate(x0, x0, AREA, AREA);
        ForestFloor.Floor f = plants.forestFloor().decorate(x0, x0, AREA, AREA, dec.columns(), dec.stride(AREA), dec.margin());
        int stride = dec.stride(AREA);
        int m = dec.margin();
        List<OakTrees.Tree> trees = plants.trees().treesNear(x0 - 30, x0 - 30, x0 + AREA + 30, x0 + AREA + 30);
        List<String> failures = new ArrayList<>();
        for (ForestFloor.Scatter s : f.ground()) {
            if (s == null) {
                continue;
            }
            ColumnSample col = dec.columns()[(s.z() - x0 + m) * stride + s.x() - x0 + m];
            SurfaceKind k = col.surface();
            if (col.hasWater() || k.isRock() || k.isTrailCentre() || k == SurfaceKind.SAND || k == SurfaceKind.MUD || k.isPatchGrass()) {
                failures.add("bad ground " + s + " " + col);
            }
            if (s.y() != col.height() + 1) {
                failures.add("not on the ground " + s);
            }
            if (s.kind() == ForestFloor.Kind.TWIGS) {
                // Twigs are of the wood of the tree whose trunk is nearest (relative to its reach) among those over the column.
                boolean match = false;
                for (OakTrees.Tree t : trees) {
                    double dx = s.x() - t.x();
                    double dz = s.z() - t.z();
                    if (Math.sqrt(dx * dx + dz * dz) <= t.reach() + 4 && t.template().wood() == s.wood()) {
                        match = true;
                    }
                }
                if (!match) {
                    failures.add("twigs of no tree nearby " + s);
                }
            }
            if (s.kind() == ForestFloor.Kind.FIELD_MUSHROOM || s.kind() == ForestFloor.Kind.PUFFBALL || s.kind() == ForestFloor.Kind.SHAGGY_INK_CAP) {
                for (int dz = -2; dz <= 2; dz++) {
                    for (int dx = -2; dx <= 2; dx++) {
                        if (dec.columns()[(s.z() - x0 + m + dz) * stride + s.x() - x0 + m + dx].hasWater()) {
                            failures.add("mushroom by water " + s);
                        }
                    }
                }
            }
        }
        assertTrue(failures.isEmpty(), failures.size() + " failures, e.g. " + failures.subList(0, Math.min(5, failures.size())));
    }
}

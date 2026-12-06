/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.Map;
import java.util.TreeMap;

/**
 * Prints the trees the generator places in a rectangle, by role and template,
 * with an example of each role. Arguments: seed x0 z0 width depth.
 */
public final class TreeCount {
    private TreeCount() {
    }

    public static void main(String[] args) {
        long seed = Long.parseLong(args[0]);
        int x0 = Integer.parseInt(args[1]);
        int z0 = Integer.parseInt(args[2]);
        int w = Integer.parseInt(args[3]);
        int d = Integer.parseInt(args[4]);
        LandPlants plants = new LandPlants(new AquaticPlants(new TerrainSampler(seed, TerrainSettings.DEFAULT)));
        long start = System.nanoTime();
        Map<String, Integer> roles = new TreeMap<>();
        Map<String, Integer> templates = new TreeMap<>();
        Map<String, String> examples = new TreeMap<>();
        int total = 0;
        for (OakTrees.Tree t : plants.trees().treesNear(x0, z0, x0 + w - 1, z0 + d - 1)) {
            if (t.x() < x0 || t.z() < z0 || t.x() >= x0 + w || t.z() >= z0 + d) {
                continue;
            }
            total++;
            roles.merge(t.role().name(), 1, Integer::sum);
            templates.merge(t.template().path(), 1, Integer::sum);
            String key = t.role() + " " + t.template().size();
            int[] a = t.template().anchor();
            int ox = t.x() - OakTrees.transformX(a[0], a[2], t.rotation(), t.mirror());
            int oz = t.z() - OakTrees.transformZ(a[0], a[2], t.rotation(), t.mirror());
            String[] rotations = {"none", "clockwise_90", "clockwise_180", "counterclockwise_90"};
            examples.putIfAbsent(key, "anchor " + t.x() + " " + t.y() + " " + t.z() + " | verify " + t.template().path().substring(5) + " " + ox + " "
                + (t.y() - a[1]) + " " + oz + " " + rotations[t.rotation()] + " " + (t.mirror() ? "left_right" : "none"));
        }
        System.out.printf("%d trees in %dx%d (%.1f per km2), %.1f s%n", total, w, d, total * 1e6 / ((double) w * d), (System.nanoTime() - start) / 1e9);
        System.out.println("roles " + roles);
        templates.forEach((k, v) -> System.out.println("  " + k + " " + v));
        examples.forEach((k, v) -> System.out.println("e.g. " + k + ": " + v));
    }
}

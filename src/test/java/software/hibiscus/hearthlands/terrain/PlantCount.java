/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.EnumMap;
import java.util.Map;

/** Prints how many land plants of each kind the generator places in a rectangle. Arguments: seed x0 z0 width depth. */
public final class PlantCount {
    private PlantCount() {
    }

    public static void main(String[] args) {
        long seed = Long.parseLong(args[0]);
        int x0 = Integer.parseInt(args[1]);
        int z0 = Integer.parseInt(args[2]);
        int w = Integer.parseInt(args[3]);
        int d = Integer.parseInt(args[4]);
        LandPlants plants = new LandPlants(new AquaticPlants(new TerrainSampler(seed, TerrainSettings.DEFAULT)));
        Map<LandPlantKind, Integer> counts = new EnumMap<>(LandPlantKind.class);
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (LandPlants.Plant p : plants.area(x0, z0, w, d)) {
            if (p != null) {
                counts.merge(p.kind(), 1, Integer::sum);
                minY = Math.min(minY, p.y());
                maxY = Math.max(maxY, p.y() + p.kind().height() - 1);
            }
        }
        System.out.println("y " + minY + ".." + maxY + " " + counts);
    }
}

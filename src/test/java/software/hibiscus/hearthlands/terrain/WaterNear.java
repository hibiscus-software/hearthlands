/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/** Prints the water columns near a point, with their water type and the water distance estimate there. Arguments: seed x z radius. */
public final class WaterNear {
    private WaterNear() {
    }

    public static void main(String[] args) {
        TerrainSampler s = new TerrainSampler(Long.parseLong(args[0]), TerrainSettings.DEFAULT);
        int x = Integer.parseInt(args[1]);
        int z = Integer.parseInt(args[2]);
        int r = Integer.parseInt(args[3]);
        ColumnSample[] a = s.sampleArea(x - r, z - r, 2 * r + 1, 2 * r + 1);
        System.out.printf("estimate at %d %d: %.2f%n", x, z, s.waterDistance(x + 0.5, z + 0.5));
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                ColumnSample c = a[(dz + r) * (2 * r + 1) + dx + r];
                if (c.hasWater()) {
                    System.out.printf("  water %d %d %s estimate %.2f%n", x + dx, z + dz, c.waterType(), s.waterDistance(x + dx + 0.5, z + dz + 0.5));
                }
            }
        }
    }
}

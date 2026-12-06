/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/** Prints why step sites were rejected and how deep channels cut, over an area. Arguments: seed x z size. */
public final class StepDiagnostics {
    private StepDiagnostics() {
    }

    public static void main(String[] args) {
        long seed = args.length > 0 ? Long.parseLong(args[0]) : 12345L;
        int cx = args.length > 1 ? Integer.parseInt(args[1]) : 0;
        int cz = args.length > 2 ? Integer.parseInt(args[2]) : 0;
        int size = args.length > 3 ? Integer.parseInt(args[3]) : 1024;
        TerrainSampler sampler = new TerrainSampler(seed, TerrainSettings.DEFAULT);
        ColumnSample[] area = sampler.sampleArea(cx - size / 2, cz - size / 2, size, size);
        long[] deficit = new long[12];
        for (int z = 0; z < size; z += 2) {
            for (int x = 0; x < size; x += 2) {
                ColumnSample c = area[z * size + x];
                if (c.waterType() == WaterType.RIVER || c.waterType() == WaterType.CREEK) {
                    double rim = sampler.debugRim(c.waterType() == WaterType.RIVER, cx - size / 2 + x, cz - size / 2 + z);
                    int d = (int) Math.max(0, Math.min(11, Math.floor(rim) - 1 - c.waterLevel()));
                    deficit[d]++;
                }
            }
        }
        System.out.println("water below its ideal level (blocks: columns): " + java.util.Arrays.toString(deficit));
        System.out.println("river site rejections: " + sampler.debugRejections(true));
        System.out.println("creek site rejections: " + sampler.debugRejections(false));
    }
}

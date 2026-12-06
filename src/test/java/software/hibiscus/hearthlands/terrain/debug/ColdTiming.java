/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.debug;

import software.hibiscus.hearthlands.terrain.TerrainSampler;
import software.hibiscus.hearthlands.terrain.TerrainSettings;

/** Times isolated chunks far apart, so no cache is warm: the cost of the first chunk after a teleport. */
public final class ColdTiming {
    private ColdTiming() {
    }

    public static void main(String[] args) {
        long seed = args.length > 0 ? Long.parseLong(args[0]) : 12345L;
        int n = args.length > 1 ? Integer.parseInt(args[1]) : 100;
        TerrainSampler sampler = new TerrainSampler(seed, TerrainSettings.DEFAULT);
        long single = 0;
        long chunk = 0;
        for (int i = 0; i < n; i++) {
            int x = (i * 7919) % 20000 - 10000;
            int z = (i * 104729) % 20000 - 10000;
            long t0 = System.nanoTime();
            sampler.sample(x, z);
            long t1 = System.nanoTime();
            sampler.sampleArea(x + 4000, z - 4000, 18, 18);
            long t2 = System.nanoTime();
            single += t1 - t0;
            chunk += t2 - t1;
        }
        System.out.printf("cold single column %.1f ms, cold chunk %.1f ms%n", single / 1e6 / n, chunk / 1e6 / n);
    }
}

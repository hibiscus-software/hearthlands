/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.debug;

import software.hibiscus.hearthlands.terrain.TerrainSampler;
import software.hibiscus.hearthlands.terrain.TerrainSettings;

/**
 * Single-thread chunk timing: samples chunks the way the chunk generator
 * does (an 18 x 18 area per chunk, in a spiral like a player loading a
 * world) with one sampler, so its caches warm up as they would in game.
 * Arguments: seed, centerX, centerZ, radius in chunks, rounds.
 */
public final class ChunkTiming {
    private ChunkTiming() {
    }

    public static void main(String[] args) {
        long seed = args.length > 0 ? Long.parseLong(args[0]) : 12345L;
        int cx = args.length > 1 ? Integer.parseInt(args[1]) >> 4 : 0;
        int cz = args.length > 2 ? Integer.parseInt(args[2]) >> 4 : 0;
        int radius = args.length > 3 ? Integer.parseInt(args[3]) : 16;
        int rounds = args.length > 4 ? Integer.parseInt(args[4]) : 3;
        for (int round = 0; round < rounds; round++) {
            // A fresh sampler per round, offset so no cache carries over.
            TerrainSampler sampler = new TerrainSampler(seed, TerrainSettings.DEFAULT);
            int ox = cx + round * (2 * radius + 8);
            long start = System.nanoTime();
            int chunks = 0;
            for (int r = 0; r <= radius; r++) {
                for (int dz = -r; dz <= r; dz++) {
                    for (int dx = -r; dx <= r; dx++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                            continue;
                        }
                        int x0 = (ox + dx) << 4;
                        int z0 = (cz + dz) << 4;
                        sampler.sampleArea(x0 - 1, z0 - 1, 18, 18);
                        chunks++;
                    }
                }
            }
            double ms = (System.nanoTime() - start) / 1.0e6;
            System.out.printf("round %d: %d chunks, %.0f ms, %.2f ms per chunk%n", round, chunks, ms, ms / chunks);
        }
    }
}

/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/** Prints the land smoothness metrics on the same areas the tests use. */
public final class SmoothReport {
    private SmoothReport() {
    }

    public static void main(String[] args) {
        int area = 768;
        int big = 1024;
        for (long seed : (args.length > 0 && args[0].equals("quick")) ? new long[] {12345L} : new long[] {12345L, -7L, 0x5EED_CAFEL}) {
            TerrainSampler sampler = new TerrainSampler(seed, TerrainSettings.DEFAULT);
            int[] o = {-area / 2, -area / 2};
            search:
            for (int r = 0; r < 4000; r += 64) {
                for (int x = -r; x <= r; x += 64) {
                    TerrainSampler.ChannelInfo info = sampler.riverInfo(x, r);
                    if (Math.abs(info.distance()) < info.width()) {
                        o = new int[] {x - area / 2, r - area / 2};
                        break search;
                    }
                }
            }
            int x0 = o[0] - (big - area) / 2;
            int z0 = o[1] - (big - area) / 2;
            int[] h = ContourMetrics.heights(sampler.sampleArea(x0, z0, big, big));
            System.out.printf("seed %d at %d,%d: %s; %s; roughness %.4f%n", seed, x0, z0, ContourMetrics.smallPatches(h, big, big, 40),
                ContourMetrics.raggedness(h, big, big), ContourMetrics.roughness(h, big, big));
            if (args.length > 0 && !args[0].equals("quick")) {
                // Small same-height patches, as centroid and size, to find where they come from.
                int[] label = new int[h.length];
                int shown = 0;
                java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<>();
                for (int s = 0; s < h.length && shown < Integer.parseInt(args[0]); s++) {
                    if (label[s] != 0 || h[s] == Integer.MIN_VALUE) {
                        continue;
                    }
                    label[s] = 1;
                    q.add(s);
                    long sx = 0;
                    long sz = 0;
                    int n = 0;
                    while (!q.isEmpty()) {
                        int i = q.poll();
                        sx += i % big;
                        sz += i / big;
                        n++;
                        for (int k = 0; k < 4; k++) {
                            int nx = i % big + (k == 0 ? -1 : k == 1 ? 1 : 0);
                            int nz = i / big + (k == 2 ? -1 : k == 3 ? 1 : 0);
                            if (nx >= 0 && nz >= 0 && nx < big && nz < big && label[nz * big + nx] == 0 && h[nz * big + nx] == h[i]) {
                                label[nz * big + nx] = 1;
                                q.add(nz * big + nx);
                            }
                        }
                    }
                    if (n < 40 && s % 7 == 0) {
                        System.out.println("  patch " + (x0 + sx / n) + "," + (z0 + sz / n) + " size " + n + " h " + h[s]);
                        shown++;
                    }
                }
            }
        }
    }
}

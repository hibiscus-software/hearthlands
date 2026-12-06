/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.Map;
import java.util.TreeMap;

/** Prints isolated surface columns by own and neighbour kind. Arguments: seed x0 z0 size. */
public final class IsolatedDump {
    private IsolatedDump() {
    }

    public static void main(String[] args) {
        long seed = Long.parseLong(args[0]);
        int x0 = Integer.parseInt(args[1]);
        int z0 = Integer.parseInt(args[2]);
        int n = Integer.parseInt(args[3]);
        ColumnSample[] a = new TerrainSampler(seed, TerrainSettings.DEFAULT).sampleArea(x0, z0, n, n);
        Map<String, Integer> kinds = new TreeMap<>();
        int shown = 0;
        for (int z = 1; z + 1 < n; z++) {
            for (int x = 1; x + 1 < n; x++) {
                ColumnSample c = a[z * n + x];
                if (c.hasWater()) {
                    continue;
                }
                SurfaceKind other = null;
                int land = 0;
                boolean same = true;
                for (ColumnSample m : new ColumnSample[] {a[z * n + x - 1], a[z * n + x + 1], a[(z - 1) * n + x], a[(z + 1) * n + x]}) {
                    if (m.hasWater()) {
                        continue;
                    }
                    land++;
                    if (other == null) {
                        other = m.surface();
                    } else if (other != m.surface()) {
                        same = false;
                    }
                }
                if (land >= 3 && same && other != c.surface()) {
                    kinds.merge(c.surface() + " in " + other, 1, Integer::sum);
                    if (shown++ < 6) {
                        System.out.println("  at " + (x0 + x) + " " + (z0 + z) + " " + c.surface() + " in " + other);
                        for (int dz = -2; dz <= 2; dz++) {
                            StringBuilder b = new StringBuilder("    ");
                            for (int dx = -2; dx <= 2; dx++) {
                                if (x + dx < 0 || z + dz < 0 || x + dx >= n || z + dz >= n) {
                                    continue;
                                }
                                ColumnSample q = a[(z + dz) * n + x + dx];
                                b.append(String.format("%-22s", (q.hasWater() ? "~" : "") + q.surface()));
                            }
                            System.out.println(b);
                        }
                    }
                }
            }
        }
        System.out.println(kinds);
    }
}

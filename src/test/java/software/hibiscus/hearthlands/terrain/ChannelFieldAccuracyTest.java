/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The cached, interpolated channel field stays within a small fraction of a block of the exact one near channels. */
class ChannelFieldAccuracyTest {
    @Test
    void interpolatedFieldMatchesExactNearChannels() {
        for (String name : new String[] {"rivers", "creeks"}) {
            TerrainSettings.Channels s = name.equals("rivers") ? TerrainSettings.DEFAULT.rivers() : TerrainSettings.DEFAULT.creeks();
            ChannelField f = new ChannelField(12345L, name, s);
            java.util.List<Double> errors = new java.util.ArrayList<>();
            double sum = 0.0;
            int n = 0;
            for (int z = -2048; z < 2048; z += 3) {
                for (int x = -2048; x < 2048; x += 3) {
                    double e = f.exactValue(x, z);
                    double ex = (f.exactValue(x + 1, z) - f.exactValue(x - 1, z)) / 2.0;
                    double ez = (f.exactValue(x, z + 1) - f.exactValue(x, z - 1)) / 2.0;
                    double g = Math.sqrt(ex * ex + ez * ez);
                    double d = e / g;
                    if (Math.abs(d) > s.maxWidth() * 0.5 + 4.0) {
                        continue;
                    }
                    double err = Math.abs(f.value(x, z) - e) / g;
                    errors.add(err);
                    sum += err;
                    n++;
                }
            }
            java.util.Collections.sort(errors);
            double p999 = errors.get((int) (errors.size() * 0.999));
            System.out.printf("%s: %d samples near channels, mean error %.4f blocks, 99.9%% %.4f, worst %.4f%n", name, n, sum / n, p999, errors.get(errors.size() - 1));
            assertTrue(sum / n < 0.02 && p999 < 0.15, name);
        }
    }
}

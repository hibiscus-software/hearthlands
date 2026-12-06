/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/**
 * Prints a small area as text: land heights (last two digits), water as
 * its level with a type letter, ramp columns as their flowing water amount (1 to 7).
 * Arguments: seed x z width depth.
 */
public final class AreaDump {
    private AreaDump() {
    }

    public static void main(String[] args) {
        long seed = Long.parseLong(args[0]);
        int x0 = Integer.parseInt(args[1]);
        int z0 = Integer.parseInt(args[2]);
        int w = Integer.parseInt(args[3]);
        int d = Integer.parseInt(args[4]);
        TerrainSampler sampler = new TerrainSampler(seed, TerrainSettings.DEFAULT);
        ColumnSample[] area = sampler.sampleArea(x0, z0, w, d);
        StringBuilder head = new StringBuilder("      ");
        for (int x = 0; x < w; x++) {
            head.append(String.format("%4d", (x0 + x) % 1000));
        }
        System.out.println(head);
        for (int z = 0; z < d; z++) {
            StringBuilder row = new StringBuilder(String.format("%6d", z0 + z));
            for (int x = 0; x < w; x++) {
                ColumnSample c = area[z * w + x];
                if (c.hasWater()) {
                    char t = switch (c.waterType()) {
                        case RIVER -> 'r';
                        case CREEK -> 'c';
                        case OXBOW -> 'o';
                        case POND -> 'p';
                        default -> '?';
                    };
                    char m = c.step() == StepRole.RAMP ? (char) ('0' + c.flow()) : t;
                    row.append(String.format(" %c%02d", m, c.waterLevel() % 100));
                } else {
                    row.append(String.format("  %02d", c.height() % 100));
                }
            }
            System.out.println(row);
        }
        for (int i = 5; i + 1 < args.length; i += 2) {
            int px = Integer.parseInt(args[i]);
            int pz = Integer.parseInt(args[i + 1]);
            System.out.println(px + "," + pz + ": " + sampler.debugRaw(px, pz) + " | " + sampler.debugLevel(Boolean.getBoolean("river"), px, pz));
        }
        for (double[] s : sampler.debugSteps(x0 + w / 2, z0 + d / 2)) {
            System.out.printf("step at %.1f %.1f dir %.2f %.2f levels %d/%d%n", s[0], s[1], s[2], s[3], (int) s[4], (int) s[5]);
        }
    }
}

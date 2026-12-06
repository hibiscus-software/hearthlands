/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.debug;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;

import software.hibiscus.hearthlands.terrain.AquaticPlants;
import software.hibiscus.hearthlands.terrain.ColumnSample;
import software.hibiscus.hearthlands.terrain.TerrainSampler;
import software.hibiscus.hearthlands.terrain.TerrainSettings;

/**
 * Writes what the sampler expects for an area, for comparing against a
 * generated world: per column (row by row) five big-endian ints: height,
 * water level, water type, step role, top water amount (8 for a source, 1 to 7 on a ramp).
 * Arguments: seed, x0, z0, width, depth, output file.
 */
public final class ExpectDump {
    private ExpectDump() {
    }

    public static void main(String[] args) throws IOException {
        long seed = Long.parseLong(args[0]);
        int x0 = Integer.parseInt(args[1]);
        int z0 = Integer.parseInt(args[2]);
        int w = Integer.parseInt(args[3]);
        int d = Integer.parseInt(args[4]);
        TerrainSampler sampler = new TerrainSampler(seed, TerrainSettings.DEFAULT);
        ColumnSample[] area = sampler.sampleArea(x0, z0, w, d);
        if (args.length > 6) {
            // Plants: kind + 1 (0 for none), lowest Y and size per column.
            AquaticPlants.Plant[] plants = new AquaticPlants(sampler).area(x0, z0, w, d);
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(args[6])))) {
                for (AquaticPlants.Plant p : plants) {
                    out.writeInt(p == null ? 0 : p.kind().ordinal() + 1);
                    out.writeInt(p == null ? 0 : p.y());
                    out.writeInt(p == null ? 0 : p.size());
                }
            }
        }
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(args[5])))) {
            for (ColumnSample c : area) {
                out.writeInt(c.height());
                out.writeInt(c.waterLevel());
                out.writeInt(c.waterType().ordinal());
                out.writeInt(c.step().ordinal());
                out.writeInt(c.flow());
            }
        }
    }
}

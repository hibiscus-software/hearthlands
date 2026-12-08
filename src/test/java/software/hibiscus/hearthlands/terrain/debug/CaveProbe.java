/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.debug;

import software.hibiscus.hearthlands.terrain.TerrainSampler;
import software.hibiscus.hearthlands.terrain.TerrainSettings;
import software.hibiscus.hearthlands.terrain.caves.CaveTag;

/** Prints the cave tags around a block, layer by layer: seed x y z [radius]. */
public final class CaveProbe {
    public static void main(String[] args) {
        TerrainSampler sampler = new TerrainSampler(Long.parseLong(args[0]), TerrainSettings.DEFAULT);
        int x = Integer.parseInt(args[1]);
        int y = Integer.parseInt(args[2]);
        int z = Integer.parseInt(args[3]);
        int r = args.length > 4 ? Integer.parseInt(args[4]) : 3;
        var v = sampler.caves().sample(x - r, z - r, 2 * r + 1, 2 * r + 1, y - r, y + r);
        for (int yy = y + r; yy >= y - r; yy--) {
            System.out.println("y " + yy);
            for (int zz = z - r; zz <= z + r; zz++) {
                StringBuilder b = new StringBuilder();
                for (int xx = x - r; xx <= x + r; xx++) {
                    byte t = v.at(xx, yy, zz);
                    b.append(xx == x && zz == z && yy == y ? '[' : ' ').append(CaveTag.name(t).charAt(0));
                }
                System.out.println(b);
            }
        }
    }
}

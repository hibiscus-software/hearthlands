/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/**
 * Prints every forest floor piece over a rectangle, chunk by chunk as the
 * generator makes it, one per line: kind x y z amount wood facing. Arguments:
 * seed x0 z0 width depth (whole chunks).
 */
public final class FloorDump {
    private FloorDump() {
    }

    public static void main(String[] args) {
        long seed = Long.parseLong(args[0]);
        int x0 = Integer.parseInt(args[1]);
        int z0 = Integer.parseInt(args[2]);
        int w = Integer.parseInt(args[3]);
        int d = Integer.parseInt(args[4]);
        LandPlants plants = new LandPlants(new AquaticPlants(new TerrainSampler(seed, TerrainSettings.DEFAULT)));
        for (int cz = z0; cz < z0 + d; cz += 16) {
            for (int cx = x0; cx < x0 + w; cx += 16) {
                LandPlants.Decoration dec = plants.decorate(cx, cz, 16, 16);
                ForestFloor.Floor f = plants.forestFloor().decorate(cx, cz, 16, 16, dec.columns(), dec.stride(16), dec.margin());
                for (ForestFloor.Scatter s : f.ground()) {
                    if (s != null) {
                        print(s);
                    }
                }
                f.brackets().forEach(FloorDump::print);
            }
        }
    }

    private static void print(ForestFloor.Scatter s) {
        System.out.println("FLOOR " + s.kind() + " " + s.x() + " " + s.y() + " " + s.z() + " " + s.amount() + " " + s.wood() + " " + s.facing());
    }
}

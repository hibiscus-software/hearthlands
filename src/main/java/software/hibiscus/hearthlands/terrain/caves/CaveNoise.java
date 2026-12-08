/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.caves;

import software.hibiscus.hearthlands.terrain.noise.Hashing;
import software.hibiscus.hearthlands.terrain.noise.SimplexNoise;

/** The low-frequency noises the cave shapes share, each from its own sub-seed. Stateless. */
public final class CaveNoise {
    /** Cavern outline wobble. */
    final SimplexNoise wobble;
    /** Ceiling relief. */
    final SimplexNoise ceiling;
    /** Floor relief (only ever raises the floor). */
    final SimplexNoise floor;
    /** Slow tunnel width and height change along the path. */
    final SimplexNoise size;

    public CaveNoise(long seed) {
        this.wobble = new SimplexNoise(Hashing.derive(seed, "caves/wobble"));
        this.ceiling = new SimplexNoise(Hashing.derive(seed, "caves/ceiling"));
        this.floor = new SimplexNoise(Hashing.derive(seed, "caves/floor"));
        this.size = new SimplexNoise(Hashing.derive(seed, "caves/size"));
    }

    /** Floor relief in [0, 1): 0 over most of the floor, small humps elsewhere. */
    double floorBump(double x, double z) {
        double n = this.floor.sample(x / 22.0, z / 22.0);
        return n > 0.25 ? (n - 0.25) / 0.75 : 0.0;
    }

    double ceilingRelief(double x, double z) {
        return this.ceiling.sample(x / 15.0, z / 15.0);
    }
}

/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.noise;

/**
 * Stateless integer hashing used to derive sub-seeds, gradients and per-cell
 * random values. Everything here is a pure function of its arguments.
 */
public final class Hashing {
    private Hashing() {
    }

    /** SplitMix64 finalizer. */
    public static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    public static long hash(long seed, int x, int z) {
        return mix(seed ^ mix(x * 0x9E3779B97F4A7C15L ^ (z * 0xC2B2AE3D27D4EB4FL + 0x165667B19E3779F9L)));
    }

    public static long hash(long seed, int x, int y, int z) {
        return mix(hash(seed, x, z) ^ (y * 0xD6E8FEB86659FD93L));
    }

    /** Derives an independent seed for a named layer. */
    public static long derive(long seed, String salt) {
        long h = 0x84222325CBF29CE4L;
        for (int i = 0; i < salt.length(); i++) {
            h = (h ^ salt.charAt(i)) * 0x100000001B3L;
        }
        return mix(seed ^ mix(h));
    }

    /** Uniform double in [0, 1) from a hash value. */
    public static double unit(long h) {
        return (h >>> 11) * 0x1.0p-53;
    }
}

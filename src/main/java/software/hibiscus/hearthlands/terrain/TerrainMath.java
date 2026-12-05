/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/** Small math helpers. */
final class TerrainMath {
    private TerrainMath() {
    }

    static double clamp01(double v) {
        return v < 0.0 ? 0.0 : (v > 1.0 ? 1.0 : v);
    }

    static double clamp(double v, double min, double max) {
        return v < min ? min : (v > max ? max : v);
    }

    static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    /** Hermite smoothstep from edge0 to edge1; works with edge0 > edge1 too. */
    static double smoothstep(double edge0, double edge1, double v) {
        double t = clamp01((v - edge0) / (edge1 - edge0));
        return t * t * (3.0 - 2.0 * t);
    }

    static int floor(double v) {
        return (int) Math.floor(v);
    }
}

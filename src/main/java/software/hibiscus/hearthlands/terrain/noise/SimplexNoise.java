/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.noise;

/**
 * Seeded, stateless 2D simplex noise. Gradients are picked by hashing the
 * lattice point with the seed, so there is no permutation table and every
 * instance is immutable and thread-safe. Output is roughly in [-1, 1].
 */
public final class SimplexNoise {
    private static final double F2 = 0.5 * (Math.sqrt(3.0) - 1.0);
    private static final double G2 = (3.0 - Math.sqrt(3.0)) / 6.0;
    private static final int GRADIENT_BITS = 6;
    private static final double[] GRAD_X = new double[1 << GRADIENT_BITS];
    private static final double[] GRAD_Y = new double[1 << GRADIENT_BITS];
    private static final double NORMALIZER = 99.2;

    static {
        for (int i = 0; i < GRAD_X.length; i++) {
            double angle = (i + 0.5) * (Math.PI * 2.0 / GRAD_X.length);
            GRAD_X[i] = Math.cos(angle);
            GRAD_Y[i] = Math.sin(angle);
        }
    }

    private final long seed;

    public SimplexNoise(long seed) {
        this.seed = seed;
    }

    public double sample(double x, double y) {
        double s = (x + y) * F2;
        int i = (int) Math.floor(x + s);
        int j = (int) Math.floor(y + s);
        double t = (i + j) * G2;
        double x0 = x - (i - t);
        double y0 = y - (j - t);
        int i1 = x0 > y0 ? 1 : 0;
        int j1 = 1 - i1;
        double x1 = x0 - i1 + G2;
        double y1 = y0 - j1 + G2;
        double x2 = x0 - 1.0 + 2.0 * G2;
        double y2 = y0 - 1.0 + 2.0 * G2;
        double n = this.corner(i, j, x0, y0) + this.corner(i + i1, j + j1, x1, y1) + this.corner(i + 1, j + 1, x2, y2);
        return n * NORMALIZER;
    }

    private double corner(int i, int j, double x, double y) {
        double t = 0.5 - x * x - y * y;
        if (t <= 0.0) {
            return 0.0;
        }
        int g = (int) (Hashing.hash(this.seed, i, j) >>> (64 - GRADIENT_BITS));
        t *= t;
        return t * t * (GRAD_X[g] * x + GRAD_Y[g] * y);
    }
}

/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.caves;

/**
 * A vertical shaft: a round, slightly wobbling cylinder between two heights.
 * Also the throat of a sinkhole and the drop under a collapse window.
 */
public final class Shaft implements CaveShape {
    final double x;
    final double z;
    final double radius;
    final double bottom;
    final double top;
    private final byte tag;
    private final int flags;
    private final CaveNoise noise;
    // Optional breakdown pile under the shaft.
    private double pileRadius;
    private double pileHeight;
    private int pileBase = Integer.MIN_VALUE;

    Shaft(double x, double z, double radius, double bottom, double top, byte tag, int flags, CaveNoise noise) {
        this.x = x;
        this.z = z;
        this.radius = radius;
        this.bottom = bottom;
        this.top = top;
        this.tag = tag;
        this.flags = flags;
        this.noise = noise;
    }

    /** A breakdown cone under the shaft, on the first floor at or above {@code base}. */
    void pile(double radius, double height, int base) {
        this.pileRadius = radius;
        this.pileHeight = height;
        this.pileBase = base;
    }

    public double x() {
        return this.x;
    }

    public double z() {
        return this.z;
    }

    public double radius() {
        return this.radius;
    }

    public double bottom() {
        return this.bottom;
    }

    public double top() {
        return this.top;
    }

    @Override
    public int minX() {
        return (int) Math.floor(this.x - Math.max(this.radius * 1.2, this.pileRadius) - 1.0);
    }

    @Override
    public int maxX() {
        return (int) Math.ceil(this.x + Math.max(this.radius * 1.2, this.pileRadius) + 1.0);
    }

    @Override
    public int minZ() {
        return (int) Math.floor(this.z - Math.max(this.radius * 1.2, this.pileRadius) - 1.0);
    }

    @Override
    public int maxZ() {
        return (int) Math.ceil(this.z + Math.max(this.radius * 1.2, this.pileRadius) + 1.0);
    }

    @Override
    public void spans(int bx, int bz, Spans out) {
        double px = bx + 0.5;
        double pz = bz + 0.5;
        double r = this.radius * (1.0 + 0.12 * this.noise.wobble.sample(px / 9.0, pz / 9.0));
        double d = Math.hypot(px - this.x, pz - this.z);
        if (d < r) {
            out.add(this.bottom, this.top, this.tag, this.flags);
        }
    }

    @Override
    public double rubble(int bx, int bz) {
        if (this.pileRadius <= 0.0) {
            return 0.0;
        }
        double d = Math.hypot(bx + 0.5 - this.x, bz + 0.5 - this.z) / this.pileRadius;
        return d < 1.0 ? this.pileHeight * (1.0 - d) * (1.0 - 0.3 * d) : 0.0;
    }

    @Override
    public int rubbleBase() {
        return this.pileBase;
    }
}

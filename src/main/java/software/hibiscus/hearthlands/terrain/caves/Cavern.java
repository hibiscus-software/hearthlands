/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.caves;

/**
 * A cavern, or the small room at a tunnel junction: a squashed ellipsoid,
 * wider than tall, with a domed ceiling and a broadly flat floor. Its outline
 * and ceiling wobble with low-frequency noise. It may hold natural pillars, a
 * pool (water, or lava on the deep level) and breakdown piles under the
 * highest part of the dome.
 */
public final class Cavern implements CaveShape {
    final double cx;
    final double cz;
    /** Lowest open block of the floor. */
    final int floor;
    final double rx;
    final double rz;
    final double height;
    private final double cos;
    private final double sin;
    final boolean huge;
    final boolean room;
    private final CaveNoise noise;
    /** Pillars as (x, z, radius) triples. */
    private double[] pillars = new double[0];
    /** Breakdown piles and boulders as (x, z, radius, height) quads. */
    private double[] piles = new double[0];
    // Pool: an elliptic bowl sunk into the floor.
    private double poolX;
    private double poolZ;
    private double poolRadius;
    private double poolDepth;
    private boolean poolWater;
    private final int minX;
    private final int maxX;
    private final int minZ;
    private final int maxZ;

    Cavern(double cx, double cz, int floor, double rx, double rz, double angle, double height, boolean huge, boolean room, CaveNoise noise) {
        this.cx = cx;
        this.cz = cz;
        this.floor = floor;
        this.rx = rx;
        this.rz = rz;
        this.cos = Math.cos(angle);
        this.sin = Math.sin(angle);
        this.height = height;
        this.huge = huge;
        this.room = room;
        this.noise = noise;
        double r = Math.max(rx, rz) * 1.12 + 1.0;
        this.minX = (int) Math.floor(cx - r);
        this.maxX = (int) Math.ceil(cx + r);
        this.minZ = (int) Math.floor(cz - r);
        this.maxZ = (int) Math.ceil(cz + r);
    }

    void pillars(double[] pillars) {
        this.pillars = pillars;
    }

    void piles(double[] piles) {
        this.piles = piles;
    }

    void pool(double x, double z, double radius, double depth, boolean water) {
        this.poolX = x;
        this.poolZ = z;
        this.poolRadius = radius;
        this.poolDepth = depth;
        this.poolWater = water;
    }

    public double x() {
        return this.cx;
    }

    public double z() {
        return this.cz;
    }

    public int floorY() {
        return this.floor;
    }

    public double radiusX() {
        return this.rx;
    }

    public double radiusZ() {
        return this.rz;
    }

    public double height() {
        return this.height;
    }

    public boolean huge() {
        return this.huge;
    }

    public boolean room() {
        return this.room;
    }

    public boolean hasPool() {
        return this.poolRadius > 0.0;
    }

    public boolean lavaPool() {
        return this.poolRadius > 0.0 && !this.poolWater;
    }

    /** Normalized outline distance: 0 at the centre, 1 at the wall (before the wobble). */
    double q(double x, double z) {
        double dx = x - this.cx;
        double dz = z - this.cz;
        double u = (dx * this.cos + dz * this.sin) / this.rx;
        double v = (-dx * this.sin + dz * this.cos) / this.rz;
        return Math.sqrt(u * u + v * v);
    }

    /** Ceiling height above the floor at a normalized outline distance, before relief. */
    double dome(double q) {
        if (q >= 1.0) {
            return 0.0;
        }
        return this.height * Math.pow(1.0 - Math.pow(q, 2.4), 0.55);
    }

    @Override
    public int minX() {
        return this.minX;
    }

    @Override
    public int maxX() {
        return this.maxX;
    }

    @Override
    public int minZ() {
        return this.minZ;
    }

    @Override
    public int maxZ() {
        return this.maxZ;
    }

    @Override
    public void spans(int x, int z, Spans out) {
        double px = x + 0.5;
        double pz = z + 0.5;
        double q = this.q(px, pz) * (1.0 + 0.09 * this.noise.wobble.sample(px / 36.0, pz / 36.0));
        if (q >= 1.0) {
            return;
        }
        double k = this.dome(q) / this.height;
        double top = this.floor + this.height * k + 1.6 * this.noise.ceilingRelief(px, pz) * k;
        double rim = q > 0.82 ? 3.0 * smooth((q - 0.82) / 0.18) : 0.0;
        double bottom = this.floor + rim + 1.3 * (1.0 - q) * this.noise.floorBump(px, pz);
        for (int i = 0; i < this.pillars.length; i += 3) {
            double d = Math.hypot(px - this.pillars[i], pz - this.pillars[i + 1]);
            double r = this.pillars[i + 2];
            if (d <= r) {
                return;
            }
            if (d < 1.6 * r) {
                // The pillar flares where it meets the floor and the ceiling.
                double flare = Math.sqrt((d / r - 1.0) / 0.6);
                double span = top - bottom;
                bottom += 0.3 * span * (1.0 - flare);
                top -= 0.3 * span * (1.0 - flare);
            }
        }
        out.add(bottom, top, CaveTag.CAVERN, 0);
        if (this.poolRadius > 0.0) {
            double d = Math.hypot(px - this.poolX, pz - this.poolZ) / this.poolRadius;
            if (d < 1.0) {
                double depth = this.poolDepth * Math.sqrt(1.0 - d * d * d);
                if (depth > 0.5) {
                    double lo = this.floor - depth;
                    out.add(lo, this.floor + 0.5, CaveTag.CAVERN, 0);
                    if (this.poolWater) {
                        out.add(lo, this.floor, CaveTag.WATER, 0);
                    }
                }
            }
        }
    }

    @Override
    public double rubble(int x, int z) {
        double px = x + 0.5;
        double pz = z + 0.5;
        double h = 0.0;
        for (int i = 0; i < this.piles.length; i += 4) {
            double d = Math.hypot(px - this.piles[i], pz - this.piles[i + 1]) / this.piles[i + 2];
            if (d < 1.0) {
                h = Math.max(h, this.piles[i + 3] * (1.0 - d * d));
            }
        }
        return h;
    }

    @Override
    public int rubbleBase() {
        return this.floor;
    }

    private static double smooth(double t) {
        t = Math.max(0.0, Math.min(1.0, t));
        return t * t * (3.0 - 2.0 * t);
    }
}

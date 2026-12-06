/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import software.hibiscus.hearthlands.terrain.noise.CellCache;
import software.hibiscus.hearthlands.terrain.noise.Hashing;
import software.hibiscus.hearthlands.terrain.noise.SimplexNoise;

/**
 * A family of channels: the zero contour of a heavily domain-warped,
 * low-frequency noise. All queries are pure functions of the position.
 */
final class ChannelField {
    /** Finite-difference step for gradients and curvature. */
    private static final double STEP = 2.0;
    /** Spacing of the grid that smooth distances are interpolated from. */
    private static final int GRID = 4;
    /** Longest step when following the field's gradient to the centerline. */
    private static final double FLOW_STEP = 3.0;
    /** Width and fade are read at the column within this distance of the channel... */
    private static final double NEAR_CHANNEL = 6.0;
    /** ...and on the belt centerline beyond this. */
    private static final double FAR_CHANNEL = 24.0;

    /** Everything about a column's relation to the nearest channel. */
    record Probe(
        double value,
        double distance,
        double centerX,
        double centerZ,
        double curvature,
        double width,
        double depth,
        double strength,
        /** 0..1 presence of the channel's valley, see {@link ChannelField#valleyStrength}. */
        double valley,
        double gradX,
        double gradZ,
        double beltDistance,
        double beltCenterX,
        double beltCenterZ,
        double beltOffset,
        /** Robust distances from the channel and the belt centerline, see {@link ChannelField#smoothDistances}. */
        double smooth,
        double smoothBelt
    ) {
        /** Signed side of the centerline: +1 or -1. */
        double side() {
            return this.value >= 0.0 ? 1.0 : -1.0;
        }

        double absDistance() {
            return Math.abs(this.distance);
        }

        /** Distance from the smooth meander-belt centerline the valley follows. */
        double absBeltDistance() {
            return Math.abs(this.beltDistance);
        }

        double halfWidth() {
            return this.width * 0.5;
        }

        /**
         * True on the outside of a meander bend, where the cut bank is: the
         * side the channel has swung toward, away from the belt centerline.
         */
        boolean outside() {
            return (this.beltDistance - this.beltOffset) * this.beltOffset > 0.0;
        }

        /** 0..1 how far the channel has swung toward the edge of its meander belt. */
        double swing(double meanderAmplitude) {
            return meanderAmplitude > 0.0 ? TerrainMath.clamp01(Math.abs(this.beltOffset) / meanderAmplitude) : 0.0;
        }
    }

    private final TerrainSettings.Channels settings;
    private final SimplexNoise contour;
    private final SimplexNoise wanderX;
    private final SimplexNoise wanderZ;
    private final SimplexNoise meanderX;
    private final SimplexNoise meanderZ;
    private final SimplexNoise widthNoise;
    private final SimplexNoise depthNoise;
    private final SimplexNoise fadeNoise;
    private final CellCache<double[]> nodes;

    ChannelField(long seed, String name, TerrainSettings.Channels settings) {
        this.settings = settings;
        this.contour = new SimplexNoise(Hashing.derive(seed, name + "/contour"));
        this.wanderX = new SimplexNoise(Hashing.derive(seed, name + "/wander_x"));
        this.wanderZ = new SimplexNoise(Hashing.derive(seed, name + "/wander_z"));
        this.meanderX = new SimplexNoise(Hashing.derive(seed, name + "/meander_x"));
        this.meanderZ = new SimplexNoise(Hashing.derive(seed, name + "/meander_z"));
        this.widthNoise = new SimplexNoise(Hashing.derive(seed, name + "/width"));
        this.depthNoise = new SimplexNoise(Hashing.derive(seed, name + "/depth"));
        this.fadeNoise = new SimplexNoise(Hashing.derive(seed, name + "/fade"));
        this.nodes = new CellCache<>(4096, this::node);
    }

    TerrainSettings.Channels settings() {
        return this.settings;
    }

    /** The warped field; channels run along its zero contour. */
    double value(double x, double z) {
        TerrainSettings.Channels s = this.settings;
        double wx = x + s.wanderAmplitude() * this.wanderX.sample(x / s.wanderWavelength(), z / s.wanderWavelength());
        double wz = z + s.wanderAmplitude() * this.wanderZ.sample(x / s.wanderWavelength(), z / s.wanderWavelength());
        double mx = wx + s.meanderAmplitude() * this.meanderX.sample(wx / s.meanderWavelength(), wz / s.meanderWavelength());
        double mz = wz + s.meanderAmplitude() * this.meanderZ.sample(wx / s.meanderWavelength(), wz / s.meanderWavelength());
        return this.contour.sample(mx / s.spacing(), mz / s.spacing());
    }

    /**
     * The field without the meander warp: a smooth line through the middle of
     * the meander belt. Valleys follow it, so its distance estimate stays clean
     * far from the channel.
     */
    double beltValue(double x, double z) {
        TerrainSettings.Channels s = this.settings;
        double wx = x + s.wanderAmplitude() * this.wanderX.sample(x / s.wanderWavelength(), z / s.wanderWavelength());
        double wz = z + s.wanderAmplitude() * this.wanderZ.sample(x / s.wanderWavelength(), z / s.wanderWavelength());
        return this.contour.sample(wx / s.spacing(), wz / s.spacing());
    }

    /** 0..1 presence of the channel at a point on the centerline. */
    double strength(double x, double z) {
        TerrainSettings.Channels s = this.settings;
        if (s.fadeWavelength() <= 0.0) {
            return 1.0;
        }
        double n = this.fadeNoise.sample(x / s.fadeWavelength(), z / s.fadeWavelength());
        return TerrainMath.smoothstep(s.fadeThreshold(), s.fadeThreshold() + 0.3, n);
    }

    /**
     * 0..1 presence of the channel's valley at a point on the centerline. It
     * reaches further than {@link #strength}, so past the head of a channel
     * the valley runs on as a dry dip and fades out slowly.
     */
    double valleyStrength(double x, double z) {
        TerrainSettings.Channels s = this.settings;
        if (s.fadeWavelength() <= 0.0) {
            return 1.0;
        }
        double n = this.fadeNoise.sample(x / s.fadeWavelength(), z / s.fadeWavelength());
        return TerrainMath.smoothstep(s.fadeThreshold() - 0.25, s.fadeThreshold() + 0.15, n);
    }

    /** Probes the channel at a column. */
    Probe probe(double x, double z) {
        double h = STEP;
        double c = this.value(x, z);
        double xp = this.value(x + h, z);
        double xn = this.value(x - h, z);
        double zp = this.value(x, z + h);
        double zn = this.value(x, z - h);
        double pp = this.value(x + h, z + h);
        double pn = this.value(x + h, z - h);
        double np = this.value(x - h, z + h);
        double nn = this.value(x - h, z - h);

        double fx = (xp - xn) / (2.0 * h);
        double fz = (zp - zn) / (2.0 * h);
        double fxx = (xp - 2.0 * c + xn) / (h * h);
        double fzz = (zp - 2.0 * c + zn) / (h * h);
        double fxz = (pp - pn - np + nn) / (4.0 * h * h);
        double g2 = fx * fx + fz * fz;
        double g = Math.sqrt(g2);
        if (g < 1.0e-9) {
            g = 1.0e-9;
            g2 = g * g;
        }

        double distance = c / g;
        double centerX = x - c * fx / g2;
        double centerZ = z - c * fz / g2;
        // Curvature of the level set through this column; its sign tells the inside of the bend.
        double local = (fxx * fz * fz - 2.0 * fxz * fx * fz + fzz * fx * fx) / (g2 * g);
        // Carry it back to the centerline (k0 = k / (1 - k d), exact for circular bends) so every
        // column of a cross-section agrees on which side is the inside, even past the bend's center.
        double denominator = 1.0 - local * distance;
        double curvature = Math.abs(denominator) > 0.05 ? local / denominator : 0.0;

        double bc = this.beltValue(x, z);
        double bx = (this.beltValue(x + h, z) - this.beltValue(x - h, z)) / (2.0 * h);
        double bz = (this.beltValue(x, z + h) - this.beltValue(x, z - h)) / (2.0 * h);
        double b2 = Math.max(bx * bx + bz * bz, 1.0e-18);
        double beltDistance = bc / Math.sqrt(b2);
        double beltCenterX = x - bc * bx / b2;
        double beltCenterZ = z - bc * bz / b2;
        // How far the channel has swung off the belt centerline, signed like the belt distance.
        double beltOffset = this.beltValue(centerX, centerZ) / Math.sqrt(b2);

        // Width, depth and fade are read at the column itself near the channel (they vary over hundreds of
        // blocks, so a cross-section still shares them), which changes smoothly even where the channel
        // strays far from its belt. Further out the reading point moves over to the belt centerline.
        TerrainSettings.Channels s = this.settings;
        double[] smooth = new double[2];
        this.smoothDistances(x, z, smooth);
        double far = TerrainMath.smoothstep(NEAR_CHANNEL, FAR_CHANNEL, Math.abs(smooth[0]));
        double readX = TerrainMath.lerp(x, beltCenterX, far);
        double readZ = TerrainMath.lerp(z, beltCenterZ, far);
        double strength = this.strength(readX, readZ);
        double valley = this.valleyStrength(readX, readZ);
        double wn = this.widthNoise.sample(readX / s.widthWavelength(), readZ / s.widthWavelength()) * 0.5 + 0.5;
        double dn = this.depthNoise.sample(readX / s.widthWavelength(), readZ / s.widthWavelength()) * 0.5 + 0.5;
        double width = TerrainMath.lerp(s.minWidth(), s.maxWidth(), TerrainMath.clamp01(wn)) * strength;
        double depth = TerrainMath.lerp(s.minDepth(), s.maxDepth(), TerrainMath.clamp01(dn));
        return new Probe(
            c, distance, centerX, centerZ, curvature, width, depth, strength, valley, fx / g, fz / g, beltDistance, beltCenterX, beltCenterZ,
            beltOffset, smooth[0], smooth[1]
        );
    }

    /**
     * Where a point lands on the channel centerline following the field's
     * gradient in short steps: a gradient line crosses every contour of the
     * field square to it, so points on a straight line across the channel,
     * at any distance, land on the same centerline point. One long Newton
     * step drifts along the channel where the meander warp bends the field.
     */
    double[] flowFoot(double x, double z) {
        double h = STEP;
        for (int i = 0; i < 16; i++) {
            double c = this.value(x, z);
            double fx = (this.value(x + h, z) - this.value(x - h, z)) / (2.0 * h);
            double fz = (this.value(x, z + h) - this.value(x, z - h)) / (2.0 * h);
            double g = Math.sqrt(fx * fx + fz * fz);
            if (g < 1.0e-9) {
                break;
            }
            double d = c / g;
            double step = Math.min(Math.abs(d), FLOW_STEP) * Math.signum(d);
            x -= step * fx / g;
            z -= step * fz / g;
            if (Math.abs(d) < 0.05) {
                break;
            }
        }
        return new double[] {x, z};
    }

    /**
     * The point on the centerline straight across from a column: the flow
     * foot, slid along the centerline until the column lies square to the
     * channel from it. Every column of a cross-section finds the same point.
     */
    double[] squareFoot(double x, double z) {
        double[] q = this.flowFoot(x, z);
        double h = STEP;
        for (int i = 0; i < 4; i++) {
            double fx = (this.value(q[0] + h, q[1]) - this.value(q[0] - h, q[1])) / (2.0 * h);
            double fz = (this.value(q[0], q[1] + h) - this.value(q[0], q[1] - h)) / (2.0 * h);
            double g = Math.sqrt(fx * fx + fz * fz);
            if (g < 1.0e-9) {
                break;
            }
            double along = ((x - q[0]) * -fz + (z - q[1]) * fx) / g;
            if (Math.abs(along) < 0.05) {
                break;
            }
            q = this.walk(q[0], q[1], Math.max(-8.0, Math.min(8.0, along)));
        }
        return q;
    }

    /**
     * Walks {@code distance} blocks along the centerline from a point on it
     * (negative goes the other way), in short steps that follow the
     * channel's direction and pull back onto the centerline.
     */
    double[] walk(double x, double z, double distance) {
        double h = STEP;
        int steps = Math.max(1, (int) Math.ceil(Math.abs(distance) / FLOW_STEP));
        double step = distance / steps;
        for (int i = 0; i <= steps; i++) {
            double c = this.value(x, z);
            double fx = (this.value(x + h, z) - this.value(x - h, z)) / (2.0 * h);
            double fz = (this.value(x, z + h) - this.value(x, z - h)) / (2.0 * h);
            double g2 = fx * fx + fz * fz;
            if (g2 < 1.0e-18) {
                break;
            }
            double g = Math.sqrt(g2);
            double move = i < steps ? step : 0.0;
            // Pull back onto the centerline, never far enough to jump to the other arm of a tight bend.
            double pull = Math.max(-1.0, Math.min(1.0, c / g));
            x += (-fz * move - pull * fx) / g;
            z += (fx * move - pull * fz) / g;
        }
        return new double[] {x, z};
    }

    /**
     * Where a point projects onto the belt centerline (one Newton step), and
     * its distance from it: {x, z, distance}.
     */
    double[] beltFoot(double x, double z) {
        double h = STEP;
        double c = this.beltValue(x, z);
        double bx = (this.beltValue(x + h, z) - this.beltValue(x - h, z)) / (2.0 * h);
        double bz = (this.beltValue(x, z + h) - this.beltValue(x, z - h)) / (2.0 * h);
        double b2 = Math.max(bx * bx + bz * bz, 1.0e-18);
        return new double[] {x - c * bx / b2, z - c * bz / b2, Math.abs(c) / Math.sqrt(b2)};
    }

    /**
     * A steadier distance to the channel than {@link Probe#distance()}, which
     * spikes near saddles of the field. True distance changes by at most one
     * block per block, so estimates from a ring of nearby points plus the
     * ring radius are also upper bounds; the smallest one wins.
     */
    double robustDistance(double x, double z, double estimate) {
        double best = Math.abs(estimate);
        double r = 5.0;
        for (int i = 0; i < 8; i++) {
            double angle = i * (Math.PI / 4.0);
            double px = x + Math.cos(angle) * r;
            double pz = z + Math.sin(angle) * r;
            best = Math.min(best, this.distanceEstimate(px, pz) + r);
        }
        return best;
    }

    /**
     * Signed distances to the channel centerline and to the belt centerline,
     * {channel, belt}, interpolated from a grid of nodes {@value #GRID}
     * blocks apart. A signed distance is nearly linear across the channel, so
     * this is accurate near the water, while the wild jumps the plain
     * estimate makes near saddles of the field are smoothed out: land
     * shaped from these distances never gets steeper than the ramps ask for.
     * Each node depends only on its own position, and they are cached.
     */
    void smoothDistances(double x, double z, double[] out) {
        double gx = x / GRID;
        double gz = z / GRID;
        int ix = TerrainMath.floor(gx);
        int iz = TerrainMath.floor(gz);
        double fx = gx - ix;
        double fz = gz - iz;
        double[] a = this.nodes.get(ix, iz);
        double[] b = this.nodes.get(ix + 1, iz);
        double[] c = this.nodes.get(ix, iz + 1);
        double[] d = this.nodes.get(ix + 1, iz + 1);
        for (int i = 0; i < 2; i++) {
            out[i] = TerrainMath.lerp(TerrainMath.lerp(a[i], b[i], fx), TerrainMath.lerp(c[i], d[i], fx), fz);
        }
    }

    private double[] node(int ix, int iz) {
        double x = (double) ix * GRID;
        double z = (double) iz * GRID;
        double h = STEP;
        double c = this.value(x, z);
        double fx = (this.value(x + h, z) - this.value(x - h, z)) / (2.0 * h);
        double fz = (this.value(x, z + h) - this.value(x, z - h)) / (2.0 * h);
        double g = Math.max(Math.sqrt(fx * fx + fz * fz), 1.0e-9);
        double channel = Math.copySign(this.robustDistance(x, z, c / g), c);
        double bc = this.beltValue(x, z);
        double bx = (this.beltValue(x + h, z) - this.beltValue(x - h, z)) / (2.0 * h);
        double bz = (this.beltValue(x, z + h) - this.beltValue(x, z - h)) / (2.0 * h);
        double belt = bc / Math.max(Math.sqrt(bx * bx + bz * bz), 1.0e-9);
        return new double[] {channel, belt};
    }

    private double distanceEstimate(double x, double z) {
        double h = STEP;
        double c = this.value(x, z);
        double fx = (this.value(x + h, z) - this.value(x - h, z)) / (2.0 * h);
        double fz = (this.value(x, z + h) - this.value(x, z - h)) / (2.0 * h);
        double g = Math.sqrt(fx * fx + fz * fz);
        return g < 1.0e-9 ? Double.POSITIVE_INFINITY : Math.abs(c) / g;
    }

    /**
     * Curvature of the contour at a point on the centerline, from a wider
     * stencil than {@link #probe}. Columns of one cross-section share their
     * centerline point, so they agree on the inside and outside of a bend.
     */
    double curvatureAt(double x, double z) {
        double h = 3.0;
        double c = this.value(x, z);
        double xp = this.value(x + h, z);
        double xn = this.value(x - h, z);
        double zp = this.value(x, z + h);
        double zn = this.value(x, z - h);
        double fx = (xp - xn) / (2.0 * h);
        double fz = (zp - zn) / (2.0 * h);
        double fxx = (xp - 2.0 * c + xn) / (h * h);
        double fzz = (zp - 2.0 * c + zn) / (h * h);
        double fxz = (this.value(x + h, z + h) - this.value(x + h, z - h) - this.value(x - h, z + h) + this.value(x - h, z - h)) / (4.0 * h * h);
        double g2 = fx * fx + fz * fz;
        if (g2 < 1.0e-18) {
            return 0.0;
        }
        return (fxx * fz * fz - 2.0 * fxz * fx * fz + fzz * fx * fx) / (g2 * Math.sqrt(g2));
    }

    /** Half-width of the flat floor around the belt centerline: room for the meanders plus banks. */
    double floorHalfWidth(double width) {
        return width * 0.5 + 3.0 + this.settings.meanderAmplitude() * 1.1;
    }

    /** Valley half-width: the flat floor plus a gentle ramp back up to the open land. */
    double valleyHalfWidth(double width) {
        TerrainSettings.Channels s = this.settings;
        return this.floorHalfWidth(width) + Math.max(s.valleyFactor() * width, s.minValleyHalfWidth());
    }

    /**
     * Moves a point onto the channel centerline with Newton steps. Returns
     * null if it does not converge.
     */
    double[] project(double x, double z, int iterations) {
        double h = STEP;
        for (int i = 0; i < iterations; i++) {
            double c = this.value(x, z);
            double fx = (this.value(x + h, z) - this.value(x - h, z)) / (2.0 * h);
            double fz = (this.value(x, z + h) - this.value(x, z - h)) / (2.0 * h);
            double g2 = fx * fx + fz * fz;
            if (g2 < 1.0e-14) {
                return null;
            }
            double dx = c * fx / g2;
            double dz = c * fz / g2;
            double len = Math.sqrt(dx * dx + dz * dz);
            // Limit each step so the iteration cannot jump to a different contour.
            if (len > 48.0) {
                dx *= 48.0 / len;
                dz *= 48.0 / len;
            }
            x -= dx;
            z -= dz;
            if (len < 0.05) {
                return new double[] {x, z};
            }
        }
        return Math.abs(this.value(x, z)) < 1.0e-4 ? new double[] {x, z} : null;
    }
}

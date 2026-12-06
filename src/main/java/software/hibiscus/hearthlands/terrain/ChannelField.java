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
    /** The belt offset of the channel is read exactly within this distance of it... */
    private static final double OFFSET_NEAR = 32.0;
    /** ...and estimated beyond this one. */
    private static final double OFFSET_FAR = 48.0;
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
    private final SimplexNoise meanderX2;
    private final SimplexNoise meanderZ2;
    private final SimplexNoise widthNoise;
    private final SimplexNoise sizeNoise;
    private final SimplexNoise fadeNoise;
    /** The size noise's own distribution as a table over [-1, 1]: a value's share of samples below it. */
    private final double[] sizeShares;
    private static final int SHARE_BINS = 2048;
    /** Size factor lattice spacing: it changes over thousands of blocks, so a bilinear fit is plenty. */
    private static final double SIZE_LATTICE = 64.0;
    private final CellCache<double[]> sizeNodes;
    /** Size classes as arrays: cumulative share at each class's top, and width range. */
    private final double[] classEnd;
    private final double[] classMin;
    private final double[] classMax;
    /** Blocks the base layer lies below its maximum at a point, or null for no downstream growth. */
    private final Downstream downstream;

    /** How far downstream a point is, as the drop of the base layer below its maximum. */
    interface Downstream {
        double drop(double x, double z);
    }
    private final CellCache<double[]> nodes;
    private final CellCache<double[]> fieldNodes;
    private final int grid;

    ChannelField(long seed, String name, TerrainSettings.Channels settings) {
        this(seed, name, settings, null);
    }

    ChannelField(long seed, String name, TerrainSettings.Channels settings, Downstream downstream) {
        this.settings = settings;
        this.downstream = downstream;
        this.contour = new SimplexNoise(Hashing.derive(seed, name + "/contour"));
        this.wanderX = new SimplexNoise(Hashing.derive(seed, name + "/wander_x"));
        this.wanderZ = new SimplexNoise(Hashing.derive(seed, name + "/wander_z"));
        this.meanderX = new SimplexNoise(Hashing.derive(seed, name + "/meander_x"));
        this.meanderZ = new SimplexNoise(Hashing.derive(seed, name + "/meander_z"));
        this.meanderX2 = new SimplexNoise(Hashing.derive(seed, name + "/meander_x2"));
        this.meanderZ2 = new SimplexNoise(Hashing.derive(seed, name + "/meander_z2"));
        this.widthNoise = new SimplexNoise(Hashing.derive(seed, name + "/width"));
        this.sizeNoise = new SimplexNoise(Hashing.derive(seed, name + "/size"));
        double[] samples = new double[16384];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = this.sizeNoise.sample((i % 128) * 0.731 + 0.113, (i / 128) * 0.677 + 0.291);
        }
        java.util.Arrays.sort(samples);
        java.util.List<TerrainSettings.SizeClass> classes = settings.sizes().classes();
        double total = 0.0;
        for (TerrainSettings.SizeClass c : classes) {
            total += c.share();
        }
        this.classEnd = new double[classes.size()];
        this.classMin = new double[classes.size()];
        this.classMax = new double[classes.size()];
        double at = 0.0;
        for (int c = 0; c < classes.size(); c++) {
            at += classes.get(c).share() / Math.max(1.0e-9, total);
            this.classEnd[c] = c == classes.size() - 1 ? 1.0 : at;
            this.classMin[c] = classes.get(c).minWidth();
            this.classMax[c] = classes.get(c).maxWidth();
        }
        this.sizeNodes = new CellCache<>(4096, (i, j) -> new double[] {this.exactSizeFactor(i * SIZE_LATTICE, j * SIZE_LATTICE)});
        this.sizeShares = new double[SHARE_BINS + 1];
        int k = 0;
        for (int b = 0; b <= SHARE_BINS; b++) {
            double v = -1.0 + 2.0 * b / SHARE_BINS;
            while (k < samples.length && samples[k] <= v) {
                k++;
            }
            this.sizeShares[b] = (double) k / samples.length;
        }
        this.fadeNoise = new SimplexNoise(Hashing.derive(seed, name + "/fade"));
        this.nodes = new CellCache<>(4096, this::node);
        this.grid = Math.max(1, Math.min(4, (int) Math.floor(settings.meanderWavelength() / NODES_PER_MEANDER)));
        // Finer grids need more nodes for the same area, so the cache grows with them.
        this.fieldNodes = new CellCache<>(this.grid >= 4 ? 16384 : 262144, (i, j) -> new double[] {
            this.exactValue(i * this.grid, j * this.grid), this.exactBeltValue(i * this.grid, j * this.grid)
        });
    }

    TerrainSettings.Channels settings() {
        return this.settings;
    }

    /**
     * Spacing of the lattice the field and the belt field are cached on: this
     * many per meander wavelength. Both change over tens of blocks, so a
     * bicubic fit through the lattice stays within a few hundredths of a
     * block of the exact contour on average.
     */
    private static final double NODES_PER_MEANDER = 24.0;

    /** The warped field; channels run along its zero contour. Interpolated from the cached lattice. */
    double value(double x, double z) {
        return this.interpolate(x, z, 0);
    }

    /** {@link #beltValue}, interpolated from the cached lattice. */
    double beltValue(double x, double z) {
        return this.interpolate(x, z, 1);
    }

    /**
     * Field and belt field with their derivatives at a point, from the
     * lattice: {v, vx, vz, vxx, vxz, vzz, b, bx, bz}.
     */
    void fieldAt(double x, double z, double[] out) {
        double gx = x / this.grid;
        double gz = z / this.grid;
        int i = TerrainMath.floor(gx);
        int j = TerrainMath.floor(gz);
        Patch patch = this.patch.get();
        if (patch != null && patch.covers(i, j)) {
            this.fieldAt(patch, i, j, gx - i, gz - j, out);
            return;
        }
        double[] w0 = new double[4];
        double[] w1 = new double[4];
        double[] w2 = new double[4];
        double[] v0 = new double[4];
        double[] v1 = new double[4];
        double[] v2 = new double[4];
        catmullRom(gx - i, w0, w1, w2);
        catmullRom(gz - j, v0, v1, v2);
        java.util.Arrays.fill(out, 0, 9, 0.0);
        for (int b = 0; b < 4; b++) {
            double r0 = 0.0;
            double r1 = 0.0;
            double r2 = 0.0;
            double s0 = 0.0;
            double s1 = 0.0;
            for (int a = 0; a < 4; a++) {
                double[] n = this.fieldNodes.get(i - 1 + a, j - 1 + b);
                r0 += w0[a] * n[0];
                r1 += w1[a] * n[0];
                r2 += w2[a] * n[0];
                s0 += w0[a] * n[1];
                s1 += w1[a] * n[1];
            }
            out[0] += v0[b] * r0;
            out[1] += v0[b] * r1;
            out[2] += v1[b] * r0;
            out[3] += v0[b] * r2;
            out[4] += v1[b] * r1;
            out[5] += v2[b] * r0;
            out[6] += v0[b] * s0;
            out[7] += v0[b] * s1;
            out[8] += v1[b] * s0;
        }
    }

    private double interpolate(double x, double z, int k) {
        double gx = x / this.grid;
        double gz = z / this.grid;
        int i = TerrainMath.floor(gx);
        int j = TerrainMath.floor(gz);
        double tx = gx - i;
        double tz = gz - j;
        Patch patch = this.patch.get();
        if (patch != null && patch.covers(i, j)) {
            double[] values = k == 0 ? patch.value : patch.belt;
            double sum = 0.0;
            for (int b = 0; b < 4; b++) {
                int row = (j - 1 + b - patch.j0) * patch.width + (i - 1 - patch.i0);
                double r = 0.0;
                for (int a = 0; a < 4; a++) {
                    r += catmullRom(tx, a) * values[row + a];
                }
                sum += catmullRom(tz, b) * r;
            }
            return sum;
        }
        double sum = 0.0;
        for (int b = 0; b < 4; b++) {
            double row = 0.0;
            for (int a = 0; a < 4; a++) {
                row += catmullRom(tx, a) * this.fieldNodes.get(i - 1 + a, j - 1 + b)[k];
            }
            sum += catmullRom(tz, b) * row;
        }
        return sum;
    }

    /**
     * Lattice nodes of a rectangle copied into flat arrays, so sampling an
     * area does not go through the shared cache for every node. The values
     * come from the cache, so results are identical with or without it.
     */
    private static final class Patch {
        final int i0;
        final int j0;
        final int width;
        final int depth;
        final double[] value;
        final double[] belt;

        Patch(ChannelField field, int i0, int j0, int width, int depth) {
            this.i0 = i0;
            this.j0 = j0;
            this.width = width;
            this.depth = depth;
            this.value = new double[width * depth];
            this.belt = new double[width * depth];
            for (int j = 0; j < depth; j++) {
                for (int i = 0; i < width; i++) {
                    double[] n = field.fieldNodes.get(i0 + i, j0 + j);
                    this.value[j * width + i] = n[0];
                    this.belt[j * width + i] = n[1];
                }
            }
        }

        /** Whether the 4 x 4 stencil around cell (i, j) is inside. */
        boolean covers(int i, int j) {
            return i - 1 >= this.i0 && j - 1 >= this.j0 && i + 2 < this.i0 + this.width && j + 2 < this.j0 + this.depth;
        }
    }

    private final ThreadLocal<Patch> patch = new ThreadLocal<>();

    /**
     * Copies the lattice around a block rectangle into a local patch for
     * this thread, used until {@link #endPatch}. Returns the previous one.
     */
    Object beginPatch(int x0, int z0, int x1, int z1) {
        Object previous = this.patch.get();
        int i0 = Math.floorDiv(x0, this.grid) - 2;
        int j0 = Math.floorDiv(z0, this.grid) - 2;
        int i1 = Math.floorDiv(x1, this.grid) + 3;
        int j1 = Math.floorDiv(z1, this.grid) + 3;
        this.patch.set(new Patch(this, i0, j0, i1 - i0 + 1, j1 - j0 + 1));
        return previous;
    }

    void endPatch(Object previous) {
        if (previous == null) {
            this.patch.remove();
        } else {
            this.patch.set((Patch) previous);
        }
    }

    private void fieldAt(Patch patch, int i, int j, double tx, double tz, double[] out) {
        double[] w0 = new double[4];
        double[] w1 = new double[4];
        double[] w2 = new double[4];
        double[] v0 = new double[4];
        double[] v1 = new double[4];
        double[] v2 = new double[4];
        this.catmullRom(tx, w0, w1, w2);
        this.catmullRom(tz, v0, v1, v2);
        java.util.Arrays.fill(out, 0, 9, 0.0);
        double[] value = patch.value;
        double[] belt = patch.belt;
        for (int b = 0; b < 4; b++) {
            int row = (j - 1 + b - patch.j0) * patch.width + (i - 1 - patch.i0);
            double r0 = 0.0;
            double r1 = 0.0;
            double r2 = 0.0;
            double s0 = 0.0;
            double s1 = 0.0;
            for (int a = 0; a < 4; a++) {
                double n = value[row + a];
                double m = belt[row + a];
                r0 += w0[a] * n;
                r1 += w1[a] * n;
                r2 += w2[a] * n;
                s0 += w0[a] * m;
                s1 += w1[a] * m;
            }
            out[0] += v0[b] * r0;
            out[1] += v0[b] * r1;
            out[2] += v1[b] * r0;
            out[3] += v0[b] * r2;
            out[4] += v1[b] * r1;
            out[5] += v2[b] * r0;
            out[6] += v0[b] * s0;
            out[7] += v0[b] * s1;
            out[8] += v1[b] * s0;
        }
    }

    private static double catmullRom(double t, int a) {
        double t2 = t * t;
        double t3 = t2 * t;
        return switch (a) {
            case 0 -> (-t3 + 2.0 * t2 - t) * 0.5;
            case 1 -> (3.0 * t3 - 5.0 * t2 + 2.0) * 0.5;
            case 2 -> (-3.0 * t3 + 4.0 * t2 + t) * 0.5;
            default -> (t3 - t2) * 0.5;
        };
    }

    /** Catmull-Rom weights at t with their first and second derivatives per block. */
    private void catmullRom(double t, double[] w, double[] d1, double[] d2) {
        double t2 = t * t;
        double t3 = t2 * t;
        double g = this.grid;
        w[0] = (-t3 + 2.0 * t2 - t) * 0.5;
        w[1] = (3.0 * t3 - 5.0 * t2 + 2.0) * 0.5;
        w[2] = (-3.0 * t3 + 4.0 * t2 + t) * 0.5;
        w[3] = (t3 - t2) * 0.5;
        d1[0] = (-3.0 * t2 + 4.0 * t - 1.0) * 0.5 / g;
        d1[1] = (9.0 * t2 - 10.0 * t) * 0.5 / g;
        d1[2] = (-9.0 * t2 + 8.0 * t + 1.0) * 0.5 / g;
        d1[3] = (3.0 * t2 - 2.0 * t) * 0.5 / g;
        d2[0] = (-6.0 * t + 4.0) * 0.5 / (g * g);
        d2[1] = (18.0 * t - 10.0) * 0.5 / (g * g);
        d2[2] = (-18.0 * t + 8.0) * 0.5 / (g * g);
        d2[3] = (6.0 * t - 2.0) * 0.5 / (g * g);
    }

    /** The warped field, computed exactly. */
    double exactValue(double x, double z) {
        TerrainSettings.Channels s = this.settings;
        double wx = x + s.wanderAmplitude() * this.wanderX.sample(x / s.wanderWavelength(), z / s.wanderWavelength());
        double wz = z + s.wanderAmplitude() * this.wanderZ.sample(x / s.wanderWavelength(), z / s.wanderWavelength());
        double lambda = s.meanderWavelength();
        double mx = this.meanderX.sample(wx / lambda, wz / lambda);
        double mz = this.meanderZ.sample(wx / lambda, wz / lambda);
        double amplitude = s.meanderAmplitude();
        double k = s.sizes().meanderScale();
        if (k != 1.0) {
            // Bigger channels meander on a longer, wider scale: blend toward a warp k times larger.
            double t = this.sizeT(this.classWidth(this.exactSizeFactor(wx, wz)));
            double big = lambda * k;
            mx = TerrainMath.lerp(mx, k * this.meanderX2.sample(wx / big, wz / big), t);
            mz = TerrainMath.lerp(mz, k * this.meanderZ2.sample(wx / big, wz / big), t);
        }
        return this.contour.sample((wx + amplitude * mx) / s.spacing(), (wz + amplitude * mz) / s.spacing());
    }

    /**
     * The field without the meander warp: a smooth line through the middle of
     * the meander belt. Valleys follow it, so its distance estimate stays clean
     * far from the channel.
     */
    double exactBeltValue(double x, double z) {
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
        double[] f = new double[9];
        this.fieldAt(x, z, f);
        double c = f[0];
        double fx = f[1];
        double fz = f[2];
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
        double local = (f[3] * fz * fz - 2.0 * f[4] * fx * fz + f[5] * fx * fx) / (g2 * g);
        // Carry it back to the centerline (k0 = k / (1 - k d), exact for circular bends) so every
        // column of a cross-section agrees on which side is the inside, even past the bend's center.
        double denominator = 1.0 - local * distance;
        double curvature = Math.abs(denominator) > 0.05 ? local / denominator : 0.0;

        double bc = f[6];
        double bx = f[7];
        double bz = f[8];
        double b2 = Math.max(bx * bx + bz * bz, 1.0e-18);
        double beltDistance = bc / Math.sqrt(b2);
        double beltCenterX = x - bc * bx / b2;
        double beltCenterZ = z - bc * bz / b2;
        // How far the channel has swung off the belt centerline, signed like the belt distance. Far from the
        // channel it only matters for the shape of distant ramps, so the first-order estimate does there.
        double bn = Math.sqrt(b2);
        double estimate = beltDistance - distance * (fx * bx + fz * bz) / (g * bn);
        double exact = Math.abs(distance) < OFFSET_FAR ? this.beltValue(centerX, centerZ) / bn : estimate;
        double beltOffset = TerrainMath.lerp(exact, estimate, TerrainMath.smoothstep(OFFSET_NEAR, OFFSET_FAR, Math.abs(distance)));

        // Width, depth and fade are read at the column itself near the channel (they vary over hundreds of
        // blocks, so a cross-section still shares them), which changes smoothly even where the channel
        // strays far from its belt. Further out the reading point moves over to the belt centerline.
        double[] smooth = new double[2];
        this.smoothDistances(x, z, smooth);
        double far = TerrainMath.smoothstep(NEAR_CHANNEL, FAR_CHANNEL, Math.abs(smooth[0]));
        double readX = TerrainMath.lerp(x, beltCenterX, far);
        double readZ = TerrainMath.lerp(z, beltCenterZ, far);
        double[] size = new double[4];
        this.sizeAt(readX, readZ, size);
        return new Probe(
            c, distance, centerX, centerZ, curvature, size[0], size[1], size[2], size[3], fx / g, fz / g, beltDistance, beltCenterX, beltCenterZ,
            beltOffset, smooth[0], smooth[1]
        );
    }

    /** Width, depth, strength and valley strength read at a point: {width, depth, strength, valley}. */
    void sizeAt(double x, double z, double[] out) {
        TerrainSettings.Channels s = this.settings;
        double strength = 1.0;
        double valley = 1.0;
        if (s.fadeWavelength() > 0.0) {
            double n = this.fadeNoise.sample(x / s.fadeWavelength(), z / s.fadeWavelength());
            strength = TerrainMath.smoothstep(s.fadeThreshold(), s.fadeThreshold() + 0.3, n);
            valley = TerrainMath.smoothstep(s.fadeThreshold() - 0.25, s.fadeThreshold() + 0.15, n);
        }
        TerrainSettings.Sizes sizes = s.sizes();
        double factor = this.sizeFactor(x, z);
        double width = this.classWidth(factor);
        if (this.downstream != null && sizes.downstreamGrowth() > 0.0) {
            // Rivers widen downstream (where the base layer is lower), up to the top of their class.
            double grown = width + sizes.downstreamGrowth() * Math.max(0.0, this.downstream.drop(x, z));
            width = Math.max(width, Math.min(grown, this.classTop(factor)));
        }
        double wn = this.widthNoise.sample(x / s.widthWavelength(), z / s.widthWavelength());
        width = TerrainMath.clamp(width * (1.0 + sizes.localWidthVariation() * wn), s.minWidth(), s.maxWidth());
        out[0] = width * strength;
        out[1] = TerrainMath.clamp(sizes.depthRatio() * width, s.minDepth(), s.maxDepth());
        out[2] = strength;
        out[3] = valley;
    }

    /** Size factor at a point, 0..1: the share of channel length that is smaller than here. */
    double sizeFactor(double x, double z) {
        double gx = x / SIZE_LATTICE;
        double gz = z / SIZE_LATTICE;
        int i = TerrainMath.floor(gx);
        int j = TerrainMath.floor(gz);
        double tx = gx - i;
        double tz = gz - j;
        double a = TerrainMath.lerp(this.sizeNodes.get(i, j)[0], this.sizeNodes.get(i + 1, j)[0], tx);
        double b = TerrainMath.lerp(this.sizeNodes.get(i, j + 1)[0], this.sizeNodes.get(i + 1, j + 1)[0], tx);
        return TerrainMath.lerp(a, b, tz);
    }

    private double exactSizeFactor(double x, double z) {
        double w = this.settings.sizes().sizeWavelength();
        double n = this.sizeNoise.sample(x / w, z / w);
        double f = TerrainMath.clamp01((n + 1.0) * 0.5) * SHARE_BINS;
        int b = Math.min(SHARE_BINS - 1, (int) f);
        return TerrainMath.lerp(this.sizeShares[b], this.sizeShares[b + 1], f - b);
    }

    /** Share of channel length over which one class blends into the next, so width never jumps. */
    private static final double CLASS_BLEND = 0.04;

    /**
     * Width for a size factor: its class, and the place within the class.
     * Piecewise linear and continuous: between classes the width ramps from
     * one class's top to the next one's bottom over a small share.
     */
    double classWidth(double factor) {
        int last = this.classEnd.length - 1;
        double start = 0.0;
        for (int c = 0; c <= last; c++) {
            double lo = c == 0 ? 0.0 : start + CLASS_BLEND * 0.5;
            double hi = c == last ? 1.0 : this.classEnd[c] - CLASS_BLEND * 0.5;
            if (factor <= hi || c == last) {
                if (factor < lo) {
                    // Ramp up from the previous class's top.
                    double t = (factor - (lo - CLASS_BLEND)) / CLASS_BLEND;
                    return TerrainMath.lerp(this.classMax[c - 1], this.classMin[c], TerrainMath.clamp01(t));
                }
                return TerrainMath.lerp(this.classMin[c], this.classMax[c], TerrainMath.clamp01((factor - lo) / Math.max(1.0e-9, hi - lo)));
            }
            start = this.classEnd[c];
        }
        return this.settings.minWidth();
    }

    /** Top width of the class a size factor falls in, ramped between classes like {@link #classWidth}. */
    private double classTop(double factor) {
        int last = this.classEnd.length - 1;
        double start = 0.0;
        for (int c = 0; c <= last; c++) {
            double lo = c == 0 ? 0.0 : start + CLASS_BLEND * 0.5;
            double hi = c == last ? 1.0 : this.classEnd[c] - CLASS_BLEND * 0.5;
            if (factor <= hi || c == last) {
                if (factor < lo) {
                    double t = (factor - (lo - CLASS_BLEND)) / CLASS_BLEND;
                    return TerrainMath.lerp(this.classMax[c - 1], this.classMax[c], TerrainMath.clamp01(t));
                }
                return this.classMax[c];
            }
            start = this.classEnd[c];
        }
        return this.classMax[last];
    }

    /** 0..1 position of a width between the narrowest and widest class. */
    private double sizeT(double width) {
        double lo = this.classMin[0];
        double hi = this.classMax[this.classMax.length - 1];
        return hi > lo ? TerrainMath.clamp01((width - lo) / (hi - lo)) : 0.0;
    }

    /** Meander amplitude of a channel this wide. */
    double meanderAmplitude(double width) {
        TerrainSettings.Channels s = this.settings;
        return s.meanderAmplitude() * TerrainMath.lerp(1.0, s.sizes().meanderScale(), this.sizeT(width));
    }

    /** Meander amplitude of the widest channels. */
    double maxMeanderAmplitude() {
        return this.settings.meanderAmplitude() * Math.max(1.0, this.settings.sizes().meanderScale());
    }

    /** Field value and gradient at a point: {v, vx, vz}. */
    private void gradient(double x, double z, double[] out) {
        double[] f = new double[9];
        this.fieldAt(x, z, f);
        out[0] = f[0];
        out[1] = f[1];
        out[2] = f[2];
    }

    /** Belt field value and gradient at a point: {b, bx, bz}. */
    void beltGradient(double x, double z, double[] out) {
        double[] f = new double[9];
        this.fieldAt(x, z, f);
        out[0] = f[6];
        out[1] = f[7];
        out[2] = f[8];
    }

    /**
     * Walks {@code distance} blocks along the centerline from a point on it
     * (negative goes the other way), in short steps that follow the
     * channel's direction and pull back onto the centerline.
     */
    double[] walk(double x, double z, double distance) {
        return this.walk(x, z, distance, false);
    }

    /** {@link #walk} along the belt centerline instead. */
    double[] beltWalk(double x, double z, double distance) {
        return this.walk(x, z, distance, true);
    }

    private double[] walk(double x, double z, double distance, boolean belt) {
        double[] g = new double[3];
        int steps = Math.max(1, (int) Math.ceil(Math.abs(distance) / FLOW_STEP));
        double step = distance / steps;
        for (int i = 0; i <= steps; i++) {
            if (belt) {
                this.beltGradient(x, z, g);
            } else {
                this.gradient(x, z, g);
            }
            double g2 = g[1] * g[1] + g[2] * g[2];
            if (g2 < 1.0e-18) {
                break;
            }
            double n = Math.sqrt(g2);
            double move = i < steps ? step : 0.0;
            // Pull back onto the centerline, never far enough to jump to the other arm of a tight bend.
            double pull = Math.max(-1.0, Math.min(1.0, g[0] / n));
            x += (-g[2] * move - pull * g[1]) / n;
            z += (g[1] * move - pull * g[2]) / n;
        }
        return new double[] {x, z};
    }

    /**
     * Where a point projects onto the belt centerline (two Newton steps), and
     * its distance from it: {x, z, distance}.
     */
    double[] beltFoot(double x, double z) {
        double[] g = new double[3];
        double px = x;
        double pz = z;
        for (int i = 0; i < 4; i++) {
            this.beltGradient(px, pz, g);
            double b2 = Math.max(g[1] * g[1] + g[2] * g[2], 1.0e-18);
            double dx = g[0] * g[1] / b2;
            double dz = g[0] * g[2] / b2;
            // Short steps: near a saddle of the field a full Newton step can land on another belt.
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len > 12.0) {
                dx *= 12.0 / len;
                dz *= 12.0 / len;
            }
            px -= dx;
            pz -= dz;
            if (len < 0.05) {
                break;
            }
        }
        return new double[] {px, pz, Math.hypot(px - x, pz - z)};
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
        double[] f = new double[9];
        this.fieldAt(x, z, f);
        double g = Math.max(Math.sqrt(f[1] * f[1] + f[2] * f[2]), 1.0e-9);
        double channel = Math.copySign(this.robustDistance(x, z, f[0] / g), f[0]);
        double belt = f[6] / Math.max(Math.sqrt(f[7] * f[7] + f[8] * f[8]), 1.0e-9);
        return new double[] {channel, belt};
    }

    private double distanceEstimate(double x, double z) {
        double[] g = new double[3];
        this.gradient(x, z, g);
        double n = Math.sqrt(g[1] * g[1] + g[2] * g[2]);
        return n < 1.0e-9 ? Double.POSITIVE_INFINITY : Math.abs(g[0]) / n;
    }

    /**
     * Curvature of the contour at a point on the centerline. Columns of one
     * cross-section share their centerline point, so they agree on the
     * inside and outside of a bend.
     */
    double curvatureAt(double x, double z) {
        double[] f = new double[9];
        this.fieldAt(x, z, f);
        double fx = f[1];
        double fz = f[2];
        double g2 = fx * fx + fz * fz;
        if (g2 < 1.0e-18) {
            return 0.0;
        }
        return (f[3] * fz * fz - 2.0 * f[4] * fx * fz + f[5] * fx * fx) / (g2 * Math.sqrt(g2));
    }

    /** Half-width of the flat floor around the belt centerline: room for the meanders plus banks. */
    double floorHalfWidth(double width) {
        return width * 0.5 + 3.0 + this.meanderAmplitude(width) * 1.1;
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
        double[] g = new double[3];
        for (int i = 0; i < iterations; i++) {
            this.gradient(x, z, g);
            double g2 = g[1] * g[1] + g[2] * g[2];
            if (g2 < 1.0e-14) {
                return null;
            }
            double dx = g[0] * g[1] / g2;
            double dz = g[0] * g[2] / g2;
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

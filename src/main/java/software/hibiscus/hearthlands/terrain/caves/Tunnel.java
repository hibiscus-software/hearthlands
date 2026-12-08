/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.caves;

/**
 * A passage along a smooth path. The path is a polyline of closely spaced
 * vertices; each carries the floor height, width and height of the passage,
 * the depth and width of a keyhole trench and how much of a canyon the
 * passage is there. The cross-section is an elliptic tube with a flat floor,
 * squared off into a tall slot where it is a canyon. Columns past either end
 * see a rounded cap.
 */
public final class Tunnel implements CaveShape {
    private final float[] xs;
    private final float[] zs;
    private final float[] floors;
    private final float[] widths;
    private final float[] heights;
    private final float[] trenchDepths;
    private final float[] trenchWidths;
    private final float[] canyons;
    private final float[] arcs;
    /** Per segment bounding boxes, grown by the widest half-width. */
    private final float[] segMinX;
    private final float[] segMaxX;
    private final float[] segMinZ;
    private final float[] segMaxZ;
    private final byte tag;
    /** Spans whose nearest path point is closer than this to the start are exempt from the roof rule. */
    private final double exemptArc;
    private final CaveNoise noise;
    private final int minX;
    private final int maxX;
    private final int minZ;
    private final int maxZ;
    // Sump: a dip in the floor between two arc positions, filled with water up to waterLevel.
    private double sumpStart = Double.NaN;
    private double sumpEnd;
    private double sumpDepth;
    private int waterLevel;

    Tunnel(float[] xs, float[] zs, float[] floors, float[] widths, float[] heights, float[] trenchDepths, float[] trenchWidths,
           float[] canyons, byte tag, double exemptArc, CaveNoise noise) {
        int n = xs.length;
        this.xs = xs;
        this.zs = zs;
        this.floors = floors;
        this.widths = widths;
        this.heights = heights;
        this.trenchDepths = trenchDepths;
        this.trenchWidths = trenchWidths;
        this.canyons = canyons;
        this.tag = tag;
        this.exemptArc = exemptArc;
        this.noise = noise;
        this.arcs = new float[n];
        for (int i = 1; i < n; i++) {
            this.arcs[i] = this.arcs[i - 1] + (float) Math.hypot(xs[i] - xs[i - 1], zs[i] - zs[i - 1]);
        }
        float reach = 1.0f;
        for (int i = 0; i < n; i++) {
            reach = Math.max(reach, Math.max(widths[i], trenchWidths[i]) * 0.5f + 1.0f);
        }
        int segments = Math.max(1, n - 1);
        this.segMinX = new float[segments];
        this.segMaxX = new float[segments];
        this.segMinZ = new float[segments];
        this.segMaxZ = new float[segments];
        float bx0 = Float.MAX_VALUE;
        float bx1 = -Float.MAX_VALUE;
        float bz0 = Float.MAX_VALUE;
        float bz1 = -Float.MAX_VALUE;
        for (int i = 0; i < segments; i++) {
            int j = Math.min(i + 1, n - 1);
            this.segMinX[i] = Math.min(xs[i], xs[j]) - reach;
            this.segMaxX[i] = Math.max(xs[i], xs[j]) + reach;
            this.segMinZ[i] = Math.min(zs[i], zs[j]) - reach;
            this.segMaxZ[i] = Math.max(zs[i], zs[j]) + reach;
            bx0 = Math.min(bx0, this.segMinX[i]);
            bx1 = Math.max(bx1, this.segMaxX[i]);
            bz0 = Math.min(bz0, this.segMinZ[i]);
            bz1 = Math.max(bz1, this.segMaxZ[i]);
        }
        this.minX = (int) Math.floor(bx0);
        this.maxX = (int) Math.ceil(bx1);
        this.minZ = (int) Math.floor(bz0);
        this.maxZ = (int) Math.ceil(bz1);
    }

    /** Digs a sump: a dip of up to {@code depth} in the floor between two arc positions, filled with still water. */
    void sump(double start, double end, double depth) {
        // The water stays below the lowest floor block of the stretch around the dip, so it cannot spill.
        int lowest = Integer.MAX_VALUE;
        for (int i = 0; i < this.xs.length; i++) {
            if (this.arcs[i] >= start - 4.0 && this.arcs[i] <= end + 4.0) {
                lowest = Math.min(lowest, (int) Math.ceil(this.floors[i] - 0.5));
            }
        }
        if (lowest == Integer.MAX_VALUE) {
            return;
        }
        this.sumpStart = start;
        this.sumpEnd = end;
        this.sumpDepth = depth;
        this.waterLevel = lowest - 1;
    }

    public boolean hasSump() {
        return !Double.isNaN(this.sumpStart);
    }

    public double length() {
        return this.arcs[this.arcs.length - 1];
    }

    public int vertices() {
        return this.xs.length;
    }

    public double x(int i) {
        return this.xs[i];
    }

    public double z(int i) {
        return this.zs[i];
    }

    public double floor(int i) {
        return this.floors[i];
    }

    public double width(int i) {
        return this.widths[i];
    }

    public double height(int i) {
        return this.heights[i];
    }

    public double arc(int i) {
        return this.arcs[i];
    }

    public byte tag() {
        return this.tag;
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
        int n = this.xs.length;
        int best = -1;
        double bestD2 = Double.MAX_VALUE;
        double bestU = 0.0;
        for (int i = 0; i < this.segMinX.length; i++) {
            if (px < this.segMinX[i] || px > this.segMaxX[i] || pz < this.segMinZ[i] || pz > this.segMaxZ[i]) {
                continue;
            }
            int j = Math.min(i + 1, n - 1);
            double ax = this.xs[i];
            double az = this.zs[i];
            double dx = this.xs[j] - ax;
            double dz = this.zs[j] - az;
            double len2 = dx * dx + dz * dz;
            double u = len2 > 0.0 ? ((px - ax) * dx + (pz - az) * dz) / len2 : 0.0;
            u = u < 0.0 ? 0.0 : Math.min(u, 1.0);
            double cx = ax + u * dx - px;
            double cz = az + u * dz - pz;
            double d2 = cx * cx + cz * cz;
            if (d2 < bestD2) {
                bestD2 = d2;
                best = i;
                bestU = u;
            }
        }
        if (best < 0) {
            return;
        }
        int j = Math.min(best + 1, n - 1);
        double u = bestU;
        double s = Math.sqrt(bestD2);
        double floor = lerp(this.floors[best], this.floors[j], u);
        double width = lerp(this.widths[best], this.widths[j], u);
        double height = lerp(this.heights[best], this.heights[j], u);
        double canyon = lerp(this.canyons[best], this.canyons[j], u);
        double arc = lerp(this.arcs[best], this.arcs[j], u);
        int flags = arc < this.exemptArc ? Spans.EXEMPT : 0;
        byte tag = canyon > 0.5 && this.tag == CaveTag.TUNNEL ? CaveTag.CANYON : this.tag;

        double half = width * 0.5;
        if (s < half) {
            double r = s / half;
            double p = 2.0 + 3.0 * canyon;
            double k = Math.pow(1.0 - Math.pow(r, p), 1.0 / p);
            double centre = floor + 0.42 * height;
            double halfH = 0.58 * height;
            double top = centre + halfH * k + 0.8 * this.noise.ceilingRelief(px, pz) * k;
            double bottom = Math.max(floor, centre - halfH * k) + 0.7 * (1.0 - canyon) * this.noise.floorBump(px, pz);
            out.add(bottom, top, tag, flags);
        }
        double trenchDepth = lerp(this.trenchDepths[best], this.trenchDepths[j], u);
        double trenchHalf = 0.5 * lerp(this.trenchWidths[best], this.trenchWidths[j], u);
        if (trenchDepth > 0.5 && s < trenchHalf) {
            double r = s / trenchHalf;
            double depth = trenchDepth * Math.sqrt(Math.max(0.0, 1.0 - r * r * r * r));
            out.add(floor - depth, floor + 0.5, tag, flags);
        }
        if (this.hasSump() && arc > this.sumpStart && arc < this.sumpEnd && s < 0.6 * half) {
            double t = (arc - this.sumpStart) / (this.sumpEnd - this.sumpStart);
            double along = Math.sin(Math.PI * t);
            double across = 1.0 - (s / (0.6 * half)) * (s / (0.6 * half));
            double depth = this.sumpDepth * along * across;
            if (depth > 0.5) {
                double lo = floor - depth;
                out.add(lo, floor + 0.5, tag, flags);
                out.add(lo, this.waterLevel + 1, CaveTag.WATER, flags);
            }
        }
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }
}

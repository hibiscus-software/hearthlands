/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.caves;

import java.util.Arrays;

/**
 * The open spans of one column, as the cave shapes add them. A block at
 * {@code y} lies in a span when {@code lo <= y + 0.5 < hi}. Reused from
 * column to column; not thread safe.
 */
public final class Spans {
    /** The span may reach the surface: it is part of an entrance, so the roof rule does not cut it. */
    public static final int EXEMPT = 1;

    private float[] lo = new float[8];
    private float[] hi = new float[8];
    private byte[] tag = new byte[8];
    private byte[] flags = new byte[8];
    private int n;

    public void clear() {
        this.n = 0;
    }

    public int size() {
        return this.n;
    }

    public void add(double lo, double hi, byte tag, int flags) {
        if (!(hi > lo)) {
            return;
        }
        if (this.n == this.lo.length) {
            int size = this.n * 2;
            this.lo = Arrays.copyOf(this.lo, size);
            this.hi = Arrays.copyOf(this.hi, size);
            this.tag = Arrays.copyOf(this.tag, size);
            this.flags = Arrays.copyOf(this.flags, size);
        }
        this.lo[this.n] = (float) lo;
        this.hi[this.n] = (float) hi;
        this.tag[this.n] = tag;
        this.flags[this.n] = (byte) flags;
        this.n++;
    }

    public float lo(int i) {
        return this.lo[i];
    }

    public float hi(int i) {
        return this.hi[i];
    }

    public byte tag(int i) {
        return this.tag[i];
    }

    public boolean exempt(int i) {
        return (this.flags[i] & EXEMPT) != 0;
    }

    /** Lowers the top of every span that is not exempt so no block above {@code maxY} is open. */
    public void clip(int maxY) {
        for (int i = 0; i < this.n; i++) {
            if ((this.flags[i] & EXEMPT) == 0 && this.hi[i] > maxY + 1) {
                this.hi[i] = maxY + 1;
            }
        }
    }

    /** Highest top of any span that is not exempt. */
    public float maxClippable() {
        float max = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < this.n; i++) {
            if ((this.flags[i] & EXEMPT) == 0) {
                max = Math.max(max, this.hi[i]);
            }
        }
        return max;
    }
}

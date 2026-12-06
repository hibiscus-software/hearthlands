/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.noise;

import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * Small lock-free, two-way set-associative cache for values that are a pure
 * function of a grid cell. Each key may live in one of two slots, so two keys
 * that collide on one slot do not keep evicting each other. Races only cause
 * a value to be computed twice, never a wrong result, because the computed
 * value depends on the key alone.
 */
public final class CellCache<V> {
    public interface Loader<V> {
        V load(int cellX, int cellZ);
    }

    private record Entry<V>(int cellX, int cellZ, V value) {
    }

    private final AtomicReferenceArray<Entry<V>> entries;
    private final int mask;
    private final Loader<V> loader;

    public CellCache(int sizePowerOfTwo, Loader<V> loader) {
        if (Integer.bitCount(sizePowerOfTwo) != 1) {
            throw new IllegalArgumentException("Cache size must be a power of two");
        }
        this.entries = new AtomicReferenceArray<>(sizePowerOfTwo);
        this.mask = sizePowerOfTwo - 1;
        this.loader = loader;
    }

    public V get(int cellX, int cellZ) {
        long h = Hashing.mix(((long) cellX << 32) ^ (cellZ & 0xFFFFFFFFL));
        int first = (int) h & this.mask;
        int second = (int) (h >>> 32) & this.mask;
        Entry<V> a = this.entries.get(first);
        if (a != null && a.cellX == cellX && a.cellZ == cellZ) {
            return a.value;
        }
        Entry<V> b = this.entries.get(second);
        if (b != null && b.cellX == cellX && b.cellZ == cellZ) {
            return b.value;
        }
        V value = this.loader.load(cellX, cellZ);
        Entry<V> entry = new Entry<>(cellX, cellZ, value);
        // Fill an empty slot first; otherwise the second slot, so the first stays stable.
        this.entries.set(a == null ? first : second, entry);
        return value;
    }
}

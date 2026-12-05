/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.noise;

import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * Small lock-free, direct-mapped cache for values that are a pure function of
 * a grid cell. Races only cause a value to be computed twice, never a wrong
 * result, because the computed value depends on the key alone.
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
        int index = (int) Hashing.mix(((long) cellX << 32) ^ (cellZ & 0xFFFFFFFFL)) & this.mask;
        Entry<V> entry = this.entries.get(index);
        if (entry != null && entry.cellX == cellX && entry.cellZ == cellZ) {
            return entry.value;
        }
        V value = this.loader.load(cellX, cellZ);
        this.entries.set(index, new Entry<>(cellX, cellZ, value));
        return value;
    }
}

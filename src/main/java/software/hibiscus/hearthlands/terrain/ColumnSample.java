/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/**
 * The terrain of one column.
 *
 * @param height     Y of the topmost solid block
 * @param waterLevel Y of the topmost water block, or {@link #NO_WATER}
 * @param waterType  water body type, {@link WaterType#NONE} on land
 * @param surface    surface material
 */
public record ColumnSample(int height, int waterLevel, WaterType waterType, SurfaceKind surface) {
    public static final int NO_WATER = Integer.MIN_VALUE;

    public boolean hasWater() {
        return this.waterType != WaterType.NONE;
    }

    /** Y of the topmost solid-or-water block. */
    public int surfaceY() {
        return this.hasWater() ? this.waterLevel : this.height;
    }
}

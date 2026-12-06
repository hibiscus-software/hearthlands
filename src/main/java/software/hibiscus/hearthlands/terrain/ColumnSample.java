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
 * @param waterLevel Y of the topmost still water block, or {@link #NO_WATER}
 * @param waterType  water body type, {@link WaterType#NONE} on land
 * @param surface    surface material
 * @param step       the column's part in a level step, if any
 * @param flow       amount of the top water block: {@link #SOURCE} for a source, 1 to 7 for the flowing
 *                   water of a {@link StepRole#RAMP}
 */
public record ColumnSample(int height, int waterLevel, WaterType waterType, SurfaceKind surface, StepRole step, int flow) {
    public static final int NO_WATER = Integer.MIN_VALUE;
    /** Fluid amount of a source block. */
    public static final int SOURCE = 8;

    public ColumnSample(int height, int waterLevel, WaterType waterType, SurfaceKind surface) {
        this(height, waterLevel, waterType, surface, StepRole.NONE, SOURCE);
    }

    public boolean hasWater() {
        return this.waterType != WaterType.NONE;
    }

    /** Y of the topmost solid-or-water block. */
    public int surfaceY() {
        return this.hasWater() ? this.waterLevel : this.height;
    }
}

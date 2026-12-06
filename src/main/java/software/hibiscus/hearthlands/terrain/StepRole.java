/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/**
 * A water column's part in a step between two water levels.
 *
 * <p>The upper reach ends in a {@link #RAMP}: over its last seven rows the
 * top water block is flowing water, its amount falling by one per row from
 * 7 down to 1 next to the lower reach. That is exactly how vanilla water
 * settles, so it stays put, and the surface slopes down over the rows
 * instead of standing a block above the lower water.
 */
public enum StepRole {
    NONE,
    RAMP
}

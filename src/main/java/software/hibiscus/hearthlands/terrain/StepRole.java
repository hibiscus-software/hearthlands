/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/**
 * A water column's part in a step between two water levels.
 *
 * <p>The last row of the upper reach is the {@link #SILL}: its bed is raised
 * so the water is one block deep. The first row of the lower reach is the
 * {@link #DROP}: its bed sits a block below every lower neighbour's, it holds
 * falling (not source) water, and on top of it, at the upper level, lies the
 * thin overflow from the sill. Water above non-source water neither spreads
 * sideways nor turns into a source, so the overflow stays in that one row.
 */
public enum StepRole {
    NONE,
    SILL,
    DROP
}

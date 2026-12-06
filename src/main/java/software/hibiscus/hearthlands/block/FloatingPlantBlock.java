/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import net.minecraft.world.level.block.LilyPadBlock;

/**
 * Plant that floats on a water source like a lily pad (water lilies, duckweed, floating pondweed).
 * It occupies the air block directly above the water source; its model reaches down into the water.
 * No state properties. Survives only while the block below is a water source (or ice) with no fluid
 * above it.
 */
public class FloatingPlantBlock extends LilyPadBlock {
    public FloatingPlantBlock(Properties properties) {
        super(properties);
    }
}

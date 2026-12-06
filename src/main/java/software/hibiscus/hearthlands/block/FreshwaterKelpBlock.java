/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.KelpBlock;

/**
 * Growing head of freshwater kelp; behaves like vanilla kelp. State: {@code age} 0-25 (inherited).
 * A column is {@link ModBlocks#FRESHWATER_KELP_PLANT} blocks topped by one of these, all in water
 * sources.
 */
public class FreshwaterKelpBlock extends KelpBlock {
    public FreshwaterKelpBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected Block getBodyBlock() {
        return ModBlocks.FRESHWATER_KELP_PLANT.get();
    }
}

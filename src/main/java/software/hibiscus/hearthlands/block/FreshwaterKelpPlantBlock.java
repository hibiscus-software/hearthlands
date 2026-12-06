/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import net.minecraft.world.level.block.GrowingPlantHeadBlock;
import net.minecraft.world.level.block.KelpPlantBlock;

/** Stalk of freshwater kelp, below a {@link FreshwaterKelpBlock} head. No state properties. */
public class FreshwaterKelpPlantBlock extends KelpPlantBlock {
    public FreshwaterKelpPlantBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected GrowingPlantHeadBlock getHeadBlock() {
        return ModBlocks.FRESHWATER_KELP.get();
    }
}

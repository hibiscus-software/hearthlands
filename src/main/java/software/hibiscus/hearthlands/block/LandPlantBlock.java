/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * One-block meadow grass or wildflower. It stands on the ground in its tag and
 * has no collision; the outline follows the model and its random offset.
 */
public class LandPlantBlock extends VegetationBlock {
    private final TagKey<Block> ground;
    private final VoxelShape shape;

    public LandPlantBlock(TagKey<Block> ground, VoxelShape shape, Properties properties) {
        super(properties);
        this.ground = ground;
        this.shape = shape;
    }

    @Override
    protected boolean mayPlaceOn(BlockState state, BlockGetter level, BlockPos pos) {
        return state.is(this.ground);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return this.shape.move(state.getOffset(pos));
    }
}

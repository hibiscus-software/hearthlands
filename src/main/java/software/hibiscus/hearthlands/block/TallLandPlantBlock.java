/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Two-block meadow grass or wildflower (bluestem, lupines, ...). Behaves like a
 * vanilla double plant: both halves break together and only the lower half
 * drops. To place one in world generation use {@link DoublePlantBlock#placeAt}.
 */
public class TallLandPlantBlock extends DoublePlantBlock {
    private static final VoxelShape LOWER = Block.column(12.0, 0.0, 16.0);
    private static final VoxelShape UPPER = Block.column(12.0, 0.0, 14.0);

    public TallLandPlantBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected boolean mayPlaceOn(BlockState state, BlockGetter level, BlockPos pos) {
        return state.is(ModBlockTags.MEADOW_PLANT_GROUND);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return (state.getValue(HALF) == DoubleBlockHalf.LOWER ? LOWER : UPPER).move(state.getOffset(pos));
    }
}

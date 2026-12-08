/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * Cattails and bulrush: a {@link MarginPlantBlock} whose two halves share a {@link #GROWTH} look (open, upright,
 * swept or full), so the lower leaves match the heads above them.
 */
public class GrowthMarginPlantBlock extends MarginPlantBlock {
    public static final IntegerProperty GROWTH = IntegerProperty.create("growth", 0, 3);

    public GrowthMarginPlantBlock(Properties properties) {
        super(properties);
    }

    /** {@return the state for one half, with the given water and look} */
    public BlockState state(DoubleBlockHalf half, boolean waterlogged, int growth) {
        return this.state(half, waterlogged).setValue(GROWTH, growth);
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        return state == null ? null : state.setValue(GROWTH, context.getLevel().getRandom().nextInt(4));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity by, ItemStack itemStack) {
        BlockPos above = pos.above();
        level.setBlockAndUpdate(above, this.state(DoubleBlockHalf.UPPER, level.isWaterAt(above), state.getValue(GROWTH)));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(GROWTH);
    }
}

/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

/**
 * Three-block-tall waterside plant (common reed). The lower part may be waterlogged. Breaking any
 * part breaks the whole plant; only the lower part drops the item.
 *
 * <p>States: {@link #PART} lower/middle/upper and {@link #WATERLOGGED}. A short plant is two blocks
 * tall: the upper part stands right on the lower part. To place one in world
 * generation use {@link #placeAt}.
 */
public class TallMarginPlantBlock extends VegetationBlock implements SimpleWaterloggedBlock {
    public static final EnumProperty<TriplePart> PART = EnumProperty.create("part", TriplePart.class);
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;

    public TallMarginPlantBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(PART, TriplePart.LOWER).setValue(WATERLOGGED, false));
    }

    /** {@return the state for one part, with the given water} */
    public BlockState state(TriplePart part, boolean waterlogged) {
        return this.defaultBlockState().setValue(PART, part).setValue(WATERLOGGED, waterlogged);
    }

    /**
     * Places all three parts upwards from {@code lowerPos}, each waterlogged if there is water at its
     * position. The caller checks that the ground is valid and that the two blocks above are free.
     */
    public static void placeAt(LevelAccessor level, BlockState state, BlockPos lowerPos, @Block.UpdateFlags int updateFlags) {
        for (TriplePart part : TriplePart.values()) {
            BlockPos pos = lowerPos.above(part.offset());
            level.setBlock(pos, state.setValue(PART, part).setValue(WATERLOGGED, level.isWaterAt(pos)), updateFlags);
        }
    }

    @Override
    protected boolean mayPlaceOn(BlockState state, BlockGetter level, BlockPos pos) {
        return state.is(ModBlockTags.SHORE_PLANT_GROUND);
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockPos pos = context.getClickedPos();
        Level level = context.getLevel();
        if (pos.getY() + 2 > level.getMaxY()
            || !level.getFluidState(pos.above()).isEmpty()
            || !level.getBlockState(pos.above()).canBeReplaced(context)
            || !level.getBlockState(pos.above(2)).canBeReplaced(context)) {
            return null;
        }
        return this.defaultBlockState().setValue(WATERLOGGED, level.getFluidState(pos).isSourceOfType(Fluids.WATER));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity by, ItemStack itemStack) {
        BlockPos middle = pos.above();
        BlockPos upper = pos.above(2);
        level.setBlockAndUpdate(middle, state.setValue(PART, TriplePart.MIDDLE).setValue(WATERLOGGED, level.isWaterAt(middle)));
        level.setBlockAndUpdate(upper, state.setValue(PART, TriplePart.UPPER).setValue(WATERLOGGED, level.isWaterAt(upper)));
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        TriplePart part = state.getValue(PART);
        if (part == TriplePart.LOWER) {
            return super.canSurvive(state, level, pos);
        }
        BlockState below = level.getBlockState(pos.below());
        if (!below.is(this)) {
            return false;
        }
        TriplePart under = below.getValue(PART);
        // The upper part may stand on the middle part, or right on the lower part of a short plant.
        return part == TriplePart.UPPER ? under != TriplePart.UPPER : under == TriplePart.LOWER;
    }

    @Override
    protected BlockState updateShape(
        BlockState state,
        LevelReader level,
        ScheduledTickAccess ticks,
        BlockPos pos,
        Direction directionToNeighbour,
        BlockPos neighbourPos,
        BlockState neighbourState,
        RandomSource random
    ) {
        if (state.getValue(WATERLOGGED)) {
            ticks.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        }
        TriplePart part = state.getValue(PART);
        if (directionToNeighbour == Direction.UP && part != TriplePart.UPPER) {
            boolean intact = neighbourState.is(this) && neighbourState.getValue(PART).offset() > part.offset();
            if (!intact) {
                return Blocks.AIR.defaultBlockState();
            }
        }
        // VegetationBlock removes the plant when it can no longer survive (ground or part below gone).
        return super.updateShape(state, level, ticks, pos, directionToNeighbour, neighbourPos, neighbourState, random);
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && player.preventsBlockDrops()) {
            // Creative: remove the lower part first so the cascade does not drop the item.
            TriplePart part = state.getValue(PART);
            if (part != TriplePart.LOWER) {
                BlockPos lowerPos = pos.below();
                if (!level.getBlockState(lowerPos).is(this) || level.getBlockState(lowerPos).getValue(PART) != TriplePart.LOWER) {
                    lowerPos = pos.below(part.offset());
                }
                BlockState lower = level.getBlockState(lowerPos);
                if (lower.is(this) && lower.getValue(PART) == TriplePart.LOWER) {
                    BlockState replacement = lower.getFluidState().is(Fluids.WATER) ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState();
                    level.setBlock(lowerPos, replacement, Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
                    level.levelEvent(player, 2001, lowerPos, Block.getId(lower));
                }
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    protected long getSeed(BlockState state, BlockPos pos) {
        // The same for every part of a plant, whether it is two or three blocks tall.
        return Mth.getSeed(pos.getX(), 0, pos.getZ());
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PART, WATERLOGGED);
    }
}

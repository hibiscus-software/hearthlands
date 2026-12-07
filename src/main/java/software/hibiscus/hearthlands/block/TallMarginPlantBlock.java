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
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

/**
 * Two- to four-block-tall waterside plant (common reed). The lower segment may be waterlogged.
 * Breaking any segment breaks the whole plant; only the lower segment drops the item.
 *
 * <p>States: {@link #HEIGHT} 2-4 blocks, {@link #SEGMENT} 0 (bottom) to height - 1, a shared
 * {@link #GROWTH} look (open, upright, leaning or full) and {@link #WATERLOGGED}. Every segment of a
 * plant carries the same height and growth. To place one in world generation use {@link #placeAt}.
 */
public class TallMarginPlantBlock extends VegetationBlock implements SimpleWaterloggedBlock {
    public static final int MIN_HEIGHT = 2;
    public static final int MAX_HEIGHT = 4;
    public static final IntegerProperty HEIGHT = IntegerProperty.create("height", MIN_HEIGHT, MAX_HEIGHT);
    public static final IntegerProperty SEGMENT = IntegerProperty.create("segment", 0, MAX_HEIGHT - 1);
    public static final IntegerProperty GROWTH = IntegerProperty.create("growth", 0, 3);
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;

    public TallMarginPlantBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(
            this.stateDefinition.any().setValue(HEIGHT, 3).setValue(SEGMENT, 0).setValue(GROWTH, 0).setValue(WATERLOGGED, false)
        );
    }

    /** {@return the state for one segment of a plant, with the given water} */
    public BlockState state(int height, int segment, int growth, boolean waterlogged) {
        return this.defaultBlockState().setValue(HEIGHT, height).setValue(SEGMENT, segment).setValue(GROWTH, growth).setValue(WATERLOGGED, waterlogged);
    }

    /**
     * Places every segment upwards from {@code lowerPos}, each waterlogged if there is water at its
     * position. The caller checks that the ground is valid and that the blocks above are free.
     */
    public void placeAt(LevelAccessor level, BlockPos lowerPos, int height, int growth, @Block.UpdateFlags int updateFlags) {
        for (int segment = 0; segment < height; segment++) {
            BlockPos pos = lowerPos.above(segment);
            level.setBlock(pos, this.state(height, segment, growth, level.isWaterAt(pos)), updateFlags);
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
        RandomSource random = level.getRandom();
        // Pick a height, then shrink it to the free space above (at least two blocks, out of the water).
        int height = MIN_HEIGHT + random.nextInt(MAX_HEIGHT - MIN_HEIGHT + 1);
        for (int up = 1; up < height; up++) {
            BlockPos above = pos.above(up);
            if (above.getY() > level.getMaxY() || !level.getFluidState(above).isEmpty() || !level.getBlockState(above).canBeReplaced(context)) {
                if (up < MIN_HEIGHT) {
                    return null;
                }
                height = up;
                break;
            }
        }
        return this.state(height, 0, random.nextInt(4), level.getFluidState(pos).isSourceOfType(Fluids.WATER));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity by, ItemStack itemStack) {
        int height = state.getValue(HEIGHT);
        int growth = state.getValue(GROWTH);
        for (int segment = 1; segment < height; segment++) {
            BlockPos above = pos.above(segment);
            level.setBlockAndUpdate(above, this.state(height, segment, growth, level.isWaterAt(above)));
        }
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        int segment = state.getValue(SEGMENT);
        if (segment >= state.getValue(HEIGHT)) {
            return false;
        }
        if (segment == 0) {
            return super.canSurvive(state, level, pos);
        }
        BlockState below = level.getBlockState(pos.below());
        return below.is(this) && below.getValue(HEIGHT).equals(state.getValue(HEIGHT)) && below.getValue(SEGMENT) == segment - 1;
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
        int segment = state.getValue(SEGMENT);
        if (directionToNeighbour == Direction.UP && segment < state.getValue(HEIGHT) - 1) {
            boolean intact = neighbourState.is(this)
                && neighbourState.getValue(HEIGHT).equals(state.getValue(HEIGHT))
                && neighbourState.getValue(SEGMENT) == segment + 1;
            if (!intact) {
                return Blocks.AIR.defaultBlockState();
            }
        }
        // VegetationBlock removes the plant when it can no longer survive (ground or segment below gone).
        return super.updateShape(state, level, ticks, pos, directionToNeighbour, neighbourPos, neighbourState, random);
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && player.preventsBlockDrops()) {
            // Creative: remove the lower segment first so the cascade does not drop the item.
            int segment = state.getValue(SEGMENT);
            if (segment != 0) {
                BlockPos lowerPos = pos.below(segment);
                BlockState lower = level.getBlockState(lowerPos);
                if (lower.is(this) && lower.getValue(SEGMENT) == 0) {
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
        // The same for every segment of a plant, so the XZ offset lines them up.
        return Mth.getSeed(pos.getX(), 0, pos.getZ());
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(HEIGHT, SEGMENT, GROWTH, WATERLOGGED);
    }
}

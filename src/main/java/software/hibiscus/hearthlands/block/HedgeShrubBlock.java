/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A hedge piece (blackthorn). Each side joins a neighbouring piece of the
 * same hedge, ripe, harvested or growing, the way a fence joins fences, and
 * the joins update when a neighbour comes or goes. Thorny: it slows
 * anything walking through it.
 */
public class HedgeShrubBlock extends ShrubBlock {
    public static final BooleanProperty NORTH = PipeBlock.NORTH;
    public static final BooleanProperty EAST = PipeBlock.EAST;
    public static final BooleanProperty SOUTH = PipeBlock.SOUTH;
    public static final BooleanProperty WEST = PipeBlock.WEST;
    private static final Map<Direction, BooleanProperty> SIDES = Map.of(
        Direction.NORTH, NORTH, Direction.EAST, EAST, Direction.SOUTH, SOUTH, Direction.WEST, WEST
    );

    private static final VoxelShape CENTER = Block.column(10.0, 0.0, 16.0);
    private static final Map<Direction, VoxelShape> ARMS = Map.of(
        Direction.NORTH, Block.box(5.0, 0.0, 0.0, 11.0, 16.0, 3.0),
        Direction.SOUTH, Block.box(5.0, 0.0, 13.0, 11.0, 16.0, 16.0),
        Direction.WEST, Block.box(0.0, 0.0, 5.0, 3.0, 16.0, 11.0),
        Direction.EAST, Block.box(13.0, 0.0, 5.0, 16.0, 16.0, 11.0)
    );

    private final Function<BlockState, VoxelShape> shapes;

    public HedgeShrubBlock(@Nullable Supplier<? extends Block> next, @Nullable ResourceKey<LootTable> harvest, Properties properties) {
        super(CENTER, true, next, harvest, properties);
        this.registerDefaultState(
            this.stateDefinition.any().setValue(NORTH, false).setValue(EAST, false).setValue(SOUTH, false).setValue(WEST, false)
        );
        this.shapes = this.getShapeForEachState(state -> {
            VoxelShape shape = CENTER;
            for (Map.Entry<Direction, BooleanProperty> side : SIDES.entrySet()) {
                if (state.getValue(side.getValue())) {
                    shape = Shapes.or(shape, ARMS.get(side.getKey()));
                }
            }
            return shape;
        });
    }

    /** The joins property for a horizontal side. */
    public static BooleanProperty side(Direction direction) {
        return SIDES.get(direction);
    }

    /** {@return the state joined on exactly the given sides} */
    public BlockState joined(boolean north, boolean east, boolean south, boolean west) {
        return this.defaultBlockState().setValue(NORTH, north).setValue(EAST, east).setValue(SOUTH, south).setValue(WEST, west);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = this.defaultBlockState();
        for (Map.Entry<Direction, BooleanProperty> side : SIDES.entrySet()) {
            BlockPos neighbour = context.getClickedPos().relative(side.getKey());
            state = state.setValue(side.getValue(), joins(context.getLevel().getBlockState(neighbour)));
        }
        return state;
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
        BlockState updated = super.updateShape(state, level, ticks, pos, directionToNeighbour, neighbourPos, neighbourState, random);
        if (updated.is(this) && directionToNeighbour.getAxis().isHorizontal()) {
            return updated.setValue(SIDES.get(directionToNeighbour), joins(neighbourState));
        }
        return updated;
    }

    /** Hedge pieces join any other hedge piece, whatever its stage. */
    private static boolean joins(BlockState neighbour) {
        return neighbour.getBlock() instanceof HedgeShrubBlock;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return this.shapes.apply(state);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(NORTH, EAST, SOUTH, WEST);
    }
}

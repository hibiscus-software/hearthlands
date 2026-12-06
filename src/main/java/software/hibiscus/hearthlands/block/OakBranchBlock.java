/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import java.util.Map;
import java.util.function.Function;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * An oak branch: a square bar of bark, 8 pixels thick or 4, with an arm
 * toward each side that holds oak wood or another branch (the
 * {@code hearthlands:branch_connectable} tag; never leaves). Not a wall or
 * fence. The arms update when a neighbour changes, and turn and flip with
 * the block when a template is rotated or mirrored.
 */
public class OakBranchBlock extends Block {
    private static final Map<Direction, BooleanProperty> SIDES = PipeBlock.PROPERTY_BY_DIRECTION;

    private final Function<BlockState, VoxelShape> shapes;

    /**
     * @param diameter thickness in pixels: 8 for a thick branch, 4 for a thin one
     */
    public OakBranchBlock(int diameter, Properties properties) {
        super(properties);
        if (diameter != 4 && diameter != 8) {
            throw new IllegalArgumentException("Branch diameter must be 4 or 8");
        }
        BlockState state = this.stateDefinition.any();
        for (BooleanProperty side : SIDES.values()) {
            state = state.setValue(side, false);
        }
        this.registerDefaultState(state);
        double lo = (16 - diameter) / 2.0;
        double hi = 16 - lo;
        this.shapes = this.getShapeForEachState(s -> {
            VoxelShape shape = Block.box(lo, lo, lo, hi, hi, hi);
            for (Map.Entry<Direction, BooleanProperty> side : SIDES.entrySet()) {
                if (!s.getValue(side.getValue())) {
                    continue;
                }
                VoxelShape arm = switch (side.getKey()) {
                    case DOWN -> Block.box(lo, 0, lo, hi, lo, hi);
                    case UP -> Block.box(lo, hi, lo, hi, 16, hi);
                    case NORTH -> Block.box(lo, lo, 0, hi, hi, lo);
                    case SOUTH -> Block.box(lo, lo, hi, hi, hi, 16);
                    case WEST -> Block.box(0, lo, lo, lo, hi, hi);
                    case EAST -> Block.box(hi, lo, lo, 16, hi, hi);
                };
                shape = Shapes.or(shape, arm);
            }
            return shape.optimize();
        });
    }

    /** Branches join oak logs, all-bark wood and other branches. */
    public static boolean joins(BlockState neighbour) {
        return neighbour.is(ModBlockTags.BRANCH_CONNECTABLE);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = this.defaultBlockState();
        for (Map.Entry<Direction, BooleanProperty> side : SIDES.entrySet()) {
            state = state.setValue(side.getValue(), joins(context.getLevel().getBlockState(context.getClickedPos().relative(side.getKey()))));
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
        return state.setValue(SIDES.get(directionToNeighbour), joins(neighbourState));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return this.shapes.apply(state);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        BlockState result = state;
        for (Map.Entry<Direction, BooleanProperty> side : SIDES.entrySet()) {
            result = result.setValue(SIDES.get(rotation.rotate(side.getKey())), state.getValue(side.getValue()));
        }
        return result;
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        BlockState result = state;
        for (Map.Entry<Direction, BooleanProperty> side : SIDES.entrySet()) {
            result = result.setValue(SIDES.get(mirror.mirror(side.getKey())), state.getValue(side.getValue()));
        }
        return result;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(SIDES.values().toArray(new BooleanProperty[0]));
    }
}

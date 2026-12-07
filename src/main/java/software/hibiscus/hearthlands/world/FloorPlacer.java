/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeafLitterBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import software.hibiscus.hearthlands.block.BracketFungusBlock;
import software.hibiscus.hearthlands.block.LandPlantBlock;
import software.hibiscus.hearthlands.block.ModBlockTags;
import software.hibiscus.hearthlands.block.ModBlocks;
import software.hibiscus.hearthlands.terrain.ForestFloor;

/**
 * Places the forest floor {@link ForestFloor} picks for a chunk, after the
 * trees. Ground scatter goes only on floor ground (grass, sparse grass, dirt,
 * coarse and rooted dirt), into air or over a short grass; litter, twigs,
 * acorns and honey fungus also over a low flower. Tall plants and shrubs win.
 * Bracket fungus goes only into air.
 */
final class FloorPlacer {
    private static final int FLAGS = Block.UPDATE_CLIENTS;
    private static final Direction[] FACINGS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private FloorPlacer() {
    }

    static void place(WorldGenLevel level, ForestFloor.Floor floor) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (ForestFloor.Scatter s : floor.ground()) {
            if (s == null) {
                continue;
            }
            pos.set(s.x(), s.y(), s.z());
            if (!level.getBlockState(pos.below()).is(ModBlockTags.FOREST_FLOOR_GROUND)) {
                continue;
            }
            BlockState there = level.getBlockState(pos);
            boolean mushroom = s.kind() != ForestFloor.Kind.LITTER && s.kind() != ForestFloor.Kind.TWIGS && s.kind() != ForestFloor.Kind.ACORNS
                && s.kind() != ForestFloor.Kind.HONEY_FUNGUS;
            if (!there.isAir() && !(mushroom ? shortGrass(there) : lowPlant(there))) {
                continue;
            }
            level.setBlock(pos, state(s), FLAGS);
        }
        for (ForestFloor.Scatter s : floor.brackets()) {
            pos.set(s.x(), s.y(), s.z());
            if (level.getBlockState(pos).isAir()) {
                level.setBlock(pos, ModBlocks.BRACKET_FUNGUS.get().defaultBlockState().setValue(BracketFungusBlock.FACING, FACINGS[s.facing()]), FLAGS);
            }
        }
    }

    private static BlockState state(ForestFloor.Scatter s) {
        return switch (s.kind()) {
            case LITTER -> Blocks.LEAF_LITTER.defaultBlockState()
                .setValue(LeafLitterBlock.FACING, FACINGS[s.facing()])
                .setValue(BlockStateProperties.SEGMENT_AMOUNT, s.amount());
            case TWIGS -> ModBlocks.FALLEN_TWIGS.get(s.wood().ordinal()).get(s.amount()).get().defaultBlockState();
            case ACORNS -> ModBlocks.FALLEN_ACORNS.get(s.amount() - 1).get().defaultBlockState();
            case FIELD_MUSHROOM -> ModBlocks.FIELD_MUSHROOM.get().defaultBlockState();
            case PUFFBALL -> ModBlocks.PUFFBALL.get().defaultBlockState();
            case SHAGGY_INK_CAP -> ModBlocks.SHAGGY_INK_CAP.get().defaultBlockState();
            case HONEY_FUNGUS -> ModBlocks.HONEY_FUNGUS.get().defaultBlockState();
            case BRACKET_FUNGUS -> throw new IllegalArgumentException("bracket fungus is not ground scatter");
        };
    }

    /** Short grasses: ours and vanilla's. */
    private static boolean shortGrass(BlockState state) {
        return state.is(Blocks.SHORT_GRASS) || state.is(ModBlocks.RYEGRASS.get()) || state.is(ModBlocks.FESCUE.get())
            || state.is(ModBlocks.FOXTAIL.get()) || state.is(ModBlocks.SEDGE_TUFT.get());
    }

    /** One-tall grasses and low flowers. */
    private static boolean lowPlant(BlockState state) {
        return state.is(Blocks.SHORT_GRASS) || state.getBlock() instanceof LandPlantBlock;
    }
}

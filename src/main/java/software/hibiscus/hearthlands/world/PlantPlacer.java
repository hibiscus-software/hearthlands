/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.GrowingPlantHeadBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.material.Fluids;
import software.hibiscus.hearthlands.block.MarginPlantBlock;
import software.hibiscus.hearthlands.block.ModBlocks;
import software.hibiscus.hearthlands.block.TallMarginPlantBlock;
import software.hibiscus.hearthlands.block.TriplePart;
import software.hibiscus.hearthlands.terrain.AquaticPlants;

/**
 * Places the plants {@link AquaticPlants} picks for a chunk, in the
 * decoration stage. Each block goes only where the world still holds what
 * the terrain put there (water or air), and only if the plant can survive.
 */
final class PlantPlacer {
    private static final int FLAGS = Block.UPDATE_CLIENTS;

    private PlantPlacer() {
    }

    static void place(WorldGenLevel level, AquaticPlants plants, int x0, int z0) {
        AquaticPlants.Plant[] area = plants.area(x0, z0, 16, 16);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                AquaticPlants.Plant plant = area[dz * 16 + dx];
                if (plant != null) {
                    place(level, plant, pos.set(x0 + dx, plant.y(), z0 + dz));
                }
            }
        }
    }

    private static void place(WorldGenLevel level, AquaticPlants.Plant plant, BlockPos.MutableBlockPos pos) {
        BlockPos base = pos.immutable();
        boolean wet = isWaterSource(level, base);
        switch (plant.kind().form()) {
            case MARGIN -> {
                MarginPlantBlock block = margin(plant);
                BlockState lower = block.state(DoubleBlockHalf.LOWER, wet);
                if ((wet || level.isEmptyBlock(base)) && level.isEmptyBlock(base.above()) && lower.canSurvive(level, base)) {
                    level.setBlock(base, lower, FLAGS);
                    level.setBlock(base.above(), block.state(DoubleBlockHalf.UPPER, false), FLAGS);
                }
            }
            case TALL_MARGIN -> {
                TallMarginPlantBlock block = ModBlocks.COMMON_REED.get();
                BlockState lower = block.state(TriplePart.LOWER, wet);
                boolean tall = plant.size() >= 3;
                if ((wet || level.isEmptyBlock(base)) && level.isEmptyBlock(base.above()) && (!tall || level.isEmptyBlock(base.above(2)))
                    && lower.canSurvive(level, base)) {
                    level.setBlock(base, lower, FLAGS);
                    if (tall) {
                        level.setBlock(base.above(), block.state(TriplePart.MIDDLE, false), FLAGS);
                    }
                    // A short reed is two blocks: the upper part right on the lower one.
                    level.setBlock(base.above(tall ? 2 : 1), block.state(TriplePart.UPPER, false), FLAGS);
                }
            }
            case SURFACE -> {
                BlockState state = surface(plant).defaultBlockState();
                if (level.isEmptyBlock(base) && isWaterSource(level, base.below()) && state.canSurvive(level, base)) {
                    level.setBlock(base, state, FLAGS);
                }
            }
            case SUBMERGED -> {
                BlockState state = submerged(plant).defaultBlockState();
                if (wet && state.canSurvive(level, base)) {
                    level.setBlock(base, state, FLAGS);
                }
            }
            case BED -> {
                BlockState state = ModBlocks.ALGAE_COVERED_STONES.get().state(true);
                if (wet && state.canSurvive(level, base)) {
                    level.setBlock(base, state, FLAGS);
                }
            }
            case KELP -> {
                for (int i = 0; i < plant.size(); i++) {
                    if (!isWaterSource(level, base.above(i + 1)) || !isWaterSource(level, base.above(i))) {
                        return;
                    }
                }
                for (int i = 0; i < plant.size(); i++) {
                    BlockState state = i == plant.size() - 1
                        ? ModBlocks.FRESHWATER_KELP.get().defaultBlockState().setValue(GrowingPlantHeadBlock.AGE, GrowingPlantHeadBlock.MAX_AGE)
                        : ModBlocks.FRESHWATER_KELP_PLANT.get().defaultBlockState();
                    level.setBlock(base.above(i), state, FLAGS);
                }
            }
        }
    }

    private static boolean isWaterSource(WorldGenLevel level, BlockPos pos) {
        return level.getFluidState(pos).isSourceOfType(Fluids.WATER) && level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.WATER);
    }

    private static MarginPlantBlock margin(AquaticPlants.Plant plant) {
        return switch (plant.kind()) {
            case CATTAILS -> ModBlocks.CATTAILS.get();
            case BULRUSH -> ModBlocks.BULRUSH.get();
            case ARROWHEAD -> ModBlocks.ARROWHEAD.get();
            case PICKERELWEED -> ModBlocks.PICKERELWEED.get();
            case MARSH_MARIGOLD -> ModBlocks.MARSH_MARIGOLD.get();
            default -> ModBlocks.WATERCRESS.get();
        };
    }

    private static Block surface(AquaticPlants.Plant plant) {
        return switch (plant.kind()) {
            case WHITE_WATER_LILY -> ModBlocks.WHITE_WATER_LILY.get();
            case PINK_WATER_LILY -> ModBlocks.PINK_WATER_LILY.get();
            case PURPLE_WATER_LILY -> ModBlocks.PURPLE_WATER_LILY.get();
            case DUCKWEED -> ModBlocks.DUCKWEED.get();
            default -> ModBlocks.FLOATING_PONDWEED.get();
        };
    }

    private static Block submerged(AquaticPlants.Plant plant) {
        return switch (plant.kind()) {
            case EELGRASS -> ModBlocks.EELGRASS.get();
            case HORNWORT -> ModBlocks.HORNWORT.get();
            default -> ModBlocks.WATERWEED.get();
        };
    }
}

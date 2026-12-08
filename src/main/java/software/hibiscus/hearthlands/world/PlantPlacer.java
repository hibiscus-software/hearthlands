/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.world;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.GrowingPlantHeadBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.material.Fluids;
import software.hibiscus.hearthlands.Hearthlands;
import software.hibiscus.hearthlands.block.GrowthMarginPlantBlock;
import software.hibiscus.hearthlands.block.HedgeShrubBlock;
import software.hibiscus.hearthlands.block.MarginPlantBlock;
import software.hibiscus.hearthlands.block.ModBlocks;
import software.hibiscus.hearthlands.block.TallMarginPlantBlock;
import software.hibiscus.hearthlands.terrain.AquaticPlants;
import software.hibiscus.hearthlands.terrain.LandPlantKind;
import software.hibiscus.hearthlands.terrain.LandPlants;

/**
 * Places the plants {@link AquaticPlants} and {@link LandPlants} pick for a
 * chunk, in the decoration stage. Each block goes only where the world still holds what
 * the terrain put there (water or air), and only if the plant can survive.
 */
final class PlantPlacer {
    private static final int FLAGS = Block.UPDATE_CLIENTS;

    private PlantPlacer() {
    }

    /** Places a chunk's plants; returns them with the column samples they were picked from. */
    static LandPlants.Decoration place(WorldGenLevel level, LandPlants plants, int x0, int z0) {
        LandPlants.Decoration decoration = plants.decorate(x0, z0, 16, 16);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                AquaticPlants.Plant plant = decoration.aquatic()[dz * 16 + dx];
                if (plant != null) {
                    place(level, plant, pos.set(x0 + dx, plant.y(), z0 + dz));
                }
                LandPlants.Plant land = decoration.land()[dz * 16 + dx];
                if (land != null) {
                    placeLand(level, land, pos.set(x0 + dx, land.y(), z0 + dz).immutable());
                }
            }
        }
        return decoration;
    }

    /** Blocks of the land plants, by kind: each block has the kind's name. */
    private static final Map<LandPlantKind, Block> LAND_BLOCKS = new EnumMap<>(LandPlantKind.class);

    private static Block landBlock(LandPlantKind kind) {
        Block block = LAND_BLOCKS.get(kind);
        if (block == null) {
            block = BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath(Hearthlands.MODID, kind.name().toLowerCase(Locale.ROOT)));
            LAND_BLOCKS.put(kind, block);
        }
        return block;
    }

    /** A land plant goes on the ground the terrain put there, into air, only if it can survive. */
    private static void placeLand(WorldGenLevel level, LandPlants.Plant plant, BlockPos base) {
        Block block = landBlock(plant.kind());
        if (!level.isEmptyBlock(base)) {
            return;
        }
        if (plant.kind().height() == 2) {
            BlockState lower = block.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.LOWER);
            if (level.isEmptyBlock(base.above()) && lower.canSurvive(level, base)) {
                DoublePlantBlock.placeAt(level, lower, base, FLAGS);
            }
            return;
        }
        BlockState state = block instanceof HedgeShrubBlock hedge
            ? hedge.joined(
                (plant.joins() & LandPlants.NORTH) != 0,
                (plant.joins() & LandPlants.EAST) != 0,
                (plant.joins() & LandPlants.SOUTH) != 0,
                (plant.joins() & LandPlants.WEST) != 0
            )
            : block.defaultBlockState();
        if (state.canSurvive(level, base)) {
            level.setBlock(base, state, FLAGS);
        }
    }

    private static void place(WorldGenLevel level, AquaticPlants.Plant plant, BlockPos.MutableBlockPos pos) {
        BlockPos base = pos.immutable();
        boolean wet = isWaterSource(level, base);
        switch (plant.kind().form()) {
            case MARGIN -> {
                MarginPlantBlock block = margin(plant);
                BlockState lower = block.state(DoubleBlockHalf.LOWER, wet);
                BlockState upper = block.state(DoubleBlockHalf.UPPER, false);
                if (block instanceof GrowthMarginPlantBlock) {
                    int growth = growth(base);
                    lower = lower.setValue(GrowthMarginPlantBlock.GROWTH, growth);
                    upper = upper.setValue(GrowthMarginPlantBlock.GROWTH, growth);
                }
                if ((wet || level.isEmptyBlock(base)) && level.isEmptyBlock(base.above()) && lower.canSurvive(level, base)) {
                    level.setBlock(base, lower, FLAGS);
                    level.setBlock(base.above(), upper, FLAGS);
                }
            }
            case TALL_MARGIN -> {
                TallMarginPlantBlock block = ModBlocks.COMMON_REED.get();
                int height = Math.clamp(plant.size(), TallMarginPlantBlock.MIN_HEIGHT, TallMarginPlantBlock.MAX_HEIGHT);
                int growth = growth(base);
                BlockState lower = block.state(height, 0, growth, wet);
                if (!(wet || level.isEmptyBlock(base)) || !lower.canSurvive(level, base)) {
                    return;
                }
                for (int up = 1; up < height; up++) {
                    if (!level.isEmptyBlock(base.above(up))) {
                        return;
                    }
                }
                level.setBlock(base, lower, FLAGS);
                for (int segment = 1; segment < height; segment++) {
                    level.setBlock(base.above(segment), block.state(height, segment, growth, false), FLAGS);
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

    /** {@return the shared look (0-3) of the cattails, bulrush or reed standing at {@code base}, fixed by its position} */
    private static int growth(BlockPos base) {
        return (int) (Mth.getSeed(base.getX(), 0x6A, base.getZ()) >>> 20) & 3;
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

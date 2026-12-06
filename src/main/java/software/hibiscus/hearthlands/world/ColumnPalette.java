/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.world;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;

import software.hibiscus.hearthlands.terrain.ColumnSample;
import software.hibiscus.hearthlands.terrain.StepRole;
import software.hibiscus.hearthlands.terrain.SurfaceKind;
import software.hibiscus.hearthlands.terrain.TerrainSettings;
import software.hibiscus.hearthlands.terrain.noise.Hashing;

/**
 * Turns a {@link ColumnSample} into blocks. Used by both chunk generation and
 * {@code getBaseColumn}, so they always agree. Randomness (bedrock, deepslate
 * blend, dirt depth) is hashed from the seed and position, never shared state.
 */
final class ColumnPalette {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState BEDROCK = Blocks.BEDROCK.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState DEEPSLATE = Blocks.DEEPSLATE.defaultBlockState();
    private static final BlockState DIRT = Blocks.DIRT.defaultBlockState();
    private static final BlockState GRASS = Blocks.GRASS_BLOCK.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState SAND = Blocks.SAND.defaultBlockState();
    private static final BlockState CLAY = Blocks.CLAY.defaultBlockState();
    private static final BlockState MUD = Blocks.MUD.defaultBlockState();
    static final BlockState WATER = Blocks.WATER.defaultBlockState();
    /** Falling water (not a source), as it settles in a step's drop row. */
    static final BlockState FALLING_WATER = Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 8);
    /** The thin overflow from a sill, one below a source in height, on top of the drop row. */
    static final BlockState OVERFLOW = Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 1);

    /** Bedrock rises at most this far above the floor, thinning out like vanilla's. */
    private static final int BEDROCK_LAYERS = 5;
    /** Stone and deepslate mix over this many blocks above the deepslate level. */
    private static final int DEEPSLATE_BLEND = 8;

    private final long seed;
    private final int minY;
    private final int deepslateLevel;

    ColumnPalette(long seed, TerrainSettings settings) {
        this.seed = Hashing.derive(seed, "palette");
        this.minY = settings.minY();
        this.deepslateLevel = settings.deepslateLevel();
    }

    /** Highest non-air Y of a column. */
    static int topY(ColumnSample column) {
        return column.hasWater() ? Math.max(column.height(), column.surfaceY()) : column.height();
    }

    BlockState stateAt(ColumnSample column, int x, int y, int z) {
        if (y > column.height()) {
            if (!column.hasWater()) {
                return AIR;
            }
            if (column.step() == StepRole.DROP) {
                return y < column.upper() ? FALLING_WATER : y == column.upper() ? OVERFLOW : AIR;
            }
            return y <= column.waterLevel() ? WATER : AIR;
        }
        if (y < this.minY + BEDROCK_LAYERS) {
            double chance = 1.0 - (double) (y - this.minY) / BEDROCK_LAYERS;
            if (y == this.minY || Hashing.unit(Hashing.hash(this.seed, x, y, z)) < chance) {
                return BEDROCK;
            }
        }
        int depth = column.height() - y;
        BlockState surface = this.surfaceAt(column, x, z, depth);
        if (surface != null) {
            return surface;
        }
        return this.rockAt(x, y, z);
    }

    private BlockState rockAt(int x, int y, int z) {
        if (y < this.deepslateLevel) {
            return DEEPSLATE;
        }
        if (y >= this.deepslateLevel + DEEPSLATE_BLEND) {
            return STONE;
        }
        double chance = 1.0 - (double) (y - this.deepslateLevel) / DEEPSLATE_BLEND;
        return Hashing.unit(Hashing.hash(this.seed ^ 0x5EEDL, x, y, z)) < chance ? DEEPSLATE : STONE;
    }

    /** Surface material at a depth below the top solid block, or null for rock. */
    private BlockState surfaceAt(ColumnSample column, int x, int z, int depth) {
        int soil = 3 + (int) (Hashing.hash(this.seed, x, z) & 1L);
        SurfaceKind kind = column.surface();
        if (column.hasWater()) {
            // Grass cannot grow under water; anything land-only becomes a bed.
            kind = switch (kind) {
                case GRASS, DIRT, CUT_BANK -> SurfaceKind.GRAVEL;
                case SAND_BAR -> SurfaceKind.SAND;
                case GRAVEL_BAR -> SurfaceKind.GRAVEL;
                default -> kind;
            };
        }
        return switch (kind) {
            case GRASS -> depth == 0 ? GRASS : depth <= soil ? DIRT : null;
            case DIRT -> depth <= soil ? DIRT : null;
            case CUT_BANK -> switch (depth) {
                // Exposed face of the bank: bands of dirt and clay under the turf.
                case 0 -> GRASS;
                case 1, 3 -> DIRT;
                case 2, 4 -> CLAY;
                default -> depth <= soil + 1 ? DIRT : null;
            };
            case GRAVEL, GRAVEL_BAR -> depth < 2 ? GRAVEL : depth <= soil ? DIRT : null;
            case SAND -> depth < 2 ? SAND : depth <= soil ? DIRT : null;
            case SAND_BAR -> depth < 3 ? SAND : depth <= soil + 1 ? DIRT : null;
            case MUD -> depth < 2 ? MUD : depth <= soil ? DIRT : null;
            case CLAY -> depth < 2 ? CLAY : depth <= soil ? DIRT : null;
        };
    }
}

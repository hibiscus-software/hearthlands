/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.world;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;

import software.hibiscus.hearthlands.block.ModBlocks;
import software.hibiscus.hearthlands.terrain.Clusters;
import software.hibiscus.hearthlands.terrain.ColumnSample;
import software.hibiscus.hearthlands.terrain.SurfaceKind;
import software.hibiscus.hearthlands.terrain.TerrainSettings;
import software.hibiscus.hearthlands.terrain.caves.CaveTag;
import software.hibiscus.hearthlands.terrain.noise.Hashing;

/**
 * Turns a {@link ColumnSample} into blocks. Used by both chunk generation and
 * {@code getBaseColumn}, so they always agree. Randomness (bedrock, deepslate
 * blend, dirt depth) is hashed from the seed and position, never shared state.
 */
final class ColumnPalette {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState BEDROCK = Blocks.BEDROCK.defaultBlockState();
    static final BlockState STONE = Blocks.STONE.defaultBlockState();
    static final BlockState DEEPSLATE = Blocks.DEEPSLATE.defaultBlockState();
    static final BlockState LAVA = Blocks.LAVA.defaultBlockState();
    private static final BlockState COBBLED_DEEPSLATE = Blocks.COBBLED_DEEPSLATE.defaultBlockState();
    private static final BlockState DIRT = Blocks.DIRT.defaultBlockState();
    private static final BlockState GRASS = Blocks.GRASS_BLOCK.defaultBlockState();
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState SAND = Blocks.SAND.defaultBlockState();
    private static final BlockState CLAY = Blocks.CLAY.defaultBlockState();
    private static final BlockState MUD = Blocks.MUD.defaultBlockState();
    private static final BlockState COARSE_DIRT = Blocks.COARSE_DIRT.defaultBlockState();
    private static final BlockState ROOTED_DIRT = Blocks.ROOTED_DIRT.defaultBlockState();
    private static final BlockState GRANITE = Blocks.GRANITE.defaultBlockState();
    private static final BlockState COBBLESTONE = Blocks.COBBLESTONE.defaultBlockState();
    private static final BlockState ANDESITE = Blocks.ANDESITE.defaultBlockState();
    private static final BlockState MOSSY_COBBLESTONE = Blocks.MOSSY_COBBLESTONE.defaultBlockState();
    private static final BlockState MOSS_BLOCK = Blocks.MOSS_BLOCK.defaultBlockState();
    static final BlockState WATER = Blocks.WATER.defaultBlockState();
    /** Flowing water by amount (index 1 to 7), as it settles on a step's ramp. */
    private static final BlockState[] FLOWING = new BlockState[ColumnSample.SOURCE];

    static {
        for (int amount = 1; amount < ColumnSample.SOURCE; amount++) {
            FLOWING[amount] = Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, ColumnSample.SOURCE - amount);
        }
    }

    /** Bedrock rises at most this far above the floor, thinning out like vanilla's. */
    private static final int BEDROCK_LAYERS = 5;
    /** Stone and deepslate mix over this many blocks above the deepslate level. */
    private static final int DEEPSLATE_BLEND = 8;

    /** Mod blocks, looked up once registration is done. */
    private final BlockState sparseGrass = ModBlocks.SPARSE_GRASS.get().defaultBlockState();
    private final BlockState wetTurf = ModBlocks.WET_TURF.get().defaultBlockState();
    private final BlockState silt = ModBlocks.SILT.get().defaultBlockState();
    private final BlockState pebbles = ModBlocks.RIVER_PEBBLES.get().defaultBlockState();
    private final BlockState wetSand = ModBlocks.WET_SAND.get().defaultBlockState();
    private final BlockState pebblySand = ModBlocks.PEBBLY_SAND.get().defaultBlockState();
    private final BlockState grassyMud = ModBlocks.GRASSY_MUD.get().defaultBlockState();
    private final long seed;
    private final long terrainSeed;
    private final int minY;
    private final int deepslateLevel;

    ColumnPalette(long seed, TerrainSettings settings) {
        this.seed = Hashing.derive(seed, "palette");
        this.terrainSeed = seed;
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
            if (y == column.waterLevel() && column.flow() < ColumnSample.SOURCE) {
                return FLOWING[column.flow()];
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

    /**
     * A block with the cave volume's tag for it applied: open cave blocks are
     * air, pools are still water or lava, and breakdown is loose rubble.
     * {@code below} is the tag of the block underneath.
     */
    BlockState stateAt(ColumnSample column, int x, int y, int z, byte tag, byte below) {
        if (tag == CaveTag.SOLID || y > column.height()) {
            return this.stateAt(column, x, y, z);
        }
        return switch (tag) {
            case CaveTag.BREAKDOWN -> this.breakdownAt(x, y, z, CaveTag.solid(below));
            case CaveTag.WATER -> WATER;
            case CaveTag.LAVA -> LAVA;
            default -> AIR;
        };
    }

    /**
     * Rubble of a breakdown pile: cobblestone, or cobbled deepslate where the
     * host rock is deepslate, with gravel only where it has support. None of
     * these are ore replaceables, so no ore lands in breakdown.
     */
    private BlockState breakdownAt(int x, int y, int z, boolean supported) {
        double roll = Hashing.unit(Hashing.hash(this.seed ^ 0xB4EA4L, x, y, z));
        if (supported && roll < 0.22) {
            return GRAVEL;
        }
        return this.rockAt(x, y, z) == DEEPSLATE ? COBBLED_DEEPSLATE : COBBLESTONE;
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
            kind = kind.underWater();
        }
        return switch (kind) {
            case GRASS -> depth == 0 ? GRASS : depth <= soil ? DIRT : null;
            case SPARSE_GRASS -> depth == 0 ? this.sparseGrass : depth <= soil ? DIRT : null;
            case WET_TURF -> depth == 0 ? this.wetTurf : depth <= soil ? DIRT : null;
            case COARSE_DIRT -> depth == 0 ? COARSE_DIRT : depth <= soil ? DIRT : null;
            case CUT_BANK -> this.cutBankAt(x, z, depth, soil);
            case GRANITE -> depth < 2 ? GRANITE : null;
            case GRAVEL -> depth < 2 ? GRAVEL : depth <= soil ? DIRT : null;
            case RIVER_PEBBLES, GRAVEL_BAR -> depth == 0 ? this.pebbles : depth == 1 ? GRAVEL : depth <= soil ? DIRT : null;
            case SAND -> depth < 2 ? SAND : depth <= soil ? DIRT : null;
            case WET_SAND -> depth == 0 ? this.wetSand : depth == 1 ? SAND : depth <= soil ? DIRT : null;
            case PEBBLY_SAND -> depth == 0 ? this.pebblySand : depth == 1 ? SAND : depth <= soil ? DIRT : null;
            case GRASSY_MUD -> depth == 0 ? this.grassyMud : depth == 1 ? MUD : depth <= soil ? DIRT : null;
            case SAND_BAR -> depth == 0 ? this.wetSand : depth < 3 ? SAND : depth <= soil + 1 ? DIRT : null;
            case SILT -> depth < 2 ? this.silt : depth <= soil ? DIRT : null;
            case MUD -> depth < 2 ? MUD : depth <= soil ? DIRT : null;
            case CLAY -> depth < 2 ? CLAY : depth <= soil ? DIRT : null;
            // Trails and rock patches replace the top block only.
            case TRAIL_COARSE_DIRT -> depth == 0 ? COARSE_DIRT : depth <= soil ? DIRT : null;
            case TRAIL_ROOTED_DIRT -> depth == 0 ? ROOTED_DIRT : depth <= soil ? DIRT : null;
            case TRAIL_GRANITE -> depth == 0 ? GRANITE : depth <= soil ? DIRT : null;
            case TRAIL_EDGE, PATCH_SPARSE_GRASS -> depth == 0 ? this.sparseGrass : depth <= soil ? DIRT : null;
            case PATCH_GRASS -> depth == 0 ? GRASS : depth <= soil ? DIRT : null;
            case ROCK_COBBLESTONE -> depth == 0 ? COBBLESTONE : depth <= soil ? DIRT : null;
            case ROCK_ANDESITE -> depth == 0 ? ANDESITE : depth <= soil ? DIRT : null;
            case ROCK_MOSSY_COBBLESTONE -> depth == 0 ? MOSSY_COBBLESTONE : depth <= soil ? DIRT : null;
            case ROCK_MOSS -> depth == 0 ? MOSS_BLOCK : depth <= soil ? DIRT : null;
            // Bare rock at a cave entrance.
            case CAVE_STONE -> null;
        };
    }

    /**
     * Exposed face of a cut bank: rooted and coarse dirt in coarse patches,
     * small granite clusters (the same ones the sampler uses), dirt below.
     */
    private BlockState cutBankAt(int x, int z, int depth, int soil) {
        if (Clusters.at(this.terrainSeed ^ Clusters.GRANITE_SALT, x, z, 0.3)) {
            return depth < 3 ? GRANITE : null;
        }
        boolean rooted = (Hashing.hash(this.seed ^ 0xC0A75EL, Math.floorDiv(x, 4), Math.floorDiv(z, 4)) & 1L) == 0L;
        return switch (depth) {
            case 0 -> rooted ? ROOTED_DIRT : COARSE_DIRT;
            case 1, 2 -> rooted ? COARSE_DIRT : ROOTED_DIRT;
            default -> depth <= soil + 1 ? DIRT : null;
        };
    }
}

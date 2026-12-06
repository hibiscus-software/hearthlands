/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import java.util.List;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

import software.hibiscus.hearthlands.Hearthlands;

/**
 * Hearthlands blocks: five shore terrain blocks and eighteen aquatic and waterside plants.
 * DeferredRegister sets each block's id on its properties, which 26.3 requires.
 */
public final class ModBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Hearthlands.MODID);

    // Terrain blocks.

    /** Grass-overlay dirt; not part of grass spread. Drops dirt without silk touch. */
    public static final DeferredBlock<Block> SPARSE_GRASS = BLOCKS.registerSimpleBlock("sparse_grass", () -> turf());
    /** Wetter grass-overlay dirt; not part of grass spread. Drops dirt without silk touch. */
    public static final DeferredBlock<Block> WET_TURF = BLOCKS.registerSimpleBlock("wet_turf", () -> turf());
    /** Fine river sediment, like clay or mud. Not gravity-affected. */
    public static final DeferredBlock<Block> SILT = BLOCKS.registerSimpleBlock(
        "silt",
        () -> BlockBehaviour.Properties.of().mapColor(MapColor.CLAY).instrument(NoteBlockInstrument.FLUTE).strength(0.6F).sound(SoundType.MUD)
    );
    /** Rounded river stones, like gravel. Not gravity-affected. */
    public static final DeferredBlock<Block> RIVER_PEBBLES = BLOCKS.registerSimpleBlock(
        "river_pebbles",
        () -> BlockBehaviour.Properties.of().mapColor(MapColor.STONE).instrument(NoteBlockInstrument.SNARE).strength(0.6F).sound(SoundType.GRAVEL)
    );
    /** Damp sand, like sand. Not gravity-affected. */
    public static final DeferredBlock<Block> WET_SAND = BLOCKS.registerSimpleBlock(
        "wet_sand",
        () -> BlockBehaviour.Properties.of().mapColor(MapColor.SAND).instrument(NoteBlockInstrument.SNARE).strength(0.5F).sound(SoundType.SAND)
    );

    /** Damp sand with pebbles, like wet sand. Not gravity-affected. */
    public static final DeferredBlock<Block> PEBBLY_SAND = BLOCKS.registerSimpleBlock(
        "pebbly_sand",
        () -> BlockBehaviour.Properties.of().mapColor(MapColor.SAND).instrument(NoteBlockInstrument.SNARE).strength(0.5F).sound(SoundType.SAND)
    );
    /** Mud with a grass overlay, as a full cube. Not part of grass spread. Drops itself. */
    public static final DeferredBlock<Block> GRASSY_MUD = BLOCKS.registerSimpleBlock(
        "grassy_mud",
        () -> BlockBehaviour.Properties.of().mapColor(MapColor.TERRACOTTA_CYAN).strength(0.5F).sound(SoundType.MUD)
    );

    // Margin plants, two tall (HALF lower/upper, WATERLOGGED).

    public static final DeferredBlock<MarginPlantBlock> CATTAILS = marginPlant("cattails");
    public static final DeferredBlock<MarginPlantBlock> BULRUSH = marginPlant("bulrush");
    public static final DeferredBlock<MarginPlantBlock> ARROWHEAD = marginPlant("arrowhead");
    public static final DeferredBlock<MarginPlantBlock> PICKERELWEED = marginPlant("pickerelweed");
    public static final DeferredBlock<MarginPlantBlock> MARSH_MARIGOLD = marginPlant("marsh_marigold");
    public static final DeferredBlock<MarginPlantBlock> WATERCRESS = marginPlant("watercress");

    // Margin plant, three tall (PART lower/middle/upper, WATERLOGGED).

    public static final DeferredBlock<TallMarginPlantBlock> COMMON_REED = BLOCKS.registerBlock(
        "common_reed", TallMarginPlantBlock::new, () -> plant(MapColor.PLANT, SoundType.GRASS).offsetType(BlockBehaviour.OffsetType.XZ)
    );

    // Surface plants on a water source (no properties).

    public static final DeferredBlock<FloatingPlantBlock> WHITE_WATER_LILY = floatingPlant("white_water_lily");
    public static final DeferredBlock<FloatingPlantBlock> PINK_WATER_LILY = floatingPlant("pink_water_lily");
    public static final DeferredBlock<FloatingPlantBlock> PURPLE_WATER_LILY = floatingPlant("purple_water_lily");
    public static final DeferredBlock<FloatingPlantBlock> DUCKWEED = floatingPlant("duckweed");
    public static final DeferredBlock<FloatingPlantBlock> FLOATING_PONDWEED = floatingPlant("floating_pondweed");

    // Submerged plants, always in a water source (no properties).

    public static final DeferredBlock<SubmergedPlantBlock> EELGRASS = submergedPlant("eelgrass");
    public static final DeferredBlock<SubmergedPlantBlock> HORNWORT = submergedPlant("hornwort");
    public static final DeferredBlock<SubmergedPlantBlock> WATERWEED = submergedPlant("waterweed");

    // Bed decoration (WATERLOGGED).

    public static final DeferredBlock<BedStonesBlock> ALGAE_COVERED_STONES = BLOCKS.registerBlock(
        "algae_covered_stones", BedStonesBlock::new, () -> plant(MapColor.STONE, SoundType.WET_GRASS)
    );

    // Kelp: growing head (age 0-25) and stalk.

    public static final DeferredBlock<FreshwaterKelpBlock> FRESHWATER_KELP = BLOCKS.registerBlock(
        "freshwater_kelp", FreshwaterKelpBlock::new, () -> plant(MapColor.WATER, SoundType.WET_GRASS).randomTicks()
    );
    public static final DeferredBlock<FreshwaterKelpPlantBlock> FRESHWATER_KELP_PLANT = BLOCKS.registerBlock(
        "freshwater_kelp_plant", FreshwaterKelpPlantBlock::new, () -> plant(MapColor.WATER, SoundType.WET_GRASS)
    );

    /** The seven terrain blocks. */
    public static final List<DeferredBlock<Block>> TERRAIN_BLOCKS = List.of(SPARSE_GRASS, WET_TURF, SILT, RIVER_PEBBLES, WET_SAND, PEBBLY_SAND, GRASSY_MUD);
    /** The six two-tall margin plants. */
    public static final List<DeferredBlock<MarginPlantBlock>> MARGIN_PLANTS = List.of(CATTAILS, BULRUSH, ARROWHEAD, PICKERELWEED, MARSH_MARIGOLD, WATERCRESS);
    /** The five surface plants. */
    public static final List<DeferredBlock<FloatingPlantBlock>> FLOATING_PLANTS = List.of(
        WHITE_WATER_LILY, PINK_WATER_LILY, PURPLE_WATER_LILY, DUCKWEED, FLOATING_PONDWEED
    );
    /** The three one-tall submerged plants. */
    public static final List<DeferredBlock<SubmergedPlantBlock>> SUBMERGED_PLANTS = List.of(EELGRASS, HORNWORT, WATERWEED);

    private ModBlocks() {
    }

    public static void register(IEventBus modEventBus) {
        BLOCKS.register(modEventBus);
    }

    private static BlockBehaviour.Properties turf() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.GRASS).strength(0.6F).sound(SoundType.GRASS);
    }

    private static BlockBehaviour.Properties plant(MapColor color, SoundType sound) {
        return BlockBehaviour.Properties.of().mapColor(color).noCollision().instabreak().sound(sound).pushReaction(PushReaction.POPPED);
    }

    private static DeferredBlock<MarginPlantBlock> marginPlant(String name) {
        return BLOCKS.registerBlock(name, MarginPlantBlock::new, () -> plant(MapColor.PLANT, SoundType.GRASS).offsetType(BlockBehaviour.OffsetType.XZ));
    }

    private static DeferredBlock<FloatingPlantBlock> floatingPlant(String name) {
        return BLOCKS.registerBlock(name, FloatingPlantBlock::new, () -> plant(MapColor.PLANT, SoundType.LILY_PAD).noOcclusion());
    }

    private static DeferredBlock<SubmergedPlantBlock> submergedPlant(String name) {
        return BLOCKS.registerBlock(name, SubmergedPlantBlock::new, () -> plant(MapColor.WATER, SoundType.WET_GRASS).replaceable());
    }
}

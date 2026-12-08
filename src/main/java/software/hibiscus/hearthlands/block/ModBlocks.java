/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import java.util.List;
import java.util.function.Supplier;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityTypes;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BlockEntityTypeAddBlocksEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

import software.hibiscus.hearthlands.Hearthlands;

/**
 * Hearthlands blocks: shore terrain blocks, aquatic and waterside plants, and meadow grasses,
 * wildflowers and shrubs.
 * DeferredRegister sets each block's id on its properties, which 26.3 requires.
 */
public final class ModBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Hearthlands.MODID);

    /** Outline of a one-block flower on a full-height stem. */
    private static final VoxelShape MEDIUM_FLOWER = Block.column(8.0, 0.0, 14.0);
    /** Outline of a low flower, half a block tall. */
    private static final VoxelShape LOW_FLOWER = Block.column(12.0, 0.0, 8.0);
    /** Hawthorn shrubs. */
    private static final VoxelShape HAWTHORN = Block.column(14.0, 0.0, 16.0);
    /** Hazel and elderberry: full-width bushes. */
    private static final VoxelShape BUSHY = Block.column(16.0, 0.0, 16.0);
    /** Outline of a one-block grass, like vanilla short grass. */
    private static final VoxelShape GRASS = Block.column(12.0, 0.0, 13.0);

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

    // Margin plants, two tall (HALF lower/upper, WATERLOGGED; cattails and bulrush also GROWTH).

    public static final DeferredBlock<GrowthMarginPlantBlock> CATTAILS = growthMarginPlant("cattails");
    public static final DeferredBlock<GrowthMarginPlantBlock> BULRUSH = growthMarginPlant("bulrush");
    public static final DeferredBlock<MarginPlantBlock> ARROWHEAD = marginPlant("arrowhead");
    public static final DeferredBlock<MarginPlantBlock> PICKERELWEED = marginPlant("pickerelweed");
    public static final DeferredBlock<MarginPlantBlock> MARSH_MARIGOLD = marginPlant("marsh_marigold");
    /** No random offset: its leaf layer is a full block wide, so shifted neighbours would overlap it and flicker. */
    public static final DeferredBlock<MarginPlantBlock> WATERCRESS = BLOCKS.registerBlock(
        "watercress", MarginPlantBlock::new, () -> plant(MapColor.PLANT, SoundType.GRASS)
    );

    // Margin plant, two to four tall (HEIGHT, SEGMENT, GROWTH, WATERLOGGED).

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

    // Meadow grasses (replaceable, like vanilla grass).

    public static final DeferredBlock<TallLandPlantBlock> BLUESTEM = tallPlant("bluestem", true);
    public static final DeferredBlock<TallLandPlantBlock> SWITCHGRASS = tallPlant("switchgrass", true);
    public static final DeferredBlock<LandPlantBlock> RYEGRASS = grass("ryegrass", ModBlockTags.MEADOW_PLANT_GROUND);
    public static final DeferredBlock<LandPlantBlock> FESCUE = grass("fescue", ModBlockTags.MEADOW_PLANT_GROUND);
    public static final DeferredBlock<LandPlantBlock> FOXTAIL = grass("foxtail", ModBlockTags.MEADOW_PLANT_GROUND);
    public static final DeferredBlock<LandPlantBlock> SEDGE_TUFT = grass("sedge_tuft", ModBlockTags.SEDGE_GROUND);
    /** A flat carpet that fills its block, so it has no random offset. */
    public static final DeferredBlock<LandPlantBlock> CLOVER_PATCH = BLOCKS.registerBlock(
        "clover_patch",
        p -> new LandPlantBlock(ModBlockTags.MEADOW_PLANT_GROUND, Block.column(16.0, 0.0, 3.0), p),
        () -> landPlant().replaceable()
    );

    // Wildflowers: two tall, one tall and low.

    public static final DeferredBlock<TallLandPlantBlock> TALL_GOLDENROD = tallPlant("tall_goldenrod", false);
    public static final DeferredBlock<TallLandPlantBlock> QUEEN_ANNES_LACE = tallPlant("queen_annes_lace", false);
    public static final DeferredBlock<TallLandPlantBlock> CHICORY = tallPlant("chicory", false);
    public static final DeferredBlock<TallLandPlantBlock> MILKWEED = tallPlant("milkweed", false);
    public static final DeferredBlock<TallLandPlantBlock> PINK_WILD_LUPINE = tallPlant("pink_wild_lupine", false);
    public static final DeferredBlock<TallLandPlantBlock> PURPLE_WILD_LUPINE = tallPlant("purple_wild_lupine", false);
    public static final DeferredBlock<TallLandPlantBlock> RED_WILD_LUPINE = tallPlant("red_wild_lupine", false);
    public static final DeferredBlock<TallLandPlantBlock> WHITE_WILD_LUPINE = tallPlant("white_wild_lupine", false);
    public static final DeferredBlock<LandPlantBlock> BLACK_EYED_SUSAN = flower("black_eyed_susan", MEDIUM_FLOWER);
    public static final DeferredBlock<LandPlantBlock> PURPLE_CONEFLOWER = flower("purple_coneflower", MEDIUM_FLOWER);
    public static final DeferredBlock<LandPlantBlock> RED_CONEFLOWER = flower("red_coneflower", MEDIUM_FLOWER);
    public static final DeferredBlock<LandPlantBlock> ASTER = flower("aster", MEDIUM_FLOWER);
    public static final DeferredBlock<LandPlantBlock> WHITE_YARROW = flower("white_yarrow", MEDIUM_FLOWER);
    public static final DeferredBlock<LandPlantBlock> YELLOW_YARROW = flower("yellow_yarrow", MEDIUM_FLOWER);
    public static final DeferredBlock<LandPlantBlock> RED_YARROW = flower("red_yarrow", MEDIUM_FLOWER);
    public static final DeferredBlock<LandPlantBlock> RED_CLOVER = flower("red_clover", MEDIUM_FLOWER);
    public static final DeferredBlock<LandPlantBlock> BUTTERCUP = flower("buttercup", LOW_FLOWER);
    public static final DeferredBlock<LandPlantBlock> DAISY_PATCH = flower("daisy_patch", LOW_FLOWER);

    // Shrubs: no collision, break like leaves. Blackthorn joins its neighbours like a fence. Fruiting shrubs are
    // picked when ripe and grow back through a harvested and a growing stage.

    public static final DeferredBlock<HedgeShrubBlock> BLACKTHORN = hedge("blackthorn", () -> ModBlocks.BLACKTHORN_HARVESTED.get(), true);
    public static final DeferredBlock<HedgeShrubBlock> BLACKTHORN_HARVESTED = hedge("blackthorn_harvested", () -> ModBlocks.BLACKTHORN_GROWING.get(), false);
    public static final DeferredBlock<HedgeShrubBlock> BLACKTHORN_GROWING = hedge("blackthorn_growing", () -> ModBlocks.BLACKTHORN.get(), false);
    public static final DeferredBlock<ShrubBlock> WILD_ROSE_BRIAR = shrub("wild_rose_briar", Block.column(14.0, 0.0, 12.0), true, SoundType.SWEET_BERRY_BUSH);
    public static final DeferredBlock<ShrubBlock> FLOWERING_HAWTHORN = shrub("flowering_hawthorn", HAWTHORN, false, SoundType.GRASS);
    public static final DeferredBlock<ShrubBlock> FRUITING_HAWTHORN = fruiting("fruiting_hawthorn", HAWTHORN, () -> ModBlocks.HARVESTED_HAWTHORN.get(), true);
    public static final DeferredBlock<ShrubBlock> HARVESTED_HAWTHORN = fruiting("harvested_hawthorn", HAWTHORN, () -> ModBlocks.GROWING_HAWTHORN.get(), false);
    public static final DeferredBlock<ShrubBlock> GROWING_HAWTHORN = fruiting("growing_hawthorn", HAWTHORN, () -> ModBlocks.FRUITING_HAWTHORN.get(), false);
    public static final DeferredBlock<ShrubBlock> HAZEL_SHRUB = fruiting("hazel_shrub", BUSHY, () -> ModBlocks.HAZEL_SHRUB_HARVESTED.get(), true);
    public static final DeferredBlock<ShrubBlock> HAZEL_SHRUB_HARVESTED = fruiting("hazel_shrub_harvested", BUSHY, () -> ModBlocks.HAZEL_SHRUB_GROWING.get(), false);
    public static final DeferredBlock<ShrubBlock> HAZEL_SHRUB_GROWING = fruiting("hazel_shrub_growing", BUSHY, () -> ModBlocks.HAZEL_SHRUB.get(), false);
    public static final DeferredBlock<ShrubBlock> ELDERBERRY_SHRUB = fruiting("elderberry_shrub", BUSHY, () -> ModBlocks.ELDERBERRY_SHRUB_HARVESTED.get(), true);
    public static final DeferredBlock<ShrubBlock> ELDERBERRY_SHRUB_HARVESTED = fruiting(
        "elderberry_shrub_harvested", BUSHY, () -> ModBlocks.ELDERBERRY_SHRUB_GROWING.get(), false
    );
    public static final DeferredBlock<ShrubBlock> ELDERBERRY_SHRUB_GROWING = fruiting("elderberry_shrub_growing", BUSHY, () -> ModBlocks.ELDERBERRY_SHRUB.get(), false);

    // Forest floor: fallen twigs and acorns under the oaks, mushroom clusters, bracket fungus on dead wood. None of
    // them cares about light. Twigs and acorns drop sticks and acorns, never themselves.
    public static final DeferredBlock<GroundScatterBlock> WHITE_OAK_FALLEN_TWIGS_LIGHT = twigs("white_oak_fallen_twigs_light");
    public static final DeferredBlock<GroundScatterBlock> WHITE_OAK_FALLEN_TWIGS_MEDIUM = twigs("white_oak_fallen_twigs_medium");
    public static final DeferredBlock<GroundScatterBlock> WHITE_OAK_FALLEN_TWIGS_HEAVY = twigs("white_oak_fallen_twigs_heavy");
    public static final DeferredBlock<GroundScatterBlock> BUR_OAK_FALLEN_TWIGS_LIGHT = twigs("bur_oak_fallen_twigs_light");
    public static final DeferredBlock<GroundScatterBlock> BUR_OAK_FALLEN_TWIGS_MEDIUM = twigs("bur_oak_fallen_twigs_medium");
    public static final DeferredBlock<GroundScatterBlock> BUR_OAK_FALLEN_TWIGS_HEAVY = twigs("bur_oak_fallen_twigs_heavy");
    public static final DeferredBlock<GroundScatterBlock> FIELD_OAK_FALLEN_TWIGS_LIGHT = twigs("field_oak_fallen_twigs_light");
    public static final DeferredBlock<GroundScatterBlock> FIELD_OAK_FALLEN_TWIGS_MEDIUM = twigs("field_oak_fallen_twigs_medium");
    public static final DeferredBlock<GroundScatterBlock> FIELD_OAK_FALLEN_TWIGS_HEAVY = twigs("field_oak_fallen_twigs_heavy");
    public static final DeferredBlock<GroundScatterBlock> FALLEN_ACORNS_1 = acorns("fallen_acorns_1");
    public static final DeferredBlock<GroundScatterBlock> FALLEN_ACORNS_2 = acorns("fallen_acorns_2");
    public static final DeferredBlock<GroundScatterBlock> FALLEN_ACORNS_3 = acorns("fallen_acorns_3");
    public static final DeferredBlock<GroundScatterBlock> FALLEN_ACORNS_4 = acorns("fallen_acorns_4");
    public static final DeferredBlock<GroundScatterBlock> FIELD_MUSHROOM = mushroom("field_mushroom", Block.column(10.0, 0.0, 6.0));
    public static final DeferredBlock<GroundScatterBlock> PUFFBALL = mushroom("puffball", Block.column(10.0, 0.0, 6.0));
    public static final DeferredBlock<GroundScatterBlock> SHAGGY_INK_CAP = mushroom("shaggy_ink_cap", Block.column(8.0, 0.0, 11.0));
    public static final DeferredBlock<GroundScatterBlock> HONEY_FUNGUS = mushroom("honey_fungus", Block.column(10.0, 0.0, 7.0));
    public static final DeferredBlock<BracketFungusBlock> BRACKET_FUNGUS = BLOCKS.registerBlock(
        "bracket_fungus", BracketFungusBlock::new, () -> floor(MapColor.COLOR_BROWN, SoundType.FUNGUS)
    );

    /** Fallen twigs of each oak, light, medium and heavy. */
    public static final List<List<DeferredBlock<GroundScatterBlock>>> FALLEN_TWIGS = List.of(
        List.of(WHITE_OAK_FALLEN_TWIGS_LIGHT, WHITE_OAK_FALLEN_TWIGS_MEDIUM, WHITE_OAK_FALLEN_TWIGS_HEAVY),
        List.of(BUR_OAK_FALLEN_TWIGS_LIGHT, BUR_OAK_FALLEN_TWIGS_MEDIUM, BUR_OAK_FALLEN_TWIGS_HEAVY),
        List.of(FIELD_OAK_FALLEN_TWIGS_LIGHT, FIELD_OAK_FALLEN_TWIGS_MEDIUM, FIELD_OAK_FALLEN_TWIGS_HEAVY)
    );
    /** Fallen acorns, one to four. */
    public static final List<DeferredBlock<GroundScatterBlock>> FALLEN_ACORNS = List.of(FALLEN_ACORNS_1, FALLEN_ACORNS_2, FALLEN_ACORNS_3, FALLEN_ACORNS_4);

    /** The seven terrain blocks. */
    public static final List<DeferredBlock<Block>> TERRAIN_BLOCKS = List.of(SPARSE_GRASS, WET_TURF, SILT, RIVER_PEBBLES, WET_SAND, PEBBLY_SAND, GRASSY_MUD);
    /** The six two-tall margin plants. */
    public static final List<DeferredBlock<? extends MarginPlantBlock>> MARGIN_PLANTS = List.of(CATTAILS, BULRUSH, ARROWHEAD, PICKERELWEED, MARSH_MARIGOLD, WATERCRESS);
    /** The five surface plants. */
    public static final List<DeferredBlock<FloatingPlantBlock>> FLOATING_PLANTS = List.of(
        WHITE_WATER_LILY, PINK_WATER_LILY, PURPLE_WATER_LILY, DUCKWEED, FLOATING_PONDWEED
    );
    /** The three one-tall submerged plants. */
    public static final List<DeferredBlock<SubmergedPlantBlock>> SUBMERGED_PLANTS = List.of(EELGRASS, HORNWORT, WATERWEED);

    // Oak woods: logs, branches, planks and what is made of them, signs, shelves and leaves.

    public static final WoodSet FIELD_OAK = new WoodSet(BLOCKS, "field_oak", MapColor.WOOD, MapColor.PODZOL, 0x607231);
    public static final WoodSet WHITE_OAK = new WoodSet(BLOCKS, "white_oak", MapColor.TERRACOTTA_WHITE, MapColor.TERRACOTTA_LIGHT_GRAY, 0x5B7145);
    public static final WoodSet BUR_OAK = new WoodSet(BLOCKS, "bur_oak", MapColor.DIRT, MapColor.COLOR_BROWN, 0x466038);
    public static final List<WoodSet> WOOD_SETS = List.of(FIELD_OAK, WHITE_OAK, BUR_OAK);

    private ModBlocks() {
    }

    public static void register(IEventBus modEventBus) {
        BLOCKS.register(modEventBus);
        modEventBus.addListener(ModBlocks::addBlockEntityBlocks);
    }

    /** The wood sets' signs, hanging signs and shelves use vanilla's block entities. */
    private static void addBlockEntityBlocks(BlockEntityTypeAddBlocksEvent event) {
        for (WoodSet set : WOOD_SETS) {
            event.modify(BlockEntityTypes.SIGN, set.signs());
            event.modify(BlockEntityTypes.HANGING_SIGN, set.hangingSigns());
            event.modify(BlockEntityTypes.SHELF, set.shelf.get());
        }
    }

    /** Small things on the ground or on bark: no collision, instant break, popped by pistons. */
    private static BlockBehaviour.Properties floor(MapColor color, SoundType sound) {
        return BlockBehaviour.Properties.of()
            .mapColor(color)
            .noCollision()
            .noOcclusion()
            .instabreak()
            .sound(sound)
            .ignitedByLava()
            .pushReaction(PushReaction.POPPED);
    }

    private static DeferredBlock<GroundScatterBlock> twigs(String name) {
        return BLOCKS.registerBlock(name, p -> new GroundScatterBlock(Block.column(16.0, 0.0, 1.0), p), () -> floor(MapColor.WOOD, SoundType.WOOD).replaceable());
    }

    private static DeferredBlock<GroundScatterBlock> acorns(String name) {
        return BLOCKS.registerBlock(
            name, p -> new GroundScatterBlock(Block.column(14.0, 0.0, 1.0), p), () -> floor(MapColor.COLOR_BROWN, SoundType.NETHER_WART).replaceable()
        );
    }

    private static DeferredBlock<GroundScatterBlock> mushroom(String name, VoxelShape shape) {
        return BLOCKS.registerBlock(name, p -> new GroundScatterBlock(shape, p), () -> floor(MapColor.COLOR_BROWN, SoundType.FUNGUS).replaceable());
    }

    private static BlockBehaviour.Properties turf() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.GRASS).strength(0.6F).sound(SoundType.GRASS);
    }

    private static BlockBehaviour.Properties plant(MapColor color, SoundType sound) {
        return BlockBehaviour.Properties.of().mapColor(color).noCollision().instabreak().sound(sound).pushReaction(PushReaction.POPPED);
    }

    /** No collision, instant break, grass sounds; popped by pistons and burnt by lava. */
    private static BlockBehaviour.Properties landPlant() {
        return BlockBehaviour.Properties.of()
            .mapColor(MapColor.PLANT)
            .noCollision()
            .instabreak()
            .sound(SoundType.GRASS)
            .ignitedByLava()
            .pushReaction(PushReaction.POPPED);
    }

    /** One-tall grass: replaceable, with vanilla short grass's random offset (sideways and a little down). */
    private static DeferredBlock<LandPlantBlock> grass(String name, TagKey<Block> ground) {
        return BLOCKS.registerBlock(
            name, p -> new LandPlantBlock(ground, GRASS, p), () -> landPlant().replaceable().offsetType(BlockBehaviour.OffsetType.XYZ)
        );
    }

    /** One-tall wildflower, with a random sideways offset. Not replaceable. */
    private static DeferredBlock<LandPlantBlock> flower(String name, VoxelShape shape) {
        return BLOCKS.registerBlock(
            name, p -> new LandPlantBlock(ModBlockTags.MEADOW_PLANT_GROUND, shape, p), () -> landPlant().offsetType(BlockBehaviour.OffsetType.XZ)
        );
    }

    /** Two-tall grass (replaceable) or wildflower, with a random sideways offset like vanilla double plants. */
    private static DeferredBlock<TallLandPlantBlock> tallPlant(String name, boolean replaceable) {
        return BLOCKS.registerBlock(name, TallLandPlantBlock::new, () -> {
            BlockBehaviour.Properties properties = landPlant().offsetType(BlockBehaviour.OffsetType.XZ);
            return replaceable ? properties.replaceable() : properties;
        });
    }

    /** Shrub: breaks about as fast as leaves, no collision, not replaceable. */
    private static BlockBehaviour.Properties shrub(SoundType sound) {
        return BlockBehaviour.Properties.of()
            .mapColor(MapColor.PLANT)
            .strength(0.2F)
            .noCollision()
            .noOcclusion()
            .sound(sound)
            .ignitedByLava()
            .pushReaction(PushReaction.POPPED);
    }

    /** A blackthorn hedge piece at one stage; the ripe one is picked for its harvest loot table. */
    private static DeferredBlock<HedgeShrubBlock> hedge(String name, Supplier<? extends Block> next, boolean ripe) {
        return BLOCKS.registerBlock(name, p -> new HedgeShrubBlock(next, ripe ? harvest(name) : null, p), () -> shrub(SoundType.SWEET_BERRY_BUSH));
    }

    /** A fruiting shrub at one stage; the ripe one is picked for its harvest loot table. */
    private static DeferredBlock<ShrubBlock> fruiting(String name, VoxelShape shape, Supplier<? extends Block> next, boolean ripe) {
        return BLOCKS.registerBlock(name, p -> new ShrubBlock(shape, false, next, ripe ? harvest(name) : null, p), () -> shrub(SoundType.GRASS));
    }

    /** The loot table a ripe shrub drops when picked: {@code hearthlands:harvest/<name>}. */
    private static ResourceKey<LootTable> harvest(String name) {
        return ResourceKey.create(Registries.LOOT_TABLE, Identifier.fromNamespaceAndPath(Hearthlands.MODID, "harvest/" + name));
    }

    private static DeferredBlock<ShrubBlock> shrub(String name, VoxelShape shape, boolean thorny, SoundType sound) {
        return BLOCKS.registerBlock(name, p -> new ShrubBlock(shape, thorny, p), () -> shrub(sound));
    }

    private static DeferredBlock<MarginPlantBlock> marginPlant(String name) {
        return BLOCKS.registerBlock(name, MarginPlantBlock::new, () -> plant(MapColor.PLANT, SoundType.GRASS).offsetType(BlockBehaviour.OffsetType.XZ));
    }

    private static DeferredBlock<GrowthMarginPlantBlock> growthMarginPlant(String name) {
        return BLOCKS.registerBlock(
            name, GrowthMarginPlantBlock::new, () -> plant(MapColor.PLANT, SoundType.GRASS).offsetType(BlockBehaviour.OffsetType.XZ)
        );
    }

    private static DeferredBlock<FloatingPlantBlock> floatingPlant(String name) {
        return BLOCKS.registerBlock(name, FloatingPlantBlock::new, () -> plant(MapColor.PLANT, SoundType.LILY_PAD).noOcclusion());
    }

    private static DeferredBlock<SubmergedPlantBlock> submergedPlant(String name) {
        return BLOCKS.registerBlock(name, SubmergedPlantBlock::new, () -> plant(MapColor.WATER, SoundType.WET_GRASS).replaceable());
    }
}

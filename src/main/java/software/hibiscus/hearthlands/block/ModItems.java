/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import java.util.function.BiFunction;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DoubleHighBlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.PlaceOnWaterBlockItem;
import net.minecraft.world.item.component.Consumables;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.loot.providers.number.ints.ContextIntProvider;
import net.minecraft.world.level.storage.loot.providers.number.ints.ContextIntProviders;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import software.hibiscus.hearthlands.Hearthlands;

/**
 * Block items for every Hearthlands block except the kelp stalk, which (like vanilla kelp) has no
 * item of its own, the stages of fruiting shrubs and wall signs; and the shrub fruit and acorns.
 * Registration order is the order within each creative tab (see {@link ModCreativeTabs}).
 */
public final class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Hearthlands.MODID);

    public static final DeferredItem<BlockItem> SPARSE_GRASS = ITEMS.registerSimpleBlockItem(ModBlocks.SPARSE_GRASS);
    public static final DeferredItem<BlockItem> WET_TURF = ITEMS.registerSimpleBlockItem(ModBlocks.WET_TURF);
    public static final DeferredItem<BlockItem> SILT = ITEMS.registerSimpleBlockItem(ModBlocks.SILT);
    public static final DeferredItem<BlockItem> RIVER_PEBBLES = ITEMS.registerSimpleBlockItem(ModBlocks.RIVER_PEBBLES);
    public static final DeferredItem<BlockItem> WET_SAND = ITEMS.registerSimpleBlockItem(ModBlocks.WET_SAND);
    public static final DeferredItem<BlockItem> PEBBLY_SAND = ITEMS.registerSimpleBlockItem(ModBlocks.PEBBLY_SAND);
    public static final DeferredItem<BlockItem> GRASSY_MUD = ITEMS.registerSimpleBlockItem(ModBlocks.GRASSY_MUD);

    public static final DeferredItem<BlockItem> CATTAILS = blockItem(ModBlocks.CATTAILS, DoubleHighBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> BULRUSH = blockItem(ModBlocks.BULRUSH, DoubleHighBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> ARROWHEAD = blockItem(ModBlocks.ARROWHEAD, DoubleHighBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> PICKERELWEED = blockItem(ModBlocks.PICKERELWEED, DoubleHighBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> MARSH_MARIGOLD = blockItem(ModBlocks.MARSH_MARIGOLD, DoubleHighBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> WATERCRESS = blockItem(ModBlocks.WATERCRESS, DoubleHighBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> COMMON_REED = blockItem(ModBlocks.COMMON_REED, BlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);

    public static final DeferredItem<BlockItem> WHITE_WATER_LILY = blockItem(ModBlocks.WHITE_WATER_LILY, PlaceOnWaterBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> PINK_WATER_LILY = blockItem(ModBlocks.PINK_WATER_LILY, PlaceOnWaterBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> PURPLE_WATER_LILY = blockItem(ModBlocks.PURPLE_WATER_LILY, PlaceOnWaterBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> DUCKWEED = blockItem(ModBlocks.DUCKWEED, PlaceOnWaterBlockItem::new, ContextIntProviders.COMPOSTABLE_LOW);
    public static final DeferredItem<BlockItem> FLOATING_PONDWEED = blockItem(ModBlocks.FLOATING_PONDWEED, PlaceOnWaterBlockItem::new, ContextIntProviders.COMPOSTABLE_LOW);

    public static final DeferredItem<BlockItem> EELGRASS = blockItem(ModBlocks.EELGRASS, BlockItem::new, ContextIntProviders.COMPOSTABLE_LOW);
    public static final DeferredItem<BlockItem> HORNWORT = blockItem(ModBlocks.HORNWORT, BlockItem::new, ContextIntProviders.COMPOSTABLE_LOW);
    public static final DeferredItem<BlockItem> WATERWEED = blockItem(ModBlocks.WATERWEED, BlockItem::new, ContextIntProviders.COMPOSTABLE_LOW);

    public static final DeferredItem<BlockItem> ALGAE_COVERED_STONES = ITEMS.registerSimpleBlockItem(ModBlocks.ALGAE_COVERED_STONES);
    public static final DeferredItem<BlockItem> FRESHWATER_KELP = blockItem(ModBlocks.FRESHWATER_KELP, BlockItem::new, ContextIntProviders.COMPOSTABLE_LOW);

    public static final DeferredItem<BlockItem> BLUESTEM = blockItem(ModBlocks.BLUESTEM, DoubleHighBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> SWITCHGRASS = blockItem(ModBlocks.SWITCHGRASS, DoubleHighBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> RYEGRASS = blockItem(ModBlocks.RYEGRASS, BlockItem::new, ContextIntProviders.COMPOSTABLE_LOW);
    public static final DeferredItem<BlockItem> FESCUE = blockItem(ModBlocks.FESCUE, BlockItem::new, ContextIntProviders.COMPOSTABLE_LOW);
    public static final DeferredItem<BlockItem> FOXTAIL = blockItem(ModBlocks.FOXTAIL, BlockItem::new, ContextIntProviders.COMPOSTABLE_LOW);
    public static final DeferredItem<BlockItem> SEDGE_TUFT = blockItem(ModBlocks.SEDGE_TUFT, BlockItem::new, ContextIntProviders.COMPOSTABLE_LOW);
    public static final DeferredItem<BlockItem> CLOVER_PATCH = blockItem(ModBlocks.CLOVER_PATCH, BlockItem::new, ContextIntProviders.COMPOSTABLE_LOW);

    public static final DeferredItem<BlockItem> TALL_GOLDENROD = blockItem(ModBlocks.TALL_GOLDENROD, DoubleHighBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> QUEEN_ANNES_LACE = blockItem(ModBlocks.QUEEN_ANNES_LACE, DoubleHighBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> CHICORY = blockItem(ModBlocks.CHICORY, DoubleHighBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> MILKWEED = blockItem(ModBlocks.MILKWEED, DoubleHighBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> PINK_WILD_LUPINE = blockItem(ModBlocks.PINK_WILD_LUPINE, DoubleHighBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> PURPLE_WILD_LUPINE = blockItem(ModBlocks.PURPLE_WILD_LUPINE, DoubleHighBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> RED_WILD_LUPINE = blockItem(ModBlocks.RED_WILD_LUPINE, DoubleHighBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> WHITE_WILD_LUPINE = blockItem(ModBlocks.WHITE_WILD_LUPINE, DoubleHighBlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> BLACK_EYED_SUSAN = blockItem(ModBlocks.BLACK_EYED_SUSAN, BlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> PURPLE_CONEFLOWER = blockItem(ModBlocks.PURPLE_CONEFLOWER, BlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> RED_CONEFLOWER = blockItem(ModBlocks.RED_CONEFLOWER, BlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> ASTER = blockItem(ModBlocks.ASTER, BlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> WHITE_YARROW = blockItem(ModBlocks.WHITE_YARROW, BlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> YELLOW_YARROW = blockItem(ModBlocks.YELLOW_YARROW, BlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> RED_YARROW = blockItem(ModBlocks.RED_YARROW, BlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> RED_CLOVER = blockItem(ModBlocks.RED_CLOVER, BlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> BUTTERCUP = blockItem(ModBlocks.BUTTERCUP, BlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> DAISY_PATCH = blockItem(ModBlocks.DAISY_PATCH, BlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);

    public static final DeferredItem<BlockItem> BLACKTHORN = shrub(ModBlocks.BLACKTHORN, ModBlocks.BLACKTHORN_HARVESTED);
    public static final DeferredItem<BlockItem> WILD_ROSE_BRIAR = blockItem(ModBlocks.WILD_ROSE_BRIAR, BlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> FLOWERING_HAWTHORN = blockItem(ModBlocks.FLOWERING_HAWTHORN, BlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);
    public static final DeferredItem<BlockItem> FRUITING_HAWTHORN = shrub(ModBlocks.FRUITING_HAWTHORN, ModBlocks.HARVESTED_HAWTHORN);
    public static final DeferredItem<BlockItem> HAZEL_SHRUB = shrub(ModBlocks.HAZEL_SHRUB, ModBlocks.HAZEL_SHRUB_HARVESTED);
    public static final DeferredItem<BlockItem> ELDERBERRY_SHRUB = shrub(ModBlocks.ELDERBERRY_SHRUB, ModBlocks.ELDERBERRY_SHRUB_HARVESTED);

    public static final DeferredItem<BlockItem> WHITE_OAK_FALLEN_TWIGS_LIGHT = ITEMS.registerSimpleBlockItem(ModBlocks.WHITE_OAK_FALLEN_TWIGS_LIGHT);
    public static final DeferredItem<BlockItem> WHITE_OAK_FALLEN_TWIGS_MEDIUM = ITEMS.registerSimpleBlockItem(ModBlocks.WHITE_OAK_FALLEN_TWIGS_MEDIUM);
    public static final DeferredItem<BlockItem> WHITE_OAK_FALLEN_TWIGS_HEAVY = ITEMS.registerSimpleBlockItem(ModBlocks.WHITE_OAK_FALLEN_TWIGS_HEAVY);
    public static final DeferredItem<BlockItem> BUR_OAK_FALLEN_TWIGS_LIGHT = ITEMS.registerSimpleBlockItem(ModBlocks.BUR_OAK_FALLEN_TWIGS_LIGHT);
    public static final DeferredItem<BlockItem> BUR_OAK_FALLEN_TWIGS_MEDIUM = ITEMS.registerSimpleBlockItem(ModBlocks.BUR_OAK_FALLEN_TWIGS_MEDIUM);
    public static final DeferredItem<BlockItem> BUR_OAK_FALLEN_TWIGS_HEAVY = ITEMS.registerSimpleBlockItem(ModBlocks.BUR_OAK_FALLEN_TWIGS_HEAVY);
    public static final DeferredItem<BlockItem> FIELD_OAK_FALLEN_TWIGS_LIGHT = ITEMS.registerSimpleBlockItem(ModBlocks.FIELD_OAK_FALLEN_TWIGS_LIGHT);
    public static final DeferredItem<BlockItem> FIELD_OAK_FALLEN_TWIGS_MEDIUM = ITEMS.registerSimpleBlockItem(ModBlocks.FIELD_OAK_FALLEN_TWIGS_MEDIUM);
    public static final DeferredItem<BlockItem> FIELD_OAK_FALLEN_TWIGS_HEAVY = ITEMS.registerSimpleBlockItem(ModBlocks.FIELD_OAK_FALLEN_TWIGS_HEAVY);
    public static final DeferredItem<BlockItem> FALLEN_ACORNS_1 = ITEMS.registerSimpleBlockItem(ModBlocks.FALLEN_ACORNS_1);
    public static final DeferredItem<BlockItem> FALLEN_ACORNS_2 = ITEMS.registerSimpleBlockItem(ModBlocks.FALLEN_ACORNS_2);
    public static final DeferredItem<BlockItem> FALLEN_ACORNS_3 = ITEMS.registerSimpleBlockItem(ModBlocks.FALLEN_ACORNS_3);
    public static final DeferredItem<BlockItem> FALLEN_ACORNS_4 = ITEMS.registerSimpleBlockItem(ModBlocks.FALLEN_ACORNS_4);
    // Mushrooms place their block and are a small snack, all but the shaggy ink cap.
    public static final DeferredItem<BlockItem> FIELD_MUSHROOM = mushroom(ModBlocks.FIELD_MUSHROOM, true);
    public static final DeferredItem<BlockItem> PUFFBALL = mushroom(ModBlocks.PUFFBALL, true);
    public static final DeferredItem<BlockItem> SHAGGY_INK_CAP = mushroom(ModBlocks.SHAGGY_INK_CAP, false);
    public static final DeferredItem<BlockItem> HONEY_FUNGUS = mushroom(ModBlocks.HONEY_FUNGUS, true);
    public static final DeferredItem<BlockItem> BRACKET_FUNGUS = blockItem(ModBlocks.BRACKET_FUNGUS, BlockItem::new, ContextIntProviders.COMPOSTABLE_MEDIUM);

    static {
        for (WoodSet set : ModBlocks.WOOD_SETS) {
            set.registerLeavesItem(ITEMS);
        }
    }

    // Shrub fruit: simple foods, not plantable. Sweet berries are 2 nutrition at a 0.1 saturation modifier;
    // these keep the nutrition but restore less saturation, hazelnuts a little more than the berries.

    public static final DeferredItem<Item> SLOE_BERRIES = food("sloe_berries", 2, 0.05F);
    public static final DeferredItem<Item> HAWTHORN_BERRIES = food("hawthorn_berries", 2, 0.05F);
    public static final DeferredItem<Item> HAZELNUTS = food("hazelnuts", 2, 0.08F);
    public static final DeferredItem<Item> ELDERBERRIES = food("elderberries", 2, 0.05F);

    /** Dropped by oak leaves like apples: a light snack, eaten as quickly as dried kelp. */
    public static final DeferredItem<Item> ACORN = ITEMS.registerItem("acorn", Item::new, () -> new Item.Properties()
        .food(new FoodProperties.Builder().nutrition(1).saturationModifier(0.2F).build(), Consumables.defaultFood().consumeSeconds(0.8F).build())
        .compostable(ContextIntProviders.COMPOSTABLE_LOW));

    static {
        for (WoodSet set : ModBlocks.WOOD_SETS) {
            set.registerItems(ITEMS);
        }
    }

    private ModItems() {
    }

    public static void register(IEventBus modEventBus) {
        ITEMS.register(modEventBus);
    }

    private static DeferredItem<BlockItem> mushroom(DeferredBlock<? extends Block> block, boolean edible) {
        return ITEMS.registerItem(block.getId().getPath(), properties -> new BlockItem(block.get(), properties), () -> {
            Item.Properties properties = new Item.Properties().useBlockDescriptionPrefix().compostable(ContextIntProviders.COMPOSTABLE_MEDIUM);
            return edible ? properties.food(new FoodProperties.Builder().nutrition(1).saturationModifier(0.1F).build()) : properties;
        });
    }

    private static DeferredItem<Item> food(String name, int nutrition, float saturationModifier) {
        FoodProperties food = new FoodProperties.Builder().nutrition(nutrition).saturationModifier(saturationModifier).build();
        return ITEMS.registerItem(name, Item::new, () -> new Item.Properties().food(food).compostable(ContextIntProviders.COMPOSTABLE_LOW));
    }

    /**
     * A fruiting shrub's one item, named after the ripe shrub: it plants the
     * bare (harvested) stage, which grows back to ripe over time. Every stage
     * drops it when broken.
     */
    private static DeferredItem<BlockItem> shrub(DeferredBlock<? extends Block> ripe, DeferredBlock<? extends Block> planted) {
        return ITEMS.registerItem(
            ripe.getId().getPath(),
            properties -> new BlockItem(planted.get(), properties),
            () -> new Item.Properties().useBlockDescriptionPrefix().compostable(ContextIntProviders.COMPOSTABLE_MEDIUM)
        );
    }

    private static DeferredItem<BlockItem> blockItem(
        DeferredBlock<? extends Block> block, BiFunction<Block, Item.Properties, ? extends BlockItem> factory, ResourceKey<ContextIntProvider> compost
    ) {
        return ITEMS.registerItem(
            block.getId().getPath(),
            properties -> factory.apply(block.get(), properties),
            () -> new Item.Properties().useBlockDescriptionPrefix().compostable(compost)
        );
    }
}

/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import java.util.function.BiFunction;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DoubleHighBlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.PlaceOnWaterBlockItem;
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
 * item of its own. Registration order is the creative tab order.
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

    private ModItems() {
    }

    public static void register(IEventBus modEventBus) {
        ITEMS.register(modEventBus);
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

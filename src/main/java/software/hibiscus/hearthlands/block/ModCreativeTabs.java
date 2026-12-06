/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import software.hibiscus.hearthlands.Hearthlands;

/**
 * Two creative tabs: building blocks (ground blocks and the oak woods) and
 * foliage (every plant, shrub and leaf, and the shrub fruit).
 */
public final class ModCreativeTabs {
    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Hearthlands.MODID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> BUILDING_BLOCKS = TABS.register(
        "building_blocks",
        () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup." + Hearthlands.MODID + ".building_blocks"))
            .icon(() -> new ItemStack(ModBlocks.FIELD_OAK.log.get()))
            .displayItems((parameters, output) -> buildingItems().forEach(item -> output.accept(item.get())))
            .build()
    );

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> FOLIAGE = TABS.register(
        "foliage",
        () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup." + Hearthlands.MODID + ".foliage"))
            .icon(() -> new ItemStack(ModItems.CATTAILS.get()))
            .withTabsBefore(BUILDING_BLOCKS.unwrapKey().orElseThrow())
            .displayItems((parameters, output) -> {
                Set<Item> building = new HashSet<>();
                buildingItems().forEach(item -> building.add(item.get()));
                for (DeferredHolder<Item, ? extends Item> item : ModItems.ITEMS.getEntries()) {
                    if (!building.contains(item.get())) {
                        output.accept(item.get());
                    }
                }
            })
            .build()
    );

    private ModCreativeTabs() {
    }

    /** Ground blocks, then each wood in vanilla's order. */
    private static List<DeferredItem<? extends Item>> buildingItems() {
        List<DeferredItem<? extends Item>> items = new ArrayList<>(List.of(
            ModItems.SPARSE_GRASS, ModItems.WET_TURF, ModItems.SILT, ModItems.RIVER_PEBBLES, ModItems.WET_SAND, ModItems.PEBBLY_SAND,
            ModItems.GRASSY_MUD, ModItems.ALGAE_COVERED_STONES
        ));
        for (WoodSet set : ModBlocks.WOOD_SETS) {
            items.addAll(set.buildingItems());
        }
        return items;
    }

    public static void register(IEventBus modEventBus) {
        TABS.register(modEventBus);
    }
}

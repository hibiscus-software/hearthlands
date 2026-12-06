/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import software.hibiscus.hearthlands.Hearthlands;

/** The Hearthlands creative tab, listing every Hearthlands item in registration order. */
public final class ModCreativeTabs {
    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, Hearthlands.MODID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> HEARTHLANDS = TABS.register(
        Hearthlands.MODID,
        () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup." + Hearthlands.MODID))
            .icon(() -> new ItemStack(ModItems.CATTAILS.get()))
            .displayItems(ModItems.ITEMS.getEntries())
            .build()
    );

    private ModCreativeTabs() {
    }

    public static void register(IEventBus modEventBus) {
        TABS.register(modEventBus);
    }
}

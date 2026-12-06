/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

import software.hibiscus.hearthlands.block.ModBlocks;
import software.hibiscus.hearthlands.block.ModCreativeTabs;
import software.hibiscus.hearthlands.block.ModItems;
import software.hibiscus.hearthlands.world.ModBiomeSources;
import software.hibiscus.hearthlands.world.ModChunkGenerators;

@Mod(Hearthlands.MODID)
public class Hearthlands {
    public static final String MODID = "hearthlands";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Hearthlands(IEventBus modEventBus, ModContainer modContainer) {
        ModBlocks.register(modEventBus);
        ModItems.register(modEventBus);
        ModCreativeTabs.register(modEventBus);
        ModBiomeSources.register(modEventBus);
        ModChunkGenerators.register(modEventBus);
    }
}

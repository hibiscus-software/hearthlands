/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.client;

import java.util.List;

import net.minecraft.client.color.block.BlockTintSources;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RegisterBlockStateModels;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

import software.hibiscus.hearthlands.Hearthlands;
import software.hibiscus.hearthlands.block.ModBlocks;

/**
 * Client-only setup. Chunk render layers need no registration in 26.3: each baked quad picks
 * solid, cutout or translucent from its sprite's alpha.
 */
@Mod(value = Hearthlands.MODID, dist = Dist.CLIENT)
public final class HearthlandsClient {
    public HearthlandsClient(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(HearthlandsClient::registerBlockTints);
        modEventBus.addListener(HearthlandsClient::registerBlockStateModels);
    }

    /** Models that tile one large texture over several blocks (grassy mud's top). */
    private static void registerBlockStateModels(RegisterBlockStateModels event) {
        event.registerModel(Identifier.fromNamespaceAndPath(Hearthlands.MODID, "tiled"), TiledBlockModel.Unbaked.MAP_CODEC);
    }

    /**
     * Sparse grass, wet turf and grassy mud take the biome grass colour on tint index 0, like the grass block.
     * Ryegrass, fescue, sedge and clover take it like short grass. Oak leaves carry their own colour and
     * take no tint.
     */
    private static void registerBlockTints(RegisterColorHandlersEvent.BlockTintSources event) {
        event.register(List.of(BlockTintSources.grassBlock()), ModBlocks.SPARSE_GRASS.get(), ModBlocks.WET_TURF.get(), ModBlocks.GRASSY_MUD.get());
        event.register(
            List.of(BlockTintSources.grass()),
            ModBlocks.RYEGRASS.get(), ModBlocks.FESCUE.get(), ModBlocks.SEDGE_TUFT.get(), ModBlocks.CLOVER_PATCH.get()
        );
    }
}

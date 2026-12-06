/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.client;

import java.util.List;

import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.color.block.BlockTintSources;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;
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
     * Ryegrass, fescue, sedge and clover take it like short grass. Oak leaves take the foliage colour.
     */
    private static void registerBlockTints(RegisterColorHandlersEvent.BlockTintSources event) {
        event.register(List.of(BlockTintSources.grassBlock()), ModBlocks.SPARSE_GRASS.get(), ModBlocks.WET_TURF.get(), ModBlocks.GRASSY_MUD.get());
        event.register(
            List.of(BlockTintSources.grass()),
            ModBlocks.RYEGRASS.get(), ModBlocks.FESCUE.get(), ModBlocks.SEDGE_TUFT.get(), ModBlocks.CLOVER_PATCH.get()
        );
        event.register(List.of(BlockTintSources.foliage()), ModBlocks.FIELD_OAK.leaves.get());
        event.register(List.of(foliage(WHITE_OAK_BIAS)), ModBlocks.WHITE_OAK.leaves.get());
        event.register(List.of(foliage(BUR_OAK_BIAS)), ModBlocks.BUR_OAK.leaves.get());
    }

    /**
     * Per-channel multipliers on the biome foliage colour: white oak a little cooler, bur oak darker (field
     * oak takes it as it is). The leaf items' constant tints in the leaves' item definitions use the same.
     */
    private static final float[] WHITE_OAK_BIAS = {0.92F, 1.0F, 1.1F};
    private static final float[] BUR_OAK_BIAS = {0.8F, 0.84F, 0.8F};

    private static BlockTintSource foliage(float[] bias) {
        BlockTintSource base = BlockTintSources.foliage();
        return new BlockTintSource() {
            @Override
            public int color(BlockState state) {
                return scale(base.color(state), bias);
            }

            @Override
            public int colorInWorld(BlockState state, BlockAndTintGetter level, BlockPos pos) {
                return scale(base.colorInWorld(state, level, pos), bias);
            }
        };
    }

    private static int scale(int argb, float[] bias) {
        int r = Math.min(255, Math.round(((argb >> 16) & 0xFF) * bias[0]));
        int g = Math.min(255, Math.round(((argb >> 8) & 0xFF) * bias[1]));
        int b = Math.min(255, Math.round((argb & 0xFF) * bias[2]));
        return (argb & 0xFF000000) | (r << 16) | (g << 8) | b;
    }
}

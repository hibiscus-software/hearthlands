/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.world;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.BiomeSource;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import software.hibiscus.hearthlands.Hearthlands;

/** Registers the Hearthlands biome source type ({@code hearthlands:hearthlands}). */
public final class ModBiomeSources {
    private static final DeferredRegister<MapCodec<? extends BiomeSource>> BIOME_SOURCES =
        DeferredRegister.create(Registries.BIOME_SOURCE, Hearthlands.MODID);

    public static final DeferredHolder<MapCodec<? extends BiomeSource>, MapCodec<HearthlandsBiomeSource>> HEARTHLANDS =
        BIOME_SOURCES.register("hearthlands", () -> HearthlandsBiomeSource.CODEC);

    private ModBiomeSources() {
    }

    public static void register(IEventBus modEventBus) {
        BIOME_SOURCES.register(modEventBus);
    }
}

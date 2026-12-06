/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.ParticleUtils;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FallingParticlesLeavesBlock;
import net.minecraft.world.level.block.sounds.AmbientLeavesBlockSoundPlayer;

/**
 * Leaves whose textures carry their own colour: no biome tint. Falling leaf
 * particles take one fixed colour, the average of the leaf texture.
 */
public class FixedColorLeavesBlock extends FallingParticlesLeavesBlock {
    private final ColorParticleOption particle;

    /**
     * @param particleColor RGB of the falling leaf particles
     */
    public FixedColorLeavesBlock(float leafParticleChance, int particleColor, Properties properties) {
        super(leafParticleChance, AmbientLeavesBlockSoundPlayer.noAmbientSound(), properties);
        this.particle = ColorParticleOption.create(ParticleTypes.TINTED_LEAVES, 0xFF000000 | particleColor);
    }

    @Override
    protected void spawnFallingLeavesParticle(Level level, BlockPos pos, RandomSource random) {
        ParticleUtils.spawnParticleBelow(level, pos, random, this.particle);
    }
}

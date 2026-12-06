/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A one-block shrub with no collision. Thorny shrubs (blackthorn, wild rose
 * briar) slow anything walking through them like a sweet berry bush, without
 * the damage. Breaks when the ground below goes.
 */
public class ShrubBlock extends VegetationBlock {
    /** The sweet berry bush's slow-down. */
    private static final Vec3 THORNS = new Vec3(0.8, 0.75, 0.8);

    private final VoxelShape shape;
    private final boolean thorny;

    public ShrubBlock(VoxelShape shape, boolean thorny, Properties properties) {
        super(properties);
        this.shape = shape;
        this.thorny = thorny;
    }

    @Override
    protected boolean mayPlaceOn(BlockState state, BlockGetter level, BlockPos pos) {
        return state.is(ModBlockTags.MEADOW_PLANT_GROUND);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return this.shape;
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity, InsideBlockEffectApplier effectApplier, boolean isPrecise) {
        if (this.thorny && entity instanceof LivingEntity) {
            entity.makeStuckInBlock(state, THORNS);
        }
    }
}

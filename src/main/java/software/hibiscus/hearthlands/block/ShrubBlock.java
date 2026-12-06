/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BonemealSource;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.CommonHooks;

/**
 * A one-block shrub with no collision. Thorny shrubs (blackthorn, wild rose
 * briar) slow anything walking through them like a sweet berry bush, without
 * the damage. Breaks when the ground below goes.
 *
 * <p>Fruiting shrubs come in three blocks: ripe, harvested and growing. A
 * ripe shrub is picked like a sweet berry bush, dropping its harvest loot
 * table and turning into the harvested shrub. Harvested and growing shrubs
 * grow on to the next stage on random ticks, at a sweet berry bush's pace,
 * or with bone meal. The three share one item, which plants the harvested
 * stage.
 */
public class ShrubBlock extends VegetationBlock implements BonemealableBlock {
    /** The sweet berry bush's slow-down. */
    private static final Vec3 THORNS = new Vec3(0.8, 0.75, 0.8);
    /** One random tick in this many grows a shrub a stage, like a sweet berry bush. */
    private static final int GROWTH_CHANCE = 5;
    private static final int MIN_LIGHT = 9;

    private final VoxelShape shape;
    private final boolean thorny;
    /** The next stage: harvested for a ripe shrub, then growing, then ripe again. Null for shrubs without fruit. */
    private final @Nullable Supplier<? extends Block> next;
    /** For a ripe shrub, what picking it drops; null for the other stages. */
    private final @Nullable ResourceKey<LootTable> harvest;

    public ShrubBlock(VoxelShape shape, boolean thorny, Properties properties) {
        this(shape, thorny, null, null, properties);
    }

    public ShrubBlock(
        VoxelShape shape,
        boolean thorny,
        @Nullable Supplier<? extends Block> next,
        @Nullable ResourceKey<LootTable> harvest,
        Properties properties
    ) {
        super(properties);
        this.shape = shape;
        this.thorny = thorny;
        this.next = next;
        this.harvest = harvest;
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

    /** Harvested and growing shrubs grow on; ripe ones and shrubs without fruit do not. */
    private boolean grows() {
        return this.next != null && this.harvest == null;
    }

    /** This state as the next stage, keeping any hedge joins. */
    private BlockState nextStage(BlockState state) {
        return this.next.get().withPropertiesOf(state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (this.harvest == null) {
            return super.useWithoutItem(state, level, pos, player, hitResult);
        }
        if (level instanceof ServerLevel server) {
            Block.dropFromBlockInteractLootTable(
                server, this.harvest, pos, state, level.getBlockEntity(pos), null, player,
                (serverLevel, stack) -> Block.popResource(serverLevel, pos, stack)
            );
            server.playSound(null, pos, SoundEvents.SWEET_BERRY_BUSH_PICK_BERRIES, SoundSource.BLOCKS, 1.0F, 0.8F + server.getRandom().nextFloat() * 0.4F);
            BlockState picked = this.nextStage(state);
            server.setBlock(pos, picked, Block.UPDATE_CLIENTS);
            server.gameEvent(GameEvent.BLOCK_CHANGE, pos, GameEvent.Context.of(player, picked));
        }
        return InteractionResult.SUCCESS;
    }

    /** Pick-block gives the shrub's one item, whichever stage it is in. */
    @Override
    protected ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state, boolean includeData) {
        Block stage = this;
        for (int i = 0; i < 3 && stage instanceof ShrubBlock shrub && shrub.next != null; i++) {
            ItemStack stack = new ItemStack(stage);
            if (!stack.isEmpty()) {
                return stack;
            }
            stage = shrub.next.get();
        }
        return super.getCloneItemStack(level, pos, state, includeData);
    }

    @Override
    protected boolean isRandomlyTicking(BlockState state) {
        return this.grows();
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (this.grows() && level.getRawBrightness(pos.above(), 0) >= MIN_LIGHT
            && CommonHooks.canCropGrow(level, pos, state, random.nextInt(GROWTH_CHANCE) == 0)) {
            BlockState grown = this.nextStage(state);
            level.setBlock(pos, grown, Block.UPDATE_CLIENTS);
            CommonHooks.fireCropGrowPost(level, pos, state);
            level.gameEvent(GameEvent.BLOCK_CHANGE, pos, GameEvent.Context.of(grown));
        }
    }

    @Override
    public boolean isValidBonemealTarget(LevelReader level, BlockPos pos, BlockState state, BonemealSource source) {
        return this.grows();
    }

    @Override
    public boolean isBonemealSuccess(Level level, RandomSource random, BlockPos pos, BlockState state, BonemealSource source) {
        return true;
    }

    @Override
    public void performBonemeal(ServerLevel level, RandomSource random, BlockPos pos, BlockState state, BonemealSource source) {
        level.setBlock(pos, this.nextStage(state), Block.UPDATE_CLIENTS);
    }
}

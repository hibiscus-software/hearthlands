/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Prediction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;

/**
 * Picking a small ground or bark block up with an empty hand: the block goes
 * and its loot (the same as breaking it) goes straight into the inventory.
 */
final class HandPickup {
    private HandPickup() {
    }

    static InteractionResult pickUp(BlockState state, Level level, BlockPos pos, Player player) {
        if (!player.getMainHandItem().isEmpty()) {
            return InteractionResult.PASS;
        }
        if (level instanceof ServerLevel server) {
            for (ItemStack stack : Block.getDrops(state, server, pos, null, player, ItemStack.EMPTY)) {
                player.getInventory().placeItemBackInInventory(stack, Prediction.SERVER_ONLY);
            }
            server.removeBlock(pos, false);
            server.gameEvent(GameEvent.BLOCK_DESTROY, pos, GameEvent.Context.of(player, state));
            server.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.2F, (server.getRandom().nextFloat() - server.getRandom().nextFloat()) * 1.4F + 2.0F);
        }
        return InteractionResult.SUCCESS;
    }
}

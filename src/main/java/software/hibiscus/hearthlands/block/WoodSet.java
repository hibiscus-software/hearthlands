/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import java.util.List;

import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DoubleHighBlockItem;
import net.minecraft.world.item.HangingSignItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.StandingAndWallBlockItem;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.PressurePlateBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.ShelfBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.block.state.properties.WoodType;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.loot.providers.number.ints.ContextIntProviders;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import software.hibiscus.hearthlands.Hearthlands;

/**
 * One wood's blocks, made like vanilla oak's: logs and wood (plain and
 * stripped), thick and thin branches, planks and what is made of them,
 * signs, a shelf and leaves.
 * No sapling or boats yet. The wall signs share their standing sign's name
 * and loot, as in vanilla.
 */
public final class WoodSet {
    /** Blocks the near plane of the camera intersects count as view-blocking, like vanilla stairs and slabs. */
    private static final BlockBehaviour.StateArgumentPredicate<AABB> NEAR_PLANE_INTERSECTS_OUTLINE = (state, level, pos, nearPlane) -> {
        for (AABB box : state.getOcclusionShape().toAabbs()) {
            if (box.move(pos).intersects(nearPlane)) {
                return true;
            }
        }
        return false;
    };

    public final String name;
    public final BlockSetType setType;
    public final WoodType woodType;

    public final DeferredBlock<RotatedPillarBlock> log;
    public final DeferredBlock<RotatedPillarBlock> wood;
    public final DeferredBlock<RotatedPillarBlock> strippedLog;
    public final DeferredBlock<RotatedPillarBlock> strippedWood;
    public final DeferredBlock<Block> planks;
    public final DeferredBlock<StairBlock> stairs;
    public final DeferredBlock<SlabBlock> slab;
    public final DeferredBlock<FenceBlock> fence;
    public final DeferredBlock<FenceGateBlock> fenceGate;
    public final DeferredBlock<DoorBlock> door;
    public final DeferredBlock<TrapDoorBlock> trapdoor;
    public final DeferredBlock<PressurePlateBlock> pressurePlate;
    public final DeferredBlock<ButtonBlock> button;
    public final DeferredBlock<StandingSignBlock> sign;
    public final DeferredBlock<WallSignBlock> wallSign;
    public final DeferredBlock<CeilingHangingSignBlock> hangingSign;
    public final DeferredBlock<WallHangingSignBlock> wallHangingSign;
    public final DeferredBlock<ShelfBlock> shelf;
    public final DeferredBlock<OakBranchBlock> thickBranch;
    public final DeferredBlock<OakBranchBlock> thinBranch;
    public final DeferredBlock<FixedColorLeavesBlock> leaves;

    /** Building items in vanilla's creative order; filled by {@link #registerItems}. */
    private List<DeferredItem<? extends Item>> buildingItems = List.of();
    private DeferredItem<BlockItem> leavesItem;

    /**
     * @param name   the wood's name, such as {@code field_oak}
     * @param planks map color of planks and stripped wood
     * @param bark   map color of bark
     * @param leafColor RGB of falling leaf particles (the leaves themselves are not tinted)
     */
    public WoodSet(DeferredRegister.Blocks blocks, String name, MapColor planks, MapColor bark, int leafColor) {
        this.name = name;
        this.setType = BlockSetType.register(new BlockSetType(Hearthlands.MODID + ":" + name));
        this.woodType = WoodType.register(new WoodType(Hearthlands.MODID + ":" + name, this.setType));

        this.log = blocks.registerBlock(name + "_log", RotatedPillarBlock::new, () -> logProperties(planks, bark));
        this.wood = blocks.registerBlock(name + "_wood", RotatedPillarBlock::new, () -> woodProperties(bark));
        this.strippedLog = blocks.registerBlock("stripped_" + name + "_log", RotatedPillarBlock::new, () -> logProperties(planks, planks));
        this.strippedWood = blocks.registerBlock("stripped_" + name + "_wood", RotatedPillarBlock::new, () -> woodProperties(planks));
        this.planks = blocks.registerBlock(name + "_planks", Block::new, () -> BlockBehaviour.Properties.of()
            .mapColor(planks).instrument(NoteBlockInstrument.BASS).strength(2.0F, 3.0F).sound(SoundType.WOOD).ignitedByLava());
        this.stairs = blocks.registerBlock(name + "_stairs", p -> new StairBlock(this.planks.get().defaultBlockState(), p) {
        }, () -> BlockBehaviour.Properties.ofLegacyCopy(this.planks.get()).isViewBlocking(NEAR_PLANE_INTERSECTS_OUTLINE));
        this.slab = blocks.registerBlock(name + "_slab", SlabBlock::new,
            () -> BlockBehaviour.Properties.ofLegacyCopy(this.planks.get()).isViewBlocking(NEAR_PLANE_INTERSECTS_OUTLINE));
        this.fence = blocks.registerBlock(name + "_fence", FenceBlock::new, () -> BlockBehaviour.Properties.of()
            .mapColor(planks).forceSolidOn().instrument(NoteBlockInstrument.BASS).strength(2.0F, 3.0F).sound(SoundType.WOOD).ignitedByLava());
        this.fenceGate = blocks.registerBlock(name + "_fence_gate", p -> new FenceGateBlock(this.woodType, p), () -> BlockBehaviour.Properties.of()
            .mapColor(planks).forceSolidOn().instrument(NoteBlockInstrument.BASS).strength(2.0F, 3.0F).ignitedByLava());
        this.door = blocks.registerBlock(name + "_door", p -> new DoorBlock(this.setType, p) {
        }, () -> BlockBehaviour.Properties.of()
            .mapColor(planks).instrument(NoteBlockInstrument.BASS).strength(3.0F).noOcclusion().ignitedByLava().pushReaction(PushReaction.POPPED));
        this.trapdoor = blocks.registerBlock(name + "_trapdoor", p -> new TrapDoorBlock(this.setType, p) {
        }, () -> BlockBehaviour.Properties.of()
            .mapColor(planks).instrument(NoteBlockInstrument.BASS).strength(3.0F).noOcclusion().isValidSpawn((s, l, pos, e) -> false).ignitedByLava());
        this.pressurePlate = blocks.registerBlock(name + "_pressure_plate", p -> new PressurePlateBlock(this.setType, p) {
        }, () -> BlockBehaviour.Properties.of()
            .mapColor(planks).forceSolidOn().instrument(NoteBlockInstrument.BASS).noCollision().strength(0.5F).ignitedByLava()
            .pushReaction(PushReaction.POPPED));
        this.button = blocks.registerBlock(name + "_button", p -> new ButtonBlock(this.setType, 30, p) {
        }, () -> BlockBehaviour.Properties.of().noCollision().strength(0.5F).pushReaction(PushReaction.POPPED));
        this.sign = blocks.registerBlock(name + "_sign", p -> new StandingSignBlock(this.woodType, p), () -> BlockBehaviour.Properties.of()
            .mapColor(planks).forceSolidOn().instrument(NoteBlockInstrument.BASS).noCollision().strength(1.0F).ignitedByLava());
        this.wallSign = blocks.registerBlock(name + "_wall_sign", p -> new WallSignBlock(this.woodType, p), () -> wallVariant(this.sign.get())
            .mapColor(planks).forceSolidOn().instrument(NoteBlockInstrument.BASS).noCollision().strength(1.0F).ignitedByLava());
        this.hangingSign = blocks.registerBlock(name + "_hanging_sign", p -> new CeilingHangingSignBlock(this.woodType, p), () -> BlockBehaviour.Properties.of()
            .mapColor(bark).forceSolidOn().instrument(NoteBlockInstrument.BASS).noCollision().strength(1.0F).ignitedByLava());
        this.wallHangingSign = blocks.registerBlock(name + "_wall_hanging_sign", p -> new WallHangingSignBlock(this.woodType, p),
            () -> wallVariant(this.hangingSign.get())
                .mapColor(bark).forceSolidOn().instrument(NoteBlockInstrument.BASS).noCollision().strength(1.0F).ignitedByLava());
        this.shelf = blocks.registerBlock(name + "_shelf", ShelfBlock::new, () -> BlockBehaviour.Properties.of()
            .mapColor(planks).instrument(NoteBlockInstrument.BASS).sound(SoundType.SHELF).ignitedByLava().strength(2.0F, 3.0F));
        this.thickBranch = blocks.registerBlock(name + "_thick_branch", p -> new OakBranchBlock(8, p), () -> branchProperties(bark));
        this.thinBranch = blocks.registerBlock(name + "_thin_branch", p -> new OakBranchBlock(4, p), () -> branchProperties(bark));
        this.leaves = blocks.registerBlock(name + "_leaves", p -> new FixedColorLeavesBlock(0.01F, leafColor, p), () -> BlockBehaviour.Properties.of()
            .mapColor(MapColor.PLANT)
            .strength(0.2F)
            .randomTicks()
            .sound(SoundType.GRASS)
            .noOcclusion()
            .isValidSpawn((s, l, pos, e) -> e == EntityTypes.OCELOT || e == EntityTypes.PARROT)
            .isSuffocating((s, l, pos) -> false)
            .ignitedByLava()
            .pushReaction(PushReaction.POPPED)
            .isRedstoneConductor((s, l, pos) -> false));
    }

    private static BlockBehaviour.Properties logProperties(MapColor top, MapColor side) {
        return BlockBehaviour.Properties.of()
            .mapColor(state -> state.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y ? top : side)
            .instrument(NoteBlockInstrument.BASS)
            .strength(2.0F)
            .sound(SoundType.WOOD)
            .ignitedByLava();
    }

    private static BlockBehaviour.Properties woodProperties(MapColor color) {
        return BlockBehaviour.Properties.of().mapColor(color).instrument(NoteBlockInstrument.BASS).strength(2.0F).sound(SoundType.WOOD).ignitedByLava();
    }

    /** Like wood, but it lets light and the view through around the bar. */
    private static BlockBehaviour.Properties branchProperties(MapColor color) {
        return woodProperties(color).noOcclusion().isViewBlocking((s, l, pos, nearPlane) -> false).isSuffocating((s, l, pos) -> false);
    }

    /** A wall sign shares its standing sign's name and loot. */
    private static BlockBehaviour.Properties wallVariant(Block standing) {
        return BlockBehaviour.Properties.of().overrideLootTable(standing.getLootTable()).overrideDescription(standing.getDescriptionId());
    }

    /** Registers the building items (logs to shelf, in vanilla's order). */
    public void registerItems(DeferredRegister.Items items) {
        this.buildingItems = List.of(
            block(items, this.log, BlockItem::new, wood()),
            block(items, this.wood, BlockItem::new, wood()),
            block(items, this.strippedLog, BlockItem::new, wood()),
            block(items, this.strippedWood, BlockItem::new, wood()),
            block(items, this.thickBranch, BlockItem::new, wood()),
            block(items, this.thinBranch, BlockItem::new, wood()),
            block(items, this.planks, BlockItem::new, wood()),
            block(items, this.stairs, BlockItem::new, wood()),
            block(items, this.slab, BlockItem::new, new Item.Properties().cookingFuel(ContextIntProviders.COOKING_TIME_WOOD_SLABS)),
            block(items, this.fence, BlockItem::new, wood()),
            block(items, this.fenceGate, BlockItem::new, wood()),
            block(items, this.door, DoubleHighBlockItem::new, new Item.Properties().cookingFuel(ContextIntProviders.COOKING_TIME_WOOD_ITEMS_LARGE)),
            block(items, this.trapdoor, BlockItem::new, wood()),
            block(items, this.pressurePlate, BlockItem::new, wood()),
            block(items, this.button, BlockItem::new, new Item.Properties().cookingFuel(ContextIntProviders.COOKING_TIME_WOOD_ITEMS_EXTRA_SMALL)),
            block(items, this.sign, (b, p) -> new StandingAndWallBlockItem(b, this.wallSign.get(), Direction.DOWN, p),
                new Item.Properties().cookingFuel(ContextIntProviders.COOKING_TIME_WOOD_ITEMS_LARGE).stacksTo(16).signText()),
            block(items, this.hangingSign, (b, p) -> new HangingSignItem(b, this.wallHangingSign.get(), p),
                new Item.Properties().cookingFuel(ContextIntProviders.COOKING_TIME_HANGING_SIGNS).stacksTo(16).signText()),
            block(items, this.shelf, BlockItem::new, new Item.Properties()
                .component(DataComponents.CONTAINER, ItemContainerContents.EMPTY).cookingFuel(ContextIntProviders.COOKING_TIME_WOOD_BLOCKS))
        );
    }

    /** Registers the leaves item; separate so it can sit with the other foliage. */
    public void registerLeavesItem(DeferredRegister.Items items) {
        this.leavesItem = block(items, this.leaves, BlockItem::new, new Item.Properties().compostable(ContextIntProviders.COMPOSTABLE_LOW));
    }

    public List<DeferredItem<? extends Item>> buildingItems() {
        return this.buildingItems;
    }

    public DeferredItem<BlockItem> leavesItem() {
        return this.leavesItem;
    }

    /** Signs and wall signs, for the sign block entity. */
    public Block[] signs() {
        return new Block[] {this.sign.get(), this.wallSign.get()};
    }

    public Block[] hangingSigns() {
        return new Block[] {this.hangingSign.get(), this.wallHangingSign.get()};
    }

    private static Item.Properties wood() {
        return new Item.Properties().cookingFuel(ContextIntProviders.COOKING_TIME_WOOD_BLOCKS);
    }

    private static <B extends Block, I extends BlockItem> DeferredItem<I> block(
        DeferredRegister.Items items, DeferredBlock<B> block, ItemFactory<I> factory, Item.Properties properties
    ) {
        return items.registerItem(block.getId().getPath(), p -> factory.create(block.get(), p), () -> properties.useBlockDescriptionPrefix());
    }

    @FunctionalInterface
    private interface ItemFactory<I extends BlockItem> {
        I create(Block block, Item.Properties properties);
    }
}

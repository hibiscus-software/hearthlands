/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

import software.hibiscus.hearthlands.Hearthlands;

/** Block tags owned by Hearthlands. */
public final class ModBlockTags {
    /**
     * Ground that shore, margin and submerged plants can root in: mud, clay, sand, gravel,
     * dirt-like blocks and the Hearthlands terrain blocks ({@code hearthlands:shore_plant_ground}).
     */
    public static final TagKey<Block> SHORE_PLANT_GROUND = create("shore_plant_ground");
    /**
     * Ground that meadow grasses, wildflowers and shrubs stand on: grass blocks, dirt-like blocks,
     * sparse grass and wet turf ({@code hearthlands:meadow_plant_ground}).
     */
    public static final TagKey<Block> MEADOW_PLANT_GROUND = create("meadow_plant_ground");
    /** Meadow ground plus mud and grassy mud, for sedge ({@code hearthlands:sedge_ground}). */
    public static final TagKey<Block> SEDGE_GROUND = create("sedge_ground");
    /** Oak logs, all-bark wood and branches, which oak branches join ({@code hearthlands:branch_connectable}). */
    public static final TagKey<Block> BRANCH_CONNECTABLE = create("branch_connectable");
    /** Ground leaf litter, twigs, acorns and mushrooms are scattered on when the world generates. */
    public static final TagKey<Block> FOREST_FLOOR_GROUND = create("forest_floor_ground");

    private ModBlockTags() {
    }

    private static TagKey<Block> create(String name) {
        return TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(Hearthlands.MODID, name));
    }
}

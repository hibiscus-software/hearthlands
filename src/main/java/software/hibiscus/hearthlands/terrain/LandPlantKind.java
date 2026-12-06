/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/**
 * Meadow grasses, wildflowers and shrubs. Each kind's block has the same
 * name in lower case.
 */
public enum LandPlantKind {
    RYEGRASS(Group.GRASS, 1),
    FESCUE(Group.GRASS, 1),
    FOXTAIL(Group.GRASS, 1),
    SEDGE_TUFT(Group.GRASS, 1),
    CLOVER_PATCH(Group.GRASS, 1),
    BLUESTEM(Group.GRASS, 2),
    SWITCHGRASS(Group.GRASS, 2),
    TALL_GOLDENROD(Group.FLOWER, 2),
    QUEEN_ANNES_LACE(Group.FLOWER, 2),
    CHICORY(Group.FLOWER, 2),
    MILKWEED(Group.FLOWER, 2),
    PINK_WILD_LUPINE(Group.FLOWER, 2),
    PURPLE_WILD_LUPINE(Group.FLOWER, 2),
    RED_WILD_LUPINE(Group.FLOWER, 2),
    WHITE_WILD_LUPINE(Group.FLOWER, 2),
    BLACK_EYED_SUSAN(Group.FLOWER, 1),
    PURPLE_CONEFLOWER(Group.FLOWER, 1),
    RED_CONEFLOWER(Group.FLOWER, 1),
    ASTER(Group.FLOWER, 1),
    WHITE_YARROW(Group.FLOWER, 1),
    YELLOW_YARROW(Group.FLOWER, 1),
    RED_YARROW(Group.FLOWER, 1),
    RED_CLOVER(Group.FLOWER, 1),
    BUTTERCUP(Group.FLOWER, 1),
    DAISY_PATCH(Group.FLOWER, 1),
    BLACKTHORN(Group.SHRUB, 1),
    WILD_ROSE_BRIAR(Group.SHRUB, 1),
    FLOWERING_HAWTHORN(Group.SHRUB, 1),
    FRUITING_HAWTHORN(Group.SHRUB, 1),
    HAZEL_SHRUB(Group.SHRUB, 1),
    ELDERBERRY_SHRUB(Group.SHRUB, 1);

    /** What a plant counts as in the cover figures. */
    public enum Group {
        GRASS,
        FLOWER,
        SHRUB
    }

    private final Group group;
    private final int height;

    LandPlantKind(Group group, int height) {
        this.group = group;
        this.height = height;
    }

    public Group group() {
        return this.group;
    }

    /** Blocks tall: 2 for double plants (lower and upper half), else 1. */
    public int height() {
        return this.height;
    }

    /** The species a stand counts as: colour variants of lupine, yarrow and coneflower are one species. */
    public LandPlantKind species() {
        return switch (this) {
            case PINK_WILD_LUPINE, RED_WILD_LUPINE, WHITE_WILD_LUPINE -> PURPLE_WILD_LUPINE;
            case YELLOW_YARROW, RED_YARROW -> WHITE_YARROW;
            case RED_CONEFLOWER -> PURPLE_CONEFLOWER;
            default -> this;
        };
    }
}

/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.trees;

/**
 * The trees that grow on open land, each from its own set of templates.
 * More species (willow, cottonwood) are added here with their templates.
 */
public enum TreeKind {
    /** Lone big oaks in open grassland. */
    FIELD_OAK("field_oak"),
    /** Copse oaks. */
    WHITE_OAK("white_oak"),
    /** Lone or paired oaks on drier slopes and crests. */
    BUR_OAK("bur_oak"),
    /** Saplings grown into small trees: copse edges, hedgerows, beside shrubs. */
    YOUNG_OAK("young_oak"),
    /** Standing dead oaks (snags). */
    DEAD_OAK("dead_oak"),
    /** Oaks lying on the ground beside copses. */
    FALLEN_OAK("fallen_oak");

    private final String folder;

    TreeKind(String folder) {
        this.folder = folder;
    }

    /** Folder of the kind's templates under {@code structure/oaks/}. */
    public String folder() {
        return this.folder;
    }
}

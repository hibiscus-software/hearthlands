/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/** Aquatic and waterside plants, grouped by how they stand in the water. */
public enum PlantKind {
    CATTAILS(Form.MARGIN),
    BULRUSH(Form.MARGIN),
    COMMON_REED(Form.TALL_MARGIN),
    PICKERELWEED(Form.MARGIN),
    ARROWHEAD(Form.MARGIN),
    MARSH_MARIGOLD(Form.MARGIN),
    WATERCRESS(Form.MARGIN),
    WHITE_WATER_LILY(Form.SURFACE),
    PINK_WATER_LILY(Form.SURFACE),
    PURPLE_WATER_LILY(Form.SURFACE),
    DUCKWEED(Form.SURFACE),
    FLOATING_PONDWEED(Form.SURFACE),
    EELGRASS(Form.SUBMERGED),
    HORNWORT(Form.SUBMERGED),
    WATERWEED(Form.SUBMERGED),
    ALGAE_COVERED_STONES(Form.BED),
    FRESHWATER_KELP(Form.KELP);

    /** How a plant stands. */
    public enum Form {
        /** Two blocks tall, on wet ground or in water one deep (lower half waterlogged). */
        MARGIN,
        /** Three blocks tall, otherwise like {@link #MARGIN}. */
        TALL_MARGIN,
        /** On top of a water source. */
        SURFACE,
        /** One block under water, on the bed. */
        SUBMERGED,
        /** Small stones on the bed, under water. */
        BED,
        /** A kelp column from the bed to at most one below the surface. */
        KELP
    }

    private final Form form;

    PlantKind(Form form) {
        this.form = form;
    }

    public Form form() {
        return this.form;
    }
}

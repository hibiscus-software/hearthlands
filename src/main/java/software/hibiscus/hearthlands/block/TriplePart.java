/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.block;

import net.minecraft.util.StringRepresentable;

/** Part of a three-block-tall plant, bottom to top. */
public enum TriplePart implements StringRepresentable {
    LOWER("lower"),
    MIDDLE("middle"),
    UPPER("upper");

    private final String name;

    TriplePart(String name) {
        this.name = name;
    }

    /** {@return how many blocks this part sits above the lower part} */
    public int offset() {
        return this.ordinal();
    }

    @Override
    public String getSerializedName() {
        return this.name;
    }

    @Override
    public String toString() {
        return this.name;
    }
}

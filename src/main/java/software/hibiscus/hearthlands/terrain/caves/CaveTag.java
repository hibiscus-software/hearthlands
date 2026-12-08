/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.caves;

/**
 * What the cave sampler says about one block. Everything from {@link #TUNNEL}
 * up is open (air, or the fluid its tag names); where two shapes overlap the
 * higher tag wins.
 */
public final class CaveTag {
    private CaveTag() {
    }

    /** Untouched rock. */
    public static final byte SOLID = 0;
    /** Breakdown on a cavern floor: rock that fell from the ceiling. Solid. */
    public static final byte BREAKDOWN = 1;
    /** Open: a tunnel (tube or keyhole). */
    public static final byte TUNNEL = 2;
    /** Open: a tall, narrow canyon stretch of a tunnel. */
    public static final byte CANYON = 3;
    /** Open: a cavern or a junction room. */
    public static final byte CAVERN = 4;
    /** Open: a vertical shaft between levels. */
    public static final byte SHAFT = 5;
    /** Open: an entrance throat, mouth or the passage behind it. */
    public static final byte ENTRANCE = 6;
    /** Still water in a pool. */
    public static final byte WATER = 7;
    /** Lava at the bottom of the deep level. */
    public static final byte LAVA = 8;

    public static boolean open(byte tag) {
        return tag >= TUNNEL;
    }

    public static boolean air(byte tag) {
        return tag >= TUNNEL && tag < WATER;
    }

    public static boolean fluid(byte tag) {
        return tag >= WATER;
    }

    public static boolean solid(byte tag) {
        return tag < TUNNEL;
    }

    public static String name(byte tag) {
        return switch (tag) {
            case SOLID -> "solid";
            case BREAKDOWN -> "breakdown";
            case TUNNEL -> "tunnel";
            case CANYON -> "canyon";
            case CAVERN -> "cavern";
            case SHAFT -> "shaft";
            case ENTRANCE -> "entrance";
            case WATER -> "water";
            case LAVA -> "lava";
            default -> "?";
        };
    }
}

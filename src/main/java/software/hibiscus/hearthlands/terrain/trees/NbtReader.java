/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.trees;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Just enough of the NBT format to read a structure template's size,
 * palette and blocks without Minecraft. Compounds become maps, lists become
 * lists, numbers their boxed Java types.
 */
final class NbtReader {
    private final DataInputStream in;

    private NbtReader(InputStream in) {
        this.in = new DataInputStream(in);
    }

    /** Reads a gzipped NBT file's root compound. */
    static Map<String, Object> readGzipped(InputStream stream) throws IOException {
        NbtReader reader = new NbtReader(new GZIPInputStream(stream));
        int type = reader.in.readByte();
        if (type != 10) {
            throw new IOException("Root tag is not a compound: " + type);
        }
        reader.in.readUTF();
        @SuppressWarnings("unchecked")
        Map<String, Object> root = (Map<String, Object>) reader.payload(type);
        return root;
    }

    private Object payload(int type) throws IOException {
        return switch (type) {
            case 1 -> this.in.readByte();
            case 2 -> this.in.readShort();
            case 3 -> this.in.readInt();
            case 4 -> this.in.readLong();
            case 5 -> this.in.readFloat();
            case 6 -> this.in.readDouble();
            case 7 -> {
                byte[] bytes = new byte[this.in.readInt()];
                this.in.readFully(bytes);
                yield bytes;
            }
            case 8 -> this.in.readUTF();
            case 9 -> {
                int element = this.in.readByte();
                int length = this.in.readInt();
                List<Object> list = new ArrayList<>(Math.max(0, length));
                for (int i = 0; i < length; i++) {
                    list.add(this.payload(element));
                }
                yield list;
            }
            case 10 -> {
                Map<String, Object> map = new HashMap<>();
                for (int t = this.in.readByte(); t != 0; t = this.in.readByte()) {
                    String name = this.in.readUTF();
                    map.put(name, this.payload(t));
                }
                yield map;
            }
            case 11 -> {
                int[] ints = new int[this.in.readInt()];
                for (int i = 0; i < ints.length; i++) {
                    ints[i] = this.in.readInt();
                }
                yield ints;
            }
            case 12 -> {
                long[] longs = new long[this.in.readInt()];
                for (int i = 0; i < longs.length; i++) {
                    longs[i] = this.in.readLong();
                }
                yield longs;
            }
            default -> throw new IOException("Unknown NBT tag type " + type);
        };
    }
}

package me.cortex.voxy.client.core.vk;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

final class SpirvModule {
    enum Kind { UNIFORM_BUFFER, STORAGE_BUFFER, TEXTURE, IMAGE }

    record Resource(Kind kind, int id, int struct, int imageType, String name) {}

    record Varying(int id, String name) {}

    private static final int NAME = 5, MEMBER_NAME = 6, TYPE_IMAGE = 25, TYPE_SAMPLED_IMAGE = 27, TYPE_STRUCT = 30, TYPE_POINTER = 32, VARIABLE = 59, DECORATE = 71, MEMBER_DECORATE = 72;
    private static final int STORAGE_CONSTANT = 0, STORAGE_INPUT = 1, STORAGE_UNIFORM = 2, STORAGE_OUTPUT = 3, STORAGE_BUFFER = 12;
    static final int BUFFER_BLOCK = 3, LOCATION = 30, BINDING = 33, DESCRIPTOR_SET = 34, OFFSET = 35;

    final int[] code;
    final List<Resource> resources = new ArrayList<>();
    final List<Varying> inputs = new ArrayList<>();
    final List<Varying> outputs = new ArrayList<>();
    private final Int2ObjectOpenHashMap<String> names = new Int2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<String> memberNames = new Long2ObjectOpenHashMap<>();
    private final Long2IntOpenHashMap memberOffsets = new Long2IntOpenHashMap();
    private final Long2IntOpenHashMap decorations = new Long2IntOpenHashMap();
    private final Int2IntOpenHashMap types = new Int2IntOpenHashMap();

    SpirvModule(int[] code) {
        this.code = code;
        var variables = new ArrayList<Integer>();
        for (int i = 5; i < code.length; i += code[i] >>> 16) {
            switch (code[i] & 0xFFFF) {
                case NAME -> this.names.put(code[i + 1], this.string(i + 2));
                case MEMBER_NAME -> this.memberNames.put(key(code[i + 1], code[i + 2]), this.string(i + 3));
                case DECORATE -> this.decorations.put(key(code[i + 1], code[i + 2]), i + 3);
                case MEMBER_DECORATE -> {
                    if (code[i + 3] == OFFSET) {
                        this.memberOffsets.put(key(code[i + 1], code[i + 2]), code[i + 4]);
                    }
                }
                case TYPE_IMAGE, TYPE_SAMPLED_IMAGE, TYPE_STRUCT, TYPE_POINTER -> this.types.put(code[i + 1], i);
                case VARIABLE -> variables.add(i);
            }
        }
        for (int variable : variables) {
            this.addVariable(code[variable + 1], code[variable + 2], code[variable + 3]);
        }
    }

    private void addVariable(int pointer, int id, int storage) {
        int type = this.code[this.types.get(pointer) + 3];
        String name = this.names.getOrDefault(id, "");
        switch (storage) {
            case STORAGE_INPUT, STORAGE_OUTPUT -> {
                if (this.has(id, LOCATION)) {
                    (storage == STORAGE_INPUT ? this.inputs : this.outputs).add(new Varying(id, name));
                }
            }
            case STORAGE_UNIFORM, STORAGE_BUFFER -> {
                boolean writable = storage == STORAGE_BUFFER || this.has(type, BUFFER_BLOCK);
                this.resources.add(new Resource(writable ? Kind.STORAGE_BUFFER : Kind.UNIFORM_BUFFER, id, type, 0, this.names.getOrDefault(type, "")));
            }
            case STORAGE_CONSTANT -> {
                if (!this.types.containsKey(type)) {
                    throw new IllegalStateException("Unsupported uniform type of " + name);
                }
                int instruction = this.types.get(type);
                boolean sampled = (this.code[instruction] & 0xFFFF) == TYPE_SAMPLED_IMAGE;
                int image = sampled ? this.types.get(this.code[instruction + 2]) : instruction;
                this.resources.add(new Resource(sampled ? Kind.TEXTURE : Kind.IMAGE, id, 0, this.imageViewType(image), name));
            }
        }
    }

    private int imageViewType(int instruction) {
        boolean array = this.code[instruction + 5] == 1;
        return switch (this.code[instruction + 3]) {
            case 0 -> array ? 4 : 0;
            case 1 -> array ? 5 : 1;
            case 2 -> 2;
            case 3 -> array ? 6 : 3;
            default -> throw new IllegalStateException("Unsupported image dimension " + this.code[instruction + 3]);
        };
    }

    int memberCount(int struct) {
        return (this.code[this.types.get(struct)] >>> 16) - 2;
    }

    String memberName(int struct, int member) {
        return this.memberNames.getOrDefault(key(struct, member), "");
    }

    int memberOffset(int struct, int member) {
        return this.memberOffsets.get(key(struct, member));
    }

    boolean has(int id, int decoration) {
        return this.decorations.containsKey(key(id, decoration));
    }

    int get(int id, int decoration) {
        return this.has(id, decoration) ? this.code[this.decorations.get(key(id, decoration))] : 0;
    }

    void set(int id, int decoration, int value) {
        this.code[this.decorations.get(key(id, decoration))] = value;
    }

    private String string(int word) {
        var bytes = new byte[256];
        int length = 0;
        for (int i = word; ; i++) {
            for (int shift = 0; shift < 32; shift += 8) {
                byte value = (byte) (this.code[i] >>> shift);
                if (value == 0 || length == bytes.length) {
                    return new String(bytes, 0, length, StandardCharsets.UTF_8);
                }
                bytes[length++] = value;
            }
        }
    }

    private static long key(int id, int index) {
        return ((long) id << 32) | index;
    }
}

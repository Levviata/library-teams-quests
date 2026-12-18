/*
 * Copyright (c) 2026 Levviata
 * SPDX-License-Identifier: LGPL-2.1-only
 */

package com.levviata.reflibquests.io;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.levviata.reflib.api.data.DataNode;

/**
 * A Better Questing database value: an NBT tag with its type id.
 *
 * <p>Better Questing (CleanroomMC/BetterQuesting, {@code NBTConverter} with {@code format = true}) writes its files as JSON
 * in which every key carries the id of its tag type ({@code "name:8"}), a list is an object whose keys are the index and the
 * element's type id ({@code "0:10"}), and byte and int arrays are plain JSON arrays. This class reads that shape into a tree
 * and writes it back the same way, with the keys sorted as Better Questing sorts them.
 */
final class BqTag {

    static final int BYTE = 1;
    static final int SHORT = 2;
    static final int INT = 3;
    static final int LONG = 4;
    static final int FLOAT = 5;
    static final int DOUBLE = 6;
    static final int BYTES = 7;
    static final int STRING = 8;
    static final int LIST = 9;
    static final int COMPOUND = 10;
    static final int INTS = 11;

    final int id;
    /** Number, String, List&lt;BqTag&gt;, Map&lt;String, BqTag&gt;, byte[] or int[], by {@link #id}. */
    final Object value;

    private BqTag(int id, Object value) {
        this.id = id;
        this.value = value;
    }

    // ---- building ----------------------------------------------------------------------------------------------

    static BqTag bool(boolean v) {
        return new BqTag(BYTE, (byte) (v ? 1 : 0));
    }

    static BqTag integer(int v) {
        return new BqTag(INT, v);
    }

    static BqTag shrt(int v) {
        return new BqTag(SHORT, (short) v);
    }

    static BqTag lng(long v) {
        return new BqTag(LONG, v);
    }

    static BqTag flt(float v) {
        return new BqTag(FLOAT, v);
    }

    static BqTag str(String v) {
        return new BqTag(STRING, v == null ? "" : v);
    }

    static BqTag ints(int[] v) {
        return new BqTag(INTS, v);
    }

    static BqTag bytes(byte[] v) {
        return new BqTag(BYTES, v);
    }

    static BqTag list(List<BqTag> v) {
        return new BqTag(LIST, new ArrayList<>(v));
    }

    static BqTag compound() {
        return new BqTag(COMPOUND, new LinkedHashMap<String, BqTag>());
    }

    /** Sets a key of a compound and returns the compound. */
    @SuppressWarnings("unchecked")
    BqTag put(String key, BqTag tag) {
        ((Map<String, BqTag>) value).put(key, tag);
        return this;
    }

    BqTag put(String key, boolean v) {
        return put(key, bool(v));
    }

    BqTag put(String key, int v) {
        return put(key, integer(v));
    }

    BqTag put(String key, String v) {
        return put(key, str(v));
    }

    // ---- reading -----------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    Map<String, BqTag> map() {
        return value instanceof Map ? (Map<String, BqTag>) value : Map.of();
    }

    @SuppressWarnings("unchecked")
    List<BqTag> items() {
        return value instanceof List ? (List<BqTag>) value : List.of();
    }

    boolean has(String key) {
        return map().containsKey(key);
    }

    BqTag get(String key) {
        return map().get(key);
    }

    BqTag compoundOf(String key) {
        BqTag t = get(key);
        return t != null && t.id == COMPOUND ? t : compound();
    }

    List<BqTag> listOf(String key) {
        BqTag t = get(key);
        return t != null && t.id == LIST ? t.items() : List.of();
    }

    String string(String key, String def) {
        BqTag t = get(key);
        return t != null && t.id == STRING ? (String) t.value : def;
    }

    private Number number() {
        return value instanceof Number n ? n : 0;
    }

    private static boolean numeric(BqTag t) {
        return t != null && t.id >= BYTE && t.id <= DOUBLE;
    }

    int integer(String key, int def) {
        BqTag t = get(key);
        return numeric(t) ? t.number().intValue() : def;
    }

    long lng(String key, long def) {
        BqTag t = get(key);
        return numeric(t) ? t.number().longValue() : def;
    }

    float flt(String key, float def) {
        BqTag t = get(key);
        return numeric(t) ? t.number().floatValue() : def;
    }

    boolean bool(String key, boolean def) {
        BqTag t = get(key);
        return numeric(t) ? t.number().doubleValue() != 0 : def;
    }

    int[] intArray(String key) {
        BqTag t = get(key);
        if (t != null && t.id == INTS) {
            return (int[]) t.value;
        }
        if (t != null && t.id == LIST) {
            // Older files kept the prerequisites as a list of longs, which Better Questing still reads (QuestInstance.readFromNBT).
            List<BqTag> in = t.items();
            int[] out = new int[in.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = numeric(in.get(i)) ? in.get(i).number().intValue() : -1;
            }
            return out;
        }
        return new int[0];
    }

    byte[] byteArray(String key) {
        BqTag t = get(key);
        return t != null && t.id == BYTES ? (byte[]) t.value : new byte[0];
    }

    // ---- JSON in -----------------------------------------------------------------------------------------------

    /**
     * Reads a parsed Better Questing JSON object. A key whose last colon is followed by a tag id gives the name and the type;
     * a key without one has no type, which Better Questing infers from the value (NBTConverter.fallbackTagID), and so does this.
     */
    static BqTag fromJson(DataNode.Compound root) {
        return read(root, COMPOUND);
    }

    private static BqTag read(DataNode node, int id) {
        int type = id > 0 ? id : infer(node);
        switch (type) {
            case BYTE:
            case SHORT:
            case INT:
            case LONG:
            case FLOAT:
            case DOUBLE:
                return new BqTag(type, convert(numberOf(node), type));
            case STRING:
                return new BqTag(STRING, node instanceof DataNode.Str s ? s.value() : "");
            case BYTES: {
                List<DataNode> in = node instanceof DataNode.Lst l ? l.items() : List.of();
                byte[] out = new byte[in.size()];
                for (int i = 0; i < out.length; i++) {
                    out[i] = (byte) numberOf(in.get(i)).intValue();
                }
                return new BqTag(BYTES, out);
            }
            case INTS: {
                List<DataNode> in = node instanceof DataNode.Lst l ? l.items() : List.of();
                int[] out = new int[in.size()];
                for (int i = 0; i < out.length; i++) {
                    out[i] = numberOf(in.get(i)).intValue();
                }
                return new BqTag(INTS, out);
            }
            case LIST: {
                List<BqTag> out = new ArrayList<>();
                if (node instanceof DataNode.Compound c) {
                    // Entries are ordered by the number before the colon, as the file wrote them.
                    TreeMap<Long, BqTag> byIndex = new TreeMap<>();
                    long fallback = 0;
                    for (Map.Entry<String, DataNode> e : c.entries().entrySet()) {
                        String[] parts = split(e.getKey());
                        long index = parseIndex(parts[0], fallback++);
                        byIndex.put(index, read(e.getValue(), Integer.parseInt(parts[1])));
                    }
                    out.addAll(byIndex.values());
                } else if (node instanceof DataNode.Lst l) {
                    for (DataNode item : l.items()) {
                        out.add(read(item, 0));
                    }
                }
                return new BqTag(LIST, out);
            }
            default: {
                Map<String, BqTag> out = new LinkedHashMap<>();
                if (node instanceof DataNode.Compound c) {
                    for (Map.Entry<String, DataNode> e : c.entries().entrySet()) {
                        String[] parts = split(e.getKey());
                        out.put(parts[0], read(e.getValue(), Integer.parseInt(parts[1])));
                    }
                }
                return new BqTag(COMPOUND, out);
            }
        }
    }

    /** The name and the type id of a key; the type id is "0" when the key has none. */
    private static String[] split(String key) {
        int colon = key.lastIndexOf(':');
        if (colon > 0) {
            try {
                int id = Byte.parseByte(key.substring(colon + 1));
                return new String[] {key.substring(0, colon), String.valueOf(id)};
            } catch (NumberFormatException ex) {
                // not a type id: the colon is part of the name
            }
        }
        return new String[] {key, "0"};
    }

    private static long parseIndex(String text, long fallback) {
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static Number numberOf(DataNode n) {
        if (n instanceof DataNode.Int i) {
            return i.value();
        }
        if (n instanceof DataNode.Lng l) {
            return l.value();
        }
        if (n instanceof DataNode.Dbl d) {
            return d.value();
        }
        if (n instanceof DataNode.Bool b) {
            return b.value() ? 1 : 0;
        }
        return 0;
    }

    private static Number convert(Number n, int type) {
        switch (type) {
            case BYTE:
                return n.byteValue();
            case SHORT:
                return n.shortValue();
            case INT:
                return n.intValue();
            case LONG:
                return n.longValue();
            case FLOAT:
                return n.floatValue();
            default:
                return n.doubleValue();
        }
    }

    /** Better Questing's own guess for a value with no type (NBTConverter.fallbackTagID). */
    private static int infer(DataNode node) {
        if (node instanceof DataNode.Compound) {
            return COMPOUND;
        }
        if (node instanceof DataNode.Lst) {
            return LIST;
        }
        if (node instanceof DataNode.Str) {
            return STRING;
        }
        if (node instanceof DataNode.Bool) {
            return BYTE;
        }
        return node instanceof DataNode.Dbl ? DOUBLE : LONG;
    }

    // ---- DataNode (the mod's own data model) -------------------------------------------------------------------

    /**
     * The value as this mod keeps data, the same way {@code NbtBridge.fromNbt} does it: a byte of 0 or 1 is a boolean, shorts and
     * ints are ints, floats and doubles are doubles, and byte and int arrays are lists of ints. Type widths are not kept.
     */
    DataNode toNode() {
        switch (id) {
            case BYTE: {
                int v = number().intValue();
                return v == 0 || v == 1 ? new DataNode.Bool(v == 1) : new DataNode.Int(v);
            }
            case SHORT:
            case INT:
                return new DataNode.Int(number().intValue());
            case LONG:
                return new DataNode.Lng(number().longValue());
            case FLOAT:
            case DOUBLE:
                return new DataNode.Dbl(number().doubleValue());
            case STRING:
                return new DataNode.Str((String) value);
            case BYTES: {
                List<DataNode> out = new ArrayList<>();
                for (byte b : (byte[]) value) {
                    out.add(new DataNode.Int(b));
                }
                return new DataNode.Lst(out);
            }
            case INTS: {
                List<DataNode> out = new ArrayList<>();
                for (int i : (int[]) value) {
                    out.add(new DataNode.Int(i));
                }
                return new DataNode.Lst(out);
            }
            case LIST: {
                List<DataNode> out = new ArrayList<>();
                for (BqTag t : items()) {
                    out.add(t.toNode());
                }
                return new DataNode.Lst(out);
            }
            default: {
                Map<String, DataNode> out = new LinkedHashMap<>();
                for (Map.Entry<String, BqTag> e : map().entrySet()) {
                    out.put(e.getKey(), e.getValue().toNode());
                }
                return new DataNode.Compound(out);
            }
        }
    }

    DataNode.Compound toCompoundNode() {
        return toNode() instanceof DataNode.Compound c ? c : DataNode.Compound.empty();
    }

    /** The inverse of {@link #toNode()}, the way {@code NbtBridge.toNbt} reads a node back. */
    static BqTag fromNode(DataNode node) {
        if (node instanceof DataNode.Str s) {
            return str(s.value());
        } else if (node instanceof DataNode.Int i) {
            return integer(i.value());
        } else if (node instanceof DataNode.Lng l) {
            return lng(l.value());
        } else if (node instanceof DataNode.Dbl d) {
            return new BqTag(DOUBLE, d.value());
        } else if (node instanceof DataNode.Bool b) {
            return bool(b.value());
        } else if (node instanceof DataNode.Lst l) {
            List<BqTag> out = new ArrayList<>();
            for (DataNode item : l.items()) {
                out.add(fromNode(item));
            }
            return list(out);
        } else if (node instanceof DataNode.Compound c) {
            BqTag out = compound();
            for (Map.Entry<String, DataNode> e : c.entries().entrySet()) {
                out.put(e.getKey(), fromNode(e.getValue()));
            }
            return out;
        }
        return compound();
    }

    // ---- the whole tag kept as typed JSON text, to carry data this mod has no place for ------------------------------

    /** The tag as a typed JSON string, for data that has to come back out exactly as it came in. */
    String toJsonText() {
        StringBuilder sb = new StringBuilder();
        write(sb, this, 0, false);
        return sb.toString();
    }

    static BqTag fromJsonText(String text) {
        // Throws IllegalArgumentException when the text is not a tag, so a damaged carried copy is reported, not turned into an empty one.
        try {
            return fromJson(com.levviata.reflib.api.data.Snbt.parseLenient(text));
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("not a Better Questing tag: " + ex.getMessage(), ex);
        }
    }

    // ---- JSON out ----------------------------------------------------------------------------------------------

    /** Writes this tag as Better Questing writes a database file: typed keys, sorted, two-space indent. */
    String toPrettyJson() {
        StringBuilder sb = new StringBuilder();
        write(sb, this, 0, true);
        sb.append('\n');
        return sb.toString();
    }

    private static void write(StringBuilder sb, BqTag tag, int depth, boolean pretty) {
        switch (tag.id) {
            case BYTE:
            case SHORT:
            case INT:
            case LONG:
                sb.append(tag.number().longValue());
                break;
            case FLOAT:
            case DOUBLE: {
                double d = tag.number().doubleValue();
                if (Double.isNaN(d) || Double.isInfinite(d)) {
                    sb.append('0');
                } else {
                    sb.append(tag.id == FLOAT ? Float.toString(tag.number().floatValue()) : Double.toString(d));
                }
                break;
            }
            case STRING:
                quote(sb, (String) tag.value);
                break;
            case BYTES: {
                byte[] a = (byte[]) tag.value;
                sb.append('[');
                for (int i = 0; i < a.length; i++) {
                    sb.append(i == 0 ? "" : ",").append(a[i]);
                }
                sb.append(']');
                break;
            }
            case INTS: {
                int[] a = (int[]) tag.value;
                sb.append('[');
                for (int i = 0; i < a.length; i++) {
                    sb.append(i == 0 ? "" : ",").append(a[i]);
                }
                sb.append(']');
                break;
            }
            case LIST: {
                List<BqTag> items = tag.items();
                if (items.isEmpty()) {
                    sb.append("{}");
                    break;
                }
                sb.append('{');
                for (int i = 0; i < items.size(); i++) {
                    sb.append(i == 0 ? "" : ",");
                    newline(sb, depth + 1, pretty);
                    quote(sb, i + ":" + items.get(i).id);
                    sb.append(pretty ? ": " : ":");
                    write(sb, items.get(i), depth + 1, pretty);
                }
                newline(sb, depth, pretty);
                sb.append('}');
                break;
            }
            default: {
                // Better Questing writes a compound's keys in sorted order (NBTConverter.NBTtoJSON_Compound uses a TreeSet).
                Map<String, BqTag> sorted = new TreeMap<>(tag.map());
                if (sorted.isEmpty()) {
                    sb.append("{}");
                    break;
                }
                sb.append('{');
                boolean first = true;
                for (Map.Entry<String, BqTag> e : sorted.entrySet()) {
                    sb.append(first ? "" : ",");
                    first = false;
                    newline(sb, depth + 1, pretty);
                    quote(sb, e.getKey() + ":" + e.getValue().id);
                    sb.append(pretty ? ": " : ":");
                    write(sb, e.getValue(), depth + 1, pretty);
                }
                newline(sb, depth, pretty);
                sb.append('}');
                break;
            }
        }
    }

    private static void newline(StringBuilder sb, int depth, boolean pretty) {
        if (pretty) {
            sb.append('\n');
            for (int i = 0; i < depth; i++) {
                sb.append("  ");
            }
        }
    }

    private static void quote(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
    }
}

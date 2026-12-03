package com.ptcgo.revival.unity;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Unity type trees: the node blob stored per serialized type, and the generic object reader/writer driven by it
 * (UnityPy's TypeTreeNode.parse_blob and TypeTreeHelper.read_value/write_value). Values are plain Java objects:
 * classes are {@code LinkedHashMap<String,Object>}, vectors {@code List}, byte vectors and TypelessData
 * {@code byte[]}, pairs {@code Object[2]}, strings {@code String}, numbers boxed (unsigned 32-bit as Long).
 */
public final class TypeTree {
    private TypeTree() {}

    static final int ALIGN = 0x4000;

    public static final class Node {
        public final String type;
        public final String name;
        public final int level;
        public final int byteSize;
        public final int metaFlag;
        public final List<Node> children = new ArrayList<>();

        Node(String type, String name, int level, int byteSize, int metaFlag) {
            this.type = type;
            this.name = name;
            this.level = level;
            this.byteSize = byteSize;
            this.metaFlag = metaFlag;
        }

        boolean aligned() { return (metaFlag & ALIGN) != 0; }

        public Node child(String n) {
            for (Node c : children) if (c.name.equals(n)) return c;
            return null;
        }
    }

    private static Map<Integer, String> common;

    static synchronized Map<Integer, String> commonStrings() {
        if (common == null) {
            Map<Integer, String> m = new HashMap<>();
            try (InputStream in = TypeTree.class.getResourceAsStream("/unity/common_strings.txt")) {
                if (in == null) throw new IllegalStateException("unity/common_strings.txt missing");
                BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                for (String line; (line = br.readLine()) != null; ) {
                    int tab = line.indexOf('\t');
                    if (tab > 0) m.put(Integer.parseInt(line.substring(0, tab)), line.substring(tab + 1));
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            common = m;
        }
        return common;
    }

    /** Parses a blob-format tree (serialized file versions 10 and 12+). */
    static Node parseBlob(BinReader r, int version) {
        if (version >= 23) {
            r.bytes(4);
            r.s32();
        }
        int count = r.s32();
        int strSize = r.s32();
        int nodeSize = version >= 19 ? 32 : 24;
        int nodesAt = r.pos;
        r.pos += nodeSize * count;
        byte[] strings = r.bytes(strSize);
        int after = r.pos;
        r.pos = nodesAt;
        Node fakeRoot = new Node("", "", -1, 0, 0);
        List<Node> stack = new ArrayList<>();
        Node parent = fakeRoot, prev = fakeRoot;
        for (int i = 0; i < count; i++) {
            r.u16(); // version
            int level = r.u8();
            r.u8(); // type flags
            int typeOff = r.s32();
            int nameOff = r.s32();
            int byteSize = r.s32();
            r.s32(); // index
            int meta = r.s32();
            if (version >= 19) r.s64();
            Node n = new Node(str(strings, typeOff), str(strings, nameOff), level, byteSize, meta);
            if (n.level > prev.level) {
                stack.add(parent);
                parent = prev;
            } else if (n.level < prev.level) {
                while (n.level <= parent.level) parent = stack.remove(stack.size() - 1);
            }
            parent.children.add(n);
            prev = n;
        }
        r.pos = after;
        return fakeRoot.children.isEmpty() ? null : fakeRoot.children.get(0);
    }

    private static String str(byte[] buf, int value) {
        if ((value & 0x80000000) == 0) {
            int end = value;
            while (end < buf.length && buf[end] != 0) end++;
            return new String(buf, value, end - value, StandardCharsets.UTF_8);
        }
        int off = value & 0x7fffffff;
        return commonStrings().getOrDefault(off, String.valueOf(off));
    }

    // ---- values -------------------------------------------------------------------------------------------

    public static Object read(Node node, BinReader r) {
        boolean align = node.aligned();
        Object value;
        switch (node.type) {
            case "SInt8" -> value = r.s8();
            case "UInt8", "char" -> value = r.u8();
            case "short", "SInt16" -> value = r.s16();
            case "unsigned short", "UInt16" -> value = r.u16();
            case "int", "SInt32" -> value = r.s32();
            case "unsigned int", "UInt32", "Type*" -> value = r.u32();
            case "long long", "SInt64", "unsigned long long", "UInt64", "FileSize" -> value = r.s64();
            case "float" -> value = r.f32();
            case "double" -> value = r.f64();
            case "bool" -> value = r.bool();
            case "string" -> value = r.alignedString();
            case "TypelessData" -> value = r.bytes(r.s32());
            case "pair" -> value = new Object[] {read(node.children.get(0), r), read(node.children.get(1), r)};
            default -> {
                if (!node.children.isEmpty() && node.children.get(0).type.equals("Array")) {
                    Node array = node.children.get(0);
                    if (array.aligned()) align = true;
                    int size = r.s32();
                    if (size < 0) throw new IllegalStateException("negative array length");
                    Node sub = array.children.get(1);
                    if (isByte(sub.type)) {
                        value = r.bytes(size);
                        if (sub.aligned()) r.align(4);
                    } else {
                        List<Object> list = new ArrayList<>(Math.min(size, 1 << 16));
                        for (int i = 0; i < size; i++) list.add(read(sub, r));
                        value = list;
                    }
                } else {
                    Map<String, Object> map = new LinkedHashMap<>();
                    for (Node c : node.children) map.put(c.name, read(c, r));
                    value = map;
                }
            }
        }
        if (align) r.align(4);
        return value;
    }

    private static boolean isByte(String t) {
        return t.equals("UInt8") || t.equals("SInt8") || t.equals("char");
    }

    public static void write(Node node, Object value, BinWriter w) {
        boolean align = node.aligned();
        switch (node.type) {
            case "SInt8", "UInt8", "char" -> w.u8(num(value).intValue());
            case "short", "SInt16", "unsigned short", "UInt16" -> w.u16(num(value).intValue());
            case "int", "SInt32" -> w.s32(num(value).intValue());
            case "unsigned int", "UInt32", "Type*" -> w.u32(num(value).longValue());
            case "long long", "SInt64", "unsigned long long", "UInt64", "FileSize" -> w.s64(num(value).longValue());
            case "float" -> w.f32(num(value).floatValue());
            case "double" -> w.f64(num(value).doubleValue());
            case "bool" -> w.bool(Boolean.TRUE.equals(value));
            case "string" -> w.alignedString(value == null ? "" : (String) value);
            case "TypelessData" -> {
                byte[] b = (byte[]) value;
                w.s32(b.length).bytes(b);
            }
            case "pair" -> {
                Object[] p = (Object[]) value;
                write(node.children.get(0), p[0], w);
                write(node.children.get(1), p[1], w);
            }
            default -> {
                if (!node.children.isEmpty() && node.children.get(0).type.equals("Array")) {
                    Node array = node.children.get(0);
                    if (array.aligned()) align = true;
                    Node sub = array.children.get(1);
                    if (value instanceof byte[] b) {
                        w.s32(b.length).bytes(b);
                        if (sub.aligned()) w.align(4);
                    } else {
                        List<?> list = (List<?>) value;
                        w.s32(list.size());
                        for (Object o : list) write(sub, o, w);
                    }
                } else {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> map = (Map<String, Object>) value;
                    for (Node c : node.children) {
                        if (!map.containsKey(c.name)) throw new IllegalArgumentException("missing field " + c.name);
                        write(c, map.get(c.name), w);
                    }
                }
            }
        }
        if (align) w.align(4);
    }

    private static Number num(Object v) {
        if (v instanceof Number n) return n;
        if (v instanceof Boolean b) return b ? 1 : 0;
        throw new IllegalArgumentException("not a number: " + v);
    }
}

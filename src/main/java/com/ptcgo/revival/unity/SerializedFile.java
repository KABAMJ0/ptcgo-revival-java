package com.ptcgo.revival.unity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A Unity serialized file (the {@code CAB-...} node of a bundle): types with their type trees, the object table
 * and the raw object data. Only what this server edits is modelled; everything else (type metadata, ref types,
 * user information) is copied byte-for-byte. Mirrors UnityPy's SerializedFile parse/save layout.
 */
public final class SerializedFile {
    public static final int CLASS_TEXTURE2D = 28;
    public static final int CLASS_ASSET_BUNDLE = 142;

    public static final class SType {
        public final int classId;
        public final TypeTree.Node tree;

        SType(int classId, TypeTree.Node tree) {
            this.classId = classId;
            this.tree = tree;
        }
    }

    public static final class ObjectInfo {
        public long pathId;
        public final int typeId;
        public final int classId;
        public final int scriptTypeIndex;
        public final int stripped;
        public final int destroyed;
        public byte[] data;
        public final SType type;

        ObjectInfo(long pathId, int typeId, int classId, int scriptTypeIndex, int stripped, int destroyed, byte[] data,
                   SType type) {
            this.pathId = pathId;
            this.typeId = typeId;
            this.classId = classId;
            this.scriptTypeIndex = scriptTypeIndex;
            this.stripped = stripped;
            this.destroyed = destroyed;
            this.data = data;
            this.type = type;
        }

        public ObjectInfo copyWithPathId(long newPathId) {
            return new ObjectInfo(newPathId, typeId, classId, scriptTypeIndex, stripped, destroyed, data.clone(), type);
        }
    }

    public final int version;
    public final boolean bigEndian;
    private final byte[] reserved;
    private final long unknown22;
    public String unityVersion;
    public int targetPlatform;
    public boolean enableTypeTree;
    private byte[] typesRaw;
    public final List<SType> types = new ArrayList<>();
    private int bigIdEnabled;
    /** Objects by path id, in path-id order (UnityPy writes them sorted). */
    public final TreeMap<Long, ObjectInfo> objects = new TreeMap<>();
    private final List<Object[]> scriptTypes = new ArrayList<>(); // {fileIndex, localId}
    private byte[] externalsAndTail;

    private SerializedFile(int version, boolean bigEndian, byte[] reserved, long unknown22) {
        this.version = version;
        this.bigEndian = bigEndian;
        this.reserved = reserved;
        this.unknown22 = unknown22;
    }

    public static SerializedFile read(byte[] data) {
        BinReader r = new BinReader(data, true);
        long metadataSize = r.u32();
        long fileSize = r.u32();
        int version = r.s32();
        long dataOffset = r.u32();
        if (version < 9) throw new UnsupportedOperationException("serialized file version " + version);
        boolean big = r.bool();
        byte[] reserved = r.bytes(3);
        long unknown = 0;
        if (version >= 22) {
            metadataSize = r.u32();
            fileSize = r.s64();
            dataOffset = r.s64();
            unknown = r.s64();
        }
        r.bigEndian = big;
        SerializedFile f = new SerializedFile(version, big, reserved, unknown);
        if (version >= 7) f.unityVersion = r.cstring();
        if (version >= 8) f.targetPlatform = r.s32();
        f.enableTypeTree = version < 13 || r.bool();

        int typesStart = r.pos;
        int typeCount = r.s32();
        for (int i = 0; i < typeCount; i++) f.types.add(f.readType(r));
        f.typesRaw = Arrays.copyOfRange(data, typesStart, r.pos);
        if (version >= 7 && version < 14) f.bigIdEnabled = r.s32();

        int objectCount = r.s32();
        for (int i = 0; i < objectCount; i++) {
            long pathId;
            if (f.bigIdEnabled != 0) pathId = r.s64();
            else if (version < 14) pathId = r.s32();
            else {
                r.align(4);
                pathId = r.s64();
            }
            long start = version >= 22 ? r.s64() : r.u32();
            int size = r.s32();
            int typeId = r.s32();
            int classId;
            SType type = null;
            if (version < 16) {
                classId = r.u16();
                for (SType t : f.types) if (t.classId == typeId) { type = t; break; }
            } else {
                type = f.types.get(typeId);
                classId = type.classId;
            }
            int destroyed = version < 11 ? r.u16() : 0;
            int scriptIdx = version >= 11 && version < 17 ? r.s16() : -1;
            int stripped = version == 15 || version == 16 ? r.u8() : 0;
            int at = (int) (start + dataOffset);
            byte[] objData = Arrays.copyOfRange(data, at, at + size);
            f.objects.put(pathId, new ObjectInfo(pathId, typeId, classId, scriptIdx, stripped, destroyed, objData, type));
        }
        if (version >= 11) {
            int n = r.s32();
            for (int i = 0; i < n; i++) {
                int fileIndex = r.s32();
                long local;
                if (version < 14) local = r.s32();
                else {
                    r.align(4);
                    local = r.s64();
                }
                f.scriptTypes.add(new Object[] {fileIndex, local});
            }
        }
        // externals, ref types and user information carry no alignment: kept verbatim.
        int tailStart = r.pos;
        int metaEnd = (int) (version >= 22 ? 48 + metadataSize : 20 + metadataSize);
        f.externalsAndTail = Arrays.copyOfRange(data, tailStart, Math.max(tailStart, Math.min(metaEnd, data.length)));
        return f;
    }

    private SType readType(BinReader r) {
        int classId = r.s32();
        if (version >= 16) r.bool();
        int scriptTypeIndex = version >= 17 ? r.s16() : -1;
        if (version >= 13) {
            if ((version < 16 && classId < 0) || (version >= 16 && classId == 114)) r.bytes(16);
            r.bytes(16);
        }
        TypeTree.Node tree = null;
        if (enableTypeTree) {
            int serializedSize = -1;
            if (version >= 23) {
                r.bytes(16);
                serializedSize = r.s32();
            }
            if (version >= 12 || version == 10) {
                if (version < 23 || serializedSize != 0) tree = TypeTree.parseBlob(r, version);
            } else {
                throw new UnsupportedOperationException("legacy type tree (version " + version + ")");
            }
            if (version >= 21) {
                int n = r.s32();
                r.pos += 4 * n;
            }
        }
        return new SType(classId, tree);
    }

    public byte[] save() {
        BinWriter meta = new BinWriter(bigEndian);
        BinWriter data = new BinWriter(bigEndian);
        if (version >= 7) meta.cstring(unityVersion);
        if (version >= 8) meta.s32(targetPlatform);
        if (version >= 13) meta.bool(enableTypeTree);
        meta.bytes(typesRaw);
        if (version >= 7 && version < 14) meta.s32(bigIdEnabled);
        meta.s32(objects.size());
        for (ObjectInfo o : objects.values()) {
            if (bigIdEnabled != 0) meta.s64(o.pathId);
            else if (version < 14) meta.s32((int) o.pathId);
            else {
                meta.align(4);
                meta.s64(o.pathId);
            }
            if (version >= 22) meta.s64(data.position());
            else meta.u32(data.position());
            meta.s32(o.data.length);
            data.bytes(o.data);
            data.align(8);
            meta.s32(o.typeId);
            if (version < 16) meta.u16(o.classId);
            if (version < 11) meta.u16(o.destroyed);
            if (version >= 11 && version < 17) meta.u16(o.scriptTypeIndex);
            if (version == 15 || version == 16) meta.u8(o.stripped);
        }
        if (version >= 11) {
            meta.s32(scriptTypes.size());
            for (Object[] s : scriptTypes) {
                meta.s32((Integer) s[0]);
                if (version < 14) meta.s32(((Long) s[1]).intValue());
                else {
                    meta.align(4);
                    meta.s64((Long) s[1]);
                }
            }
        }
        meta.bytes(externalsAndTail);
        byte[] metaBytes = meta.toByteArray();
        byte[] dataBytes = data.toByteArray();

        BinWriter w = new BinWriter(true);
        int headerSize = 16 + (version < 22 ? 4 : 32);
        long dataOffset = headerSize + metaBytes.length;
        dataOffset += (16 - dataOffset % 16) % 16;
        long fileSize = dataOffset + dataBytes.length;
        if (version < 22) {
            w.u32(metaBytes.length).u32(fileSize).s32(version).u32(dataOffset);
            w.bool(bigEndian).bytes(reserved);
        } else {
            w.u32(0).u32(0).s32(version).u32(0);
            w.bool(bigEndian).bytes(reserved);
            w.u32(metaBytes.length).s64(fileSize).s64(dataOffset).s64(unknown22);
        }
        w.bytes(metaBytes);
        w.align(16);
        w.bytes(dataBytes);
        return w.toByteArray();
    }

    // ---- object helpers -----------------------------------------------------------------------------------

    public List<ObjectInfo> objectsOfClass(int classId) {
        List<ObjectInfo> out = new ArrayList<>();
        for (ObjectInfo o : objects.values()) if (o.classId == classId) out.add(o);
        return out;
    }

    /** The object's fields read through its type tree. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> readTree(ObjectInfo o) {
        if (o.type == null || o.type.tree == null) throw new IllegalStateException("no type tree for class " + o.classId);
        BinReader r = new BinReader(o.data, bigEndian);
        return (Map<String, Object>) TypeTree.read(o.type.tree, r);
    }

    public void writeTree(ObjectInfo o, Map<String, Object> value) {
        BinWriter w = new BinWriter(bigEndian);
        TypeTree.write(o.type.tree, value, w);
        o.data = w.toByteArray();
    }

    /** The leading {@code m_Name} of a named object (Texture2D, AssetBundle), read without the type tree. */
    public String peekName(ObjectInfo o) {
        BinReader r = new BinReader(o.data, bigEndian);
        return r.alignedString();
    }

    /** Number of external file references (the first field after the script types). */
    public int externalCount() {
        if (externalsAndTail.length < 4) return 0;
        return new BinReader(externalsAndTail, bigEndian).s32();
    }

    public long maxPathId() {
        return objects.isEmpty() ? 0 : objects.lastKey();
    }

    static Map<String, Object> map(Object o) {
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) o;
        return m;
    }

    static Map<String, Object> copy(Map<String, Object> m) {
        return new LinkedHashMap<>(m);
    }
}

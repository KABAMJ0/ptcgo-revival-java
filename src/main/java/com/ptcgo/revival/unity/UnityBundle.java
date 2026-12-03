package com.ptcgo.revival.unity;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.jpountz.lz4.LZ4Compressor;
import net.jpountz.lz4.LZ4Factory;
import net.jpountz.lz4.LZ4FastDecompressor;
import org.tukaani.xz.LZMA2Options;
import org.tukaani.xz.LZMAInputStream;
import org.tukaani.xz.LZMAOutputStream;

/**
 * A Unity asset bundle container: {@code UnityFS} (5.3+) or the legacy LZMA {@code UnityWeb}/{@code UnityRaw}
 * format, read into its named nodes (normally one {@code CAB-...} serialized file) and written back. Mirrors
 * UnityPy's {@code BundleFile} load/save, which is what produced the server's bundles.
 */
public final class UnityBundle {
    /** One file inside the bundle. */
    public static final class Node {
        public String name;
        public int flags;
        public byte[] data;

        public Node(String name, int flags, byte[] data) {
            this.name = name;
            this.flags = flags;
            this.data = data;
        }
    }

    public enum Packer { NONE, LZ4, LZMA, ORIGINAL }

    static final int CHUNK_LZ4 = 0x20000;
    private static final LZ4Factory LZ4 = LZ4Factory.fastestInstance();

    public final String signature;
    public final int formatVersion;
    public final String playerVersion;
    public final String engineVersion;
    public final List<Node> nodes = new ArrayList<>();
    private int dataFlags = 0x40;
    private int blockFlags = 0;
    private boolean blockAlignment;
    // UnityWeb v4+ fields
    private byte[] webHash;
    private long webCrc;

    private UnityBundle(String signature, int formatVersion, String playerVersion, String engineVersion) {
        this.signature = signature;
        this.formatVersion = formatVersion;
        this.playerVersion = playerVersion;
        this.engineVersion = engineVersion;
    }

    public static boolean looksLikeBundle(byte[] data) {
        return startsWith(data, "UnityFS") || startsWith(data, "UnityWeb") || startsWith(data, "UnityRaw");
    }

    private static boolean startsWith(byte[] data, String sig) {
        if (data.length <= sig.length()) return false;
        for (int i = 0; i < sig.length(); i++) if (data[i] != sig.charAt(i)) return false;
        return data[sig.length()] == 0;
    }

    public static UnityBundle read(byte[] data) {
        BinReader r = new BinReader(data, true);
        String sig = r.cstring();
        int version = r.s32();
        String player = r.cstring();
        String engine = r.cstring();
        UnityBundle b = new UnityBundle(sig, version, player, engine);
        switch (sig) {
            case "UnityFS" -> b.readFs(r);
            case "UnityWeb", "UnityRaw" -> {
                if (version == 6) b.readFs(r);
                else b.readWebRaw(r);
            }
            default -> throw new IllegalArgumentException("Unknown bundle signature: " + sig);
        }
        return b;
    }

    /** The first serialized-file node (the CAB), which every bundle here carries. */
    public Node mainNode() {
        for (Node n : nodes) if (!n.name.endsWith(".resS") && !n.name.endsWith(".resource")) return n;
        throw new IllegalStateException("bundle has no serialized file");
    }

    // ---- UnityWeb / UnityRaw (format <= 5) -----------------------------------------------------------------

    private void readWebRaw(BinReader r) {
        if (formatVersion >= 4) {
            webHash = r.bytes(16);
            webCrc = r.u32();
        }
        r.u32(); // minimumStreamedBytes
        int headerSize = r.s32();
        r.u32(); // levels before streaming
        int levelCount = r.s32();
        r.pos += 8 * (levelCount - 1);
        int compressedSize = r.s32();
        r.u32(); // uncompressed size
        if (formatVersion >= 2) r.u32();
        if (formatVersion >= 3) r.u32();
        r.pos = headerSize;
        byte[] payload = r.bytes(compressedSize);
        if (signature.equals("UnityWeb")) payload = lzmaAloneDecompress(payload);
        BinReader d = new BinReader(payload, true);
        int count = d.s32();
        for (int i = 0; i < count; i++) {
            String path = d.cstring();
            int offset = d.s32();
            int size = d.s32();
            byte[] content = new byte[size];
            System.arraycopy(payload, offset, content, 0, size);
            nodes.add(new Node(path, 4, content));
        }
    }

    private byte[] writeWebRaw() {
        if (formatVersion > 3) throw new UnsupportedOperationException("UnityWeb format > 3 cannot be written");
        int infoSize = 4;
        for (Node n : nodes) infoSize += n.name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length + 1 + 8;
        int pad = (4 - infoSize % 4) % 4;
        infoSize += pad;
        BinWriter content = new BinWriter(true);
        content.s32(nodes.size());
        int offset = infoSize;
        for (Node n : nodes) {
            content.cstring(n.name).s32(offset).s32(n.data.length);
            offset += n.data.length;
        }
        for (int i = 0; i < pad; i++) content.u8(0);
        for (Node n : nodes) content.bytes(n.data);
        byte[] uncompressed = content.toByteArray();
        byte[] compressed = signature.equals("UnityWeb") ? lzmaAloneCompress(uncompressed) : uncompressed;

        BinWriter w = new BinWriter(true);
        w.cstring(signature).s32(formatVersion).cstring(playerVersion).cstring(engineVersion);
        int headerSize = w.position() + 24;
        if (formatVersion >= 2) headerSize += 4;
        if (formatVersion >= 3) headerSize += 4;
        headerSize = (headerSize + 3) & ~3;
        w.u32(headerSize + compressed.length).u32(headerSize).u32(1).s32(1);
        w.u32(compressed.length).u32(uncompressed.length);
        if (formatVersion >= 2) w.u32(headerSize + compressed.length);
        if (formatVersion >= 3) w.u32(infoSize);
        w.align(4);
        w.bytes(compressed);
        return w.toByteArray();
    }

    // ---- UnityFS ------------------------------------------------------------------------------------------

    private static final Pattern VERSION = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)");

    private static int[] parseEngine(String v) {
        Matcher m = VERSION.matcher(v == null ? "" : v);
        if (!m.find()) return new int[] {5, 0, 0};
        return new int[] {Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))};
    }

    private static boolean newFlags(int[] v) {
        // 2020.3.34+, 2021.3.2+, 2022.1.1+ use 0x200 as BlockInfoNeedPaddingAtStart (older: encryption).
        if (v[0] < 2020) return false;
        if (v[0] == 2020) return v[1] > 3 || (v[1] == 3 && v[2] >= 34);
        if (v[0] == 2021) return v[1] > 3 || (v[1] == 3 && v[2] >= 2);
        if (v[0] == 2022) return v[1] > 1 || (v[1] == 1 && v[2] >= 1);
        return true;
    }

    private void readFs(BinReader r) {
        r.s64(); // total size
        int compressedSize = r.s32();
        int uncompressedSize = r.s32();
        dataFlags = r.s32();
        if (!signature.equals("UnityFS")) r.u8();
        int[] v = parseEngine(engineVersion);
        boolean newFlags = newFlags(v);
        if (!newFlags && (dataFlags & 0x200) != 0) throw new UnsupportedOperationException("encrypted bundles are not supported");
        if (formatVersion >= 7 || (v[0] == 2019 && (v[1] > 4 || (v[1] == 4 && v[2] >= 15)))) {
            r.pos = (r.pos + 15) & ~15;
            blockAlignment = true;
        }
        int start = r.pos;
        byte[] infoBytes;
        if ((dataFlags & 0x80) != 0) {
            int saved = r.pos;
            r.pos = r.end() - compressedSize;
            infoBytes = r.bytes(compressedSize);
            r.pos = saved;
        } else {
            infoBytes = r.bytes(compressedSize);
        }
        infoBytes = decompress(infoBytes, uncompressedSize, dataFlags & 0x3f);
        BinReader info = new BinReader(infoBytes, true);
        info.bytes(16); // uncompressed data hash
        int blockCount = info.s32();
        int[][] blocks = new int[blockCount][3];
        long total = 0;
        for (int i = 0; i < blockCount; i++) {
            blocks[i][0] = info.s32();
            blocks[i][1] = info.s32();
            blocks[i][2] = info.u16();
            total += blocks[i][0] & 0xffffffffL;
        }
        if (blockCount > 0) blockFlags = blocks[0][2];
        int nodeCount = info.s32();
        long[][] dir = new long[nodeCount][3];
        String[] names = new String[nodeCount];
        for (int i = 0; i < nodeCount; i++) {
            dir[i][0] = info.s64();
            dir[i][1] = info.s64();
            dir[i][2] = info.s32();
            names[i] = info.cstring();
        }
        if (newFlags && (dataFlags & 0x200) != 0) r.pos = start + ((r.pos - start + 15) & ~15);
        if (total > Integer.MAX_VALUE - 16) throw new IllegalStateException("bundle too large");
        byte[] stream = new byte[(int) total];
        int at = 0;
        for (int[] b : blocks) {
            byte[] chunk = decompress(r.bytes(b[1]), b[0], b[2] & 0x3f);
            System.arraycopy(chunk, 0, stream, at, chunk.length);
            at += chunk.length;
        }
        for (int i = 0; i < nodeCount; i++) {
            byte[] content = new byte[(int) dir[i][1]];
            System.arraycopy(stream, (int) dir[i][0], content, 0, content.length);
            nodes.add(new Node(names[i], (int) dir[i][2], content));
        }
    }

    /** Serializes the bundle; UnityFS output uses {@code packer} (UnityPy's "lz4" = data flags 0xC2, blocks LZ4). */
    public byte[] save(Packer packer) {
        if (!signature.equals("UnityFS") && formatVersion != 6) return writeWebRaw();
        int dataFlag, blockFlag;
        if (!signature.equals("UnityFS")) {
            dataFlag = 64;
            blockFlag = 64;
        } else {
            switch (packer) {
                case LZ4 -> { dataFlag = 194; blockFlag = 2; }
                case LZMA -> { dataFlag = 65; blockFlag = 1; }
                case ORIGINAL -> { dataFlag = dataFlags & ~0x200; blockFlag = blockFlags; }
                default -> { dataFlag = 64; blockFlag = 64; }
            }
        }
        dataFlag |= 0x40;
        BinWriter files = new BinWriter(true);
        long[] offsets = new long[nodes.size()];
        for (int i = 0; i < nodes.size(); i++) {
            offsets[i] = files.position();
            files.bytes(nodes.get(i).data);
        }
        byte[] fileData = files.toByteArray();

        // chunk-based compression of the data stream
        ByteArrayOutputStream blockData = new ByteArrayOutputStream();
        List<int[]> blockInfo = new ArrayList<>();
        int sw = blockFlag & 0x3f;
        if (sw == 0) {
            blockData.writeBytes(fileData);
            blockInfo.add(new int[] {fileData.length, fileData.length, blockFlag});
        } else {
            int chunk = sw == 1 ? Integer.MAX_VALUE : CHUNK_LZ4;
            int p = 0;
            do {
                int n = Math.min(chunk, fileData.length - p);
                byte[] piece = java.util.Arrays.copyOfRange(fileData, p, p + n);
                byte[] c = compress(piece, sw);
                if (c.length >= n) {
                    blockData.writeBytes(piece);
                    blockInfo.add(new int[] {n, n, blockFlag ^ sw});
                } else {
                    blockData.writeBytes(c);
                    blockInfo.add(new int[] {n, c.length, blockFlag});
                }
                p += n;
            } while (p < fileData.length);
        }

        BinWriter info = new BinWriter(true);
        info.bytes(new byte[16]);
        info.s32(blockInfo.size());
        for (int[] b : blockInfo) info.s32(b[0]).s32(b[1]).u16(b[2]);
        info.s32(nodes.size());
        for (int i = 0; i < nodes.size(); i++) {
            Node n = nodes.get(i);
            info.s64(offsets[i]).s64(n.data.length).s32(n.flags).cstring(n.name);
        }
        byte[] infoRaw = info.toByteArray();
        byte[] infoPacked = compress(infoRaw, dataFlag & 0x3f);

        BinWriter w = new BinWriter(true);
        w.cstring(signature).s32(formatVersion).cstring(playerVersion).cstring(engineVersion);
        int sizeAt = w.position();
        w.s64(0).s32(infoPacked.length).s32(infoRaw.length).s32(dataFlag);
        if (!signature.equals("UnityFS")) w.u8(0);
        if (blockAlignment) w.align(16);
        byte[] blocks = blockData.toByteArray();
        if ((dataFlag & 0x80) != 0) {
            w.bytes(blocks);
            w.bytes(infoPacked);
        } else {
            w.bytes(infoPacked);
            w.bytes(blocks);
        }
        w.putS64(sizeAt, w.position());
        return w.toByteArray();
    }

    // ---- compression --------------------------------------------------------------------------------------

    static byte[] decompress(byte[] data, int size, int type) {
        return switch (type) {
            case 0 -> data;
            case 1 -> lzmaRawDecompress(data, size);
            case 2, 3 -> {
                LZ4FastDecompressor d = LZ4.fastDecompressor();
                byte[] out = new byte[size];
                d.decompress(data, 0, out, 0, size);
                yield out;
            }
            default -> throw new UnsupportedOperationException("compression type " + type);
        };
    }

    static byte[] compress(byte[] data, int type) {
        return switch (type) {
            case 0 -> data;
            case 1 -> lzmaRawCompress(data);
            case 2 -> lz4(data, LZ4.fastCompressor());
            case 3 -> lz4(data, LZ4.highCompressor());
            default -> throw new UnsupportedOperationException("compression type " + type);
        };
    }

    private static byte[] lz4(byte[] data, LZ4Compressor c) {
        byte[] out = new byte[c.maxCompressedLength(data.length)];
        int n = c.compress(data, 0, data.length, out, 0, out.length);
        return java.util.Arrays.copyOf(out, n);
    }

    /** UnityFS LZMA block: 5 property bytes, then the raw stream (size known). */
    private static byte[] lzmaRawDecompress(byte[] data, int size) {
        int props = data[0] & 0xff;
        int dict = (data[1] & 0xff) | (data[2] & 0xff) << 8 | (data[3] & 0xff) << 16 | (data[4] & 0xff) << 24;
        try (InputStream in = new LZMAInputStream(new ByteArrayInputStream(data, 5, data.length - 5), size, (byte) props, dict)) {
            return in.readNBytes(size);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] lzmaRawCompress(byte[] data) {
        byte[] alone = lzmaAloneCompress(data);
        // .lzma "alone" = props(5) + size(8) + stream; UnityFS blocks drop the size.
        byte[] out = new byte[alone.length - 8];
        System.arraycopy(alone, 0, out, 0, 5);
        System.arraycopy(alone, 13, out, 5, alone.length - 13);
        return out;
    }

    /** UnityWeb payload: props(5) + uncompressed size(8, little-endian) + stream (the .lzma "alone" format). */
    static byte[] lzmaAloneDecompress(byte[] data) {
        try (InputStream in = new LZMAInputStream(new ByteArrayInputStream(data))) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static byte[] lzmaAloneCompress(byte[] data) {
        try {
            LZMA2Options opts = new LZMA2Options();
            opts.setDictSize(1 << 23);
            opts.setLcLp(3, 0);
            opts.setPb(2);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (LZMAOutputStream out = new LZMAOutputStream(bos, opts, data.length)) {
                out.write(data);
            }
            return bos.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

package com.ptcgo.revival.unity;

import java.nio.charset.StandardCharsets;

/** Endian-aware cursor over a byte array (UnityPy's EndianBinaryReader). Alignment is relative to {@code base}. */
public final class BinReader {
    private final byte[] buf;
    private final int end;
    public int pos;
    public boolean bigEndian;
    private final int base;

    public BinReader(byte[] buf, boolean bigEndian) {
        this(buf, 0, buf.length, bigEndian);
    }

    public BinReader(byte[] buf, int offset, int length, boolean bigEndian) {
        this.buf = buf;
        this.pos = offset;
        this.base = offset;
        this.end = offset + length;
        this.bigEndian = bigEndian;
    }

    public byte[] buffer() { return buf; }
    public int end() { return end; }
    public int remaining() { return end - pos; }

    private void need(int n) {
        if (n < 0 || pos + n > end) throw new IllegalStateException("read past end (" + n + " at " + pos + "/" + end + ")");
    }

    public int u8() {
        need(1);
        return buf[pos++] & 0xff;
    }

    public int s8() {
        need(1);
        return buf[pos++];
    }

    public boolean bool() { return u8() != 0; }

    public int u16() {
        need(2);
        int a = buf[pos] & 0xff, b = buf[pos + 1] & 0xff;
        pos += 2;
        return bigEndian ? (a << 8) | b : (b << 8) | a;
    }

    public int s16() { return (short) u16(); }

    public int s32() {
        need(4);
        int a = buf[pos] & 0xff, b = buf[pos + 1] & 0xff, c = buf[pos + 2] & 0xff, d = buf[pos + 3] & 0xff;
        pos += 4;
        return bigEndian ? (a << 24) | (b << 16) | (c << 8) | d : (d << 24) | (c << 16) | (b << 8) | a;
    }

    public long u32() { return s32() & 0xffffffffL; }

    public long s64() {
        long hi, lo;
        if (bigEndian) {
            hi = u32();
            lo = u32();
        } else {
            lo = u32();
            hi = u32();
        }
        return (hi << 32) | lo;
    }

    public float f32() { return Float.intBitsToFloat(s32()); }
    public double f64() { return Double.longBitsToDouble(s64()); }

    public byte[] bytes(int n) {
        need(n);
        byte[] out = new byte[n];
        System.arraycopy(buf, pos, out, 0, n);
        pos += n;
        return out;
    }

    public String cstring() {
        int start = pos;
        while (pos < end && buf[pos] != 0) pos++;
        String s = new String(buf, start, pos - start, StandardCharsets.UTF_8);
        if (pos < end) pos++;
        return s;
    }

    /** Length-prefixed UTF-8 string followed by 4-byte alignment. */
    public String alignedString() {
        int n = s32();
        String s = "";
        if (n > 0 && n <= remaining()) s = new String(bytes(n), StandardCharsets.UTF_8);
        align(4);
        return s;
    }

    public void align(int n) {
        int rel = pos - base;
        int pad = (n - rel % n) % n;
        pos = Math.min(end, pos + pad);
    }
}

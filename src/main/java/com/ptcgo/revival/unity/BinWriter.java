package com.ptcgo.revival.unity;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Growable endian-aware byte writer (UnityPy's EndianBinaryWriter). */
public final class BinWriter {
    private byte[] buf = new byte[256];
    private int len;
    public boolean bigEndian;

    public BinWriter(boolean bigEndian) {
        this.bigEndian = bigEndian;
    }

    public int position() { return len; }

    private void ensure(int n) {
        if (len + n > buf.length) buf = Arrays.copyOf(buf, Math.max(buf.length * 2, len + n));
    }

    public BinWriter u8(int v) {
        ensure(1);
        buf[len++] = (byte) v;
        return this;
    }

    public BinWriter bool(boolean v) { return u8(v ? 1 : 0); }

    public BinWriter u16(int v) {
        ensure(2);
        if (bigEndian) {
            buf[len++] = (byte) (v >>> 8);
            buf[len++] = (byte) v;
        } else {
            buf[len++] = (byte) v;
            buf[len++] = (byte) (v >>> 8);
        }
        return this;
    }

    public BinWriter s32(int v) {
        ensure(4);
        if (bigEndian) {
            buf[len++] = (byte) (v >>> 24);
            buf[len++] = (byte) (v >>> 16);
            buf[len++] = (byte) (v >>> 8);
            buf[len++] = (byte) v;
        } else {
            buf[len++] = (byte) v;
            buf[len++] = (byte) (v >>> 8);
            buf[len++] = (byte) (v >>> 16);
            buf[len++] = (byte) (v >>> 24);
        }
        return this;
    }

    public BinWriter u32(long v) { return s32((int) v); }

    public BinWriter s64(long v) {
        if (bigEndian) {
            s32((int) (v >>> 32));
            s32((int) v);
        } else {
            s32((int) v);
            s32((int) (v >>> 32));
        }
        return this;
    }

    public BinWriter f32(float v) { return s32(Float.floatToRawIntBits(v)); }
    public BinWriter f64(double v) { return s64(Double.doubleToRawLongBits(v)); }

    public BinWriter bytes(byte[] b) {
        return bytes(b, 0, b.length);
    }

    public BinWriter bytes(byte[] b, int off, int n) {
        ensure(n);
        System.arraycopy(b, off, buf, len, n);
        len += n;
        return this;
    }

    public BinWriter cstring(String s) {
        bytes(s.getBytes(StandardCharsets.UTF_8));
        return u8(0);
    }

    public BinWriter alignedString(String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        s32(b.length);
        bytes(b);
        return align(4);
    }

    public BinWriter align(int n) {
        int pad = (n - len % n) % n;
        ensure(pad);
        len += pad; // buffer is zero-filled beyond len
        return this;
    }

    /** Overwrites 8 bytes at {@code at}. */
    public void putS64(int at, long v) {
        int saved = len;
        len = at;
        s64(v);
        len = saved;
    }

    public byte[] toByteArray() { return Arrays.copyOf(buf, len); }
}

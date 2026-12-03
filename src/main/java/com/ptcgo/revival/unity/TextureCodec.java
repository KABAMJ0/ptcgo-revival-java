package com.ptcgo.revival.unity;

/**
 * Encodes RGBA pixels into the texture formats this server writes: DXT1 (BC1), DXT5 (BC3), RGBA32, ARGB32,
 * RGB24 and Alpha8, plus a DXT decoder used by tests and previews. Pixels are row-major RGBA bytes in Unity
 * order (bottom row first: callers flip).
 */
public final class TextureCodec {
    private TextureCodec() {}

    public static final int ALPHA8 = 1, RGB24 = 3, RGBA32 = 4, ARGB32 = 5, DXT1 = 10, DXT5 = 12;

    /** The format UnityPy's image_to_texture2d produces for a template format (DXT stays DXT, the rest RGBA32/RGB24). */
    public static int outputFormat(int templateFormat) {
        return switch (templateFormat) {
            case DXT1, 28 -> DXT1;
            case DXT5, 29 -> DXT5;
            case ALPHA8 -> ALPHA8;
            case RGB24, 7, 30, 31, 32, 33, 35, 24, 2 -> RGB24;
            default -> RGBA32;
        };
    }

    public static byte[] encode(byte[] rgba, int width, int height, int format) {
        return switch (format) {
            case DXT1 -> bc(rgba, width, height, false);
            case DXT5 -> bc(rgba, width, height, true);
            case RGBA32 -> rgba.clone();
            case ARGB32 -> {
                byte[] out = new byte[rgba.length];
                for (int i = 0; i < rgba.length; i += 4) {
                    out[i] = rgba[i + 3];
                    out[i + 1] = rgba[i];
                    out[i + 2] = rgba[i + 1];
                    out[i + 3] = rgba[i + 2];
                }
                yield out;
            }
            case RGB24 -> {
                byte[] out = new byte[rgba.length / 4 * 3];
                for (int i = 0, j = 0; i < rgba.length; i += 4, j += 3) {
                    out[j] = rgba[i];
                    out[j + 1] = rgba[i + 1];
                    out[j + 2] = rgba[i + 2];
                }
                yield out;
            }
            case ALPHA8 -> {
                byte[] out = new byte[rgba.length / 4];
                for (int i = 0; i < out.length; i++) out[i] = rgba[i * 4 + 3];
                yield out;
            }
            default -> throw new UnsupportedOperationException("texture format " + format);
        };
    }

    /** Block formats need dimensions padded to a multiple of 4. */
    public static int padded(int n, int format) {
        return format == DXT1 || format == DXT5 ? (n + 3) & ~3 : n;
    }

    // ---- BC1 / BC3 ----------------------------------------------------------------------------------------

    private static byte[] bc(byte[] rgba, int width, int height, boolean alpha) {
        int bw = (width + 3) / 4, bh = (height + 3) / 4;
        int blockBytes = alpha ? 16 : 8;
        byte[] out = new byte[bw * bh * blockBytes];
        int[] px = new int[16 * 4];
        int o = 0;
        for (int by = 0; by < bh; by++) {
            for (int bx = 0; bx < bw; bx++) {
                for (int y = 0; y < 4; y++) {
                    int sy = Math.min(by * 4 + y, height - 1);
                    for (int x = 0; x < 4; x++) {
                        int sx = Math.min(bx * 4 + x, width - 1);
                        int s = (sy * width + sx) * 4, d = (y * 4 + x) * 4;
                        px[d] = rgba[s] & 0xff;
                        px[d + 1] = rgba[s + 1] & 0xff;
                        px[d + 2] = rgba[s + 2] & 0xff;
                        px[d + 3] = rgba[s + 3] & 0xff;
                    }
                }
                if (alpha) {
                    encodeAlpha(px, out, o);
                    o += 8;
                }
                encodeColor(px, out, o, !alpha);
                o += 8;
            }
        }
        return out;
    }

    private static void encodeAlpha(int[] px, byte[] out, int o) {
        int min = 255, max = 0;
        for (int i = 0; i < 16; i++) {
            int a = px[i * 4 + 3];
            min = Math.min(min, a);
            max = Math.max(max, a);
        }
        out[o] = (byte) max;
        out[o + 1] = (byte) min;
        long bits = 0;
        if (max != min) {
            int[] pal = new int[8];
            pal[0] = max;
            pal[1] = min;
            for (int i = 1; i < 7; i++) pal[i + 1] = ((7 - i) * max + i * min) / 7;
            for (int i = 0; i < 16; i++) {
                int a = px[i * 4 + 3], best = 0, bestErr = Integer.MAX_VALUE;
                for (int k = 0; k < 8; k++) {
                    int e = Math.abs(pal[k] - a);
                    if (e < bestErr) {
                        bestErr = e;
                        best = k;
                    }
                }
                bits |= (long) best << (3 * i);
            }
        }
        for (int i = 0; i < 6; i++) out[o + 2 + i] = (byte) (bits >>> (8 * i));
    }

    private static int to565(int r, int g, int b) {
        return ((r * 31 + 127) / 255) << 11 | ((g * 63 + 127) / 255) << 5 | ((b * 31 + 127) / 255);
    }

    private static int[] from565(int c) {
        int r = (c >> 11) & 31, g = (c >> 5) & 63, b = c & 31;
        return new int[] {(r << 3) | (r >> 2), (g << 2) | (g >> 4), (b << 3) | (b >> 2)};
    }

    private static void encodeColor(int[] px, byte[] out, int o, boolean punchThrough) {
        // Principal axis of the block's colours (mean + covariance + power iteration), extremes inset by 1/16.
        double mr = 0, mg = 0, mb = 0;
        for (int i = 0; i < 16; i++) {
            mr += px[i * 4];
            mg += px[i * 4 + 1];
            mb += px[i * 4 + 2];
        }
        mr /= 16;
        mg /= 16;
        mb /= 16;
        double rr = 0, rg = 0, rb = 0, gg = 0, gb = 0, bb = 0;
        for (int i = 0; i < 16; i++) {
            double r = px[i * 4] - mr, g = px[i * 4 + 1] - mg, b = px[i * 4 + 2] - mb;
            rr += r * r;
            rg += r * g;
            rb += r * b;
            gg += g * g;
            gb += g * b;
            bb += b * b;
        }
        double vr = 1, vg = 1, vb = 1;
        for (int it = 0; it < 8; it++) {
            double nr = rr * vr + rg * vg + rb * vb;
            double ng = rg * vr + gg * vg + gb * vb;
            double nb = rb * vr + gb * vg + bb * vb;
            double len = Math.max(Math.abs(nr), Math.max(Math.abs(ng), Math.abs(nb)));
            if (len < 1e-9) break;
            vr = nr / len;
            vg = ng / len;
            vb = nb / len;
        }
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        for (int i = 0; i < 16; i++) {
            double t = (px[i * 4] - mr) * vr + (px[i * 4 + 1] - mg) * vg + (px[i * 4 + 2] - mb) * vb;
            lo = Math.min(lo, t);
            hi = Math.max(hi, t);
        }
        double inset = (hi - lo) / 16;
        lo += inset;
        hi -= inset;
        int c0 = to565(clamp(mr + vr * hi), clamp(mg + vg * hi), clamp(mb + vb * hi));
        int c1 = to565(clamp(mr + vr * lo), clamp(mg + vg * lo), clamp(mb + vb * lo));
        if (c0 < c1) {
            int t = c0;
            c0 = c1;
            c1 = t;
        }
        int bits = 0;
        if (c0 != c1) {
            int[] a = from565(c0), b = from565(c1);
            int[][] pal = {a, b,
                    {(2 * a[0] + b[0]) / 3, (2 * a[1] + b[1]) / 3, (2 * a[2] + b[2]) / 3},
                    {(a[0] + 2 * b[0]) / 3, (a[1] + 2 * b[1]) / 3, (a[2] + 2 * b[2]) / 3}};
            for (int i = 0; i < 16; i++) {
                int best = 0, bestErr = Integer.MAX_VALUE;
                for (int k = 0; k < 4; k++) {
                    int dr = pal[k][0] - px[i * 4], dg = pal[k][1] - px[i * 4 + 1], db = pal[k][2] - px[i * 4 + 2];
                    int e = dr * dr * 3 + dg * dg * 4 + db * db * 2;
                    if (e < bestErr) {
                        bestErr = e;
                        best = k;
                    }
                }
                bits |= best << (2 * i);
            }
        }
        out[o] = (byte) c0;
        out[o + 1] = (byte) (c0 >> 8);
        out[o + 2] = (byte) c1;
        out[o + 3] = (byte) (c1 >> 8);
        for (int i = 0; i < 4; i++) out[o + 4 + i] = (byte) (bits >>> (8 * i));
    }

    private static int clamp(double v) {
        return (int) Math.max(0, Math.min(255, Math.round(v)));
    }

    /** Decodes DXT1/DXT5 back to RGBA (tests and previews). */
    public static byte[] decode(byte[] data, int width, int height, int format) {
        boolean alpha = format == DXT5;
        int bw = (width + 3) / 4, bh = (height + 3) / 4, o = 0;
        byte[] out = new byte[width * height * 4];
        for (int by = 0; by < bh; by++) {
            for (int bx = 0; bx < bw; bx++) {
                int[] alphas = new int[16];
                java.util.Arrays.fill(alphas, 255);
                if (alpha) {
                    int a0 = data[o] & 0xff, a1 = data[o + 1] & 0xff;
                    long bits = 0;
                    for (int i = 0; i < 6; i++) bits |= (long) (data[o + 2 + i] & 0xff) << (8 * i);
                    int[] pal = new int[8];
                    pal[0] = a0;
                    pal[1] = a1;
                    if (a0 > a1) for (int i = 1; i < 7; i++) pal[i + 1] = ((7 - i) * a0 + i * a1) / 7;
                    else {
                        for (int i = 1; i < 5; i++) pal[i + 1] = ((5 - i) * a0 + i * a1) / 5;
                        pal[6] = 0;
                        pal[7] = 255;
                    }
                    for (int i = 0; i < 16; i++) alphas[i] = pal[(int) ((bits >>> (3 * i)) & 7)];
                    o += 8;
                }
                int c0 = (data[o] & 0xff) | (data[o + 1] & 0xff) << 8, c1 = (data[o + 2] & 0xff) | (data[o + 3] & 0xff) << 8;
                int bits = (data[o + 4] & 0xff) | (data[o + 5] & 0xff) << 8 | (data[o + 6] & 0xff) << 16 | (data[o + 7] & 0xff) << 24;
                int[] a = from565(c0), b = from565(c1);
                int[][] pal = new int[4][];
                pal[0] = a;
                pal[1] = b;
                if (c0 > c1 || alpha) {
                    pal[2] = new int[] {(2 * a[0] + b[0]) / 3, (2 * a[1] + b[1]) / 3, (2 * a[2] + b[2]) / 3};
                    pal[3] = new int[] {(a[0] + 2 * b[0]) / 3, (a[1] + 2 * b[1]) / 3, (a[2] + 2 * b[2]) / 3};
                } else {
                    pal[2] = new int[] {(a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2};
                    pal[3] = new int[] {0, 0, 0};
                }
                for (int i = 0; i < 16; i++) {
                    int x = bx * 4 + (i & 3), y = by * 4 + (i >> 2);
                    if (x >= width || y >= height) continue;
                    int k = (bits >>> (2 * i)) & 3;
                    int d = (y * width + x) * 4;
                    out[d] = (byte) pal[k][0];
                    out[d + 1] = (byte) pal[k][1];
                    out[d + 2] = (byte) pal[k][2];
                    out[d + 3] = (byte) (!alpha && c0 <= c1 && k == 3 ? 0 : alphas[i]);
                }
                o += 8;
            }
        }
        return out;
    }
}

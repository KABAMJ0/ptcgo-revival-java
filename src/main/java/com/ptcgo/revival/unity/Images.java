package com.ptcgo.revival.unity;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import javax.imageio.ImageIO;

/** Pillow's part of the bundle tools: decode to RGBA, pad to square, Lanczos resize, vertical flip. */
public final class Images {
    private Images() {}

    /** RGBA pixels with their size. */
    public record Rgba(int width, int height, byte[] pixels) {}

    public static Rgba decode(byte[] encoded) throws IOException {
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(encoded));
        if (img == null) throw new IOException("unsupported image");
        return fromImage(img);
    }

    public static Rgba fromImage(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        int[] argb = img.getRGB(0, 0, w, h, null, 0, w);
        byte[] px = new byte[w * h * 4];
        for (int i = 0; i < argb.length; i++) {
            int c = argb[i];
            px[i * 4] = (byte) (c >> 16);
            px[i * 4 + 1] = (byte) (c >> 8);
            px[i * 4 + 2] = (byte) c;
            px[i * 4 + 3] = (byte) (c >>> 24);
        }
        return new Rgba(w, h, px);
    }

    public static BufferedImage toImage(Rgba img) {
        BufferedImage out = new BufferedImage(img.width(), img.height(), BufferedImage.TYPE_INT_ARGB);
        int[] argb = new int[img.width() * img.height()];
        byte[] p = img.pixels();
        for (int i = 0; i < argb.length; i++) {
            argb[i] = (p[i * 4 + 3] & 0xff) << 24 | (p[i * 4] & 0xff) << 16 | (p[i * 4 + 1] & 0xff) << 8 | (p[i * 4 + 2] & 0xff);
        }
        out.setRGB(0, 0, img.width(), img.height(), argb, 0, img.width());
        return out;
    }

    /** Centre on a transparent square canvas (create_card_bundle's pad_to_square). */
    public static Rgba padToSquare(Rgba img) {
        int w = img.width(), h = img.height();
        if (w == h) return img;
        int n = Math.max(w, h);
        byte[] out = new byte[n * n * 4];
        int ox = (n - w) / 2, oy = (n - h) / 2;
        for (int y = 0; y < h; y++) System.arraycopy(img.pixels(), y * w * 4, out, ((y + oy) * n + ox) * 4, w * 4);
        return new Rgba(n, n, out);
    }

    /** Places the image at the top-left of a {@code w x h} transparent canvas (UnityPy's pad_image for block formats). */
    public static Rgba padTo(Rgba img, int w, int h) {
        if (img.width() == w && img.height() == h) return img;
        byte[] out = new byte[w * h * 4];
        for (int y = 0; y < img.height(); y++) System.arraycopy(img.pixels(), y * img.width() * 4, out, y * w * 4, img.width() * 4);
        return new Rgba(w, h, out);
    }

    public static Rgba flipVertical(Rgba img) {
        int row = img.width() * 4;
        byte[] out = new byte[img.pixels().length];
        for (int y = 0; y < img.height(); y++) System.arraycopy(img.pixels(), y * row, out, (img.height() - 1 - y) * row, row);
        return new Rgba(img.width(), img.height(), out);
    }

    /** Separable Lanczos-3 resample with premultiplied alpha (Pillow's LANCZOS). */
    public static Rgba resize(Rgba img, int w, int h) {
        if (img.width() == w && img.height() == h) return img;
        float[] src = new float[img.width() * img.height() * 4];
        byte[] p = img.pixels();
        for (int i = 0; i < src.length; i += 4) {
            float a = (p[i + 3] & 0xff) / 255f;
            src[i] = (p[i] & 0xff) * a;
            src[i + 1] = (p[i + 1] & 0xff) * a;
            src[i + 2] = (p[i + 2] & 0xff) * a;
            src[i + 3] = p[i + 3] & 0xff;
        }
        float[] horiz = pass(src, img.width(), img.height(), w, true);
        float[] full = pass(horiz, w, img.height(), h, false);
        byte[] out = new byte[w * h * 4];
        for (int i = 0; i < out.length; i += 4) {
            float a = Math.max(0, Math.min(255, full[i + 3]));
            float inv = a > 0 ? 255f / a : 0;
            out[i] = (byte) clamp(full[i] * inv);
            out[i + 1] = (byte) clamp(full[i + 1] * inv);
            out[i + 2] = (byte) clamp(full[i + 2] * inv);
            out[i + 3] = (byte) clamp(a);
        }
        return new Rgba(w, h, out);
    }

    private static int clamp(float v) {
        return Math.max(0, Math.min(255, Math.round(v)));
    }

    private static double lanczos(double x) {
        if (x == 0) return 1;
        if (Math.abs(x) >= 3) return 0;
        double px = Math.PI * x;
        return 3 * Math.sin(px) * Math.sin(px / 3) / (px * px);
    }

    /** One 1-D pass: resizes the horizontal axis ({@code horizontal}) or the vertical one to {@code dst}. */
    private static float[] pass(float[] src, int sw, int sh, int dst, boolean horizontal) {
        int srcLen = horizontal ? sw : sh;
        int ow = horizontal ? dst : sw, oh = horizontal ? sh : dst;
        float[] out = new float[ow * oh * 4];
        double scale = (double) srcLen / dst;
        double support = 3 * Math.max(scale, 1);
        double filterScale = Math.max(scale, 1);
        for (int i = 0; i < dst; i++) {
            double center = (i + 0.5) * scale;
            int lo = Math.max(0, (int) Math.floor(center - support));
            int hi = Math.min(srcLen - 1, (int) Math.ceil(center + support));
            double[] wts = new double[hi - lo + 1];
            double sum = 0;
            for (int j = lo; j <= hi; j++) {
                double wv = lanczos((j + 0.5 - center) / filterScale);
                wts[j - lo] = wv;
                sum += wv;
            }
            if (sum == 0) sum = 1;
            int other = horizontal ? sh : sw;
            for (int k = 0; k < other; k++) {
                double r = 0, g = 0, b = 0, a = 0;
                for (int j = lo; j <= hi; j++) {
                    double wv = wts[j - lo] / sum;
                    int s = horizontal ? (k * sw + j) * 4 : (j * sw + k) * 4;
                    r += src[s] * wv;
                    g += src[s + 1] * wv;
                    b += src[s + 2] * wv;
                    a += src[s + 3] * wv;
                }
                int d = horizontal ? (k * ow + i) * 4 : (i * ow + k) * 4;
                out[d] = (float) r;
                out[d + 1] = (float) g;
                out[d + 2] = (float) b;
                out[d + 3] = (float) a;
            }
        }
        return out;
    }
}

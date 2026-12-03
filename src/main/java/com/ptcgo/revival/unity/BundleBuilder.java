package com.ptcgo.revival.unity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds new texture bundles from a template by cloning its first Texture2D (Python "dynamic appending"):
 * card-set art bundles ({@code re_tools/create_card_bundle.py}), cosmetic bundles
 * ({@code auto_bundle_cosmetics.compile_cosmetic_bundle}) and the custom landing-page bundle
 * ({@code dynamic_pages.compile_custom_landing_bundle}).
 */
public final class BundleBuilder {
    private BundleBuilder() {}

    /** One image to add: its texture name and pixels. */
    public record Image(String assetName, Images.Rgba pixels) {}

    private static final Pattern PADDED = Pattern.compile("^(foil_)?(\\d+)(_energypip|_energyicon|_toolpip)?$");
    private static final Pattern SET_IN_NAME = Pattern.compile("en_US_([A-Za-z0-9_]+)");

    public static String cabName(String bundleName) {
        return "CAB-" + md5(bundleName);
    }

    static String md5(String s) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("MD5").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Container aliases of a card asset: the name, its unpadded form, and SET/ and SET_ prefixed forms. */
    public static List<String> cardAliases(String assetName, String bundleName) {
        List<String> variants = new ArrayList<>(List.of(assetName));
        Matcher m = PADDED.matcher(assetName);
        if (m.matches()) {
            String shortNum = m.group(2).replaceFirst("^0+", "");
            if (shortNum.isEmpty()) shortNum = "0";
            if (!shortNum.equals(m.group(2))) {
                variants.add((m.group(1) == null ? "" : m.group(1)) + shortNum + (m.group(3) == null ? "" : m.group(3)));
            }
        }
        String setCode = null;
        Matcher s = SET_IN_NAME.matcher(bundleName);
        if (s.find()) setCode = s.group(1).replaceFirst("_\\d+$", "");
        List<String> out = new ArrayList<>();
        for (String v : variants) {
            out.add(v);
            if (setCode != null) {
                out.add(setCode + "/" + v);
                out.add(setCode + "_" + v);
            }
        }
        return out;
    }

    private record Proto(SerializedFile.ObjectInfo texture, Map<String, Object> info, SerializedFile.ObjectInfo bundleObj,
                         Map<String, Object> bundle) {}

    private static Proto prototype(BundleOps.Loaded l) {
        List<SerializedFile.ObjectInfo> textures = l.file.objectsOfClass(SerializedFile.CLASS_TEXTURE2D);
        List<SerializedFile.ObjectInfo> abs = l.file.objectsOfClass(SerializedFile.CLASS_ASSET_BUNDLE);
        if (textures.isEmpty()) throw new IllegalArgumentException("template has no Texture2D");
        if (abs.isEmpty()) throw new IllegalArgumentException("template has no AssetBundle");
        SerializedFile.ObjectInfo proto = textures.get(0);
        Map<String, Object> bundle = l.file.readTree(abs.get(0));
        for (Object[] e : BundleOps.container(bundle)) {
            if (BundleOps.pathIdOf(e) == proto.pathId) return new Proto(proto, BundleOps.asMap(e[1]), abs.get(0), bundle);
        }
        throw new IllegalArgumentException("template's prototype texture has no container entry");
    }

    private static Map<String, Object> infoFor(Map<String, Object> protoInfo, long pathId) {
        Map<String, Object> info = new LinkedHashMap<>(protoInfo);
        Map<String, Object> asset = new LinkedHashMap<>(BundleOps.asMap(protoInfo.get("asset")));
        asset.put("m_PathID", pathId);
        info.put("asset", asset);
        return info;
    }

    /** Clones the prototype texture under a new path id with this name and image. */
    private static long append(BundleOps.Loaded l, Proto p, String name, Images.Rgba img) {
        long id = l.file.maxPathId() + 1;
        SerializedFile.ObjectInfo clone = p.texture().copyWithPathId(id);
        l.file.objects.put(id, clone);
        Map<String, Object> tex = l.file.readTree(clone);
        tex.put("m_Name", name);
        BundleOps.setImage(tex, img);
        l.file.writeTree(clone, tex);
        return id;
    }

    /** Rebuilds the preload table for a texture-only container (drop_textures' invariant). */
    private static void writeBundle(BundleOps.Loaded l, Proto p, List<Object[]> container, String name) {
        Map<String, Object> f = p.bundle();
        List<Object> entries = new ArrayList<>();
        List<Object> preload = new ArrayList<>();
        Map<Long, Integer> preloadIndex = new LinkedHashMap<>();
        for (Object[] e : container) {
            Map<String, Object> info = new LinkedHashMap<>(BundleOps.asMap(e[1]));
            long pid = BundleOps.pathIdOf(e);
            Integer idx = preloadIndex.get(pid);
            if (idx == null) {
                idx = preload.size();
                preloadIndex.put(pid, idx);
                preload.add(new LinkedHashMap<>(BundleOps.asMap(info.get("asset"))));
            }
            info.put("preloadIndex", idx);
            info.put("preloadSize", 1);
            entries.add(new Object[] {e[0], info});
        }
        f.put("m_Container", entries);
        f.put("m_PreloadTable", preload);
        if (name != null) f.put("m_Name", name);
        Object main = f.get("m_MainAsset");
        if (main instanceof Map<?, ?>) {
            Map<String, Object> m = BundleOps.asMap(main);
            long pid = ((Number) BundleOps.asMap(m.get("asset")).get("m_PathID")).longValue();
            if (pid != 0 && !l.file.objects.containsKey(pid)) {
                BundleOps.asMap(m.get("asset")).put("m_PathID", 0L);
                m.put("preloadIndex", 0);
                m.put("preloadSize", 0);
            }
        }
        l.file.writeTree(p.bundleObj(), f);
    }

    /**
     * create_card_set_bundle: every image becomes a texture (resized to the prototype's size unless
     * {@code keepSize}), template textures are dropped, the CAB is renamed after the bundle.
     */
    public static byte[] cardSet(byte[] template, String bundleName, List<Image> images, boolean keepSize) {
        return cardSet(template, bundleName, images, keepSize, List.of());
    }

    /** Missing-art aliases share a single small texture, including in mixed real/placeholder sets. */
    public static byte[] cardSet(byte[] template, String bundleName, List<Image> images, boolean keepSize,
                                 List<String> missing) {
        BundleOps.Loaded l = BundleOps.load(template);
        Proto p = prototype(l);
        Map<String, Object> protoTex = l.file.readTree(p.texture());
        int tw = ((Number) protoTex.get("m_Width")).intValue(), th = ((Number) protoTex.get("m_Height")).intValue();
        String uniquePrefix = bundleName.replace(".unity3d", "");
        Set<Long> templateTextures = new HashSet<>();
        for (SerializedFile.ObjectInfo o : l.file.objectsOfClass(SerializedFile.CLASS_TEXTURE2D)) templateTextures.add(o.pathId);

        List<Object[]> mappings = new ArrayList<>();
        for (Image img : images) {
            Images.Rgba square = Images.padToSquare(img.pixels());
            Images.Rgba sized = keepSize ? square : Images.resize(square, tw, th);
            long id = append(l, p, img.assetName(), sized);
            Map<String, Object> info = infoFor(p.info(), id);
            for (String alias : cardAliases(img.assetName(), bundleName)) mappings.add(new Object[] {alias, info});
        }
        if (!missing.isEmpty()) {
            int side = 32;
            var tile = new java.awt.image.BufferedImage(side, side, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < side; y++) {
                for (int x = 0; x < side; x++) {
                    int color = ((x / 8 + y / 8) % 2 == 0) ? 0xff455568 : 0xff394858;
                    tile.setRGB(x, y, color);
                }
            }
            long id = append(l, p, "missing_art", Images.fromImage(tile));
            var info = infoFor(p.info(), id);
            for (String name : missing) {
                for (String alias : cardAliases(name, bundleName)) mappings.add(new Object[] {alias, info});
            }
        }
        List<Object[]> container = new ArrayList<>();
        for (Object[] e : BundleOps.container(p.bundle())) {
            if (templateTextures.contains(BundleOps.pathIdOf(e))) continue;
            String name = (String) e[0];
            if (!name.startsWith(uniquePrefix) && !name.contains("/")) name = uniquePrefix + "/" + name;
            container.add(new Object[] {name, e[1]});
        }
        container.addAll(mappings);
        for (Long id : templateTextures) l.file.objects.remove(id);
        writeBundle(l, p, container, uniquePrefix);
        BundleOps.renameCab(l, cabName(bundleName));
        return l.save(UnityBundle.Packer.LZ4);
    }

    /**
     * compile_cosmetic_bundle: images whose name matches a template texture replace it in place (resized to it);
     * the rest are appended (resized to the prototype) under {@code prefix} aliases and, for products, the
     * HTTP URL aliases the client resolves in AssetBundle mode.
     */
    public static byte[] cosmetic(byte[] template, String prefix, List<Image> images, List<String> baseUrls) {
        BundleOps.Loaded l = BundleOps.load(template);
        Proto p = prototype(l);
        Map<String, Object> protoTex = l.file.readTree(p.texture());
        int tw = ((Number) protoTex.get("m_Width")).intValue(), th = ((Number) protoTex.get("m_Height")).intValue();
        Map<String, SerializedFile.ObjectInfo> existing = new LinkedHashMap<>();
        for (SerializedFile.ObjectInfo o : l.file.objectsOfClass(SerializedFile.CLASS_TEXTURE2D)) {
            existing.put(l.file.peekName(o).toLowerCase(), o);
        }
        List<Object[]> container = new ArrayList<>(BundleOps.container(p.bundle()));
        for (Image img : images) {
            String name = img.assetName().toLowerCase();
            SerializedFile.ObjectInfo replace = existing.get(name);
            if (replace != null) {
                Map<String, Object> tex = l.file.readTree(replace);
                int w = ((Number) tex.get("m_Width")).intValue(), h = ((Number) tex.get("m_Height")).intValue();
                BundleOps.setImage(tex, Images.resize(img.pixels(), w, h));
                l.file.writeTree(replace, tex);
                continue;
            }
            long id = append(l, p, name, Images.resize(img.pixels(), tw, th));
            Map<String, Object> info = infoFor(p.info(), id);
            if (prefix != null && !prefix.isEmpty()) {
                container.add(new Object[] {prefix + "/" + name, info});
                container.add(new Object[] {prefix + "//" + name, info});
                for (String base : new java.util.LinkedHashSet<>(baseUrls)) {
                    for (String tail : List.of("/products/" + name + ".png", "/products/" + name)) {
                        container.add(new Object[] {base + tail, info});
                        container.add(new Object[] {prefix + "/" + base + tail, info});
                        container.add(new Object[] {prefix + "//" + base + tail, info});
                    }
                }
            }
            container.add(new Object[] {name, info});
        }
        // Python appends to the container and keeps the template's preload table untouched.
        Map<String, Object> f = p.bundle();
        f.put("m_Container", new ArrayList<Object>(container));
        l.file.writeTree(p.bundleObj(), f);
        return l.save(UnityBundle.Packer.LZ4);
    }

    /**
     * compile_custom_landing_bundle: reuse the template's texture slots (cloning when there are more images), each
     * image fitted into the prefab's visible rect of the texture; unused template textures are removed.
     */
    public static byte[] landing(byte[] template, String bundleName, List<Image> images) {
        BundleOps.Loaded l = BundleOps.load(template);
        Proto p = prototype(l);
        List<SerializedFile.ObjectInfo> slots = new ArrayList<>(l.file.objectsOfClass(SerializedFile.CLASS_TEXTURE2D));
        List<SerializedFile.ObjectInfo> targets = new ArrayList<>(slots.subList(0, Math.min(images.size(), slots.size())));
        while (targets.size() < images.size()) {
            long id = l.file.maxPathId() + 1;
            SerializedFile.ObjectInfo clone = p.texture().copyWithPathId(id);
            l.file.objects.put(id, clone);
            targets.add(clone);
        }
        List<Object[]> container = new ArrayList<>();
        for (int i = 0; i < images.size(); i++) {
            SerializedFile.ObjectInfo target = targets.get(i);
            Map<String, Object> tex = l.file.readTree(target);
            int w = ((Number) tex.get("m_Width")).intValue(), h = ((Number) tex.get("m_Height")).intValue();
            BundleOps.setImage(tex, landingTexture(images.get(i).pixels(), w, h));
            tex.put("m_Name", images.get(i).assetName());
            l.file.writeTree(target, tex);
            container.add(new Object[] {images.get(i).assetName(), infoFor(p.info(), target.pathId)});
        }
        Set<Long> used = new HashSet<>();
        for (SerializedFile.ObjectInfo t : targets) used.add(t.pathId);
        for (SerializedFile.ObjectInfo s : slots) if (!used.contains(s.pathId)) l.file.objects.remove(s.pathId);
        writeBundle(l, p, container, bundleName);
        BundleOps.renameCab(l, cabName(bundleName));
        return l.save(UnityBundle.Packer.LZ4);
    }

    /** LandingPageLeft/Right UITexture.mRect, normalized. */
    static final double[] LANDING_UV = {0.03125, 0.236328125, 0.9375, 0.52734375};

    /** _prepare_custom_texture: cover-fit the artwork into the visible rect of a black {@code w x h} texture. */
    static Images.Rgba landingTexture(Images.Rgba src, int w, int h) {
        int left = Math.max(0, (int) Math.round(w * LANDING_UV[0]));
        int top = Math.max(0, (int) Math.round(h * LANDING_UV[1]));
        int right = Math.min(w, (int) Math.round(w * (LANDING_UV[0] + LANDING_UV[2])));
        int bottom = Math.min(h, (int) Math.round(h * (LANDING_UV[1] + LANDING_UV[3])));
        int vw = Math.max(1, right - left), vh = Math.max(1, bottom - top);
        Images.Rgba fitted = fit(src, vw, vh);
        byte[] out = new byte[w * h * 4];
        for (int i = 3; i < out.length; i += 4) out[i] = (byte) 255;
        for (int y = 0; y < vh && y + top < h; y++) {
            System.arraycopy(fitted.pixels(), y * vw * 4, out, ((y + top) * w + left) * 4, Math.min(vw, w - left) * 4);
        }
        return new Images.Rgba(w, h, out);
    }

    /** ImageOps.fit with centering (0.5, 0.5): crop to the target aspect, then resize. */
    static Images.Rgba fit(Images.Rgba src, int w, int h) {
        double target = (double) w / h, live = (double) src.width() / src.height();
        int cw = src.width(), ch = src.height(), cx = 0, cy = 0;
        if (live > target) {
            cw = (int) Math.round(src.height() * target);
            cx = (src.width() - cw) / 2;
        } else if (live < target) {
            ch = (int) Math.round(src.width() / target);
            cy = (src.height() - ch) / 2;
        }
        byte[] crop = new byte[cw * ch * 4];
        for (int y = 0; y < ch; y++) System.arraycopy(src.pixels(), ((y + cy) * src.width() + cx) * 4, crop, y * cw * 4, cw * 4);
        return Images.resize(new Images.Rgba(cw, ch, crop), w, h);
    }
}

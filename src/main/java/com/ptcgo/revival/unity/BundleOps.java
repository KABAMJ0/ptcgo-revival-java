package com.ptcgo.revival.unity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The bundle edits the server performs, ported from UnityPy-based Python ({@code bundle_variants.py},
 * {@code http_server._build_virtual_split}, {@code re_tools/create_card_bundle.py}). Each works on a parsed
 * {@link Loaded} bundle and the caller saves it.
 */
public final class BundleOps {
    private BundleOps() {}

    public static final int BUILD_TARGET_ANDROID = 13;

    /** A bundle with its (single) serialized file parsed. */
    public static final class Loaded {
        public final UnityBundle bundle;
        public final UnityBundle.Node node;
        public final SerializedFile file;

        Loaded(UnityBundle bundle, UnityBundle.Node node, SerializedFile file) {
            this.bundle = bundle;
            this.node = node;
            this.file = file;
        }

        /** Writes the serialized file back into its node and serializes the bundle. */
        public byte[] save(UnityBundle.Packer packer) {
            node.data = file.save();
            return bundle.save(packer);
        }
    }

    public static Loaded load(byte[] data) {
        UnityBundle b = UnityBundle.read(data);
        UnityBundle.Node n = b.mainNode();
        return new Loaded(b, n, SerializedFile.read(n.data));
    }

    // ---- reading ------------------------------------------------------------------------------------------

    public record Texture(long pathId, String name) {}

    /** Texture2D names, in object order; {@code exportedOnly} keeps those the AssetBundle container exports. */
    public static List<Texture> textures(Loaded l, boolean exportedOnly) {
        Set<Long> exported = null;
        if (exportedOnly) {
            List<SerializedFile.ObjectInfo> abs = l.file.objectsOfClass(SerializedFile.CLASS_ASSET_BUNDLE);
            if (!abs.isEmpty()) {
                try {
                    exported = new HashSet<>();
                    for (Object[] e : container(l.file.readTree(abs.get(0)))) exported.add(pathIdOf(e));
                } catch (RuntimeException ex) {
                    exported = null;
                }
            }
        }
        List<Texture> out = new ArrayList<>();
        for (SerializedFile.ObjectInfo o : l.file.objectsOfClass(SerializedFile.CLASS_TEXTURE2D)) {
            if (exported != null && !exported.contains(o.pathId)) continue;
            out.add(new Texture(o.pathId, l.file.peekName(o)));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    static List<Object[]> container(Map<String, Object> bundle) {
        List<Object[]> out = new ArrayList<>();
        for (Object o : (List<Object>) bundle.get("m_Container")) out.add((Object[]) o);
        return out;
    }

    @SuppressWarnings("unchecked")
    static long pathIdOf(Object[] entry) {
        Map<String, Object> info = (Map<String, Object>) entry[1];
        return ((Number) ((Map<String, Object>) info.get("asset")).get("m_PathID")).longValue();
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> asMap(Object o) {
        return (Map<String, Object>) o;
    }

    // ---- texture-only bundles -------------------------------------------------------------------------------

    /** The AssetBundle object and its fields, when the bundle is a self-contained texture bundle (else null). */
    public record TextureBundle(SerializedFile.ObjectInfo bundleObject, Map<String, Object> fields,
                                Map<Long, SerializedFile.ObjectInfo> textures) {}

    public static TextureBundle textureBundle(Loaded l) {
        if (l.bundle.nodes.size() != 1 || l.file.externalCount() != 0) return null;
        SerializedFile.ObjectInfo ab = null;
        Map<Long, SerializedFile.ObjectInfo> textures = new LinkedHashMap<>();
        for (SerializedFile.ObjectInfo o : l.file.objects.values()) {
            if (o.classId == SerializedFile.CLASS_TEXTURE2D) textures.put(o.pathId, o);
            else if (o.classId == SerializedFile.CLASS_ASSET_BUNDLE) {
                if (ab != null) return null;
                ab = o;
            } else return null;
        }
        if (ab == null) return null;
        for (SerializedFile.ObjectInfo t : textures.values()) {
            Object stream = l.file.readTree(t).get("m_StreamData");
            if (stream instanceof Map<?, ?> m && m.get("path") instanceof String p && !p.isEmpty()) return null;
        }
        return new TextureBundle(ab, l.file.readTree(ab), textures);
    }

    /** Python {@code drop_textures}: remove textures and their exports, rebuilding the preload table. */
    public static void dropTextures(Loaded l, TextureBundle tb, Set<Long> remove) {
        Map<String, Object> f = tb.fields();
        List<Object> kept = new ArrayList<>();
        for (Object[] e : container(f)) if (!remove.contains(pathIdOf(e))) kept.add(e);
        List<Object> preload = new ArrayList<>();
        for (Object o : kept) {
            Map<String, Object> info = asMap(((Object[]) o)[1]);
            info.put("preloadIndex", preload.size());
            info.put("preloadSize", 1);
            preload.add(new LinkedHashMap<>(asMap(info.get("asset"))));
        }
        f.put("m_Container", kept);
        f.put("m_PreloadTable", preload);
        Object main = f.get("m_MainAsset");
        if (main instanceof Map<?, ?>) {
            Map<String, Object> m = asMap(main);
            Map<String, Object> asset = asMap(m.get("asset"));
            if (remove.contains(((Number) asset.get("m_PathID")).longValue())) {
                asset.put("m_PathID", 0L);
                m.put("preloadIndex", 0);
                m.put("preloadSize", 0);
            }
        }
        l.file.writeTree(tb.bundleObject(), f);
        for (Long pid : remove) l.file.objects.remove(pid);
    }

    /** Python {@code strip_orphan_textures}: drop textures nothing exports; returns how many. */
    public static int stripOrphanTextures(Loaded l) {
        TextureBundle tb = textureBundle(l);
        if (tb == null) return 0;
        Set<Long> exported = new HashSet<>();
        for (Object[] e : container(tb.fields())) exported.add(pathIdOf(e));
        Set<Long> orphans = new HashSet<>(tb.textures().keySet());
        orphans.removeAll(exported);
        if (!orphans.isEmpty()) dropTextures(l, tb, orphans);
        return orphans.size();
    }

    private static final Pattern ASSET_NUMBER = Pattern.compile("(?:foil_)?(\\d+)(?:to\\d+)?(?:_energypip|_energyicon|_toolpip)?");

    /** Python {@code asset_number}: the collector number an asset key names, or null. */
    public static Integer assetNumber(String name, String setCode) {
        String n = name.toLowerCase();
        for (String prefix : List.of(setCode.toLowerCase() + "/", setCode.toLowerCase() + "_")) {
            if (n.startsWith(prefix)) {
                n = n.substring(prefix.length());
                break;
            }
        }
        Matcher m = ASSET_NUMBER.matcher(n);
        if (!m.matches()) return null;
        try {
            return Integer.parseInt(m.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Python {@code trim_textures}: keep only {@code kind}'s artwork (and unknown art, conservatively); returns
     * whether anything was removed.
     */
    public static boolean trimTextures(Loaded l, String setCode, String kind, Map<Integer, Set<String>> membership) {
        TextureBundle tb = textureBundle(l);
        if (tb == null) return false;
        Map<Long, Set<Integer>> numbers = new HashMap<>();
        for (Object[] e : container(tb.fields())) {
            numbers.computeIfAbsent(pathIdOf(e), k -> new HashSet<>()).add(assetNumber((String) e[0], setCode));
        }
        Set<Long> remove = new HashSet<>();
        for (Long pid : tb.textures().keySet()) {
            Set<Integer> nums = numbers.get(pid);
            if (nums == null) {
                remove.add(pid);
                continue;
            }
            boolean allOther = true;
            for (Integer n : nums) {
                if (n == null || !membership.containsKey(n) || membership.get(n).contains(kind)) {
                    allOther = false;
                    break;
                }
            }
            if (allOther) remove.add(pid);
        }
        if (remove.isEmpty()) return false;
        dropTextures(l, tb, remove);
        return true;
    }

    /** Renames the serialized file node (the {@code CAB-...} name); UnityPy renames both the node and the asset. */
    public static void renameCab(Loaded l, String newName) {
        for (UnityBundle.Node n : l.bundle.nodes) if (n.name.startsWith("CAB-")) n.name = newName;
    }

    /** Python {@code retarget_android}: retag a texture-only bundle as an Android build; null when unchanged. */
    public static byte[] retargetAndroid(byte[] data, UnityBundle.Packer packer) {
        Loaded l = load(data);
        if (textureBundle(l) == null) return null;
        if (l.file.targetPlatform == BUILD_TARGET_ANDROID) return null;
        l.file.targetPlatform = BUILD_TARGET_ANDROID;
        return l.save(packer);
    }

    // ---- texture writing ----------------------------------------------------------------------------------

    /**
     * Python Texture2D.image setter (mipmap count 1): encode {@code img} (top row first) in the texture's format
     * family and update size, format, mip fields and stream data.
     */
    public static void setImage(Map<String, Object> tex, Images.Rgba img) {
        int template = ((Number) tex.get("m_TextureFormat")).intValue();
        int format = TextureCodec.outputFormat(template);
        Images.Rgba flipped = Images.flipVertical(img);
        int w = TextureCodec.padded(img.width(), format), h = TextureCodec.padded(img.height(), format);
        Images.Rgba padded = Images.padTo(flipped, w, h);
        byte[] encoded = TextureCodec.encode(padded.pixels(), w, h, format);
        tex.put("m_Width", img.width());
        tex.put("m_Height", img.height());
        if (tex.containsKey("m_MipMap")) tex.put("m_MipMap", false);
        if (tex.containsKey("m_MipCount")) tex.put("m_MipCount", 1);
        tex.put("image data", encoded);
        tex.put("m_CompleteImageSize", encoded.length);
        tex.put("m_TextureFormat", format);
        if (tex.get("m_StreamData") instanceof Map<?, ?>) {
            Map<String, Object> sd = asMap(tex.get("m_StreamData"));
            sd.put("path", "");
            sd.put("offset", 0);
            sd.put("size", 0);
        }
    }

    /** Decodes a texture's pixels (DXT1/DXT5/RGBA32/ARGB32/RGB24/Alpha8), top row first. */
    public static Images.Rgba image(Map<String, Object> tex) {
        int w = ((Number) tex.get("m_Width")).intValue(), h = ((Number) tex.get("m_Height")).intValue();
        int format = ((Number) tex.get("m_TextureFormat")).intValue();
        byte[] data = (byte[]) tex.get("image data");
        byte[] rgba;
        switch (format) {
            case TextureCodec.DXT1, TextureCodec.DXT5 -> {
                int pw = TextureCodec.padded(w, format), ph = TextureCodec.padded(h, format);
                byte[] full = TextureCodec.decode(data, pw, ph, format);
                rgba = new byte[w * h * 4];
                for (int y = 0; y < h; y++) System.arraycopy(full, y * pw * 4, rgba, y * w * 4, w * 4);
            }
            case TextureCodec.RGBA32 -> rgba = java.util.Arrays.copyOf(data, w * h * 4);
            case TextureCodec.ARGB32 -> {
                rgba = new byte[w * h * 4];
                for (int i = 0; i < rgba.length; i += 4) {
                    rgba[i] = data[i + 1];
                    rgba[i + 1] = data[i + 2];
                    rgba[i + 2] = data[i + 3];
                    rgba[i + 3] = data[i];
                }
            }
            case TextureCodec.RGB24 -> {
                rgba = new byte[w * h * 4];
                for (int i = 0, j = 0; i < rgba.length; i += 4, j += 3) {
                    rgba[i] = data[j];
                    rgba[i + 1] = data[j + 1];
                    rgba[i + 2] = data[j + 2];
                    rgba[i + 3] = (byte) 255;
                }
            }
            case TextureCodec.ALPHA8 -> {
                rgba = new byte[w * h * 4];
                for (int i = 0; i < w * h; i++) {
                    rgba[i * 4] = rgba[i * 4 + 1] = rgba[i * 4 + 2] = (byte) 255;
                    rgba[i * 4 + 3] = data[i];
                }
            }
            default -> throw new UnsupportedOperationException("texture format " + format);
        }
        return Images.flipVertical(new Images.Rgba(w, h, rgba));
    }
}

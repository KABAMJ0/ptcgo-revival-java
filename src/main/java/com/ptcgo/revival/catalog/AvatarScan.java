package com.ptcgo.revival.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ptcgo.revival.progression.Uuid5;
import com.ptcgo.revival.unity.BundleOps;
import com.ptcgo.revival.unity.SerializedFile;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Avatar items discovered from the avatar bundles on disk, as Python's {@code models/avatar.py}
 * ({@code get_avatar_items} + {@code build_avatar_items}). Produces the {@code avatar_archetypes} payload.
 */
public final class AvatarScan {
    private static final Logger LOG = LoggerFactory.getLogger(AvatarScan.class);
    static final int CLASS_SPRITE = 213;
    static final String[] GROUP_NAMES = {"eyes", "eyebrows", "face", "face_prop", "face_makeup", "facial_hair", "hair",
            "hat", "jacket", "trousers", "mouth", "nose", "shirt", "shoes", "shape", "skin_color"};
    static final int HAIR = 6, HAT = 7, JACKET = 8, SHIRT = 12, SKIN = 15;

    record Parsed(String baseName, Integer group, int gender) {}

    static final class Item {
        String baseName;
        final String guid;
        final int group, gender, styleHash;
        boolean hasBack;
        final boolean dummy;

        Item(String guid, int group, int gender, String baseName, int styleHash, boolean hasBack, boolean dummy) {
            this.guid = guid;
            this.group = group;
            this.gender = gender;
            this.baseName = baseName;
            this.styleHash = styleHash;
            this.hasBack = hasBack;
            this.dummy = dummy;
        }
    }

    private AvatarScan() {}

    /** The payload, or null when no avatar bundle was found (then the exported payload is used). */
    public static JsonNode scan(List<Path> cacheDirs) {
        Set<String> body = new TreeSet<>(), thumbs = new TreeSet<>();
        boolean found = false;
        for (Path dir : cacheDirs) {
            if (dir == null || !Files.isDirectory(dir)) continue;
            try (Stream<Path> entries = Files.list(dir)) {
                for (Path entry : entries.toList()) {
                    String name = entry.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (!name.contains("avatar") || !Files.isDirectory(entry)) continue;
                    Set<String> target = name.contains("thumbs") ? thumbs : body;
                    try (Stream<Path> walk = Files.walk(entry)) {
                        Path data = walk.filter(p -> p.getFileName().toString().equals("__data")).findFirst().orElse(null);
                        if (data == null) continue;
                        BundleOps.Loaded l = BundleOps.load(Files.readAllBytes(data));
                        for (SerializedFile.ObjectInfo o : l.file.objects.values()) {
                            if (o.classId == SerializedFile.CLASS_TEXTURE2D || o.classId == CLASS_SPRITE) {
                                target.add(l.file.peekName(o).toLowerCase(Locale.ROOT));
                            }
                        }
                        found = true;
                    } catch (Exception e) {
                        LOG.error("[Avatar] Failed to parse bundle {}: {}", entry.getFileName(), e.toString());
                    }
                }
            } catch (Exception e) {
                LOG.warn("[Avatar] Cannot list {}: {}", dir, e.toString());
            }
        }
        if (!found) return null;
        Map<String, Item> items = new LinkedHashMap<>();
        for (String[] skin : new String[][] {{"dummy_skin_colorx_ffe0bd"}, {"dummy_skin_colorx_d4a373"}, {"dummy_skin_colorx_8d5524"}}) {
            items.put(skin[0], new Item(uuid("spirit_avatar_item_" + skin[0]), SKIN, 1, skin[0], 1015, false, false));
        }
        items.putAll(build(body, thumbs));
        LOG.info("[Avatar] {} body pictures, {} item-slot pictures; {} avatar items", body.size(), thumbs.size(), items.size());
        return payload(items.values());
    }

    static String uuid(String name) {
        return Uuid5.of(Uuid5.NAMESPACE_DNS, name).toString();
    }

    static Parsed parse(String tex) {
        Integer group = null;
        String base = tex;
        for (int g = 0; g < GROUP_NAMES.length; g++) {
            if (tex.endsWith("_" + GROUP_NAMES[g])) {
                group = g;
                base = tex.substring(0, tex.length() - GROUP_NAMES[g].length() - 1);
                break;
            }
        }
        if (group == null) {
            if (tex.endsWith("_hats")) {
                group = HAT;
                base = tex.substring(0, tex.length() - 5);
            } else if (tex.contains("_jacket") || tex.endsWith("_jackth")) {
                group = JACKET;
                base = tex.replaceFirst("_jack(?:et)?[a-z]+$", "");
            } else if (tex.contains("_shirt")) {
                group = SHIRT;
                base = tex.replaceFirst("_shirt[a-z]+$", "");
            }
        }
        int gender = tex.startsWith("f") ? 0 : 1;
        return new Parsed(base, group, gender);
    }

    static Item entry(String baseName, int group, int gender, String guidName, boolean hasBack) {
        String style = baseName.startsWith("f_") || baseName.startsWith("m_") ? baseName.substring(2) : baseName;
        int hash;
        try {
            byte[] md5 = MessageDigest.getInstance("MD5").digest(style.getBytes(StandardCharsets.UTF_8));
            hash = (int) (new BigInteger(1, java.util.Arrays.copyOf(md5, 4)).longValue() & 0x7FFFFFFFL);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return new Item(uuid("spirit_avatar_item_" + guidName), group, gender, baseName, hash, hasBack, false);
    }

    /** Python build_avatar_items: item-slot pictures name the items, body pictures give the group. */
    static Map<String, Item> build(Set<String> bodyTextures, Set<String> thumbTextures) {
        List<String> body = new ArrayList<>();
        for (String t : new TreeSet<>(bodyTextures)) if (!t.contains("characters") && !t.contains("mask")) body.add(t);
        Map<String, Item> items = new LinkedHashMap<>();
        Set<String> claimed = new java.util.HashSet<>();
        for (String thumb : new TreeSet<>(thumbTextures)) {
            if (!thumb.endsWith("_thumb")) continue;
            String bundle = thumb.substring(0, thumb.length() - 6);
            String tex = null;
            if (bundle.endsWith("fr") && bodyTextures.contains(bundle.substring(0, bundle.length() - 2) + "fr_hair")) {
                bundle = bundle.substring(0, bundle.length() - 2);
                tex = bundle + "fr_hair";
            }
            if (tex == null) tex = bodyMatch(bundle, body, bodyTextures);
            if (tex == null) continue;
            Parsed p = parse(tex);
            if (p.group() == null) continue;
            boolean back = p.group() == HAIR && bodyTextures.contains(bundle + "bk_hair");
            items.put(bundle, entry(bundle, p.group(), p.gender(), p.baseName(), back));
            claimed.add(tex);
        }
        for (String tex : body) {
            if (claimed.contains(tex) || tex.endsWith("bk_hair")) continue;
            Parsed p = parse(tex);
            if (p.group() == null) continue;
            String guidName = p.baseName(), base = p.baseName();
            if (p.group() == HAIR && tex.endsWith("fr_hair")) base = tex.substring(0, tex.length() - 7);
            final String b = base;
            if (items.values().stream().anyMatch(i -> b.equals(i.baseName) || guidName.equals(i.baseName))) continue;
            if (items.keySet().stream().anyMatch(k -> tex.startsWith(k + "_"))) continue;
            boolean back = p.group() == HAIR && bodyTextures.contains(base + "bk_hair");
            items.put(base, entry(base, p.group(), p.gender(), guidName, back));
        }
        for (String[] bald : new String[][] {{"mbald", "MBald"}, {"fbald", "FBald"}}) {
            for (Item i : items.values()) {
                if (i.group == HAIR && i.baseName.toLowerCase(Locale.ROOT).equals(bald[0])) {
                    i.baseName = bald[1];
                    i.hasBack = false;
                }
            }
        }
        return items;
    }

    private static String bodyMatch(String bundle, List<String> body, Set<String> all) {
        if (all.contains(bundle + "fr_hair")) return bundle + "fr_hair";
        String best = null;
        for (String tex : body) {
            if (tex.startsWith(bundle + "_") && parse(tex).group() != null && (best == null || tex.length() < best.length())) best = tex;
        }
        return best;
    }

    static ObjectNode attr(String type, Object value) {
        ObjectNode n = Catalog.JSON_FACTORY.objectNode().put("type", type);
        if (value instanceof Integer i) n.put("value", i);
        else if (value instanceof Boolean b) n.put("value", b);
        else n.put("value", "{\"id\": \"" + value + "\"}");
        return n;
    }

    /** The AvatarArchetype.to_proto attributes, real items then the 16 dummy items. */
    static JsonNode payload(java.util.Collection<Item> real) {
        List<Item> all = new ArrayList<>(real);
        for (int g = 0; g < 16; g++) {
            all.add(new Item(String.format("00000000-0000-0000-0000-000000000a%02x", g), g, 1,
                    g == 15 ? "dummy_avatar_item_15xffe0bd" : "EmptyAvatarItem", 1000 + g, false, true));
        }
        ArrayNode list = Catalog.JSON_FACTORY.arrayNode();
        for (Item i : all) {
            ObjectNode a = Catalog.JSON_FACTORY.objectNode();
            a.set("10220", attr("int", i.gender));
            a.set("200890", attr("int", i.group));
            a.set("200930", attr("json", i.baseName));
            a.set("10140", attr("json", i.baseName));
            a.set("200900", attr("json", "Common"));
            a.set("200950", attr("bool", true));
            a.set("200215", attr("int", i.styleHash));
            if (i.hasBack) a.set("201740", attr("bool", true));
            if (!i.dummy) {
                String style = i.baseName.startsWith("f") || i.baseName.startsWith("m") ? i.baseName.substring(1) : i.baseName;
                a.set("200880", attr("json", style + (i.gender == 0 ? "_female" : "_male")));
            } else {
                a.set("200940", attr("bool", true));
                a.set("200880", attr("json", i.baseName + "_male"));
            }
            list.add(Catalog.JSON_FACTORY.objectNode().put("guid", i.guid).set("attributes", a));
        }
        ObjectNode root = Catalog.JSON_FACTORY.objectNode();
        root.set("archetypes", list);
        return root;
    }
}

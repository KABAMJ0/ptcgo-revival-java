package com.ptcgo.revival.bundles;

import com.fasterxml.jackson.databind.JsonNode;
import com.ptcgo.revival.catalog.Catalog;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.CRC32;

/** Python {@code bundle_variants.py}: type-split membership, content versions and file CRCs. */
public final class Variants {
    private Variants() {}

    public static final int REVISION = 2;
    /** Split kinds in PokemonTypes order (1..11), then trainer. */
    public static final List<String> SPLIT_TYPES = List.of("colorless", "darkness", "dragon", "fairy", "fighting",
            "fire", "grass", "lightning", "metal", "psychic", "water", "trainer");

    private static final int SET_KEY = 10020, CARD_TYPE = 200300, POKEMON_TYPES = 200570, IMAGE_URL = 10510;

    /** Positive int32, never 0: the client int.Parse()s versions and puts them in bundle URLs. */
    public static int contentVersion(long crc) {
        int v = (int) (crc & 0x7fffffffL);
        return v == 0 ? 1 : v;
    }

    public static long crc32(byte[] b) {
        CRC32 c = new CRC32();
        c.update(b);
        return c.getValue();
    }

    private record Memo(long size, long mtime, long crc) {}

    private static final Map<Path, Memo> CRCS = new ConcurrentHashMap<>();

    /** CRC32 of a file, memoized on (size, mtime). */
    public static long fileCrc(Path path) throws IOException {
        Path key = path.toAbsolutePath().normalize();
        long size = Files.size(key), mtime = Files.getLastModifiedTime(key).toMillis();
        Memo m = CRCS.get(key);
        if (m != null && m.size == size && m.mtime == mtime) return m.crc;
        CRC32 c = new CRC32();
        byte[] buf = new byte[1 << 20];
        try (InputStream in = Files.newInputStream(key)) {
            for (int n; (n = in.read(buf)) > 0; ) c.update(buf, 0, n);
        }
        CRCS.put(key, new Memo(size, mtime, c.getValue()));
        return c.getValue();
    }

    /** set code -> collector number -> kinds (Python card_partitions). */
    public static Map<String, Map<Integer, Set<String>>> cardPartitions(Catalog catalog) {
        Map<String, Map<Integer, Set<String>>> out = new TreeMap<>();
        if (catalog == null) return out;
        for (Catalog.Card card : catalog.cards()) {
            String set = card.stringAttribute(SET_KEY);
            if (set == null || set.isEmpty()) set = card.setCode();
            JsonNode img = card.attribute(IMAGE_URL);
            String number = img == null ? "" : img.asText("");
            if (set == null || set.isEmpty() || number.isEmpty() || !number.chars().allMatch(Character::isDigit)) continue;
            Set<String> kinds = new TreeSet<>();
            if (card.intAttribute(CARD_TYPE, -1) == 2) {
                kinds.add("trainer");
            } else {
                JsonNode types = card.attribute(POKEMON_TYPES);
                if (types != null && types.isTextual()) {
                    try {
                        types = new com.fasterxml.jackson.databind.ObjectMapper().readTree(types.asText());
                    } catch (IOException e) {
                        types = null;
                    }
                }
                if (types != null && types.isArray()) {
                    for (JsonNode t : types) {
                        int v = t.asInt(-1);
                        if (v >= 1 && v <= 11) kinds.add(SPLIT_TYPES.get(v - 1));
                    }
                }
                if (kinds.isEmpty()) kinds.add("colorless");
            }
            out.computeIfAbsent(set, k -> new TreeMap<>()).computeIfAbsent(Integer.parseInt(number), k -> new TreeSet<>()).addAll(kinds);
        }
        return out;
    }

    /** Fallback manifest version of a variant, from its source content and membership (never mtime). */
    public static int variantVersion(Path source, Map<Integer, Set<String>> membership, String packer) throws IOException {
        StringBuilder sb = new StringBuilder("[").append(REVISION).append(", \"").append(packer).append("\", ")
                .append(fileCrc(source)).append(", [");
        boolean first = true;
        for (var e : new TreeMap<>(membership).entrySet()) {
            if (!first) sb.append(", ");
            first = false;
            sb.append('[').append(e.getKey()).append(", [");
            List<String> kinds = new ArrayList<>(new TreeSet<>(e.getValue()));
            for (int i = 0; i < kinds.size(); i++) sb.append(i > 0 ? ", " : "").append('"').append(kinds.get(i)).append('"');
            sb.append("]]");
        }
        sb.append("]]");
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            long v = ((d[0] & 0xffL) << 24) | ((d[1] & 0xffL) << 16) | ((d[2] & 0xffL) << 8) | (d[3] & 0xffL);
            return contentVersion(v);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String variantCacheKey(Path source, String name, Map<Integer, Set<String>> membership, String packer)
            throws IOException {
        return name + ":" + variantVersion(source, membership, packer);
    }

    /** Distinct per-bundle version so Android clients never reuse desktop-tagged cached bytes. */
    public static int androidVersion(int version) {
        return contentVersion(crc32(("android:" + version).getBytes(StandardCharsets.UTF_8)));
    }
}

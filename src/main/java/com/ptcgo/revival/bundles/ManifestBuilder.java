package com.ptcgo.revival.bundles;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.ptcgo.revival.unity.BundleOps;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Python {@code ManifestManager.generate_manifest}: scans the bundle directories and builds the client's gzipped
 * V3 asset manifest (pc and android), including the virtual per-type card bundles ({@code SET_fire}, ...).
 */
public final class ManifestBuilder {
    private static final Logger LOG = LoggerFactory.getLogger(ManifestBuilder.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ObjectMapper SORTED = new ObjectMapper().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);

    static final List<String> PRELOAD = List.of("LandingPage", "Logos", "Login", "lobby", "Background", "Localization", "ali");
    static final List<String> SPECIAL = List.of("LandingPage", "Logos", "Login", "lobby", "Background", "Localization");
    static final List<String> DYNAMIC = List.of("cardsleeves", "coins", "deckboxes", "deckboxflats", "packs", "pcdboxes",
            "avatar", "gxtoken", "vstartoken", "landingpage", "logos");
    static final List<String> NOT_CARD_SET = List.of("cardsleeves", "coins", "deckboxes", "deckboxflats", "packs", "pcdboxes",
            "avatar", "landingpage", "_wp_");
    private static final Pattern TRAILING_NUMBER = Pattern.compile("_\\d+$");
    private static final Pattern PADDED = Pattern.compile("^(foil_)?(\\d+)(_energypip|_energyicon|_toolpip)?$");

    /** One finished manifest. */
    public record Result(byte[] pcGzip, int pcVersion, byte[] androidGzip, int androidVersion,
                         Map<String, Path> variantSources, Map<String, Map<Integer, Set<String>>> partitions) {}

    private final List<Path> assetDirs;
    private final Map<String, List<String>> assetMap;
    private final String httpBaseUrl;
    private final String packer;

    public ManifestBuilder(List<Path> assetDirs, Map<String, List<String>> assetMap, String httpBaseUrl, String packer) {
        this.assetDirs = assetDirs;
        this.assetMap = assetMap;
        this.httpBaseUrl = httpBaseUrl;
        this.packer = packer;
    }

    public static Map<String, List<String>> loadAssetMap(Path file) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        if (file == null || !Files.isRegularFile(file)) return out;
        try {
            JsonNode root = JSON.readTree(file.toFile());
            root.fields().forEachRemaining(e -> {
                List<String> names = new ArrayList<>();
                e.getValue().forEach(n -> names.add(n.asText()));
                out.put(e.getKey(), names);
            });
            LOG.info("[Manifest] Loaded asset map with {} bundles", out.size());
        } catch (IOException e) {
            LOG.error("[Manifest] Failed to load {}: {}", file, e.toString());
        }
        return out;
    }

    /** The bundle file of a bundleCache entry: {@code <name>.unity3d} or the first {@code __data} under the folder. */
    public static Path bundleFile(Path entry) throws IOException {
        if (Files.isRegularFile(entry)) return entry.getFileName().toString().endsWith(".unity3d") ? entry : null;
        if (!Files.isDirectory(entry)) return null;
        Path direct = entry.resolve("__data");
        if (Files.isRegularFile(direct)) return direct;
        try (Stream<Path> s = Files.walk(entry)) {
            return s.filter(p -> p.getFileName().toString().equals("__data") && Files.isRegularFile(p)).sorted().findFirst().orElse(null);
        }
    }

    private static Map<String, Object> versioning(int version) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("platform", "pc");
        v.put("locale", "en_US");
        v.put("version", version);
        v.put("alt_version", 0);
        v.put("CRC", 0); // custom bundles: CRC 0 or the client rejects them
        return v;
    }

    private static Map<String, Object> descriptor(String name, List<Map<String, Object>> assets, int version, String webPath) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("name", name);
        d.put("assets", assets);
        d.put("versionings", new ArrayList<>(List.of(versioning(version))));
        d.put("precached", new ArrayList<>());
        d.put("timesensitive", 0);
        d.put("WebPath", webPath);
        return d;
    }

    private static Map<String, Object> asset(String name) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        return m;
    }

    /**
     * Builds the manifest. {@code contentVersions} maps variant cache keys to the content version of their prepared
     * bytes (so unchanged variants keep their client-cached URLs).
     */
    @SuppressWarnings("unchecked")
    public Result build(Map<String, Map<Integer, Set<String>>> partitions, Map<String, Integer> contentVersions) throws IOException {
        Map<String, Map<String, Object>> unique = new LinkedHashMap<>();
        Map<String, Path> variantSources = new LinkedHashMap<>();
        for (Path dir : assetDirs) {
            if (!Files.isDirectory(dir)) continue;
            List<Path> entries;
            try (Stream<Path> s = Files.list(dir)) {
                entries = s.sorted((a, b) -> a.getFileName().toString().compareTo(b.getFileName().toString())).toList();
            }
            for (Path entryPath : entries) {
                String entry = entryPath.getFileName().toString();
                Path file = bundleFile(entryPath);
                if (file == null) continue;
                String raw = entry.replace(".unity3d", "");
                String logical = raw.startsWith("en_US_") ? raw.substring(6) : raw;
                if (unique.containsKey(logical)) continue;
                int version = Variants.contentVersion(Variants.fileCrc(file));
                String lower = entry.toLowerCase(Locale.ROOT);
                Set<String> aliases = new TreeSet<>(List.of(raw, logical));
                if (lower.contains("landingpage")) aliases.add("LandingPage");
                if (lower.contains("logos")) aliases.add("Logos");
                if (lower.contains("login")) aliases.add("Login");
                if (lower.contains("lobby")) aliases.add("lobby");
                if (lower.contains("background")) aliases.add("Background");
                if (lower.contains("ali_")) {
                    aliases.add("ali");
                    aliases.add("Localization");
                }
                String lookup = TRAILING_NUMBER.matcher(logical).replaceAll("");
                List<String> exact = assetMap.get(raw);
                if (exact == null) exact = assetMap.get("en_US_" + lookup);
                if (exact == null) exact = assetMap.get(lookup);
                if ((exact == null || exact.isEmpty()) && DYNAMIC.stream().anyMatch(lower::contains)) {
                    exact = dynamicAssets(file, raw, lower);
                }
                List<Map<String, Object>> assetNames = new ArrayList<>();
                String setCode = null;
                if (exact != null && !exact.isEmpty()) {
                    if (raw.startsWith("en_US_")) {
                        setCode = TRAILING_NUMBER.matcher(raw.substring(6)).replaceAll("");
                    } else {
                        for (String part : raw.split("_")) {
                            if (!List.of("en", "US", "CR", "CRR", "wp").contains(part) && part.length() >= 2) {
                                setCode = part;
                                break;
                            }
                        }
                    }
                    for (String key : exact) {
                        assetNames.add(asset(key));
                        if (setCode == null) continue;
                        assetNames.add(asset(setCode + "/" + key));
                        assetNames.add(asset(setCode + "_" + key));
                        Matcher m = PADDED.matcher(key);
                        if (m.matches()) {
                            String shortNum = m.group(2).replaceFirst("^0+", "");
                            if (shortNum.isEmpty()) shortNum = "0";
                            if (!shortNum.equals(m.group(2))) {
                                String shortKey = (m.group(1) == null ? "" : m.group(1)) + shortNum + (m.group(3) == null ? "" : m.group(3));
                                assetNames.add(asset(setCode + "/" + shortKey));
                                assetNames.add(asset(setCode + "_" + shortKey));
                            }
                        }
                    }
                }
                List<Map<String, Object>> finalAssets = new ArrayList<>(assetNames);
                for (String a : aliases) finalAssets.add(asset(a));
                String descriptorName = logical;
                for (String special : SPECIAL) {
                    if (aliases.contains(special)) {
                        boolean taken = unique.values().stream().anyMatch(b -> special.equals(b.get("name")));
                        if (!taken) descriptorName = special;
                        break;
                    }
                }
                String webPath = "en_US/" + raw + ".unity3d";
                Map<String, Object> desc = descriptor(descriptorName, finalAssets, version, webPath);
                unique.put(logical, desc);

                if (setCode != null && exact != null && !exact.isEmpty() && NOT_CARD_SET.stream().noneMatch(lower::contains)) {
                    for (String kind : Variants.SPLIT_TYPES) {
                        String virtual = setCode + "_" + kind;
                        if (!unique.containsKey(virtual)) {
                            unique.put(virtual, descriptor(virtual, new ArrayList<>(List.of(asset(virtual))), version, webPath));
                        }
                    }
                    Map<Integer, Set<String>> membership = partitions.getOrDefault(setCode, Map.of());
                    if (!membership.isEmpty()) {
                        int fallback = Variants.variantVersion(file, membership, packer);
                        List<Map<String, Object>> routed = new ArrayList<>();
                        for (Map<String, Object> item : (List<Map<String, Object>>) desc.get("assets")) {
                            Integer number = com.ptcgo.revival.unity.BundleOps.assetNumber((String) item.get("name"), setCode);
                            if (number == null || !membership.containsKey(number)) {
                                routed.add(item);
                                continue;
                            }
                            String kind = new TreeSet<>(membership.get(number)).first();
                            ((List<Map<String, Object>>) unique.get(setCode + "_" + kind).get("assets")).add(item);
                        }
                        desc.put("assets", routed);
                        for (String kind : Variants.SPLIT_TYPES) {
                            String name = setCode + "_" + kind;
                            String key = name + ":" + fallback;
                            int v = contentVersions.getOrDefault(key, fallback);
                            List<Map<String, Object>> vs = (List<Map<String, Object>>) unique.get(name).get("versionings");
                            vs.get(0).put("version", v);
                            variantSources.put(name, file);
                        }
                    }
                }
            }
        }
        List<Map<String, Object>> descriptors = new ArrayList<>(unique.values());
        List<String> preloads = new ArrayList<>();
        for (String n : PRELOAD) if (descriptors.stream().anyMatch(b -> n.equals(b.get("name")))) preloads.add(n);
        LOG.info("[Manifest] Generated {} bundle descriptors. Preloading: {}", descriptors.size(), preloads);
        int version = Variants.contentVersion(Variants.crc32(SORTED.writeValueAsBytes(List.of(descriptors, preloads))));

        Map<String, Object> pc = new LinkedHashMap<>();
        pc.put("platform", "pc");
        pc.put("version", version);
        pc.put("bundles", descriptors);
        pc.put("preloadBundles", preloads);
        pc.put("forceloadBundles", List.of());
        byte[] pcGz = gzip(JSON.writeValueAsBytes(pc));

        // android: same bundles, every version re-derived so clients never mix platform caches
        Map<String, Object> android = JSON.readValue(JSON.writeValueAsBytes(pc), LinkedHashMap.class);
        android.put("platform", "android");
        for (Object b : (List<Object>) android.get("bundles")) {
            for (Object v : (List<Object>) ((Map<String, Object>) b).get("versionings")) {
                Map<String, Object> vm = (Map<String, Object>) v;
                vm.put("platform", "android");
                vm.put("version", Variants.androidVersion(((Number) vm.get("version")).intValue()));
            }
        }
        int androidVersion = Variants.androidVersion(version);
        android.put("version", androidVersion);
        return new Result(pcGz, version, gzip(JSON.writeValueAsBytes(android)), androidVersion, variantSources, partitions);
    }

    /** Texture names of cosmetic/product/landing/logo bundles that are not in the asset map. */
    private List<String> dynamicAssets(Path file, String raw, String lower) {
        try {
            BundleOps.Loaded l = BundleOps.load(Files.readAllBytes(file));
            String prefix = "";
            if (raw.contains("cardSleeves")) prefix = "cardSleeves";
            else if (raw.contains("coins")) prefix = "coins";
            else if (raw.contains("deckBoxes")) prefix = "deckBoxes";
            else if (raw.contains("deckboxFlats")) prefix = "deckboxFlats";
            else if (raw.contains("packs")) prefix = "packs";
            else if (raw.contains("pcdBoxes")) prefix = "pcdBoxes";
            else if (raw.contains("avatar_thumbs")) prefix = "avatar_thumbs";
            else if (raw.contains("avatar")) prefix = "avatar";
            else if (raw.contains("GXToken")) prefix = "gxtoken";
            else if (raw.contains("VSTARToken")) prefix = "vstartoken";
            else if (lower.contains("landingpage")) prefix = "LandingPage";
            else if (lower.contains("logos")) prefix = "Logos";
            List<String> out = new ArrayList<>();
            for (BundleOps.Texture t : BundleOps.textures(l, lower.contains("landingpage"))) {
                String rawName = t.name(), name = rawName.toLowerCase(Locale.ROOT);
                if (prefix.equals("deckboxFlats")) {
                    out.add(prefix + "/" + name); // flats share names with box icons: prefixed key only
                    continue;
                }
                out.add(name);
                if (prefix.isEmpty()) continue;
                out.add(prefix + "/" + name);
                if (prefix.equals("Logos")) {
                    out.add(rawName); // NGUI nav logo loader looks up the exact-case key "Logos/globalNavLogo"
                    out.add(prefix + "/" + rawName);
                } else {
                    String url = httpBaseUrl + "/products/" + name + ".png";
                    out.add(url);
                    out.add(prefix + "/" + url);
                }
            }
            LOG.info("[Manifest] Dynamically loaded {} cosmetic/product assets with prefix '{}' for {}", out.size(), prefix, raw);
            return out;
        } catch (IOException | RuntimeException e) {
            LOG.error("[Manifest] Failed to load cosmetic/product assets for {}: {}", raw, e.toString());
            return null;
        }
    }

    static byte[] gzip(byte[] data) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(bos)) {
            gz.write(data);
        }
        return bos.toByteArray();
    }

    /** Distinct order-preserving list. */
    static List<String> distinct(List<String> in) {
        return new ArrayList<>(new LinkedHashSet<>(in));
    }
}

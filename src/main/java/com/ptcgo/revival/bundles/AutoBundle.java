package com.ptcgo.revival.bundles;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ptcgo.revival.catalog.Catalog;
import com.ptcgo.revival.unity.BundleBuilder;
import com.ptcgo.revival.unity.Images;

import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Startup bundle generation, ported from Python {@code auto_bundle.py}, {@code auto_bundle_cosmetics.py} and
 * {@code dynamic_pages.compile_custom_landing_bundle}: cosmetic bundles from {@code products/custom_*}, the custom
 * landing-page bundle from {@code landing_pages/*.png}, card-set bundles from {@code cards/<SET>/*.png} (with
 * energy/tool pips) and foil-mask bundles from {@code *_foil*.png}. Everything is written under bundleCache in the
 * same layout the Python server used, so either server can serve the result.
 */
public final class AutoBundle {
    private static final Logger LOG = LoggerFactory.getLogger(AutoBundle.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    static final String SUBDIR = "00000000000000000000000001000000";
    private static final int IS_SPECIAL_ENERGY = 200970, TRAINER_TYPE = 200270;
    private static final Pattern CARD_FILE = Pattern.compile("^(.+)_(\\d+)(_foil(?:_ph|_pcd|_secondary)?)?\\.png$");
    static final Map<String, String> FOIL_KINDS = new LinkedHashMap<>();

    static {
        FOIL_KINDS.put("_foil", "std");
        FOIL_KINDS.put("_foil_ph", "ph");
        FOIL_KINDS.put("_foil_pcd", "pcd");
        FOIL_KINDS.put("_foil_secondary", "secondary");
    }

    private final Path assetDir;
    private final Path bundleCache;
    private final Path templateDir;
    private final Path assetMapFile;
    private final List<String> baseUrls;
    private final Catalog catalog;

    public AutoBundle(Path assetDir, Path bundleCache, Path templateDir, Path assetMapFile, List<String> baseUrls, Catalog catalog) {
        this.assetDir = assetDir;
        this.bundleCache = bundleCache;
        this.templateDir = templateDir;
        this.assetMapFile = assetMapFile;
        this.baseUrls = baseUrls;
        this.catalog = catalog;
    }

    /** check_and_generate_bundles: everything; returns the number of card/foil bundles (re)built. */
    public int run() {
        try {
            compileAllCosmetics();
        } catch (RuntimeException | IOException e) {
            LOG.error("[AutoBundle] Failed to compile cosmetics: {}", e.toString());
        }
        try {
            compileCustomLanding(false);
        } catch (RuntimeException | IOException e) {
            LOG.error("[AutoBundle] Failed to compile custom landing pages: {}", e.toString());
        }
        try {
            return generateCardBundles(null);
        } catch (IOException e) {
            LOG.error("[AutoBundle] Card bundle scan failed: {}", e.toString());
            return 0;
        }
    }

    // ---- cosmetics ----------------------------------------------------------------------------------------

    record Cosmetic(String category, String customDir, String template, String folder, String prefix) {}

    static final List<Cosmetic> COSMETICS = List.of(
            new Cosmetic("Sleeves", "products/custom_sleeves", "cardSleeves.template", "en_US_cardSleeves", "cardSleeves"),
            new Cosmetic("Coins", "products/custom_coins", "coins.template", "en_US_coins", "coins"),
            new Cosmetic("Deck Boxes", "products/custom_deckboxes", "deckBoxes.template", "en_US_deckBoxes", "deckBoxes"),
            new Cosmetic("Deck Box Flats", "products/custom_deckbox_flats", "deckboxFlats.template", "en_US_deckboxFlats", "deckboxFlats"),
            new Cosmetic("Booster Packs", "products/custom_packs", "packs.template", "en_US_packs", "packs"),
            new Cosmetic("Theme Decks (PCDs)", "products/custom_pcds", "pcdBoxes.template", "en_US_pcdBoxes", "pcdBoxes"),
            new Cosmetic("Avatars", "products/custom_avatars", "avatar.template", "en_US_avatar_1_CR72_14", "avatar"),
            new Cosmetic("Avatar Thumbs", "products/custom_avatar_thumbs", "avatar_thumbs.template", "en_US_avatar_thumbs_1_CR72_5", "avatar_thumbs"),
            new Cosmetic("GX Token", "products/custom_gxtoken", "GXToken.template", "en_US_GXToken_CRR59_5", "gxtoken"),
            new Cosmetic("VStar Token", "products/custom_vstartoken", "VSTARToken.template", "en_US_VSTARToken_CRR86_3", "vstartoken"));

    public void compileAllCosmetics() throws IOException {
        for (Cosmetic c : COSMETICS) compileCosmetic(c);
    }

    private static long mtime(Path p) throws IOException {
        return Files.getLastModifiedTime(p).toMillis();
    }

    private static List<Path> pngs(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> p.getFileName().toString().endsWith(".png") && Files.isRegularFile(p)).sorted().toList();
        }
    }

    boolean compileCosmetic(Cosmetic c) throws IOException {
        Path template = templateDir.resolve("cosmetic_templates").resolve(c.template());
        if (!Files.isRegularFile(template)) {
            LOG.warn("[Cosmetics] Template '{}' not found. Cannot compile {}.", template, c.category());
            return false;
        }
        Path custom = assetDir.resolve(c.customDir());
        Files.createDirectories(custom);
        List<Path> images = pngs(custom);
        Path outDir = bundleCache.resolve(c.folder()).resolve(SUBDIR);
        Files.createDirectories(outDir);
        Path out = outDir.resolve("__data");
        long newest = mtime(template);
        for (Path p : images) newest = Math.max(newest, mtime(p));
        Path namesPath = outDir.resolve("images.txt");
        List<String> sortedNames = new ArrayList<>();
        for (Path p : images) sortedNames.add(p.getFileName().toString());
        sortedNames.sort(null);
        String names = String.join("\n", sortedNames);
        boolean sameNames;
        try {
            sameNames = Files.readString(namesPath, StandardCharsets.UTF_8).equals(names);
        } catch (IOException e) {
            sameNames = true; // bundles built before the list existed
        }
        if (Files.isRegularFile(out) && sameNames && mtime(out) >= newest) {
            LOG.info("[Cosmetics] {} bundle is up-to-date.", c.category());
            return true;
        }
        if (images.isEmpty()) {
            LOG.info("[Cosmetics] No custom assets for {}. Copying master template directly...", c.category());
            Files.copy(template, out, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
            return true;
        }
        LOG.info("[Cosmetics] Compiling {} bundle with {} custom textures...", c.category(), images.size());
        List<BundleBuilder.Image> list = new ArrayList<>();
        for (Path p : images) {
            String name = p.getFileName().toString();
            name = name.substring(0, name.length() - 4).toLowerCase(Locale.ROOT);
            try {
                list.add(new BundleBuilder.Image(name, Images.decode(Files.readAllBytes(p))));
            } catch (IOException e) {
                LOG.error("[Cosmetics] Failed to read '{}': {}", p, e.toString());
            }
        }
        byte[] data = BundleBuilder.cosmetic(Files.readAllBytes(template), c.prefix(), list, baseUrls);
        atomicWrite(out, data);
        Files.writeString(namesPath, names, StandardCharsets.UTF_8);
        LOG.info("[Cosmetics] Compiled {} at {}", c.category(), out);
        return true;
    }

    // ---- custom landing page ------------------------------------------------------------------------------

    public static final String CUSTOM_LANDING = "en_US_LandingPage_Custom";

    /** normalize_custom_asset_name. */
    public static String landingAssetName(String fileName) {
        String text = fileName.replace('\\', '/');
        text = text.substring(text.lastIndexOf('/') + 1);
        int dot = text.lastIndexOf('.');
        if (dot > 0) text = text.substring(0, dot);
        text = Normalizer.normalize(text, Normalizer.Form.NFKD).replaceAll("[^\\p{ASCII}]", "");
        text = text.replaceAll("[^A-Za-z0-9]+", "_").replaceAll("^_+|_+$", "").toLowerCase(Locale.ROOT).replaceAll("_+", "_");
        if (text.isEmpty()) throw new IllegalArgumentException("Custom artwork needs a file-safe asset name");
        String suffix = "_landingpage";
        if (!text.endsWith(suffix)) text += suffix;
        if (text.length() > 96) text = text.substring(0, 96 - suffix.length()).replaceAll("_+$", "") + suffix;
        return text;
    }

    public boolean compileCustomLanding(boolean force) throws IOException {
        Path srcDir = assetDir.resolve("landing_pages");
        List<Path> files = pngs(srcDir).stream().sorted((a, b) -> a.getFileName().toString().toLowerCase(Locale.ROOT)
                .compareTo(b.getFileName().toString().toLowerCase(Locale.ROOT))).toList();
        if (files.isEmpty()) return false;
        Map<String, Path> sources = new LinkedHashMap<>();
        for (Path p : files) {
            String name = landingAssetName(p.getFileName().toString());
            if (sources.containsKey(name)) {
                throw new IllegalArgumentException(sources.get(name).getFileName() + " and " + p.getFileName()
                        + " normalize to the same landing asset name");
            }
            sources.put(name, p);
        }
        Path out = bundleCache.resolve(CUSTOM_LANDING).resolve(SUBDIR).resolve("__data");
        long newest = 0;
        for (Path p : sources.values()) newest = Math.max(newest, mtime(p));
        if (!force && Files.isRegularFile(out) && mtime(out) >= newest) return false;
        Path template = landingTemplate();
        if (template == null) {
            LOG.warn("[AutoBundle] A real LandingPage bundle is required as the custom-art template");
            return false;
        }
        List<BundleBuilder.Image> images = new ArrayList<>();
        for (var e : sources.entrySet()) images.add(new BundleBuilder.Image(e.getKey(), Images.decode(Files.readAllBytes(e.getValue()))));
        Files.createDirectories(out.getParent());
        atomicWrite(out, BundleBuilder.landing(Files.readAllBytes(template), CUSTOM_LANDING, images));
        LOG.info("[Admin] Built {} with {} custom landing artworks", CUSTOM_LANDING, images.size());
        return true;
    }

    private Path landingTemplate() throws IOException {
        if (!Files.isDirectory(bundleCache)) return null;
        List<Path> found = new ArrayList<>();
        try (Stream<Path> s = Files.list(bundleCache)) {
            for (Path e : s.toList()) {
                String n = e.getFileName().toString();
                if (!n.toLowerCase(Locale.ROOT).contains("landingpage") || n.equalsIgnoreCase(CUSTOM_LANDING)) continue;
                Path f = ManifestBuilder.bundleFile(e);
                if (f != null) found.add(f);
            }
        }
        found.sort((a, b) -> a.toString().toLowerCase(Locale.ROOT).compareTo(b.toString().toLowerCase(Locale.ROOT)));
        if (!found.isEmpty()) return found.get(0);
        Path own = bundleCache.resolve(CUSTOM_LANDING).resolve(SUBDIR).resolve("__data");
        return Files.isRegularFile(own) ? own : null;
    }

    // ---- card sets ----------------------------------------------------------------------------------------

    /** Card bundles for every set folder under cards/ (or only {@code onlySets}); returns how many were built. */
    public int generateCardBundles(java.util.Set<String> onlySets) throws IOException {
        Path cards = assetDir.resolve("cards");
        Path template = templateDir.resolve("card_bundle");
        if (!Files.isDirectory(template) && !Files.isRegularFile(template)) {
            LOG.warn("[AutoBundle] Template not found: {}. Cannot auto-generate bundles.", template);
            return -1;
        }
        Path templateFile = ManifestBuilder.bundleFile(template);
        if (templateFile == null) return 0;
        Files.createDirectories(bundleCache);
        Map<String, Catalog.Card> bySetNumber = new HashMap<>();
        if (catalog != null) for (Catalog.Card c : catalog.cards()) bySetNumber.put(c.setCode() + "#" + c.collectorNumber(), c);

        Map<String, Map<String, Path>> sets = new TreeMap<>();
        Map<String, Map<String, Map<String, Path>>> foils = new TreeMap<>();
        List<Path> setDirs;
        try (Stream<Path> s = Files.isDirectory(cards) ? Files.list(cards) : Stream.empty()) {
            setDirs = s.filter(Files::isDirectory).sorted().toList();
        }
        for (Path setDir : setDirs) {
            String setCode = setDir.getFileName().toString();
            if (onlySets != null && !onlySets.contains(setCode)) continue;
            for (Path png : pngs(setDir)) {
                Matcher m = CARD_FILE.matcher(png.getFileName().toString());
                if (!m.matches()) continue;
                int number = Integer.parseInt(m.group(2));
                String asset = String.format("%03d", number);
                if (m.group(3) != null) {
                    foils.computeIfAbsent(setCode, k -> new TreeMap<>()).computeIfAbsent(FOIL_KINDS.get(m.group(3)), k -> new TreeMap<>())
                            .put(asset, png);
                    continue;
                }
                Map<String, Path> mapping = sets.computeIfAbsent(setCode, k -> new TreeMap<>());
                mapping.put(asset, png);
                Catalog.Card card = bySetNumber.get(setCode + "#" + number);
                if (card == null) continue;
                try {
                    if (card.boolAttribute(IS_SPECIAL_ENERGY)) {
                        Path[] pips = energyPips(png, setCode, asset);
                        mapping.put(asset + "_energypip", pips[0]);
                        mapping.put(asset + "_energyicon", pips[1]);
                    } else {
                        int tt = card.intAttribute(TRAINER_TYPE, -1);
                        if (tt == 4 || tt == 5) mapping.put(asset + "_toolpip", toolPip(png, setCode, asset, false));
                    }
                } catch (IOException | RuntimeException e) {
                    LOG.warn("[AutoBundle] Pip generation failed for {}/{}: {}", setCode, asset, e.toString());
                }
            }
        }
        // masks the Python generator left in bundleCache/foil_masks/<SET>/ are reused (explicit _foil PNGs win)
        Path generated = bundleCache.resolve("foil_masks");
        if (Files.isDirectory(generated)) {
            try (Stream<Path> s = Files.list(generated)) {
                for (Path setDir : s.filter(Files::isDirectory).sorted().toList()) {
                    String setCode = setDir.getFileName().toString();
                    if (onlySets != null && !onlySets.contains(setCode)) continue;
                    for (Path png : pngs(setDir)) {
                        Matcher m = Pattern.compile("^(\\d+)(_foil(?:_ph|_pcd|_secondary)?)\\.png$").matcher(png.getFileName().toString());
                        if (!m.matches()) continue;
                        foils.computeIfAbsent(setCode, k -> new TreeMap<>()).computeIfAbsent(FOIL_KINDS.get(m.group(2)), k -> new TreeMap<>())
                                .putIfAbsent(m.group(1), png);
                    }
                }
            }
        }
        Map<String, SortedSet<String>> absent = new TreeMap<>();
        if (catalog != null) for (Catalog.Card card : catalog.cards()) {
            String set = card.stringAttribute(10020);
            if (set == null || set.isBlank()) set = card.setCode();
            if (onlySets != null && !onlySets.contains(set)) continue;
            JsonNode image = card.attribute(10510);
            if (image == null || !image.asText().matches("[0-9]+")) continue;
            String name = String.format(Locale.ROOT, "%03d", image.asInt());
            var art = sets.computeIfAbsent(set, k -> new TreeMap<>());
            var missing = absent.computeIfAbsent(set, k -> new TreeSet<>());
            if (!art.containsKey(name)) missing.add(name);
            if (card.boolAttribute(IS_SPECIAL_ENERGY)) {
                if (!art.containsKey(name + "_energypip")) missing.add(name + "_energypip");
                if (!art.containsKey(name + "_energyicon")) missing.add(name + "_energyicon");
            } else if (card.intAttribute(TRAINER_TYPE, -1) == 4 || card.intAttribute(TRAINER_TYPE, -1) == 5) {
                if (!art.containsKey(name + "_toolpip")) missing.add(name + "_toolpip");
            }
        }
        var assetIndex = ManifestBuilder.loadAssetMap(assetMapFile);
        byte[] templateBytes = null;
        int built = 0;
        for (var e : sets.entrySet()) {
            String name = "en_US_" + e.getKey();
            List<String> missing = List.copyOf(absent.getOrDefault(e.getKey(), java.util.Collections.emptySortedSet()));
            Path receipt = bundleCache.resolve(name).resolve(SUBDIR).resolve("placeholder-assets.txt");
            boolean changed = Files.exists(receipt) ? !Files.readAllLines(receipt).equals(missing) : !missing.isEmpty();
            if (changed || needsBuild(name, e.getValue(), missing, assetIndex)) {
                if (templateBytes == null) templateBytes = Files.readAllBytes(templateFile);
                int count = build(name, e.getValue(), templateBytes, false, missing);
                if (count > 0) atomicWrite(receipt, String.join("\n", missing).getBytes(StandardCharsets.UTF_8));
                built += count;
            }
        }
        for (var s : foils.entrySet()) {
            for (var k : s.getValue().entrySet()) {
                String name = "en_US_" + s.getKey() + "_wp_" + k.getKey() + "_Foil2";
                if (needsBuild(name, k.getValue(), List.of(), assetIndex)) {
                    if (templateBytes == null) templateBytes = Files.readAllBytes(templateFile);
                    built += build(name, k.getValue(), templateBytes, true, List.of());
                }
            }
        }
        LOG.info("[AutoBundle] Scan complete. Generated/Updated: {} set bundles.", built);
        return built;
    }

    private boolean needsBuild(String bundleName, Map<String, Path> mapping, List<String> missing,
                               Map<String, List<String>> assetIndex) throws IOException {
        Path data = bundleCache.resolve(bundleName).resolve(SUBDIR).resolve("__data");
        if (!Files.isRegularFile(data)) return true;
        Set<String> existing = new java.util.HashSet<>(assetIndex.getOrDefault(bundleName, List.of()));
        if (!existing.containsAll(mapping.keySet()) || !existing.containsAll(missing)) return true;
        long built = mtime(data);
        for (Path p : mapping.values()) if (Files.exists(p) && mtime(p) > built) return true;
        return false;
    }

    private int build(String bundleName, Map<String, Path> mapping, byte[] template, boolean keepSize, List<String> missing) {
        LOG.info("[AutoBundle] Generating bundle '{}' ({} images, {} placeholder aliases)...", bundleName, mapping.size(), missing.size());
        try {
            List<BundleBuilder.Image> images = new ArrayList<>();
            for (var e : mapping.entrySet()) {
                try {
                    images.add(new BundleBuilder.Image(e.getKey(), Images.decode(Files.readAllBytes(e.getValue()))));
                } catch (IOException ex) {
                    LOG.warn("[AutoBundle] Skipping {}: {}", e.getValue(), ex.toString());
                }
            }
            byte[] data = BundleBuilder.cardSet(template, bundleName, images, keepSize, missing);
            Path out = bundleCache.resolve(bundleName).resolve(SUBDIR).resolve("__data");
            Files.createDirectories(out.getParent());
            atomicWrite(out, data);
            List<String> names = new ArrayList<>();
            for (BundleBuilder.Image i : images) names.add(i.assetName());
            names.addAll(missing);
            updateAssetMap(bundleName, names);
            return 1;
        } catch (IOException | RuntimeException e) {
            LOG.error("[AutoBundle] Bundle build failed for {}: {}", bundleName, e.toString());
            return 0;
        }
    }

    synchronized void updateAssetMap(String bundleName, List<String> names) throws IOException {
        ObjectNode root = Files.isRegularFile(assetMapFile) ? (ObjectNode) JSON.readTree(assetMapFile.toFile()) : JSON.createObjectNode();
        ArrayNode arr = root.putArray(bundleName);
        names.forEach(arr::add);
        if (assetMapFile.getParent() != null) Files.createDirectories(assetMapFile.getParent());
        atomicWrite(assetMapFile, JSON.writeValueAsBytes(root));
    }

    // ---- pips ---------------------------------------------------------------------------------------------

    private Path pipDir() {
        return bundleCache.resolve("pips");
    }

    private BufferedImage border(String name, int w, int h) throws IOException {
        BufferedImage b = ImageIO.read(bundleCache.resolve("pips_borders").resolve(name).toFile());
        return Images.toImage(Images.resize(Images.fromImage(b), w, h));
    }

    /** generate_energy_pip_png: circular art crop under the pip and icon borders. */
    Path[] energyPips(Path art, String setCode, String asset) throws IOException {
        Path pip = pipDir().resolve(setCode + "_" + asset + "_energypip.png");
        Path icon = pipDir().resolve(setCode + "_" + asset + "_energyicon.png");
        if (Files.exists(pip) && Files.exists(icon) && mtime(pip) >= mtime(art) && mtime(icon) >= mtime(art)) return new Path[] {pip, icon};
        Files.createDirectories(pipDir());
        BufferedImage img = ImageIO.read(art.toFile());
        BufferedImage crop = img.getSubimage(29, 140, Math.min(675, img.getWidth() - 29), Math.min(522, img.getHeight() - 140));
        int square = crop.getHeight(), left = (crop.getWidth() - square) / 2;
        BufferedImage sq = crop.getSubimage(Math.max(0, left), 0, Math.min(square, crop.getWidth()), square);
        BufferedImage art117 = Images.toImage(Images.resize(Images.fromImage(sq), 117, 117));
        BufferedImage masked = new BufferedImage(117, 117, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = masked.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.fill(new Ellipse2D.Double(0, 0, 117, 117));
        g.setComposite(AlphaComposite.SrcIn);
        g.drawImage(art117, 0, 0, null);
        g.dispose();
        for (Object[] pair : new Object[][] {{"energypip_border.png", pip}, {"energyicon_border.png", icon}}) {
            BufferedImage out = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
            Graphics2D o = out.createGraphics();
            o.drawImage(masked, 7, 5, null);
            o.drawImage(border((String) pair[0], 122, 122), 2, 2, null);
            o.dispose();
            ImageIO.write(out, "png", ((Path) pair[1]).toFile());
        }
        return new Path[] {pip, icon};
    }

    /** generate_tool_pip_png: art crop under the tool-pip border. */
    Path toolPip(Path art, String setCode, String asset, boolean gold) throws IOException {
        Path pip = pipDir().resolve(setCode + "_" + asset + "_toolpip.png");
        if (Files.exists(pip) && mtime(pip) >= mtime(art)) return pip;
        Files.createDirectories(pipDir());
        BufferedImage img = ImageIO.read(art.toFile());
        BufferedImage crop = img.getSubimage(33, 120, Math.min(662, img.getWidth() - 33), Math.min(428, img.getHeight() - 120));
        BufferedImage small = Images.toImage(Images.resize(Images.fromImage(crop), 130, 85));
        BufferedImage out = new BufferedImage(138, 91, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(small, 4, 3, null);
        g.drawImage(border(gold ? "toolpip_gold_border.png" : "toolpip_border.png", 138, 91), 0, 0, null);
        g.dispose();
        ImageIO.write(out, "png", pip.toFile());
        return pip;
    }

    static void atomicWrite(Path target, byte[] data) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.write(tmp, data);
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}

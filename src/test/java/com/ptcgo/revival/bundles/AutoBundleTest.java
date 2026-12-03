package com.ptcgo.revival.bundles;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ptcgo.revival.catalog.Catalog;
import com.ptcgo.revival.unity.BundleOps;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Startup generation of card, foil, cosmetic and landing bundles without Python. */
class AutoBundleTest {
    @TempDir
    Path root;

    static void png(Path p, int w, int h, Color c) throws Exception {
        Files.createDirectories(p.getParent());
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(c);
        g.fillRect(0, 0, w, h);
        g.dispose();
        ImageIO.write(img, "png", p.toFile());
    }

    static void template(Path target, String fixture) throws Exception {
        Files.createDirectories(target.getParent());
        try (InputStream in = AutoBundleTest.class.getResourceAsStream("/unity/" + fixture)) {
            Files.write(target, in.readAllBytes());
        }
    }

    static List<String> textures(Path data) throws Exception {
        return BundleOps.textures(BundleOps.load(Files.readAllBytes(data)), true).stream().map(BundleOps.Texture::name).toList();
    }

    @Test
    void buildsEveryKindOfBundleAndSkipsUpToDateOnes() throws Exception {
        Path assets = root.resolve("assets"), cache = assets.resolve("bundleCache"), templates = root.resolve("templates");
        template(templates.resolve("card_bundle/00000000000000000000000001000000/__data"), "GXToken.template");
        template(templates.resolve("cosmetic_templates/coins.template"), "VSTARToken.template");
        template(cache.resolve("en_US_LandingPage_X/00000000000000000000000001000000/__data"), "VSTARToken.template");
        png(assets.resolve("cards/TST/Pikachu_7.png"), 20, 28, Color.YELLOW);
        png(assets.resolve("cards/TST/Bulbasaur_12.png"), 20, 28, Color.GREEN);
        png(assets.resolve("cards/TST/Pikachu_7_foil.png"), 20, 28, Color.WHITE);
        png(assets.resolve("products/custom_coins/MyCoin.png"), 10, 10, Color.RED);
        png(assets.resolve("landing_pages/Summer Event.png"), 160, 90, Color.BLUE);
        Path map = root.resolve("asset_map.json");
        AutoBundle auto = new AutoBundle(assets, cache, templates, map, List.of("http://127.0.0.1:8000"), Catalog.empty());

        assertEquals(2, auto.run(), "set bundle + foil bundle");
        Path set = cache.resolve("en_US_TST/00000000000000000000000001000000/__data");
        assertEquals(List.of("007", "012"), textures(set));
        assertEquals(List.of("007"), textures(cache.resolve("en_US_TST_wp_std_Foil2/00000000000000000000000001000000/__data")));
        assertEquals(List.of("vstartokentexture", "mycoin"),
                BundleOps.textures(BundleOps.load(Files.readAllBytes(cache.resolve("en_US_coins/00000000000000000000000001000000/__data"))), false)
                        .stream().map(BundleOps.Texture::name).toList());
        assertEquals(List.of("summer_event_landingpage"),
                textures(cache.resolve(AutoBundle.CUSTOM_LANDING + "/00000000000000000000000001000000/__data")));
        var amap = new ObjectMapper().readTree(map.toFile());
        assertEquals("[\"007\",\"012\"]", amap.get("en_US_TST").toString());

        // nothing changed: nothing rebuilt
        assertEquals(0, auto.generateCardBundles(null));
        // newer art: that set is rebuilt
        Files.setLastModifiedTime(assets.resolve("cards/TST/Bulbasaur_12.png"), FileTime.fromMillis(System.currentTimeMillis() + 60_000));
        assertEquals(1, auto.generateCardBundles(null));
    }

    @Test
    void buildsWithoutArtAndReplacesOnlyTheNewlyAvailableImage() throws Exception {
        Path assets = root.resolve("assets"), cache = assets.resolve("bundleCache"), templates = root.resolve("templates");
        template(templates.resolve("card_bundle/" + AutoBundle.SUBDIR + "/__data"), "GXToken.template");
        var cards = new java.util.ArrayList<Catalog.Card>();
        for (int n : List.of(1, 2)) {
            var attrs = new ObjectMapper().createObjectNode();
            attrs.putObject("10510").put("type", "string").put("value", Integer.toString(n));
            cards.add(new Catalog.Card("card-" + n, "TST", "Card " + n, "TST", n, "pokemon",
                    List.of(), List.of(), attrs));
        }
        var auto = new AutoBundle(assets, cache, templates, root.resolve("map.json"), List.of(), Catalog.of(cards));
        Path data = cache.resolve("en_US_TST/" + AutoBundle.SUBDIR + "/__data");
        assertEquals(1, auto.generateCardBundles(null));
        assertEquals(List.of("missing_art"), textures(data));
        Path real = assets.resolve("cards/TST/Real_1.png");
        png(real, 20, 28, Color.BLUE);
        Files.setLastModifiedTime(real, FileTime.fromMillis(1));
        assertEquals(1, auto.generateCardBundles(null));
        assertTrue(textures(data).containsAll(List.of("001", "missing_art")));
        assertEquals(0, auto.generateCardBundles(null));
    }

    @Test
    void landingNamesFollowPython() {
        assertEquals("summer_event_landingpage", AutoBundle.landingAssetName("Summer Event.png"));
        assertEquals("cafe_landingpage", AutoBundle.landingAssetName("Café.png"));
        assertEquals("x_landingpage", AutoBundle.landingAssetName("x_landingpage.png"));
    }
}

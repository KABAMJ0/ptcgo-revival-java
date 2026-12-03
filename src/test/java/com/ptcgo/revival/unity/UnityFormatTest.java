package com.ptcgo.revival.unity;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Container, serialized file, type tree, codec and builder checks on the bundled GX/VSTAR token templates. */
class UnityFormatTest {
    static byte[] fixture(String name) throws Exception {
        try (InputStream in = UnityFormatTest.class.getResourceAsStream("/unity/" + name)) {
            assertNotNull(in, name);
            return in.readAllBytes();
        }
    }

    static Images.Rgba solid(int w, int h, int r, int g, int b) {
        byte[] p = new byte[w * h * 4];
        for (int i = 0; i < p.length; i += 4) {
            p[i] = (byte) r;
            p[i + 1] = (byte) g;
            p[i + 2] = (byte) b;
            p[i + 3] = (byte) 255;
        }
        return new Images.Rgba(w, h, p);
    }

    @Test
    void templateRoundTripsThroughEveryPacker() throws Exception {
        byte[] raw = fixture("GXToken.template");
        UnityBundle b = UnityBundle.read(raw);
        assertEquals("UnityFS", b.signature);
        SerializedFile sf = SerializedFile.read(b.mainNode().data);
        assertEquals(2, sf.objects.size());
        for (SerializedFile.ObjectInfo o : sf.objects.values()) {
            byte[] before = o.data.clone();
            sf.writeTree(o, sf.readTree(o));
            assertArrayEquals(before, o.data, "type tree round trip of class " + o.classId);
        }
        for (UnityBundle.Packer p : UnityBundle.Packer.values()) {
            UnityBundle again = UnityBundle.read(b.save(p));
            assertArrayEquals(b.mainNode().data, again.mainNode().data, p.name());
        }
    }

    @Test
    void texturesAreListedByName() throws Exception {
        BundleOps.Loaded l = BundleOps.load(fixture("GXToken.template"));
        assertEquals(List.of("gxtokentexture"), BundleOps.textures(l, true).stream().map(BundleOps.Texture::name).toList());
        assertNotNull(BundleOps.textureBundle(l));
    }

    @Test
    void dxtEncodingStaysCloseToTheSource() {
        Random rnd = new Random(3);
        int w = 64, h = 64;
        byte[] px = new byte[w * h * 4];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = (y * w + x) * 4;
            px[i] = (byte) (x * 4);
            px[i + 1] = (byte) (y * 4);
            px[i + 2] = (byte) rnd.nextInt(16);
            px[i + 3] = (byte) (255 - x * 2);
        }
        for (int format : new int[] {TextureCodec.DXT1, TextureCodec.DXT5}) {
            byte[] back = TextureCodec.decode(TextureCodec.encode(px, w, h, format), w, h, format);
            double err = 0;
            for (int i = 0; i < px.length; i++) {
                if (format == TextureCodec.DXT1 && i % 4 == 3) continue;
                double d = (px[i] & 0xff) - (back[i] & 0xff);
                err += d * d;
            }
            double rms = Math.sqrt(err / px.length);
            assertTrue(rms < 8, "rms " + rms + " for format " + format);
        }
    }

    @Test
    void cardSetBundleCarriesEveryImageUnderAllAliases() throws Exception {
        List<BundleBuilder.Image> imgs = new ArrayList<>();
        imgs.add(new BundleBuilder.Image("001", solid(30, 40, 200, 10, 10)));
        imgs.add(new BundleBuilder.Image("012", solid(40, 40, 10, 200, 10)));
        byte[] built = BundleBuilder.cardSet(fixture("GXToken.template"), "en_US_TST", imgs, false);
        BundleOps.Loaded l = BundleOps.load(built);
        assertEquals(BundleBuilder.cabName("en_US_TST"), l.node.name);
        List<String> names = BundleOps.textures(l, true).stream().map(BundleOps.Texture::name).toList();
        assertEquals(List.of("001", "012"), names, "template texture dropped, both images present");
        Map<String, Object> ab = l.file.readTree(l.file.objectsOfClass(SerializedFile.CLASS_ASSET_BUNDLE).get(0));
        List<String> keys = BundleOps.container(ab).stream().map(e -> (String) e[0]).toList();
        assertTrue(keys.containsAll(List.of("001", "TST/001", "TST_001", "1", "TST/1", "012", "TST/12", "TST_12")), keys.toString());
        assertEquals("en_US_TST", ab.get("m_Name"));
        assertEquals(2, ((List<?>) ab.get("m_PreloadTable")).size());
        // the pixels survive: red stays red, green stays green (resized to the 256x256 prototype)
        for (SerializedFile.ObjectInfo o : l.file.objectsOfClass(SerializedFile.CLASS_TEXTURE2D)) {
            Map<String, Object> tex = l.file.readTree(o);
            assertEquals(256, tex.get("m_Width"));
            Images.Rgba img = BundleOps.image(tex);
            int centre = (128 * 256 + 128) * 4;
            boolean red = tex.get("m_Name").equals("001");
            assertTrue((img.pixels()[centre + (red ? 0 : 1)] & 0xff) > 180, "dominant channel kept");
        }
    }

    @Test
    void trimKeepsOnlyTheRequestedKindAndAndroidRetagsThePlatform() throws Exception {
        List<BundleBuilder.Image> imgs = List.of(new BundleBuilder.Image("001", solid(8, 8, 255, 0, 0)),
                new BundleBuilder.Image("002", solid(8, 8, 0, 0, 255)), new BundleBuilder.Image("003", solid(8, 8, 9, 9, 9)));
        byte[] built = BundleBuilder.cardSet(fixture("GXToken.template"), "en_US_TST", imgs, false);
        BundleOps.Loaded l = BundleOps.load(built);
        assertTrue(BundleOps.trimTextures(l, "TST", "fire", Map.of(1, Set.of("fire"), 2, Set.of("water"))));
        // 003 has no membership: kept conservatively
        assertEquals(List.of("001", "003"), BundleOps.textures(BundleOps.load(l.save(UnityBundle.Packer.LZ4)), true)
                .stream().map(BundleOps.Texture::name).toList());
        byte[] android = BundleOps.retargetAndroid(built, UnityBundle.Packer.LZ4);
        assertEquals(BundleOps.BUILD_TARGET_ANDROID, BundleOps.load(android).file.targetPlatform);
        assertNull(BundleOps.retargetAndroid(android, UnityBundle.Packer.LZ4), "already android");
    }

    @Test
    void cosmeticReplacesMatchingTexturesAndAppendsNewOnes() throws Exception {
        byte[] built = BundleBuilder.cosmetic(fixture("VSTARToken.template"), "vstartoken",
                List.of(new BundleBuilder.Image("vstartokentexture", solid(10, 10, 1, 2, 3)),
                        new BundleBuilder.Image("MyToken", solid(10, 10, 4, 5, 6))),
                List.of("http://127.0.0.1:8000"));
        BundleOps.Loaded l = BundleOps.load(built);
        assertEquals(List.of("vstartokentexture", "mytoken"), BundleOps.textures(l, false).stream().map(BundleOps.Texture::name).toList());
        Map<String, Object> ab = l.file.readTree(l.file.objectsOfClass(SerializedFile.CLASS_ASSET_BUNDLE).get(0));
        List<String> keys = BundleOps.container(ab).stream().map(e -> (String) e[0]).toList();
        assertTrue(keys.containsAll(List.of("vstartoken/mytoken", "vstartoken//mytoken", "mytoken",
                "http://127.0.0.1:8000/products/mytoken.png", "vstartoken/http://127.0.0.1:8000/products/mytoken")), keys.toString());
    }

    @Test
    void assetNumbersFollowPython() {
        assertEquals(12, BundleOps.assetNumber("TST/012", "TST"));
        assertEquals(12, BundleOps.assetNumber("tst_foil_12_energypip", "TST"));
        assertEquals(155, BundleOps.assetNumber("155to158", "TST"));
        assertEquals(7, BundleOps.assetNumber("foil_007", "TST"));
        assertNull(BundleOps.assetNumber("gxtokentexture", "TST"));
    }
}

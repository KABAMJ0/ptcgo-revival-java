package com.ptcgo.revival.http;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ptcgo.revival.Config;
import com.ptcgo.revival.Services;
import com.ptcgo.revival.bundles.BundleService;
import com.ptcgo.revival.bundles.DiskBundleCache;
import com.ptcgo.revival.unity.BundleBuilder;
import com.ptcgo.revival.unity.BundleOps;
import com.ptcgo.revival.unity.Images;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;

/** The native bundle routes on a real (generated) card-set bundle and the GX token template. */
class BundleRoutesTest {
    @TempDir
    Path root;

    private final HttpClient client = HttpClient.newHttpClient();
    private HttpApp app;
    private int port;
    private byte[] setBundle;

    static byte[] fixture(String name) throws Exception {
        try (InputStream in = BundleRoutesTest.class.getResourceAsStream("/unity/" + name)) {
            return in.readAllBytes();
        }
    }

    static Images.Rgba solid(int r, int g, int b) {
        byte[] p = new byte[16 * 16 * 4];
        for (int i = 0; i < p.length; i += 4) {
            p[i] = (byte) r;
            p[i + 1] = (byte) g;
            p[i + 2] = (byte) b;
            p[i + 3] = (byte) 255;
        }
        return new Images.Rgba(16, 16, p);
    }

    @BeforeEach
    void setUp() throws Exception {
        Path cache = Files.createDirectories(root.resolve("bundleCache"));
        setBundle = BundleBuilder.cardSet(fixture("GXToken.template"), "en_US_TST", List.of(
                new BundleBuilder.Image("001", solid(255, 0, 0)), new BundleBuilder.Image("002", solid(0, 0, 255))), false);
        Path data = Files.createDirectories(cache.resolve("en_US_TST/00000000000000000000000001000000")).resolve("__data");
        Files.write(data, setBundle);
        Path gx = Files.createDirectories(cache.resolve("en_US_GXToken_CRR59_5/00000000000000000000000001000000")).resolve("__data");
        Files.write(gx, fixture("GXToken.template"));
        Path map = root.resolve("asset_map.json");
        Files.writeString(map, "{\"en_US_TST\": [\"001\", \"002\"]}");
        Map<String, Map<Integer, Set<String>>> partitions = Map.of("TST", Map.of(1, Set.of("fire"), 2, Set.of("water")));
        BundleService bundles = new BundleService(List.of(cache), map, "http://127.0.0.1:8000", "lz4",
                new DiskBundleCache(root.resolve("generated"), 1 << 30), 64 << 20, 1, () -> partitions);
        bundles.refresh();
        bundles.prepareVirtualBundles();
        app = new HttpApp(new Services(new Config(), null, null, null, null, null, null, null, null), bundles);
        port = app.start(0);
    }

    @AfterEach
    void tearDown() {
        app.close();
    }

    private JsonNode manifest(String path) throws Exception {
        HttpResponse<byte[]> r = get(path);
        assertEquals(200, r.statusCode());
        assertEquals("application/x-gzip", r.headers().firstValue("Content-Type").orElseThrow());
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(r.body()))) {
            return new ObjectMapper().readTree(in);
        }
    }

    private static JsonNode bundle(JsonNode manifest, String name) {
        for (JsonNode b : manifest.get("bundles")) if (b.get("name").asText().equals(name)) return b;
        return null;
    }

    private static List<String> assets(JsonNode bundle) {
        List<String> out = new ArrayList<>();
        bundle.get("assets").forEach(a -> out.add(a.get("name").asText()));
        return out;
    }

    @Test
    void manifestRoutesCardArtToItsTypeBundle() throws Exception {
        JsonNode m = manifest("/en_US/pc.manifest");
        assertEquals("pc", m.get("platform").asText());
        JsonNode set = bundle(m, "TST");
        assertEquals("en_US/en_US_TST.unity3d", set.get("WebPath").asText());
        assertFalse(assets(set).contains("TST/001"), "numbered art moved to the type bundles");
        assertTrue(assets(bundle(m, "TST_fire")).containsAll(List.of("001", "TST/001", "TST_001", "TST/1", "TST_1")));
        assertTrue(assets(bundle(m, "TST_water")).contains("TST/2"));
        assertEquals(12, List.of("colorless", "darkness", "dragon", "fairy", "fighting", "fire", "grass", "lightning", "metal",
                "psychic", "water", "trainer").stream().filter(k -> bundle(m, "TST_" + k) != null).count());
        // the GX token (not in the asset map) is listed from its textures
        assertTrue(assets(bundle(m, "GXToken_CRR59_5")).containsAll(List.of("gxtokentexture", "gxtoken/gxtokentexture")));
        int version = Integer.parseInt(new String(get("/manifest.version").body(), StandardCharsets.UTF_8));
        assertEquals(m.get("version").asInt(), version);
    }

    @Test
    void androidManifestHasItsOwnVersions() throws Exception {
        JsonNode pc = manifest("/en_US/pc.manifest");
        JsonNode android = manifest("/android/en_US/android.manifest");
        assertEquals("android", android.get("platform").asText());
        assertNotEquals(pc.get("version").asInt(), android.get("version").asInt());
        assertEquals("android", bundle(android, "TST").get("versionings").get(0).get("platform").asText());
    }

    @Test
    void servesThePhysicalBundleWithLongCache() throws Exception {
        HttpResponse<byte[]> r = get("/en_US/en_US_TST_1234.unity3d");
        assertEquals(200, r.statusCode());
        assertEquals("application/vnd.unity", r.headers().firstValue("Content-Type").orElseThrow());
        assertEquals("public, max-age=31536000", r.headers().firstValue("Cache-Control").orElseThrow());
        assertArrayEquals(setBundle, r.body());
    }

    @Test
    void typeBundleHoldsOnlyThatTypesArtUnderItsOwnCab() throws Exception {
        HttpResponse<byte[]> r = get("/en_US/TST_water.unity3d");
        assertEquals(200, r.statusCode());
        BundleOps.Loaded l = BundleOps.load(r.body());
        assertEquals(BundleBuilder.cabName("TST_water"), l.node.name);
        assertEquals(List.of("002"), BundleOps.textures(l, true).stream().map(BundleOps.Texture::name).toList());
    }

    @Test
    void androidRequestsGetAndroidTaggedBundles() throws Exception {
        HttpResponse<byte[]> r = get("/android/en_US/TST_fire.unity3d");
        assertEquals(200, r.statusCode());
        BundleOps.Loaded l = BundleOps.load(r.body());
        assertEquals(BundleOps.BUILD_TARGET_ANDROID, l.file.targetPlatform);
        assertEquals(List.of("001"), BundleOps.textures(l, true).stream().map(BundleOps.Texture::name).toList());
    }

    @Test
    void missingBundleIsEmpty404() throws Exception {
        HttpResponse<byte[]> r = get("/en_US/NOPE.unity3d");
        assertEquals(404, r.statusCode());
        assertEquals(0, r.body().length);
    }

    @Test
    void traversalIsEmpty404() throws Exception {
        assertEquals("HTTP/1.1 404 Not Found", rawStatusLine("/cdn/../en_US_TST.unity3d"));
    }

    private String rawStatusLine(String path) throws Exception {
        try (Socket s = new Socket("127.0.0.1", port)) {
            s.getOutputStream().write(("GET " + path + " HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            s.getOutputStream().flush();
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
            return in.readLine();
        }
    }

    @Test
    void existingRoutesStillAnswer() throws Exception {
        HttpResponse<byte[]> r = get("/health");
        assertEquals(200, r.statusCode());
        assertTrue(new String(r.body(), StandardCharsets.UTF_8).contains("ok"));
    }

    private HttpResponse<byte[]> get(String path) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build();
        return client.send(req, HttpResponse.BodyHandlers.ofByteArray());
    }
}

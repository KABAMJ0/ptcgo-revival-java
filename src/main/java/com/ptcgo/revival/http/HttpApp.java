package com.ptcgo.revival.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ptcgo.revival.Config;
import com.ptcgo.revival.Services;
import com.ptcgo.revival.db.Account;
import com.ptcgo.revival.db.AccountRepository;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * Patch manifest, messaging manifest and static assets on the HTTP port (default 8000). Asset bundles
 * ({@code manifest.version}, {@code *.manifest}, {@code *.unity3d}) are served from {@code PTCGO_BUNDLE_DIR},
 * which the Python {@code tools/export_bundles.py} fills; only files listed in its {@code manifest.json} are served.
 */
public final class HttpApp implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(HttpApp.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Map<String, String> TYPES = Map.of(
            "png", "image/png", "jpg", "image/jpeg", "json", "application/json",
            "txt", "text/plain; charset=utf-8", "unity3d", "application/octet-stream");

    private static final String LOGIN_FORM = """
            <!DOCTYPE html>
            <html>
            <body>
                <form action="" method="post">
                    <input type="hidden" name="lt" value="LT-MOCK-TOKEN-12345" />
                    <input type="hidden" value="LT-MOCK-TOKEN-12345" name="lt" />
                    <input name="lt" type="hidden" value="LT-MOCK-TOKEN-12345" />

                    <input type="hidden" name="execution" value="e1s1" />
                    <input type="hidden" value="e1s1" name="execution" />
                    <input name="execution" type="hidden" value="e1s1" />

                    <input type="text" name="username" />
                    <input type="password" name="password" />
                    <input type="submit" name="submit" value="Login" />
                </form>
            </body>
            </html>
            """;

    private final Config config;
    private final Services services;
    private final com.ptcgo.revival.bundles.BundleService bundles;
    private HttpServer server;

    public HttpApp(Services services) {
        this(services, com.ptcgo.revival.bundles.BundleService.fromConfig(services.config(), services.catalog()));
    }

    public HttpApp(Services services, com.ptcgo.revival.bundles.BundleService bundles) {
        this.services = services;
        this.config = services.config();
        this.bundles = bundles;
    }

    public int start(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", this::dispatch);
        server.start();
        LOG.info("[HTTP] Listening on {}", server.getAddress().getPort());
        return server.getAddress().getPort();
    }

    private void dispatch(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            LOG.info("[HTTP] {} {} host={}", ex.getRequestMethod(), path, ex.getRequestHeaders().getFirst("Host"));
            if (path.equals("/health")) {
                json(ex, Map.of("status", "ok"));
            } else if (path.endsWith("sso/login")) {
                casLogin(ex);
            } else if (path.endsWith("messaging/manifest.json")) {
                json(ex, Map.of("cdn_url", base(ex) + "/", "messaging", List.of()));
            } else if (path.endsWith("dynamic_config.json") || path.endsWith("config.json")) {
                String b = base(ex);
                Map<String, Object> cfg = new LinkedHashMap<>();
                cfg.put("hostName", b + "/cas");
                cfg.put("AssetURL", b + "/");
                cfg.put("collectorURL", b + "/collector/");
                cfg.put("helpButtonDestination", b + "/help/");
                cfg.put("localizedSignup", b + "/signup/");
                cfg.put("serviceID", "pokemon_tcgo");
                cfg.put("bacgroundRelease", "lobby");
                json(ex, cfg);
            } else if (path.endsWith("motd.json")) {
                String text = "Welcome to PTCGO Revival, an unofficial fan-run community server. It is not affiliated with Nintendo or The Pok\u00e9mon Company. Have fun and play fair!";
                Map<String, Object> motd = new LinkedHashMap<>();
                motd.put("message", Map.of("en", text, "en_US", text, "en_UK", text));
                motd.put("urgency", "High");
                motd.put("date", System.currentTimeMillis());
                json(ex, motd);
            } else if (path.endsWith("placeholder.png")) {
                respond(ex, 200, "image/png", java.util.HexFormat.of().parseHex(
                        "89504e470d0a1a0a0000000d49484452000000010000000108060000001f15c4890000000b4944415478da6360000000020001737501180000000049454e44ae426082"));
            } else if (path.endsWith("eula/en_us_agreement_pc.txt") || path.endsWith("privacypolicy/en_us_privacy_policy_pc.txt")) {
                Path f = config.assetDir.resolve("eula").resolve(path.endsWith("agreement_pc.txt") ? "en_us_agreement_pc.txt" : "en_us_privacy_policy_pc.txt");
                if (Files.isRegularFile(f)) respond(ex, 200, "text/plain; charset=utf-8", Files.readAllBytes(f));
                else respond(ex, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
            } else if (path.endsWith("manifest.json")) {
                json(ex, patchManifest(ex));
            } else if (path.endsWith("manifest.version") || path.endsWith(".manifest") || path.endsWith(".unity3d")) {
                serveBundle(ex, path);
            } else if (path.endsWith(".png") || path.endsWith(".txt")) {
                serveAsset(ex, path);
            } else {
                respond(ex, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
            }
        } finally {
            ex.close();
        }
    }

    /** CAS login page: GET serves the form the client scrapes, POST verifies and redirects with a ticket. */
    private void casLogin(HttpExchange ex) throws IOException {
        if (ex.getRequestMethod().equals("GET")) {
            respond(ex, 200, "text/html", LOGIN_FORM.getBytes(StandardCharsets.UTF_8));
            return;
        }
        if (!ex.getRequestMethod().equals("POST")) {
            respond(ex, 405, "text/plain", "Method not allowed".getBytes(StandardCharsets.UTF_8));
            return;
        }
        String form = new String(ex.getRequestBody().readNBytes(64 * 1024), StandardCharsets.UTF_8);
        String username = formValue(form, "username");
        String password = formValue(form, "password");
        try {
            AccountRepository repo = services.accounts();
            Optional<Account> acc = repo.findByUsername(username);
            if (acc.isEmpty() && !username.isBlank()) acc = services.createAccount(username, password, false); // private server: auto-register
            if (acc.isPresent() && !acc.get().banned() && AccountRepository.verifyPassword(acc.get().passwordHash(), password)) {
                String ticket = "ST-" + UUID.randomUUID();
                services.tickets().issue(ticket, username);
                byte[] body = ("ticket=" + ticket + "\n?ticket=" + ticket + "\n&ticket=" + ticket)
                        .getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().set("Location", base(ex) + "/cas/sso/login?ticket=" + ticket);
                respond(ex, 302, "text/html", body);
                return;
            }
        } catch (SQLException e) {
            LOG.error("[HTTP] CAS login failed", e);
        }
        respond(ex, 200, "text/html", "Authentication Failed. Check your credentials.".getBytes(StandardCharsets.UTF_8));
    }

    static String formValue(String form, String key) {
        for (String pair : form.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8).equals(key)) {
                return URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
            }
        }
        return "";
    }

    private String base(HttpExchange ex) {
        return config.clientBaseUrl(ex.getRequestHeaders().getFirst("Host"));
    }

    private Map<String, Object> patchManifest(HttpExchange ex) {
        String base = base(ex);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("LatestWindowsPatcherVersion", 240);
        m.put("LatestMacPatcherVersion", 240);
        m.put("LatestWindowsClientVersion", config.clientVersion);
        m.put("LatestMacClientVersion", config.clientVersion);
        m.put("WindowsPatcherDownloadLink", base + "/refresher.zip");
        m.put("MacPatcherDownloadLink", base + "/refresher.zip");
        return m;
    }

    /**
     * Asset bundles, natively (Python handle_manifest_version / handle_asset_manifest / handle_cdn_asset): the
     * manifest version, the gzipped asset manifest, and {@code *.unity3d} files matched by name, including the
     * virtual per-type card bundles and Android-retagged bytes. Missing bundles answer an empty 404.
     */
    private void serveBundle(HttpExchange ex, String urlPath) throws IOException {
        boolean android = urlPath.toLowerCase(java.util.Locale.ROOT).contains("/android/");
        if (urlPath.endsWith("manifest.version")) {
            respond(ex, 200, "application/json", String.valueOf(bundles.manifestVersion(android)).getBytes(StandardCharsets.UTF_8));
            return;
        }
        if (urlPath.endsWith(".manifest")) {
            respond(ex, 200, "application/x-gzip", bundles.manifestGzip(android));
            return;
        }
        if (Arrays.asList(urlPath.split("/")).contains("..")) {
            notFoundEmpty(ex);
            return;
        }
        com.ptcgo.revival.bundles.BundleService.Served served;
        try {
            served = bundles.serve(urlPath);
        } catch (RuntimeException e) {
            LOG.error("[HTTP] Bundle {} failed", urlPath, e);
            served = null;
        }
        if (served == null) {
            notFoundEmpty(ex);
            return;
        }
        ex.getResponseHeaders().set("Cache-Control", "public, max-age=31536000");
        if (served.file() != null) {
            ex.getResponseHeaders().set("Content-Type", "application/vnd.unity");
            boolean head = "HEAD".equals(ex.getRequestMethod());
            ex.sendResponseHeaders(200, head ? -1 : Files.size(served.file()));
            if (!head) {
                try (OutputStream os = ex.getResponseBody()) {
                    Files.copy(served.file(), os);
                }
            }
            return;
        }
        respond(ex, 200, "application/vnd.unity", served.bytes());
    }

    private static void notFoundEmpty(HttpExchange ex) throws IOException {
        ex.sendResponseHeaders(404, -1);
    }

    /** The file under the asset directory for this URL path, or null when there is none (or it escapes the root). */
    private Path assetFile(String urlPath) {
        Path root = config.assetDir.toAbsolutePath().normalize();
        Path file = root.resolve(urlPath.substring(1)).normalize();
        return file.startsWith(root) && Files.isRegularFile(file) ? file : null;
    }

    private void serveAsset(HttpExchange ex, String urlPath) throws IOException {
        Path file = assetFile(urlPath);
        if (file == null) {
            respond(ex, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
            return;
        }
        String name = file.getFileName().toString();
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase();
        respond(ex, 200, TYPES.getOrDefault(ext, "application/octet-stream"), Files.readAllBytes(file));
    }

    private void json(HttpExchange ex, Object body) throws IOException {
        respond(ex, 200, "application/json", JSON.writeValueAsBytes(body));
    }

    private void respond(HttpExchange ex, int status, String type, byte[] body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        boolean head = "HEAD".equals(ex.getRequestMethod());
        ex.sendResponseHeaders(status, head ? -1 : body.length);
        if (!head) {
            try (OutputStream os = ex.getResponseBody()) {
                os.write(body);
            }
        }
    }

    @Override
    public void close() {
        if (server != null) server.stop(0);
    }
}

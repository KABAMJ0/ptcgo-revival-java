package com.ptcgo.revival;

import java.nio.file.Path;

/** Runtime configuration, read from the same PTCGO_* environment variables as the Python server. */
public final class Config {
    public final String publicHost = env("PTCGO_PUBLIC_HOST", "127.0.0.1");
    public final int httpPort = Integer.parseInt(env("PTCGO_HTTP_PORT", "8000"));
    public final int tcpPort = Integer.parseInt(env("PTCGO_TCP_PORT", "39389"));
    public final String httpBaseUrlOverride = stripTrailingSlash(env("PTCGO_HTTP_BASE_URL", ""));
    public final Path assetDir = Path.of(env("PTCGO_ASSET_DIR", "assets"));
    /** Unity bundles, laid out like Python's bundleCache ({@code <name>/<hash>/__data} or {@code <name>.unity3d}). */
    public final Path bundleDir = Path.of(env("PTCGO_BUNDLE_DIR", assetDir.resolve("bundleCache").toString()));
    /** Bundle templates (card_bundle/, cosmetic_templates/); defaults to the Python checkout's ptcgo/templates. */
    public final Path templateDir = Path.of(env("PTCGO_TEMPLATE_DIR",
            firstExisting(assetDir.resolve("../templates").normalize(), Path.of("templates")).toString()));
    /** bundle name -> texture names of generated card bundles (Python ptcgo/server/asset_map.json). */
    public final Path assetMapFile = Path.of(env("PTCGO_ASSET_MAP",
            firstExisting(assetDir.resolve("../server/asset_map.json").normalize(), assetDir.resolve("asset_map.json")).toString()));
    /** Original game bundles (PTCGO_CACHE_DIR, its bundleCache/ when present, else assets/externalCache). */
    public final Path externalCacheDir = externalCache(env("PTCGO_CACHE_DIR", ""), assetDir);
    public final Path bundleDiskCacheDir = Path.of(env("PTCGO_BUNDLE_DISK_CACHE_DIR", assetDir.resolve("generatedBundleCache").toString()));
    public final long bundleDiskCacheBytes = Long.parseLong(env("PTCGO_BUNDLE_DISK_CACHE_BYTES", String.valueOf(8L << 30)));
    public final long bundleMemoryCacheBytes = Long.parseLong(env("PTCGO_BUNDLE_CACHE_BYTES",
            String.valueOf(Math.max(128L << 20, Math.min(1536L << 20, Runtime.getRuntime().maxMemory() / 4)))));
    public final int bundleBuildConcurrency = Integer.parseInt(env("PTCGO_BUNDLE_BUILD_CONCURRENCY", "1"));
    public final String bundlePacker = env("PTCGO_BUNDLE_PACKER", "lz4").toLowerCase();
    /** Build cosmetic/landing/card bundles at startup (Python auto_bundle); 0 disables. */
    public final boolean autoBundle = !env("PTCGO_AUTO_BUNDLE", "1").equals("0");
    /** Pre-build every per-type card bundle before accepting players (Python prepare_virtual_bundles). */
    public final boolean prepareBundles = !env("PTCGO_PREPARE_BUNDLES", "1").equals("0");
    public final Path keystorePath = Path.of(env("PTCGO_KEYSTORE", "certs/server.p12"));
    public final String keystorePassword = env("PTCGO_KEYSTORE_PASSWORD", "changeit");
    public final int clientVersion = Integer.parseInt(env("PTCGO_CLIENT_VERSION", "5815"));
    /** Idle limit once logged in / before login (seconds). */
    public final int idleTimeoutSeconds = (int) Double.parseDouble(env("PTCGO_IDLE_TIMEOUT", "240"));
    public final int preauthTimeoutSeconds = (int) Double.parseDouble(env("PTCGO_PREAUTH_TIMEOUT", "60"));
    public final int maxDecompressedBytes = Integer.parseInt(env("PTCGO_MAX_DECOMPRESSED", String.valueOf(16 * 1024 * 1024)));
    public final double inboundRatePerSec = Double.parseDouble(env("PTCGO_INBOUND_RATE", "80"));
    public final double inboundRateBurst = Double.parseDouble(env("PTCGO_INBOUND_BURST", "240"));
    public final Path dbPath = Path.of(env("PTCGO_DB_PATH", "ptcgo_server.db"));
    /** Guest / DeviceID / mobile logins create credential-less accounts; off unless PTCGO_ALLOW_GUESTS=1. */
    public final boolean allowGuests = env("PTCGO_ALLOW_GUESTS", "0").equals("1");
    public final Path catalogDir = Path.of(env("PTCGO_CATALOG_DIR", "catalog"));
    public final String gameVersion = "2.95.0.5815";

    /** Base URL the client should use for HTTP, preferring an explicit override, then the Host header. */
    public String clientBaseUrl(String requestHost) {
        if (!httpBaseUrlOverride.isEmpty()) return httpBaseUrlOverride;
        String host = requestHost == null || requestHost.isBlank() ? publicHost + ":" + httpPort : requestHost.strip();
        return "http://" + host;
    }

    private static Path firstExisting(Path preferred, Path fallback) {
        return java.nio.file.Files.exists(preferred) ? preferred : fallback;
    }

    private static Path externalCache(String configured, Path assetDir) {
        if (!configured.isEmpty()) {
            Path p = Path.of(configured.replaceFirst("^~", System.getProperty("user.home"))).toAbsolutePath();
            Path nested = p.resolve("bundleCache");
            return java.nio.file.Files.isDirectory(nested) ? nested : p;
        }
        return assetDir.resolve("externalCache");
    }

    private static String env(String key, String def) {
        String v = System.getenv(key);
        return v == null || v.isBlank() ? def : v.strip();
    }

    private static String stripTrailingSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }
}

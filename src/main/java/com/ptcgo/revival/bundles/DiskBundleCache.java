package com.ptcgo.revival.bundles;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Python {@code DiskBundleCache}: generated bundles under sha256(key).bundle, LRU-trimmed to a byte budget. */
public final class DiskBundleCache {
    private static final Logger LOG = LoggerFactory.getLogger(DiskBundleCache.class);

    private final Path dir;
    public final long maxBytes;
    private long total = -1;

    public DiskBundleCache(Path dir, long maxBytes) {
        this.dir = dir;
        this.maxBytes = Math.max(0, maxBytes);
    }

    Path path(String key) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return dir.resolve(sb + ".bundle");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Path sidecar(Path p) {
        String n = p.getFileName().toString();
        return p.resolveSibling(n.substring(0, n.length() - ".bundle".length()) + ".version");
    }

    public Long entrySize(String key, boolean touch) {
        if (maxBytes == 0) return null;
        try {
            Path p = path(key);
            long size = Files.size(p);
            if (touch) Files.setLastModifiedTime(p, FileTime.fromMillis(System.currentTimeMillis()));
            return size > 0 && size <= maxBytes ? size : null;
        } catch (IOException e) {
            return null;
        }
    }

    public byte[] get(String key) {
        if (maxBytes == 0) return null;
        try {
            Path p = path(key);
            if (Files.size(p) > maxBytes) return null;
            byte[] data = Files.readAllBytes(p);
            Files.setLastModifiedTime(p, FileTime.fromMillis(System.currentTimeMillis()));
            return data;
        } catch (IOException e) {
            return null;
        }
    }

    /** Content version of a cached entry (sidecar; computed once for entries without one). */
    public Integer version(String key) {
        Path p = path(key);
        try {
            return Integer.parseInt(Files.readString(sidecar(p)).strip());
        } catch (IOException | NumberFormatException ignored) {
            // fall through
        }
        try {
            int v = Variants.contentVersion(Variants.fileCrc(p));
            try {
                Files.writeString(sidecar(p), String.valueOf(v));
            } catch (IOException ignored) {
                // best effort
            }
            return v;
        } catch (IOException e) {
            return null;
        }
    }

    public synchronized void put(String key, byte[] data) {
        if (maxBytes == 0 || data.length > maxBytes) return;
        Path tmp = null;
        try {
            Files.createDirectories(dir);
            tmp = Files.createTempFile(dir, "bundle", ".tmp");
            Files.write(tmp, data);
            Path target = path(key);
            long replaced = Files.exists(target) ? Files.size(target) : 0;
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            tmp = null;
            Files.writeString(sidecar(target), String.valueOf(Variants.contentVersion(Variants.crc32(data))));
            if (total < 0) total = scanTotal();
            else total += data.length - replaced;
            if (total <= maxBytes) return;
            record F(long mtime, long size, Path p) {}
            List<F> files = new ArrayList<>();
            try (DirectoryStream<Path> s = Files.newDirectoryStream(dir, "*.bundle")) {
                for (Path p : s) files.add(new F(Files.getLastModifiedTime(p).toMillis(), Files.size(p), p));
            }
            files.sort((a, b) -> Long.compare(a.mtime, b.mtime));
            long sum = files.stream().mapToLong(F::size).sum();
            for (F f : files) {
                if (sum <= maxBytes) break;
                if (f.p.equals(target)) continue;
                try {
                    Files.deleteIfExists(f.p);
                    Files.deleteIfExists(sidecar(f.p));
                    sum -= f.size;
                } catch (IOException ignored) {
                    // keep going
                }
            }
            total = sum;
        } catch (IOException e) {
            LOG.warn("[HTTP] Cannot persist bundle cache: {}", e.toString());
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // ignore
                }
            }
        }
    }

    private long scanTotal() throws IOException {
        long t = 0;
        try (DirectoryStream<Path> s = Files.newDirectoryStream(dir, "*.bundle")) {
            for (Path p : s) t += Files.size(p);
        }
        return t;
    }
}

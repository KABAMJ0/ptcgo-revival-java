package com.ptcgo.revival.unity;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Round-trips every bundle the Python checkout ships (templates and bundleCache): container, serialized file and
 * every object's type tree must reproduce the original bytes. Skipped when the Python repo is not next to this one.
 */
class RealBundlesTest {
    static Path pythonRepo() {
        return Path.of(System.getenv().getOrDefault("PTCGO_PY_REPO", "../ptcgo-revival"));
    }

    static List<Path> bundles() throws Exception {
        Path root = pythonRepo();
        List<Path> out = new ArrayList<>();
        for (Path dir : List.of(root.resolve("ptcgo/templates"), root.resolve("ptcgo/assets/bundleCache"))) {
            if (!Files.isDirectory(dir)) continue;
            try (Stream<Path> s = Files.walk(dir)) {
                s.filter(Files::isRegularFile).filter(p -> {
                    try {
                        return UnityBundle.looksLikeBundle(Files.readAllBytes(p));
                    } catch (Exception e) {
                        return false;
                    }
                }).forEach(out::add);
            }
        }
        return out;
    }

    @Test
    void everyShippedBundleRoundTrips() throws Exception {
        List<Path> files = bundles();
        assumeTrue(!files.isEmpty(), "Python checkout not found");
        for (Path p : files) {
            byte[] raw = Files.readAllBytes(p);
            UnityBundle b = UnityBundle.read(raw);
            UnityBundle.Node node = b.mainNode();
            SerializedFile sf = SerializedFile.read(node.data);
            byte[] saved = sf.save();
            SerializedFile reread = SerializedFile.read(saved);
            assertEquals(sf.objects.keySet(), reread.objects.keySet(), "path ids: " + p);
            for (var o : sf.objects.values()) assertArrayEquals(o.data, reread.objects.get(o.pathId).data, "object data: " + p);
            assertArrayEquals(saved, reread.save(), "save is stable: " + p);
            for (SerializedFile.ObjectInfo o : sf.objects.values()) {
                Map<String, Object> tree = sf.readTree(o);
                byte[] before = o.data;
                sf.writeTree(o, tree);
                assertArrayEquals(before, o.data, "object " + o.pathId + " class " + o.classId + " in " + p);
            }
            // container round trip, LZ4
            UnityBundle again = UnityBundle.read(b.save(UnityBundle.Packer.LZ4));
            assertEquals(b.nodes.size(), again.nodes.size());
            for (int i = 0; i < b.nodes.size(); i++) {
                assertEquals(b.nodes.get(i).name, again.nodes.get(i).name);
                assertArrayEquals(b.nodes.get(i).data, again.nodes.get(i).data);
            }
            System.out.println("[ok] " + p + " " + b.signature + " " + sf.version + " objects=" + sf.objects.size()
                    + " platform=" + sf.targetPlatform);
        }
    }
}

package com.ptcgo.revival.catalog;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipInputStream;

/** Builds AllScenarios from the shipped trainer profiles and this account's recorded wins. */
public final class ScenarioEncoder {
    public static final String MESSAGE_NAME = "dwd.Protobuf.Progression.AllScenarios";

    private record Node(String key, byte[] payload) {}
    private static final List<List<Node>> LEAGUES = loadLeagues();

    private ScenarioEncoder() {}

    private static List<List<Node>> loadLeagues() {
        var leagues = new LinkedHashMap<String, List<Node>>();
        var resource = ScenarioEncoder.class.getResourceAsStream("/progression/scenarios.zip");
        if (resource == null) throw new IllegalStateException("Missing trainer scenarios");
        // Archive order preserves league order and each trainer's position in the client.
        try (var zip = new ZipInputStream(resource)) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                var path = entry.getName().split("/", 2);
                leagues.computeIfAbsent(path[0], k -> new ArrayList<>()).add(new Node(path[1], zip.readAllBytes()));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return List.copyOf(leagues.values());
    }

    public static byte[] allScenarios(Set<String> wins) {
        var completed = new ProtoWriter();
        var available = new ProtoWriter();
        var unavailable = new ProtoWriter();
        var roots = new ProtoWriter();
        boolean previousTrainersBeaten = true;
        for (var league : LEAGUES) {
            var root = league.getFirst();
            available.bytes(2, root.payload());
            roots.bytes(4, root.payload());
            var trainers = league.subList(1, league.size());
            if (trainers.stream().allMatch(t -> wins.contains(t.key()))) completed.bytes(1, root.payload());
            for (var trainer : trainers) {
                if (trainer == trainers.getFirst() || previousTrainersBeaten) available.bytes(2, trainer.payload());
                else unavailable.bytes(3, trainer.payload());
                if (wins.contains(trainer.key())) completed.bytes(1, trainer.payload());
                else previousTrainersBeaten = false;
            }
        }
        return completed.raw(available.toByteArray()).raw(unavailable.toByteArray()).raw(roots.toByteArray()).toByteArray();
    }
}

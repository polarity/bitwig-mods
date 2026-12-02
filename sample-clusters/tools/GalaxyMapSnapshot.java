package com.bitwig.mods.sampleclusters;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;

/** Export real production map coordinates from an indexer's snapshot, without starting Bitwig. */
public final class GalaxyMapSnapshot {
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Expected snapshot.tsv output.tsv");
        var points = new ArrayList<Galaxy.Point>();
        var feedback = new HashMap<Path, SampleFeedback>();
        try (var lines = Files.lines(Path.of(args[0]), StandardCharsets.UTF_8)) {
            lines.filter(line -> line.startsWith("POINT\t")).forEach(line -> {
                var fields = line.split("\t", -1);
                var path = Path.of(new String(HexFormat.of().parseHex(fields[1]), StandardCharsets.UTF_8));
                var detected = !fields[11].isEmpty() ? Galaxy.Kind.valueOf(fields[11]) : null;
                var sound = !fields[12].isEmpty() ? Sound.decodeNative(fields[12]) : Sound.decode(fields[4]);
                points.add(Galaxy.indexed(path, (double) Long.parseLong(fields[2]) / Long.parseLong(fields[3]), sound,
                        Galaxy.Form.decode(fields[5]), Pitch.decode(fields[6]), detected));
                var correction = SampleFeedback.decode(fields);
                if (!correction.equals(SampleFeedback.AUTO)) feedback.put(path, correction);
            });
        }
        long start = System.nanoTime();
        Galaxy cloud = Galaxy.analyzed(points, feedback);
        Galaxy character = cloud.layout(MapLayout.CHARACTER);
        Galaxy length = cloud.layout(MapLayout.ENVELOPE);
        System.out.printf(java.util.Locale.ROOT, "MAP_SNAPSHOT points=%d elapsed_ms=%.1f%n", cloud.size(),
                (System.nanoTime() - start) / 1e6);
        // Join by identity once; repeated Galaxy.find calls would make full exports quadratic.
        var characterPositions = new HashMap<Path, Galaxy.Point>();
        var lengthPositions = new HashMap<Path, Galaxy.Point>();
        // Export all points via a package-private accessor, without overview sampling.
        for (var point : character.allPoints()) characterPositions.put(point.file(), point);
        for (var point : length.allPoints()) lengthPositions.put(point.file(), point);
        try (var output = Files.newBufferedWriter(Path.of(args[1]), StandardCharsets.UTF_8)) {
            output.write("category\tcloud_x\tcloud_y\tcharacter_x\tcharacter_y\tlength_x\tlength_y\n");
            for (var point : cloud.allPoints()) {
                var c = characterPositions.get(point.file()); var l = lengthPositions.get(point.file());
                output.write(point.kind() + "\t" + point.x() + "\t" + point.y() + "\t" + c.x() + "\t"
                        + c.y() + "\t" + l.x() + "\t" + l.y() + "\n");
            }
        }
    }
}

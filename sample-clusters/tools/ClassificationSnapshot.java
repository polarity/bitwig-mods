package com.bitwig.mods.sampleclusters;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;

/** Export the production classifier without starting Bitwig or projecting the map. */
public final class ClassificationSnapshot {
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Expected snapshot.tsv output.tsv");
        var points = new ArrayList<Galaxy.Point>();
        var feedback = new HashMap<Path, SampleFeedback>();
        try (var lines = Files.lines(Path.of(args[0]), StandardCharsets.UTF_8)) {
            lines.filter(line -> line.startsWith("POINT\t")).forEach(line -> {
                var fields = line.split("\t", -1);
                var path = Path.of(new String(HexFormat.of().parseHex(fields[1]), StandardCharsets.UTF_8));
                double seconds = (double) Long.parseLong(fields[2]) / Long.parseLong(fields[3]);
                var detected = fields.length > 11 && !fields[11].isEmpty() ? Galaxy.Kind.valueOf(fields[11]) : null;
                var sound = fields.length > 12 && !fields[12].isEmpty() ? Sound.decodeNative(fields[12]) : Sound.decode(fields[4]);
                points.add(Galaxy.indexed(path, seconds, sound,
                        Galaxy.Form.decode(fields[5]), Pitch.decode(fields[6]), detected));
                var correction = SampleFeedback.decode(fields);
                if (!correction.equals(SampleFeedback.AUTO)) feedback.put(path, correction);
            });
        }
        var training = new HashMap<Path, Galaxy.Kind>();
        feedback.forEach((path, value) -> {
            if (value.category() != null) training.put(path, value.category());
        });
        var classifier = new Sound.Classifier(points, training);
        try (var output = Files.newBufferedWriter(Path.of(args[1]), StandardCharsets.UTF_8)) {
            output.write("path_hex\tseed_category\tcategory\tform\n");
            for (var point : points) {
                var category = point.nativeAnalyzed() || point.sound() == null ? point.kind() : classifier.classify(point.sound());
                var predicted = point.place(category, point.x(), point.y());
                var correction = feedback.get(point.file());
                if (correction != null) predicted = correction.apply(predicted);
                output.write(HexFormat.of().formatHex(point.file().toString().getBytes(StandardCharsets.UTF_8))
                        + "\t" + point.kind() + "\t" + predicted.kind() + "\t" + predicted.form() + "\n");
            }
        }
    }
}

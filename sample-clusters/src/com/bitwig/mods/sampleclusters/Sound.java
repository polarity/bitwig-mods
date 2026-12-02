package com.bitwig.mods.sampleclusters;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

final class Sound {
    private static final int SIZE = 38;
    private static final int BRIGHTNESS = 32, PITCH = 33, TONALITY = 34, LEVEL = 35, DURATION = 36, CREST = 37;
    private final float[] values;
    private boolean nativeData;

    private Sound(float[] values) {
        this.values = values;
    }

    static Sound decode(String hex) {
        if (hex.isEmpty()) return null;
        var buffer = ByteBuffer.wrap(HexFormat.of().parseHex(hex)).order(ByteOrder.LITTLE_ENDIAN);
        if (buffer.remaining() != SIZE * Float.BYTES) throw new IllegalArgumentException("Invalid audio features");
        var values = new float[SIZE];
        for (int i = 0; i < SIZE; i++) {
            values[i] = buffer.getFloat();
            if (!Float.isFinite(values[i])) throw new IllegalArgumentException("Invalid audio feature");
        }
        return new Sound(values);
    }

    static Sound decodeNative(String hex) {
        var sound = decode(hex);
        if (sound != null) sound.nativeData = true;
        return sound;
    }

    double brightness() { return values[nativeData ? 34 : BRIGHTNESS]; }

    boolean nativeFeatures() { return nativeData; }

    double metric(MapLayout.Metric metric) {
        return switch (metric) {
            case BRIGHTNESS -> brightness();
            case LENGTH -> values[nativeData ? 37 : DURATION];
            // Separate measured descriptors, not inverse estimates of one another.
            case NOISE -> nativeData ? values[36] : Double.NaN;
            case HARMONICITY -> nativeData ? values[35] : Double.NaN;
        };
    }

    private static final float[] MAP_WEIGHTS = mapWeights();

    private static float[] mapWeights() {
        var weights = new float[SIZE];
        for (int i = 0; i < 32; i++) {
            weights[i] = (float) Math.sqrt(i < 8 ? .43 : i < 24 ? .10 : .045);
        }
        weights[BRIGHTNESS] = (float) Math.sqrt(.18);
        weights[TONALITY] = (float) Math.sqrt(.10);
        weights[LEVEL] = (float) Math.sqrt(.08);
        weights[DURATION] = (float) Math.sqrt(.52);
        weights[CREST] = (float) Math.sqrt(.05);
        return weights;
    }

    float[] mapVector() {
        if (nativeData) {
            // Classifier probabilities must not create artificial category spokes.
            return java.util.Arrays.copyOfRange(values, 29, SIZE);
        }
        var vector = new float[SIZE];
        for (int i = 0; i < SIZE; i++) vector[i] = values[i] * MAP_WEIGHTS[i];
        return vector;
    }

    double similarityDistance(Sound other) {
        if (nativeData || other.nativeData) return categoryDistance(other);
        double pitchWeight = Math.min(values[TONALITY], other.values[TONALITY]);
        return categoryDistance(other) + .32 * pitchWeight * delta(other, PITCH) + .08 * delta(other, LEVEL);
    }

    private double categoryDistance(Sound other) {
        if (nativeData != other.nativeData) return Double.POSITIVE_INFINITY;
        if (nativeData) {
            double sum = 0;
            for (int i = 0; i < SIZE; i++) sum += delta(other, i) * (i < 29 ? .65 : i < 34 ? .035 : i == 37 ? .15 : .07);
            return sum;
        }
        double spectrum = 0, movement = 0, envelope = 0;
        for (int i = 0; i < 8; i++) {
            spectrum += delta(other, i);
            movement += delta(other, i + 8) + delta(other, i + 16);
            envelope += delta(other, i + 24);
        }
        return .43 * spectrum + .10 * movement + .045 * envelope + .18 * delta(other, BRIGHTNESS)
                + .10 * delta(other, TONALITY) + .52 * delta(other, DURATION) + .05 * delta(other, CREST);
    }

    private double delta(Sound other, int i) { return square(values[i] - other.values[i]); }
    private static double square(double value) { return value * value; }

    // Only explicit user corrections supply labels. Paths and filenames never supply training data.
    static final class Classifier {
        private record Profile(Galaxy.Kind category, Sound center, double radius) {}
        private final List<Profile> trusted = new ArrayList<>();

        Classifier(List<Galaxy.Point> points, Map<Path, Galaxy.Kind> feedback) {
            var corrected = new EnumMap<Galaxy.Kind, List<Sound>>(Galaxy.Kind.class);
            for (var point : points) {
                if (point.sound() == null) continue;
                var label = feedback.get(point.file());
                if (label != null) corrected.computeIfAbsent(label, key -> new ArrayList<>()).add(point.sound());
            }
            corrected.forEach((kind, examples) -> {
                for (boolean nativeType : new boolean[]{false, true}) {
                    var sounds = examples.stream().filter(sound -> sound.nativeData == nativeType)
                            .sorted(Comparator.comparingDouble(Sound::brightness)).toList();
                    if (sounds.size() <= 24) {
                        for (var example : sounds) trusted.add(new Profile(kind, example, .045));
                    } else {
                        addProfiles(kind, sounds, true);
                    }
                }
            });
        }

        private void addProfiles(Galaxy.Kind kind, List<Sound> sounds, boolean fromFeedback) {
            int count = fromFeedback ? 24 : Math.clamp(sounds.size() / 8, 1, 9);
            Sound[] centers = new Sound[count];
            for (int i = 0; i < count; i++) {
                centers[i] = sounds.get((2 * i + 1) * sounds.size() / (2 * count));
            }
            for (int pass = 0; pass < 5; pass++) {
                int[] counts = new int[count];
                float[][] sums = new float[count][SIZE];
                for (var sound : sounds) {
                    int closest = closest(sound, centers);
                    counts[closest]++;
                    for (int i = 0; i < SIZE; i++) sums[closest][i] += sound.values[i];
                }
                for (int i = 0; i < count; i++) {
                    if (counts[i] == 0) continue;
                    for (int j = 0; j < SIZE; j++) sums[i][j] /= counts[i];
                    var center = new Sound(sums[i]);
                    center.nativeData = centers[i].nativeData;
                    centers[i] = center;
                }
            }
            for (int i = 0; i < count; i++) {
                int index = i;
                double[] distances = sounds.stream().filter(s -> closest(s, centers) == index)
                        .mapToDouble(s -> s.categoryDistance(centers[index])).sorted().toArray();
                if (distances.length < (fromFeedback ? 1 : 3)) continue;
                double extent = distances[(distances.length - 1) * 4 / 5] * 1.65;
                double radius = fromFeedback ? Math.clamp(extent, .045, .07) : Math.clamp(extent, .025, .24);
                trusted.add(new Profile(kind, centers[i], radius));
            }
        }

        private static int closest(Sound sound, Sound[] centers) {
            int best = 0;
            double distance = sound.categoryDistance(centers[0]);
            for (int i = 1; i < centers.length; i++) {
                double next = sound.categoryDistance(centers[i]);
                if (next < distance) {
                    best = i;
                    distance = next;
                }
            }
            return best;
        }

        Galaxy.Kind classify(Sound sound) {
            var learned = nearestCategory(sound, trusted);
            return learned == null ? Galaxy.Kind.OTHER : learned;
        }

        private static Galaxy.Kind nearestCategory(Sound sound, List<Profile> profiles) {
            Profile nearest = null;
            double best = Double.POSITIVE_INFINITY;
            double alternative = Double.POSITIVE_INFINITY;
            for (Profile profile : profiles) {
                double distance = sound.categoryDistance(profile.center());
                if (nearest != null && nearest.category() == profile.category()) {
                    if (distance < best) {
                        nearest = profile;
                        best = distance;
                    }
                } else if (distance < best) {
                    alternative = best;
                    best = distance;
                    nearest = profile;
                } else {
                    alternative = Math.min(alternative, distance);
                }
            }
            if (nearest == null || best > nearest.radius() || alternative <= best * 1.5 + .008) return null;
            return nearest.category();
        }
    }
}

package com.bitwig.mods.sampleclusters;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

public final class GalaxyMapCheck {
    public static void main(String[] args) {
        axesUseAudioAndFixedScales();
        cloudUsesAcousticsInsteadOfClassProbabilities();
        cloudPreservesTwoDimensionalVariation();
        smallLibrariesStayFinite();
        filtersAndSimilarKeepAxisCoordinates();
        System.out.println("GALAXY_MAP_CHECK_OK");
    }

    private static void axesUseAudioAndFixedScales() {
        var a = point("Kick.wav", 0, .1f, .2f, .4f);
        var b = point("Pad.wav", 28, .9f, .8f, .6f);
        var axes = new Galaxy(List.of(a, b)).layout(MapLayout.CHARACTER);
        var pa = axes.find(a.file()); var pb = axes.find(b.file());
        check(pa.x() < pb.x() && pa.y() > pb.y(), "brightness right, noisiness up");
        check(close(pa.x(), .146) && close(pa.y(), .748), "absolute feature scale");
        check(MapLayout.Metric.LENGTH.format(.4).equals("1.0 s"), "duration decoder matches log encoding");
        var empty = MapLayout.CHARACTER.position(null);
        check(empty.x() == .98 && empty.y() == .98, "unknown features use explicit rail");
        var legacy = Sound.decode(encode(new float[38]));
        check(MapLayout.CHARACTER.position(legacy).y() == .98, "legacy noise is unknown, not invented");
    }

    private static void cloudUsesAcousticsInsteadOfClassProbabilities() {
        var points = new ArrayList<Galaxy.Point>();
        for (int i = 0; i < 29; i++) points.add(point("Category " + i, i, .3f, .7f, .4f));
        var projection = new SoundMap(points);
        var first = projection.position(points.getFirst().sound(), 1);
        for (var point : points) check(first.equals(projection.position(point.sound(), point.order())),
                "class probabilities and paths cannot make spokes or jitter");
    }

    private static void cloudPreservesTwoDimensionalVariation() {
        var points = List.of(point("A", 0, .1f, .1f, .4f), point("B", 0, .9f, .1f, .4f),
                point("C", 0, .1f, .9f, .4f), point("D", 0, .9f, .9f, .4f));
        var projection = new SoundMap(points);
        var a = projection.position(points.get(0).sound(), 0);
        var b = projection.position(points.get(1).sound(), 0);
        var c = projection.position(points.get(2).sound(), 0);
        double area = Math.abs((b.x() - a.x()) * (c.y() - a.y()) - (b.y() - a.y()) * (c.x() - a.x()));
        check(area > .1, "independent audio dimensions occupy area instead of an anchor line");
        check(close(Math.hypot(b.x() - a.x(), b.y() - a.y()), Math.hypot(c.x() - a.x(), c.y() - a.y())),
                "PCA preserves equal distances in a two-dimensional acoustic square");
    }

    private static void smallLibrariesStayFinite() {
        for (var points : List.of(List.<Galaxy.Point>of(), List.of(point("One", 0, .4f, .4f, .4f)),
                List.of(point("Low", 0, .1f, .1f, .1f), point("High", 1, .9f, .9f, .9f)))) {
            var projection = new SoundMap(points);
            var position = projection.position(point("Probe", 2, .4f, .4f, .4f).sound(), 0);
            check(Double.isFinite(position.x()) && Double.isFinite(position.y()), "finite empty/singleton/rank-one projection");
        }
    }

    private static void filtersAndSimilarKeepAxisCoordinates() {
        var a = point("A", 0, .2f, .3f, .4f).place(Galaxy.Kind.KICK, .1, .1);
        var b = point("B", 1, .3f, .4f, .5f).place(Galaxy.Kind.SNARE, .9, .9);
        var axes = new Galaxy(List.of(a, b)).layout(MapLayout.ENVELOPE);
        var pa = axes.find(a.file()); var pb = axes.find(b.file());
        check(axes.search("kicks", null, Filters.ALL).map().find(a.file()).equals(pa), "filter keeps position");
        var similar = axes.search("", pa, Filters.ALL, Galaxy.View.FIT, false).map();
        check(similar.find(a.file()).equals(pa) && similar.find(b.file()).equals(pb), "similar axes never become a rank spiral");
        var renamed = point("Totally different directory/Lead.wav", 28, .2f, .3f, .4f);
        check(MapLayout.ENVELOPE.position(renamed.sound()).equals(MapLayout.ENVELOPE.position(a.sound())),
                "renames and category signature changes leave axes unchanged");
    }

    private static Galaxy.Point point(String name, int category, float brightness, float noise, float length) {
        var values = new float[38];
        values[category] = 1;
        values[34] = brightness; values[35] = .5f; values[36] = noise; values[37] = length;
        return Galaxy.indexed(Path.of(name), 1, Sound.decodeNative(encode(values)), Galaxy.Form.ONE_SHOT,
                Pitch.UNKNOWN, Galaxy.Kind.KICK);
    }

    private static String encode(float[] values) {
        var bytes = ByteBuffer.allocate(values.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (float value : values) bytes.putFloat(value);
        return HexFormat.of().formatHex(bytes.array());
    }

    private static boolean close(double a, double b) { return Math.abs(a - b) < 1e-6; }
    private static void check(boolean passed, String label) { if (!passed) throw new AssertionError(label); }
}

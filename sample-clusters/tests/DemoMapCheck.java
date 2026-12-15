package com.bitwig.mods.sampleclusters;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;

public final class DemoMapCheck {
    public static void main(String[] args) throws Exception {
        Path demo = Path.of(args[0]);
        try (var files = Files.list(demo)) {
            var points = files.filter(p -> p.toString().endsWith(".wav"))
                    .map(p -> Galaxy.indexed(p, .5)).toList();
            if (points.size() != 20) throw new AssertionError("Expected 20 bundled WAVs");
            var galaxy = new Galaxy(points);
            for (var layout : new MapLayout[]{MapLayout.CHARACTER, MapLayout.ENVELOPE, MapLayout.CLOUD}) {
                var visible = galaxy.layout(layout).visible(Galaxy.View.FIT, 100);
                var locations = new HashSet<String>();
                for (var point : visible) {
                    if (point.sound() == null || !point.nativeAnalyzed() || point.x() >= .98 || point.y() >= .98)
                        throw new AssertionError("Missing demo analysis for " + point.name());
                    locations.add(Math.round(point.x() * 32) + "/" + Math.round(point.y() * 38));
                }
                if (visible.size() != 20 || locations.size() < 5)
                    throw new AssertionError("Collapsed demo projection " + layout + " " + locations);
                System.out.println("DEMO_MAP_OK " + layout.caption() + " points=" + visible.size()
                        + " occupied_cells=" + locations.size());
            }
        }
    }
}

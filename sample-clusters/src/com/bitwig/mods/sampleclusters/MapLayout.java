package com.bitwig.mods.sampleclusters;

/** Fixed audio axes. Coordinates are independent of category, filename, and active filters. */
record MapLayout(boolean cloud, Metric x, Metric y) {
    static final MapLayout CLOUD = new MapLayout(true, Metric.BRIGHTNESS, Metric.LENGTH);
    static final MapLayout CHARACTER = new MapLayout(false, Metric.BRIGHTNESS, Metric.NOISE);
    static final MapLayout ENVELOPE = new MapLayout(false, Metric.BRIGHTNESS, Metric.LENGTH);

    enum Metric {
        BRIGHTNESS("Brightness", "Dark", "Bright"),
        LENGTH("Length", "10 ms", "1000 s"),
        NOISE("Noisiness", "Low", "High"),
        HARMONICITY("Harmonicity", "Low", "High");

        final String label, low, high;

        Metric(String label, String low, String high) {
            this.label = label;
            this.low = low;
            this.high = high;
        }

        Metric next() { return values()[(ordinal() + 1) % values().length]; }

        String describe() {
            return label + ": " + low + " → " + high + (this == LENGTH ? " (log)" : "");
        }

        String format(double value) {
            if (this != LENGTH) return Math.round(100 * value) + "%";
            double seconds = Math.pow(10, value * 5 - 2);
            return seconds < 1 ? Math.round(seconds * 1000) + " ms"
                    : String.format(java.util.Locale.ROOT, "%.1f s", seconds);
        }
    }

    SoundMap.Position position(Sound sound) {
        double horizontal = sound == null ? Double.NaN : sound.metric(x);
        double vertical = sound == null ? Double.NaN : sound.metric(y);
        // Unknowns occupy a reserved bottom/right rail, outside the measured range.
        return new SoundMap.Position(Double.isFinite(horizontal) ? .06 + .86 * horizontal : .98,
                Double.isFinite(vertical) ? .92 - .86 * vertical : .98);
    }

    String caption() {
        if (cloud) return "Sound cloud";
        if (equals(CHARACTER)) return "Character";
        if (equals(ENVELOPE)) return "Brightness / Length";
        return "Custom axes";
    }
}

package com.bitwig.mods.sampleclusters;

import java.util.List;

record Pitch(int root, Mode mode) {
    enum Mode {
        MAJOR("Major"), MINOR("Minor"), DORIAN("Dorian"), PHRYGIAN("Phrygian"),
        LYDIAN("Lydian"), MIXOLYDIAN("Mixolydian"), LOCRIAN("Locrian");

        final String label;

        Mode(String label) { this.label = label; }
    }

    static final List<String> ROOTS = List.of("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B");
    static final Pitch UNKNOWN = new Pitch(-1, null);
    private static final Mode[] MODES = Mode.values();
    static Pitch decode(String encoded) {
        if (encoded.isEmpty()) return null;
        int value = Integer.parseInt(encoded);
        if (value < 0 || value >= 13 + 12 * MODES.length) throw new IllegalArgumentException("Invalid pitch");
        if (value == 0) return UNKNOWN;
        if (value <= 12) return new Pitch(value - 1, null);
        return new Pitch((value - 13) / MODES.length, MODES[(value - 13) % MODES.length]);
    }

    String label() {
        if (root < 0) return mode == null ? "" : mode.label;
        return mode == null ? ROOTS.get(root) : ROOTS.get(root) + " " + mode.label;
    }
}

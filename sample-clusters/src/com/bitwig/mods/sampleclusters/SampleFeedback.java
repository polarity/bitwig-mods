package com.bitwig.mods.sampleclusters;

import java.util.List;

record SampleFeedback(Galaxy.Kind category, Galaxy.Form form, Integer root, String mode) {
    static final SampleFeedback AUTO = new SampleFeedback(null, null, null, "");
    static final String NO_MODE = "NONE";

    static SampleFeedback decode(String[] row) {
        if (row.length < 8) return AUTO;
        var category = row[7].isEmpty() ? null : Galaxy.Kind.valueOf(row[7]);
        if (row.length < 11) return new SampleFeedback(category, null, null, "");
        var form = row[8].isEmpty() ? null : Galaxy.Form.valueOf(row[8]);
        Integer root = row[9].isEmpty() ? null : Integer.valueOf(row[9]);
        return new SampleFeedback(category, form, root, row[10]);
    }

    List<String> encode(String path) {
        return List.of(path, category == null ? "" : category.name(), form == null ? "" : form.name(),
                root == null ? "" : root.toString(), mode);
    }

    Galaxy.Point apply(Galaxy.Point point) {
        var pitch = point.pitch();
        if (root != null || !mode.isEmpty()) {
            int correctedRoot = root == null ? pitch == null ? -1 : pitch.root() : root;
            Pitch.Mode correctedMode = mode.isEmpty() ? pitch == null ? null : pitch.mode()
                    : NO_MODE.equals(mode) ? null : Pitch.Mode.valueOf(mode);
            pitch = new Pitch(correctedRoot, correctedRoot < 0 && root != null && mode.isEmpty()
                    ? null : correctedMode);
        }
        return new Galaxy.Point(point.file(), point.name(), category == null ? point.kind() : category,
                point.x(), point.y(), point.sound(), form == null ? point.form() : form, pitch,
                point.formAnalyzed() || form != null, point.nativeAnalyzed(), point.order(), point.facts());
    }
}

package com.bitwig.mods.agentbridge;

import bitwig.obf.GrF; // native transport key signature
import bitwig.obf.fGn; // native scale definitions
import bitwig.obf.yrG; // project transport

import java.util.Arrays;
import java.util.Map;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

record NativeProjectKey(int root, fGn scale) {
    private static final String[] ROOTS = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};

    static Map<String, Object> catalog(Arguments args) {
        args.only();
        return fields("root_notes", ROOTS, "scales", Arrays.stream(fGn.beI)
                .map(scale -> fields("scale", scale.Anf(), "intervals", scale.BBg().stream().toArray()))
                .toList());
    }

    static NativeProjectKey parse(Arguments args) {
        args.only("root_pitch_class", "scale");
        int root = args.integer("root_pitch_class", 0, ROOTS.length - 1);
        String name = args.string("scale");
        var scale = Arrays.stream(fGn.beI)
                .filter(candidate -> candidate.Anf().equalsIgnoreCase(name))
                .findFirst()
                .orElseThrow(() -> Arguments.invalid("Choose a named Bitwig scale from project_scale_catalog."));
        return new NativeProjectKey(root, scale);
    }

    static Map<String, Object> read(yrG transport) {
        GrF key = transport.fek().qJX();
        int root = key.SQL().byf();
        int mask = key.af().byf();
        var scale = key.tWW();
        return fields("root_pitch_class", root, "root_note", ROOTS[root],
                "scale", scale == null ? null : scale.Anf(), "interval_mask", mask);
    }

    void apply(yrG transport) {
        GrF key = transport.fek().qJX();
        if (key.SQL().byf() != root) key.MgQ(root);
        if (key.tWW() != scale) key.Gef(scale);
    }
}

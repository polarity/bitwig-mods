package com.bitwig.mods.productionlogger;

import com.bitwig.flt.document.core.master.CmH;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

record TransportLoop(State before, State after) implements RecordedEdit {
    record State(boolean enabled, Double start_beat, Double end_beat) {}

    static State read(CmH project) {
        var loop = project.jPe().G1p();
        var region = loop.mEL();
        return new State(loop.ZRB(), region == null ? null : region.ie(),
                region == null ? null : region.ie() + region.ckt());
    }

    @Override public String kind() { return "transport_loop_changed"; }

    @Override public String summary() {
        String state = after.enabled ? "enabled" : "disabled";
        if (Objects.equals(before.start_beat, after.start_beat) && Objects.equals(before.end_beat, after.end_beat)) {
            return "Arranger loop " + state + ".";
        }
        return "Arranger loop changed from " + range(before) + " to " + range(after) + " (" + state + ").";
    }

    @Override public Map<String, Object> data() { return new LinkedHashMap<>(Map.of("before", before, "after", after)); }
    @Override public Object gesture() { return TransportLoop.class; }
    @Override public boolean changed() { return !before.equals(after); }
    @Override public TransportLoop through(RecordedEdit next) { return new TransportLoop(before, ((TransportLoop) next).after); }

    private static String range(State state) {
        if (state.start_beat == null) return "no range";
        return "beat " + beat(state.start_beat) + "–" + beat(state.end_beat);
    }

    private static String beat(double value) {
        return String.format(Locale.ROOT, "%.3f", value).replaceFirst("\\.?0+$", "");
    }
}

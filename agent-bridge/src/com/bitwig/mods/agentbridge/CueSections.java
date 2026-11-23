package com.bitwig.mods.agentbridge;

import com.bitwig.extension.api.project.timeline.CueMarker;
import com.bitwig.flt.document.api.document.ApiProject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.function.Function;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

/** Cue markers delimit half-open sections on the current Arranger timeline. */
final class CueSections {
    private record Marker(String id, String name, double beat) {}
    record Boundary(double beat, List<String> cueNames) {}

    private final NavigableMap<Double, List<Marker>> markers = new TreeMap<>();

    CueSections(ApiProject project, Function<CueMarker, String> id) {
        for (Object event : project.getCueMarkers().getEvents()) {
            if (event instanceof CueMarker cue) {
                double beat = cue.getTime();
                var atBeat = markers.computeIfAbsent(beat, ignored -> new ArrayList<>());
                atBeat.add(new Marker(id.apply(cue), cue.getTitle(), beat));
            }
        }
    }

    double resolve(String reference) {
        if (reference.isBlank()) throw Arguments.invalid("A cue reference must contain a name or ID.");
        Marker match = null;
        boolean ambiguous = false;
        for (var atBeat : markers.values()) {
            for (Marker marker : atBeat) {
                if (marker.id().equals(reference)) return marker.beat();
                if (reference.equalsIgnoreCase(marker.name())) {
                    ambiguous = match != null;
                    match = marker;
                }
            }
        }
        if (ambiguous) {
            throw new RequestError("ambiguous_cue", "Several cue markers are named " + reference +
                    ". Use an ID from arrangement_list_sections.");
        }
        if (match == null) throw ProjectAccess.missing("cue", reference);
        return match.beat();
    }

    Double nextBeat(double start) {
        return markers.higherKey(start);
    }

    List<Map<String, Object>> sections(double lastClipEnd) {
        return describe(markers, lastClipEnd);
    }

    List<Map<String, Object>> sectionsBetween(double start, double end) {
        return describe(markers.subMap(start, true, end, false), end);
    }

    List<Map<String, Object>> trackSections(double source, double start, double end) {
        return markers.get(source).stream().map(marker -> fields("name", marker.name(),
                "source_cue_id", marker.id(), "source_start_beat", source, "start_beat", start, "end_beat", end)).toList();
    }

    boolean sameMarkers(CueSections other) {
        return markers.equals(other.markers);
    }

    List<Boundary> boundaries(double start, double end) {
        return markers.subMap(start, true, end, false).entrySet().stream()
                .map(entry -> new Boundary(entry.getKey(), entry.getValue().stream().map(Marker::name)
                        .sorted(Comparator.nullsFirst(Comparator.naturalOrder())).toList()))
                .toList();
    }

    private List<Map<String, Object>> describe(NavigableMap<Double, List<Marker>> range, double lastClipEnd) {
        var sections = new ArrayList<Map<String, Object>>();
        for (var entry : range.entrySet()) {
            double start = entry.getKey();
            var next = markers.higherEntry(start);
            Double end = next == null ? null : next.getKey();
            if (end == null && lastClipEnd > start) end = lastClipEnd;
            String endCue = next == null ? null : next.getValue().getFirst().id();
            for (Marker marker : entry.getValue()) {
                sections.add(fields("name", marker.name(), "start_cue_id", marker.id(), "start_beat", start,
                        "end_cue_id", endCue, "end_beat", end));
            }
        }
        return sections;
    }
}

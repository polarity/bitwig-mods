package com.bitwig.mods.agentbridge;

import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.document.core.master.sJU;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Plans ripple moves using the original cue positions and section lengths. */
record ArrangementReorder(List<Move> moves, List<Placement> placements) {
    private record Move(ArrangementRipple source, double destination) {}
    private record Section(CueSections.Boundary boundary, double length) {}
    private record Placement(CueSections.Boundary source, double start, double end) {}

    static ArrangementReorder plan(CueSections cues, List<Double> order, double start, double end) {
        var selected = new HashSet<>(order);
        var boundaries = cues.boundaries(start, end);
        var byBeat = new LinkedHashMap<Double, Section>();
        for (int i = 0; i < boundaries.size(); i++) {
            var boundary = boundaries.get(i);
            double sectionEnd = i + 1 == boundaries.size() ? end : boundaries.get(i + 1).beat();
            if (selected.contains(boundary.beat())) ArrangementSection.checkLength(boundary.beat(), sectionEnd);
            byBeat.put(boundary.beat(), new Section(boundary, sectionEnd - boundary.beat()));
        }
        var desired = new ArrayList<Section>();
        var selectedInOrder = order.iterator();
        for (var section : byBeat.values()) {
            desired.add(selected.contains(section.boundary().beat()) ? byBeat.get(selectedInOrder.next()) : section);
        }

        var current = new ArrayList<>(byBeat.values());
        var moves = new ArrayList<Move>();
        // Place each selected section before its successor, from right to left.
        // Unselected sections serve as anchors and keep their relative order.
        for (int i = desired.size() - 1; i >= 0; i--) {
            var section = desired.get(i);
            if (!selected.contains(section.boundary().beat())) continue;
            int from = current.indexOf(section);
            int before = i + 1 == desired.size() ? current.size() : current.indexOf(desired.get(i + 1));
            if (from + 1 == before) continue;

            double sourceBeat = beatAt(current, start, from);
            double destinationBeat = beatAt(current, start, before);
            moves.add(new Move(new ArrangementRipple(sourceBeat, sourceBeat + section.length()), destinationBeat));
            current.remove(from);
            current.add(from < before ? before - 1 : before, section);
        }
        if (!current.equals(desired)) throw new IllegalStateException("The ripple plan did not resolve to the requested order.");

        var placements = new ArrayList<Placement>();
        double beat = start;
        for (var section : desired) {
            double next = beat + section.length();
            placements.add(new Placement(section.boundary(), beat, next));
            beat = next;
        }
        return new ArrangementReorder(List.copyOf(moves), List.copyOf(placements));
    }

    int moveCount() {
        return moves.size();
    }

    List<CueSections.Boundary> finalBoundaries() {
        return placements.stream().map(placement ->
                new CueSections.Boundary(placement.start(), placement.source().cueNames())).toList();
    }

    List<Map<String, Object>> trackSections(CueSections cues) {
        var sections = new ArrayList<Map<String, Object>>();
        for (var placement : placements) {
            sections.addAll(cues.trackSections(placement.source().beat(), placement.start(), placement.end()));
        }
        return sections;
    }

    void apply(CmH document, List<sJU> roots, boolean wholeProject) {
        for (var move : moves) move.source().moveSection(document, move.destination(), roots, wholeProject);
    }

    private static double beatAt(List<Section> sections, double start, int index) {
        double beat = start;
        for (int i = 0; i < index; i++) beat += sections.get(i).length();
        return beat;
    }
}

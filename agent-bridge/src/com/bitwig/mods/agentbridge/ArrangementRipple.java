package com.bitwig.mods.agentbridge;

import bitwig.obf.gZu; // native timeline event
import bitwig.obf.vtX; // native Arranger time-range operations
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.document.core.master.sJU;

import java.util.List;

/** Native ripple operations on project or track Arranger lanes. */
record ArrangementRipple(double start, double end) {
    double length() {
        return end - start;
    }

    void insertTime(CmH document, double at, List<sJU> roots, boolean wholeProject) {
        var cues = document.jPe().juy();
        var boundaryCues = wholeProject ? List.copyOf(cues.sCA(at, at)) : List.of();
        double until = at + length();
        vtX.Gak().sCA(roots.stream().map(sJU::bV_).toList(), at, until, document.PqZ().DYQ().nhI());
        // Native Insert Silence leaves cues on the insertion beat. Shift those with
        // the following material so inserting a section cannot overwrite them.
        for (Object item : boundaryCues) {
            if (item instanceof gZu cue && cue.ie() == at) cue.scr(until);
        }
    }

    void remove(CmH document, List<sJU> roots) {
        vtX.Gak().MgQ(roots.stream().map(sJU::bV_).toList(), start, end, document.PqZ().DYQ().nhI());
    }

    void insertSection(CmH document, double destination, List<sJU> roots, boolean wholeProject) {
        insertTime(document, destination, roots, wholeProject);
        double shift = length();
        if (destination <= start) {
            copy(document, start + shift, end + shift, destination, roots, wholeProject);
        } else if (destination >= end) {
            copy(document, start, end, destination, roots, wholeProject);
        } else {
            // An insertion inside its own source splits that source around the new gap.
            // Copy both surviving ranges in order, preserving their offsets in the section.
            copy(document, start, destination, destination, roots, wholeProject);
            copy(document, destination + shift, end + shift, destination + (destination - start), roots, wholeProject);
        }
    }

    double moveTarget(double destination) {
        if (destination > start && destination < end) {
            throw Arguments.invalid("The destination must be outside the source range or on its boundary.");
        }
        return destination >= end ? destination - length() : destination;
    }

    void moveSection(CmH document, double destination, List<sJU> roots, boolean wholeProject) {
        // Open the destination first because the native transfer reads a live source range.
        insertTime(document, destination, roots, wholeProject);
        double shift = destination < start ? length() : 0;
        double from = start + shift;
        double to = end + shift;
        new ArrangementSection(from, to, destination, destination + length())
                .transfer(document, roots, wholeProject, true);
        new ArrangementRipple(from, to).remove(document, roots);
    }

    private static void copy(CmH document, double from, double to, double destination,
                             List<sJU> roots, boolean wholeProject) {
        new ArrangementSection(from, to, destination, destination + (to - from))
                .transfer(document, roots, wholeProject, false);
    }
}

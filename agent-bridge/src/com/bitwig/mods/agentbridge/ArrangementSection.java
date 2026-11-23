package com.bitwig.mods.agentbridge;

import bitwig.obf.Kkl; // native group Arranger
import bitwig.obf.Mdz; // native timeline transfer mode
import bitwig.obf.aoP; // native beat rounding
import bitwig.obf.eIn; // native automation lane
import bitwig.obf.gZu; // native timeline event
import bitwig.obf.wAy; // native track Arranger
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.document.core.master.sJU;
import com.bitwig.flt.document.core.master.uDD; // native Arranger time-selection transfer

import java.util.List;

record ArrangementSection(double start, double end, double destination, double destinationEnd) {
    static ArrangementSection parse(Arguments args) {
        double start = beat(args, "start_beat");
        double end = beat(args, "end_beat");
        double destination = beat(args, "destination_beat");
        double destinationEnd = destination + (end - start);
        checkLength(start, end);
        if (destinationEnd > ProjectAccess.MAX_BEAT) throw Arguments.invalid("The destination ends beyond the beat limit.");
        if (start < destinationEnd && destination < end) {
            throw Arguments.invalid("The source and destination ranges must be disjoint.");
        }
        return new ArrangementSection(start, end, destination, destinationEnd);
    }

    static double beat(Arguments args, String key) {
        return aoP.beI(args.number(key, 0, ProjectAccess.MAX_BEAT));
    }

    static void checkLength(double start, double end) {
        if (end - start < aoP.beI(ProjectAccess.MIN_LENGTH)) {
            throw Arguments.invalid("The section must be at least 1/960 beat long.");
        }
    }

    void checkDestination(CmH document, List<sJU> channels, boolean wholeProject) {
        if (hasContent(document, channels, destination, destinationEnd, wholeProject)) {
            throw new RequestError("arrangement_overlap", "The destination range already contains Arranger material.");
        }
        if (!hasContent(document, channels, start, end, wholeProject)) {
            throw new RequestError("arrangement_empty", "The source range has no Arranger material on the chosen tracks.");
        }
    }

    private static boolean hasContent(CmH document, List<sJU> channels, double from, double to, boolean wholeProject) {
        if (wholeProject && intersects(document.jPe().juy().sCA(from, to), from, to)) return true;
        for (sJU channel : channels) {
            var arranger = channel.bV_();
            if (arranger instanceof wAy track && intersects(track.CMT().ZNA().DYQ().sCA(from, to), from, to)) {
                return true;
            }
            if (arranger instanceof Kkl group && group.beI(from, to).findAny().isPresent()) return true;
            for (Object item : channel.cHZ().tWW().toList()) {
                if (item instanceof eIn lane && (intersects(lane.tWW().sCA(from, to), from, to)
                        || intersects(lane.tWW().Fhl().sCA(from, to), from, to))) return true;
            }
        }
        return false;
    }

    private static boolean intersects(List<?> events, double from, double to) {
        for (Object item : events) {
            if (item instanceof gZu event && event.ie() < to && (event.ie() >= from || event.oiY() > from)) {
                return true;
            }
        }
        return false;
    }

    void transfer(CmH document, List<sJU> roots, boolean wholeProject, boolean move) {
        var context = document.PqZ().DYQ();
        var cues = document.jPe().juy();
        List<?> endCues = wholeProject ? List.copyOf(cues.sCA(destinationEnd, destinationEnd)) : List.of();
        for (sJU root : roots) {
            var arranger = root.bV_();
            // The native range transfer crops intersecting clips, transfers automation and keeps
            // each track at its original index. Use its synchronous document path.
            uDD.beI(document, arranger, destination, destinationEnd, List.of(arranger),
                    arranger, start, end, null, move ? Mdz.beI : Mdz.Gef,
                    false, context, null, true, false, null);
        }
        if (wholeProject) {
            // Bitwig also copies cue markers at the selection's right edge. Keep the
            // bridge's end-exclusive range while preserving any existing destination cue.
            for (Object item : List.copyOf(cues.sCA(destinationEnd, destinationEnd))) {
                if (item instanceof gZu cue && cue.ie() == destinationEnd
                        && endCues.stream().noneMatch(original -> original == cue)) cues.Gef(cue);
            }
        }
    }
}

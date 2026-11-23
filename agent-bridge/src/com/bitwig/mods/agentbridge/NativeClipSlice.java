package com.bitwig.mods.agentbridge;

import bitwig.obf.DyF; // native audio clip
import bitwig.obf.Pb; // native note or audio clip
import bitwig.obf.PuF; // Arranger clip edit strategy
import bitwig.obf.cC; // slice spacing or marker strategy
import bitwig.obf.eUP; // native set of objects already sliced in an edit
import bitwig.obf.fD; // grid subdivision
import bitwig.obf.poA; // native audio event
import bitwig.obf.uVS; // audio clip editor strategy
import com.bitwig.flt.document.core.master.CmH;

import java.util.List;

/** Bitwig's native Slice in Place operation with explicit sources and settings. */
final class NativeClipSlice {
    private final cC mode;
    private final fD subdivision;

    NativeClipSlice(String mode, String subdivision) {
        this.mode = switch (mode) {
            case "bars" -> cC.beI;
            case "half" -> cC.Gef;
            case "quarter" -> cC.sCA;
            case "eighth" -> cC.MgQ;
            case "sixteenth" -> cC.BBg;
            case "thirty_second" -> cC.unz;
            case "sixty_fourth" -> cC.Anf;
            case "hundred_twenty_eighth" -> cC.byf;
            case "beat_markers" -> cC.Bqk;
            case "onsets" -> cC.ymo;
            default -> throw Arguments.invalid("Choose a grid division, beat_markers or onsets for mode.");
        };
        this.subdivision = switch (subdivision) {
            case "straight" -> fD.beI;
            case "triplet" -> fD.Gef;
            case "quintuplet" -> fD.sCA;
            case "septuplet" -> fD.MgQ;
            default -> throw Arguments.invalid("subdivision must be straight, triplet, quintuplet or septuplet.");
        };
        if (this.subdivision != fD.beI && (this.mode == cC.beI || usesMarkers())) {
            throw Arguments.invalid("Choose a note grid division when using a subdivision.");
        }
    }

    void checkSources(List<Pb> selected) {
        if (usesMarkers() && selected.stream().anyMatch(clip -> !(clip instanceof DyF))) {
            throw Arguments.invalid("Choose audio clips for beat-marker or onset slicing.");
        }
    }

    void apply(CmH document, List<Pb> selected) {
        var context = document.PqZ().DYQ();
        if (context == null) throw new RequestError("slice_unavailable", "Bitwig has no Arranger edit context.");
        var editor = PuF.qJX();
        var timeline = editor.Gef(context);
        var visited = new eUP();
        for (Pb clip : selected) {
            editor.beI(clip, mode, subdivision, context, timeline, visited, 1.0);
        }
    }

    double[] eventCuts(CmH document, poA event) {
        var context = document.PqZ().DYQ();
        if (context == null) throw new RequestError("slice_unavailable", "Bitwig has no audio edit context.");
        // Both the input position and the returned cuts use the clip's content timeline.
        return uVS.UIe().beI(event, mode, subdivision, context, event.ie(), 0.0, 1.0);
    }

    private boolean usesMarkers() {
        return mode == cC.Bqk || mode == cC.ymo;
    }
}

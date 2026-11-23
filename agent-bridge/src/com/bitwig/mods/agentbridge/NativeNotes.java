package com.bitwig.mods.agentbridge;

import bitwig.obf.B1; // one native note lane
import bitwig.obf.c1N; // native instrument note
import bitwig.obf.lgA; // clip's per-channel, per-key timeline
import com.bitwig.extension.api.project.timeline.InstrumentNote;
import com.bitwig.flt.document.api.document.ApiObject;

import java.util.List;

/** Reuses the native event when moving a note so its expressions and operators move with it. */
record NativeNotes(c1N event, B1 source) {
    static NativeNotes of(InstrumentNote note) {
        if (note instanceof ApiObject wrapper && wrapper.getTarget() instanceof c1N event) {
            B1 source = event.Xit();
            if (source != null) return new NativeNotes(event, source);
        }
        throw new RequestError("note_unavailable", "Bitwig did not return an editable note lane.");
    }

    lgA timeline() { return source.ckt(); } // the source lane's polyphonic timeline

    void detach() { source.sCA(List.of(event)); } // remove only this event from its key lane

    void insert(lgA timeline, int channel, int key) {
        B1 target = timeline.byf(channel, key, true); // find or make the actual playback lane
        target.sCA(event, target.sCA(event.ie(), false)); // insert at the index for the event's new time
    }
}

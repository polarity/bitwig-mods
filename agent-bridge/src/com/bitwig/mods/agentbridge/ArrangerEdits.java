package com.bitwig.mods.agentbridge;

import bitwig.obf.Pb; // native arranger clip
import bitwig.obf.PiT; // native track
import bitwig.obf.TKq; // arranger event
import bitwig.obf.gZu; // timeline event
import bitwig.obf.v3r; // arranger lane
import com.bitwig.extension.api.project.timeline.Clip;
import com.bitwig.extension.api.project.track.Track;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.core.master.CmH;

import java.util.HashMap;

/** Bitwig's native operations for audio and note clips on the arrangement timeline. */
final class ArrangerEdits {
    private ArrangerEdits() {}

    static Pb clip(Clip clip) {
        if (clip instanceof ApiObject wrapper && wrapper.getTarget() instanceof Pb nativeClip) {
            return nativeClip;
        }
        throw Arguments.invalid("Choose an Arranger note or audio clip.");
    }

    static v3r lane(Track track) {
        return trackModel(track).ZNA().DYQ(); // track contents, then its arranger lane
    }

    static PiT trackModel(Track track) {
        if (track instanceof ApiObject wrapper && wrapper.getTarget() instanceof PiT model) return model;
        throw Arguments.invalid("Choose a track with an Arranger lane.");
    }

    static void move(CmH document, Clip event, Track source, Track destination, double start) {
        Pb clip = clip(event);
        PiT from = trackModel(source);
        PiT to = trackModel(destination);
        var context = document.PqZ().DYQ(); // document's edit context
        from.ZNA().DYQ().beI((gZu) clip, false); // detach, preserving the clip and its contents
        event.setTime(start);
        if (from != to) {
            clip.beI(from.ZNA(), to.ZNA(), null, true, new HashMap<>(), false); // transfer clip-owned content
        }
        to.ZNA().DYQ().beI((gZu) clip, context);
    }

    static void trim(CmH document, Clip event, Track track, double start, double end) {
        Pb clip = clip(event);
        v3r lane = lane(track);
        var context = document.PqZ().DYQ();
        double previousStart = clip.ie();
        double previousEnd = clip.oiY();
        lane.beI((gZu) clip, false);
        if (end < previousEnd) {
            clip.wGt(end);
            clip.Gef(lane, context); // finish the native right-edge trim
        }
        if (start > previousStart) {
            clip.beI(start, true, context);
            clip.beI(lane, context); // finish the native left-edge trim and its playback offset
        }
        lane.beI((gZu) clip, context);
    }

    static TKq split(CmH document, Clip event, Track track, double at) {
        TKq[] right = {null};
        lane(track).beI(clip(event), at, document.PqZ().DYQ(),
                (left, part) -> right[0] = (TKq) part);
        if (right[0] == null) {
            throw new RequestError("split_unconfirmed", "Bitwig did not split the clip at that position.");
        }
        return right[0];
    }
}

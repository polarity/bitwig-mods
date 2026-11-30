package com.bitwig.mods.agentbridge;

import bitwig.obf.BVS; // native clip content in a launcher slot
import bitwig.obf.Pb; // native audio or note clip
import bitwig.obf.bYY; // native launcher clip slot
import bitwig.obf.eIn; // native automation lane
import bitwig.obf.eOj; // native automation clip
import bitwig.obf.gZu; // native timeline event
import bitwig.obf.Mdz; // native clip paste mode
import bitwig.obf.zlu; // native clip clipboard payload
import com.bitwig.extension.api.project.timeline.Clip;
import com.bitwig.extension.api.project.track.Track;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.document.core.master.ZY; // optional Launcher copy context
import com.bitwig.flt.document.core.master.blr; // native Launcher clip copy

import java.util.ArrayList;
import java.util.List;

/** Native clip copy and deletion in the Arranger and Launcher. */
final class ClipLifecycle {
    private ClipLifecycle() {}

    static void duplicate(CmH document, Track source, Clip event, Integer sourceScene,
                          Track destination, Integer scene, double beat) {
        var to = ArrangerEdits.trackModel(destination).bV_();
        var context = document.PqZ().DYQ();
        if (scene == null) {
            zlu.beI(ArrangerEdits.clip(event)).beI(to, beat, context, null);
        } else if (sourceScene == null) {
            zlu.beI(ArrangerEdits.clip(event)).beI(to, scene.intValue(), context, (ZY) null);
        } else {
            bYY selected = slot(source, sourceScene);
            blr.beI(List.of(selected), selected, null, to, scene, Mdz.Gef, true, context, (ZY) null);
        }
    }

    static void checkAutomationVacant(Track track, Integer scene, double start, double length) {
        for (eIn lane : automationLanes(track)) {
            if (scene != null) {
                var slot = lane.SQL().unz(scene);
                if (slot != null && slot.beI() != null) throw occupiedAutomation();
            } else {
                for (Object event : lane.tWW().beI()) {
                    if (event instanceof eOj clip && clip.ie() < start + length && clip.oiY() > start) {
                        throw occupiedAutomation();
                    }
                }
            }
        }
    }

    private static RequestError occupiedAutomation() {
        return new RequestError("clip_overlap", "The destination already contains an automation clip.");
    }

    static void updateTiming(Track track, Clip event, Integer scene, Runnable edit) {
        var clip = ArrangerEdits.clip(event);
        var automation = associatedAutomation(track, clip, scene);
        edit.run();
        for (var item : automation) {
            if (item.clip().oiY() != clip.oiY()) item.clip().wGt(clip.oiY());
            item.clip().Gef(clip);
        }
    }

    static void delete(Track track, Clip event, Integer scene) {
        var clip = ArrangerEdits.clip(event);
        var automation = associatedAutomation(track, clip, scene);
        if (scene == null) {
            ArrangerEdits.lane(track).beI((gZu) clip, true);
        } else {
            slot(track, scene).Gef((BVS) null);
        }
        for (var item : automation) {
            if (scene == null) item.lane().tWW().beI((gZu) item.clip(), true);
            else item.lane().SQL().unz(scene).Gef((BVS) null);
        }
    }

    private record AssociatedAutomation(eIn lane, eOj clip) {}

    private static List<AssociatedAutomation> associatedAutomation(Track track, Pb source, Integer scene) {
        var result = new ArrayList<AssociatedAutomation>();
        for (eIn lane : automationLanes(track)) {
            if (scene != null) {
                var slot = lane.SQL().unz(scene);
                if (slot != null && slot.beI() instanceof eOj clip) result.add(new AssociatedAutomation(lane, clip));
            } else {
                for (Object item : lane.tWW().beI()) {
                    if (item instanceof eOj clip && clip.qVz() == source) result.add(new AssociatedAutomation(lane, clip));
                }
            }
        }
        return result;
    }

    private static List<eIn> automationLanes(Track track) {
        var automation = ArrangerEdits.trackModel(track).cHZ();
        var result = new ArrayList<eIn>();
        if (automation != null) {
            for (Object item : automation.tWW().toList()) if (item instanceof eIn lane) result.add(lane);
        }
        return result;
    }

    private static bYY slot(Track track, int scene) {
        if (track.clipSlot(scene) instanceof ApiObject wrapper && wrapper.getTarget() instanceof bYY slot) {
            return slot;
        }
        throw Arguments.invalid("Choose a native Launcher clip slot.");
    }
}

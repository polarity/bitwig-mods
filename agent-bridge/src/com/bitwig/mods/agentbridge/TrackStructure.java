package com.bitwig.mods.agentbridge;

import bitwig.obf.PiT; // native mixer track
import com.bitwig.base.async.Pv;
import com.bitwig.extension.api.project.track.TrackOrTrackGroup;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.document.core.master.GJy; // native track group
import com.bitwig.flt.document.core.master.qxz; // native track deletion with plug-in state capture
import com.bitwig.flt.document.core.master.sJU; // native track or group

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

final class TrackStructure {
    private TrackStructure() {}

    static sJU model(TrackOrTrackGroup channel) {
        return (sJU) ((ApiObject) channel).getTarget();
    }

    static List<?> siblings(GJy group, boolean effect) {
        return effect ? group.iUU() : group.xDy();
    }

    static void move(sJU track, GJy destination, boolean effect, int index) {
        GJy source = track.QJW();
        if (source != destination) {
            destination.beI(source, List.of(track), effect ? destination.qaW() : index,
                    effect ? index : destination.IDq()); // move between track groups
            return;
        }
        List<?> order = List.copyOf(siblings(source, effect));
        int current = order.indexOf(track);
        if (current == index) return;
        int insertion = current < index ? index + 1 : index;
        // Bitwig's track-header reorder operations take a gap in the original order.
        if (effect) source.beI(List.of((PiT) track), insertion, order);
        else source.beI(List.of(track), insertion, order, null);
    }

    static void keepChildren(GJy group) {
        GJy parent = group.QJW();
        var children = new ArrayList<>(group.xDy());
        children.addAll(group.iUU());
        if (!children.isEmpty()) {
            // Use the same destinations as Bitwig's Ungroup action.
            parent.beI(group, children, parent.xDy().indexOf(group), parent.IDq());
        }
    }

    static CompletableFuture<Object> delete(CmH document, sJU track, String trackId) {
        var result = new CompletableFuture<Object>();
        GJy parent = track.QJW();
        qxz.beI(document, List.of(track), new Pv() {
            @Override public void taskCompleted() {
                if (parent.xDy().contains(track) || parent.iUU().contains(track)) {
                    result.completeExceptionally(new RequestError("delete_unconfirmed",
                            "Bitwig kept the track in the project."));
                } else {
                    result.complete(ProjectAccess.fields("deleted", true, "track_id", trackId));
                }
            }

            @Override public void beI(Exception failure) { result.completeExceptionally(failure); }
        });
        return result;
    }
}

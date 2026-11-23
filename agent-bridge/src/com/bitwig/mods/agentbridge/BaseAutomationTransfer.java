package com.bitwig.mods.agentbridge;

import bitwig.obf.BrN; // automation point timeline
import bitwig.obf.ENH; // shared automation clip content
import bitwig.obf.eIn; // persistent parameter lane
import bitwig.obf.eOj; // automation clip
import bitwig.obf.g13; // continuous automation point
import bitwig.obf.gZu; // timeline event
import com.bitwig.ramona.core.tjc; // native document model copier

import java.util.IdentityHashMap;
import java.util.List;

/** Copies a native automation lane to a bipolar base Macro, retaining clip geometry and aliases. */
final class BaseAutomationTransfer {
    private final eIn source;
    private final List<NativeAutomation.AutomationClip> clips;
    private final RelativeRouting.BaseScale scale;

    BaseAutomationTransfer(eIn source, List<NativeAutomation.AutomationClip> clips, RelativeRouting.BaseScale scale) {
        this.source = source;
        this.clips = clips;
        this.scale = scale;
        validate(source.tWW().Fhl());
        for (var clip : clips) validate(clip.event().mEL());
    }

    private void validate(BrN points) {
        for (Object item : points.beI()) {
            if (!(item instanceof g13 point) || !Double.isFinite(point.beI())
                    || scale.raw(point.beI()) < -1 - 1e-9 || scale.raw(point.beI()) > 1 + 1e-9) {
                throw new RequestError("relative_route_conflict",
                        "This absolute lane has points outside the continuous base Macro range.");
            }
        }
    }

    void copyTo(eIn base) {
        var contentCopies = new IdentityHashMap<ENH, ENH>();
        for (var item : clips) {
            eOj original = item.event();
            ENH content = contentCopies.computeIfAbsent(original.yy(), from -> {
                ENH copy = ENH.beI(base.qGB());
                copyPoints(original.mEL(), copy.np2());
                return copy;
            });
            // The native copy retains loop geometry, position, playback offset and clip settings.
            eOj copy = (eOj) tjc.beI().Gef(original);
            copy.beI(content);
            if (item.scene() == null) {
                var arranger = base.tWW();
                arranger.beI((gZu) copy, arranger.sCA(copy.ie(), false));
            } else {
                base.SQL().MgQ(item.scene()).beI(copy);
            }
        }
        copyPoints(source.tWW().Fhl(), base.tWW().Fhl());
    }

    private void copyPoints(BrN from, BrN to) {
        for (Object item : from.beI()) {
            g13 original = (g13) item;
            g13 copy = original.scr();
            copy.iMb(scale.raw(original.beI()));
            to.beI((gZu) copy, to.sCA(copy.ie(), false));
        }
    }
}

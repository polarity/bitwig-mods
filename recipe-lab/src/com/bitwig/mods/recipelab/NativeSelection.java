package com.bitwig.mods.recipelab;

import bitwig.obf.Pb; // Arranger/Launcher clip.
import bitwig.obf.PiT; // Track.
import bitwig.obf.YLc; // Timeline selection model.
import bitwig.obf.aCZ; // Project window view.
import bitwig.obf.spA; // Arranger clip lane.
import bitwig.obf.GRp; // Native selection contract.
import bitwig.obf.hmr; // Explicit timeline range and selected lanes.
import com.bitwig.flt.document.core.master.CmH;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.ArrayList;

/** Window-local source selection; the native model survives focus entering our custom widget. */
final class NativeSelection {
    record Source(CmH project, PiT track, RecipePlan.Span range, String kind, int clips) {
        String label() { return track.aH_(); }
    }
    // Weak: the last Arranger selection survives focus moving into the panel, but a closed
    // project is not kept alive by a hidden or idle panel.
    private WeakReference<CmH> cachedProject = new WeakReference<>(null);
    private WeakReference<GRp> cachedSelection = new WeakReference<>(null);

    Source read(aCZ window) {
        CmH project = window.cdX() instanceof CmH value ? value : null;
        if (project != cachedProject.get()) { cachedProject = new WeakReference<>(project); cachedSelection = new WeakReference<>(null); }
        if (project == null) throw new IllegalArgumentException("Open a project first.");
        var context = window.ROS();
        if (context != null && (context.unz() instanceof YLc || context.unz() instanceof hmr) && context.unz() != cachedSelection.get())
            cachedSelection = new WeakReference<>(context.unz());
        GRp observed = cachedSelection.get();
        if (observed == null) throw new IllegalArgumentException("Select an Arranger clip or time range.");
        // Verify the source is this document's Arranger, never its Launcher or note editor.
        var arranger = project.PqZ().DYQ();
        if (arranger == null || arranger.XUO() == null)
            throw new IllegalArgumentException("Select a source in the Arranger.");
        YLc clipsSelection = arranger.XUO();
        boolean time = observed instanceof hmr;
        String kind;
        double start = 0, end = 0;
        if (observed instanceof hmr range) {
            if (clipsSelection.S1Z() != range) throw new IllegalArgumentException("Select a time range in the Arranger.");
            var handler = range.S1Z();
            if (handler == null) throw new IllegalArgumentException("Select an Arranger time range.");
            kind = handler.Gef();
            start = range.scr(); end = range.ZRB();
        } else {
            if (clipsSelection != observed) throw new IllegalArgumentException("Select a source in the Arranger.");
            var handler = clipsSelection.Wtv();
            if (handler == null) throw new IllegalArgumentException("Select an Arranger clip or time range.");
            kind = handler.Gef();
        }
        if (time && !"arranger_clip_time_selection".equals(kind)) throw new IllegalArgumentException("Select a time range on a clip lane.");
        if (!time && !"arranger_clip".equals(kind)) throw new IllegalArgumentException("Select clips or use the Arranger Time tool.");
        List<?> selected = observed.MgQ();
        PiT track = null;
        int clips = 0;
        var spans = new ArrayList<RecipePlan.Span>();
        for (Object item : selected) {
            PiT owner;
            if (!time && item instanceof Pb clip) {
                owner = clip.daO();
                spans.add(new RecipePlan.Span(clip.ie(), clip.oiY()));
                clips++;
            } else if (time && item instanceof spA lane && lane.HGy() instanceof PiT source) owner = source;
            else throw new IllegalArgumentException("Unsupported or mixed selection.");
            if (owner == null || track != null && owner != track) throw new IllegalArgumentException("Select one source track.");
            track = owner;
        }
        if (track == null) throw new IllegalArgumentException("Select an Arranger source track.");
        RecipePlan.Span range = time ? new RecipePlan.Span(start, end) : RecipePlan.contiguous(spans);
        return new Source(project, track, range, time ? "TIME RANGE" : "CLIP SELECTION", clips);
    }
}

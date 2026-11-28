package com.bitwig.mods.multibuseq;

import bitwig.obf.aBW; // project view in a Bitwig window
import bitwig.obf.aDr; // opens a dialog in its own native window
import bitwig.obf.dve; // native widget
import bml.actions.ActionContext;
import bml.api.Bml;
import com.bitwig.flt.document.core.master.g2L; // project document
import java.util.Map;
import java.util.WeakHashMap;

public final class MultiBusEq {
    static final Bml.Mod MOD = Bml.mod("multi-bus-eq");
    private static final Map<aBW, EqWindow> OPEN = new WeakHashMap<>();
    static void show(ActionContext context) {
        show(window(context));
    }
    static void show(aBW window) {
        try {
            if (window == null || !(window.mtS() instanceof g2L project)) return;
            EqWindow old = OPEN.get(window);
            if (old != null && old.Pfd()) {
                var handle = old.ACD().IwV(); // platform-independent native titled-window handle
                handle.TtY(); // bring to front
                handle.eLY(); // activate
                return;
            }
            if (old != null) old.iy_();
            EqWindow view = new EqWindow(window, project);
            OPEN.put(window, view);
            view.cfM(window, aDr.cfM); // always float; no changes to Bitwig's panel layout
        } catch (RuntimeException | LinkageError failure) { MOD.log("Could not open Multi Bus EQ", failure); }
    }
    private static aBW window(ActionContext context) {
        if (!(context.widget() instanceof dve widget)) return null;
        if (widget instanceof aBW window) return window;
        if (widget.TMF(aBW.class) instanceof aBW window) return window;
        Object child = widget.lYc(aBW.class).findFirst().orElse(null);
        return child instanceof aBW window ? window : null;
    }
    static void closed(EqWindow window) { OPEN.remove(window.owner, window); }
}

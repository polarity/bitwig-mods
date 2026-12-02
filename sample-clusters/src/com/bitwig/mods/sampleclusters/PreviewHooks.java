package com.bitwig.mods.sampleclusters;

import bitwig.obf.syF; // scheduled cue load
import bitwig.obf.tpA; // cue timer
import bml.api.At;
import bml.api.Hook;
import bml.browser.Panel;
import com.bitwig.flt.document.core.master.file_preview.bNN;
import java.io.File;

public final class PreviewHooks {
    private static final ThreadLocal<Boolean> IMMEDIATE = new ThreadLocal<>();

    private PreviewHooks() {}

    static boolean preview(Panel panel, File file) {
        IMMEDIATE.set(true);
        try {
            return panel.preview(file);
        } finally {
            IMMEDIATE.remove();
        }
    }

    @Hook(id = "immediate-cue-load", target = bNN.class, method = "Gef(Ljava/lang/String;Z)V",
            at = At.REPLACE_CALL, callOwner = tpA.class, call = "beI(LsyF;)V", occurrence = 1)
    public static void loadCue(tpA timer, syF task) {
        if (IMMEDIATE.get() == null) {
            timer.beI(task);
            return;
        }
        timer.Gef(); // Cancel a pending delayed cue before running the native load.
        task.sCA();
    }
}

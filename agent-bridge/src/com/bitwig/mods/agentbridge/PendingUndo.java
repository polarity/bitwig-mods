package com.bitwig.mods.agentbridge;

import bitwig.obf.dgR; // native document undo manager
import bitwig.obf.dhb; // one native undo step

/** Cancels changes still in Bitwig's in-memory undo step. */
final class PendingUndo {
    private final dgR manager;
    private final dhb step;

    PendingUndo(dgR manager) {
        this.manager = manager;
        step = manager.y3f();
        if (step == null) throw new RequestError("bitwig_busy", "Bitwig did not open a pending Undo step.");
    }

    void cancel() {
        // Use the same inverse-change path as Bitwig's native transaction validation.
        while (step.LYs()) {
            step.BCC();
            manager.jTs();
        }
        // Bitwig's inverse path clears the changes but leaves its "has ever changed"
        // flag set. Reset it before closing the group so Undo and Redo stay intact.
        // A direct field reference lets Patchbay remap the flag across Bitwig builds.
        step.iMb = true;
    }
}

package com.bitwig.mods.recipelab;

import java.util.List;

/** Freeze the affected source, independent of later UI selection changes. */
record PreparationGuard(List<String> clips, List<?> devices) {
    PreparationGuard { clips = List.copyOf(clips); devices = List.copyOf(devices); }

    void verify(List<String> currentClips, List<?> currentDevices) {
        if (!clips.equals(currentClips))
            throw new IllegalStateException("Source clips changed while preparing Sweep; disabled Filter+ retained. Use Undo.");
        if (devices.size() != currentDevices.size()) changedChain();
        for (int i = 0; i < devices.size(); i++) if (devices.get(i) != currentDevices.get(i)) changedChain();
    }

    private static void changedChain() {
        throw new IllegalStateException("Source device chain changed while preparing Sweep; inspect Undo.");
    }
}

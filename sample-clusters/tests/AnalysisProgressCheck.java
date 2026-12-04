package com.bitwig.mods.sampleclusters;

/** Phase boundaries and cache reuse must not look like a restarted full-library scan. */
public final class AnalysisProgressCheck {
    public static void main(String[] args) {
        var tracker = new ScanProgress.Tracker();
        var restored = tracker.update("PROGRESS\tCACHED\tAUDIO\t139794", 1_000_000_000L);
        check(restored.label().contains("1/2 Audio analysis"), "first phase is named");
        check(restored.label().contains("139794 reused") && restored.label().contains("complete"), "saved full-file work is complete");
        check(restored.label().contains("Loop analysis follows"), "additional phase is disclosed");
        var loops = tracker.update("PROGRESS\tNATIVE\t0\t34496\tLOOPS\t448", 2_000_000_000L);
        check(loops.label().contains("2/2 Loop analysis (all categories)") && loops.label().contains("448 reused"), "resumed loop stage shows its saved results");
        check(!loops.label().contains("Loop analysis follows"), "second phase is the last phase");
        var timed = tracker.update("PROGRESS\tNATIVE\t32\t34496\tLOOPS\t448", 4_000_000_000L);
        check(timed.label().contains("left in this phase"), "ETA is explicitly scoped to the current phase");
        var changed = tracker.update("PROGRESS\tNATIVE\t1\t10\tAUDIO\t20", 5_000_000_000L);
        check(!changed.label().contains(" left"), "changing phase resets its ETA clock");
        var complete = tracker.update("PROGRESS\tCACHED\tLOOPS\t34944", 6_000_000_000L);
        check(complete.label().contains("34944 reused") && complete.fraction() == 1, "fully cached stage is complete");
        System.out.println("ANALYSIS_PROGRESS_CHECK_OK");
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}

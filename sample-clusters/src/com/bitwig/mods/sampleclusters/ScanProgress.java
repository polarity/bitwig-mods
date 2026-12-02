package com.bitwig.mods.sampleclusters;

import java.util.concurrent.TimeUnit;

record ScanProgress(String label, double fraction) {
    static final class Tracker {
        private long processingStarted;

        ScanProgress update(String line, long now) {
            String[] fields = line.split("\t");
            return switch (fields[1]) {
                case "DISCOVER" -> new ScanProgress("Finding files… " + fields[2] + " found", -1);
                case "PROCESS" -> processing(fields, now);
                case "SAVE" -> new ScanProgress("Saving index…", 1);
                case "NATIVE" -> nativeAnalysis(fields, now);
                default -> throw new IllegalArgumentException("Invalid scan progress");
            };
        }

        private ScanProgress nativeAnalysis(String[] fields, long now) {
            var progress = processing(new String[]{"PROGRESS", "PROCESS", fields[2], fields[3], fields[2], fields[3]}, now);
            return new ScanProgress("Audio analysis · " + progress.label(), progress.fraction());
        }

        private ScanProgress processing(String[] fields, long now) {
            long done = Long.parseLong(fields[2]), total = Long.parseLong(fields[3]);
            long workDone = Long.parseLong(fields[4]), workTotal = Long.parseLong(fields[5]);
            if (done == 0) processingStarted = now;
            double fraction = workTotal == 0 ? 1 : (double) workDone / workTotal;
            String label = done + " / " + total + " files";
            long elapsed = now - processingStarted;
            if (workDone > 0 && workDone < workTotal && elapsed >= TimeUnit.SECONDS.toNanos(1)) {
                double seconds = elapsed / 1e9 * (workTotal - workDone) / workDone;
                label += " · ~" + duration(Math.round(seconds)) + " left";
            }
            return new ScanProgress(label, fraction);
        }

        private static String duration(long seconds) {
            if (seconds < 60) return Math.max(1, seconds) + " s";
            long minutes = Math.round(seconds / 60.0);
            return minutes < 60 ? minutes + " min" : (minutes / 60) + " h " + (minutes % 60) + " min";
        }
    }
}

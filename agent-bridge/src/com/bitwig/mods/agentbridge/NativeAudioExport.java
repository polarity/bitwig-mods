package com.bitwig.mods.agentbridge;

import bitwig.obf.PiT; // native render source
import bitwig.obf.lKW; // Bitwig's Export Audio job
import bitwig.obf.rll; // native render settings
import bitwig.obf.vT; // render tap point
import bitwig.obf.yvd; // WAV bit depth
import com.bitwig.flt.document.core.master.CmH;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

final class NativeAudioExport {
    private static final Set<Integer> SAMPLE_RATES = Set.of(44100, 48000, 88200, 96000);
    private static final int HISTORY_SIZE = 32;
    private static final LinkedHashMap<String, Job> JOBS = new LinkedHashMap<>();
    // Analysis renders live next to the saved project, hidden from Bitwig's browser by the dot prefix.
    static final String ANALYSIS_PREFIX = ".agent-bridge-mix-";
    // Builds up to 0.1.0-dev.64 rendered analyses into java.io.tmpdir with this prefix.
    private static final String LEGACY_PREFIX = "agent-bridge-mix-";
    private static final long MEGABYTE = 1024 * 1024;
    private static final long SPACE_RESERVE = 16 * MEGABYTE;
    private static final int CLEANUP_ATTEMPTS = 40;
    private static final long CLEANUP_PAUSE_MS = 250;
    // Analysis folders whose job still reads or removes them; sweeps leave these alone.
    private static final Set<Path> LIVE = new HashSet<>();
    private static Job active;

    private NativeAudioExport() {}

    record Source(PiT track, String id, String name) {}
    private record Output(Path path, String trackId, String trackName) {}

    static Object start(CmH document, String mode, double start, double end, List<Source> sources, Arguments args) {
        int sampleRate = args.integer("sample_rate", 44100, 96000, 48000);
        if (!SAMPLE_RATES.contains(sampleRate)) {
            throw Arguments.invalid("sample_rate must be 44100, 48000, 88200 or 96000.");
        }
        int bits = args.integer("bit_depth", 16, 32, 24);
        yvd depth = switch (bits) {
            case 16 -> yvd.beI;
            case 24 -> yvd.Gef;
            case 32 -> yvd.sCA;
            default -> throw Arguments.invalid("bit_depth must be 16, 24 or 32 (float).");
        };
        Path directory;
        try {
            directory = Path.of(args.string("output_dir")).normalize();
        } catch (InvalidPathException failure) {
            throw Arguments.invalid("Invalid export directory.");
        }
        if (!directory.isAbsolute() || directory.getParent() == null || !Files.isDirectory(directory.getParent())) {
            throw Arguments.invalid("Use an absolute output_dir with an existing parent directory.");
        }
        return launch(document, mode, start, end, sources, sampleRate, bits, depth, directory, null);
    }

    static Object analyze(CmH document, String mode, double start, double end, List<Source> sources,
                          AudioAnalysis.Options options) {
        String saved = document.iEE();
        Path folder;
        try {
            folder = saved == null || saved.isBlank() ? null : Path.of(saved).toAbsolutePath().getParent();
        } catch (InvalidPathException failure) {
            folder = null;
        }
        if (folder == null || !Files.isDirectory(folder)) {
            throw new RequestError("export_unavailable", "Save the project before measuring it.");
        }
        if (options != null && options.renderDir() != null) folder = options.renderDir();
        var transport = document.jPe();
        double seconds = Math.max(0, transport.BBg(end) - transport.BBg(start));
        // Stereo 32-bit float at 48 kHz per source, with one second of slack for Bitwig's buffer alignment.
        long frames = (long) Math.ceil(seconds * WaveLevels.SAMPLE_RATE) + WaveLevels.SAMPLE_RATE;
        long needed = sources.size() * (frames * 2 * Float.BYTES + 4096) + SPACE_RESERVE;
        return launch(document, mode, start, end, sources, WaveLevels.SAMPLE_RATE, 32, yvd.sCA, null,
                new Scratch(folder, needed, options));
    }

    /** Removes analysis folders that a crash or an older bridge build left in the system temp directory. */
    static void sweepSystemTemp() {
        try {
            sweep(Path.of(System.getProperty("java.io.tmpdir")), LEGACY_PREFIX);
        } catch (RuntimeException failure) {
            AgentBridge.MOD.log("could not sweep old mix analysis folders", failure);
        }
    }

    private record Scratch(Path folder, long neededBytes, AudioAnalysis.Options options) {}

    private static Object launch(CmH document, String mode, double start, double end, List<Source> sources,
                                 int sampleRate, int bits, yvd depth, Path outputDirectory, Scratch scratch) {
        String reason = document.RiZ(); // Bitwig's render preflight
        if (reason != null) throw new RequestError("export_unavailable", reason);
        if (!document.U3g()) throw new RequestError("export_unavailable", "Audio export is unavailable in this Bitwig session.");
        var settings = rll.beI(vT.sCA); // Post Fader
        var format = settings.kwH();
        format.JTf(true); // WAV
        format.beI(depth);
        format.beI(sampleRate);
        String[] prefixes = new String[sources.size()];
        Job job;
        synchronized (JOBS) {
            if (active != null) throw new RequestError("bitwig_busy", "An export is already running.");
            boolean analyze = scratch != null;
            Path directory;
            if (analyze) {
                sweep(scratch.folder(), ANALYSIS_PREFIX);
                sweepSystemTemp();
                long free = usableSpace(scratch.folder());
                if (free >= 0 && free < scratch.neededBytes()) {
                    throw new RequestError("insufficient_space", spaceMessage(scratch.folder(), free, scratch.neededBytes())
                            + " Free space on that drive, or measure a shorter range or fewer tracks.");
                }
            }
            try {
                directory = analyze ? Files.createTempDirectory(scratch.folder(), ANALYSIS_PREFIX)
                        : Files.createDirectory(outputDirectory);
            } catch (FileAlreadyExistsException failure) {
                throw new RequestError("path_exists", "Choose a new export directory.");
            } catch (IOException failure) {
                String detail = failure.getMessage();
                if (analyze) {
                    long free = usableSpace(scratch.folder());
                    if (free >= 0 && free < scratch.neededBytes()) {
                        detail = spaceMessage(scratch.folder(), free, scratch.neededBytes());
                    }
                }
                throw new RequestError("export_io", "Could not create the "
                        + (analyze ? "analysis" : "export") + " directory. " + detail);
            }
            if (analyze) {
                LIVE.add(directory);
                try {
                    Files.setAttribute(directory, "dos:hidden", true, LinkOption.NOFOLLOW_LINKS);
                } catch (IOException | UnsupportedOperationException | IllegalArgumentException ignored) {
                    // The dot prefix still hides the folder on other file systems.
                }
            }
            var outputs = new ArrayList<Output>();
            for (int index = 0; index < sources.size(); index++) {
                Source source = sources.get(index);
                String name = mode.equals("mixdown") ? "Mixdown" : stemName(index, source.name());
                prefixes[index] = directory.resolve(name).toString();
                outputs.add(new Output(directory.resolve(name + ".wav"), source.id(), source.name()));
            }
            job = new Job(mode, start, end, sampleRate, bits, List.copyOf(outputs), analyze ? directory : null,
                    analyze ? scratch.neededBytes() : 0, analyze ? scratch.options() : null);
            JOBS.put(job.id, job);
            if (JOBS.size() > HISTORY_SIZE) {
                var expired = JOBS.values().iterator();
                while (expired.hasNext()) {
                    Job candidate = expired.next();
                    if (!candidate.status.equals("running") && !candidate.status.equals("analyzing")) {
                        expired.remove();
                        break;
                    }
                }
            }
            active = job;
        }
        try {
            var nativeJob = new ExportJob(document, sources.stream().map(Source::track).toList(), prefixes, job);
            nativeJob.Gef(settings);
        } catch (Throwable failure) {
            job.finish(false, "Could not start Bitwig's export. " + failure.getMessage());
            AgentBridge.MOD.log("could not start audio export", failure);
        }
        return job.snapshot();
    }

    static Object status(Arguments args, boolean analysis) {
        String field = analysis ? "analysis_id" : "export_id";
        args.only(field);
        String id = args.string(field);
        synchronized (JOBS) {
            Job job = JOBS.get(id);
            if (job == null || job.isAnalysis() != analysis) {
                throw ProjectAccess.missing(analysis ? "analysis" : "export", id);
            }
            return job.snapshot();
        }
    }

    private static long usableSpace(Path folder) {
        try {
            return Files.getFileStore(folder).getUsableSpace();
        } catch (IOException | RuntimeException failure) {
            return -1;
        }
    }

    private static String spaceMessage(Path folder, long free, long needed) {
        return String.format(Locale.ROOT, "Not enough free space in %s: the measurement needs about %d MB, %d MB are free.",
                folder, Math.ceilDiv(needed, MEGABYTE), free / MEGABYTE);
    }

    /** Deletes stale analysis folders directly inside {@code parent} whose name starts with {@code prefix}. */
    private static void sweep(Path parent, String prefix) {
        if (parent == null || !Files.isDirectory(parent)) return;
        var stale = new ArrayList<Path>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(parent, prefix + "*")) {
            for (Path entry : entries) {
                if (!entry.getFileName().toString().startsWith(prefix)) continue;
                if (!Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) continue;
                synchronized (JOBS) {
                    if (LIVE.contains(entry)) continue;
                }
                stale.add(entry);
            }
        } catch (IOException | RuntimeException failure) {
            AgentBridge.MOD.log("could not list old mix analysis folders in " + parent, failure);
            return;
        }
        for (Path entry : stale) {
            try {
                deleteTree(entry);
            } catch (IOException failure) {
                AgentBridge.MOD.log("could not remove old mix analysis folder " + entry, failure);
            }
        }
    }

    /** Deletes a folder and everything in it without following links; tries every entry before failing. */
    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return;
        List<Path> entries;
        try (var walk = Files.walk(root)) {
            entries = walk.sorted(Comparator.reverseOrder()).toList();
        } catch (NoSuchFileException gone) {
            return;
        } catch (UncheckedIOException failure) {
            if (failure.getCause() instanceof NoSuchFileException) return;
            throw failure.getCause();
        }
        IOException first = null;
        for (Path entry : entries) {
            try {
                Files.deleteIfExists(entry);
            } catch (IOException failure) {
                if (first == null) first = failure;
            }
        }
        if (first != null) throw first;
    }

    /**
     * Bitwig's sample analysis opens a fresh render right after the export and holds it
     * briefly, so a file can still be in use when the measurement finishes. Retry, and
     * leave anything still locked to the sweep at the next measurement.
     */
    private static void removeScratch(Path directory) {
        IOException last = null;
        for (int attempt = 0; attempt < CLEANUP_ATTEMPTS; attempt++) {
            try {
                deleteTree(directory);
                return;
            } catch (IOException failure) {
                last = failure;
            }
            try {
                Thread.sleep(CLEANUP_PAUSE_MS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        AgentBridge.MOD.log("could not remove temporary mix analysis folder " + directory
                + "; the next measurement removes it", last);
    }

    private static long folderBytes(Path directory) {
        try (var walk = Files.walk(directory)) {
            return walk.filter(Files::isRegularFile).mapToLong(path -> {
                try {
                    return Files.size(path);
                } catch (IOException failure) {
                    return 0;
                }
            }).sum();
        } catch (IOException | RuntimeException failure) {
            return 0;
        }
    }

    private static String stemName(int index, String title) {
        String safe = title.replaceAll("[<>:\"/\\\\|?*\\p{Cntrl}]", "_").strip().replaceFirst("[. ]+$", "");
        if (safe.codePointCount(0, safe.length()) > 80) safe = safe.substring(0, safe.offsetByCodePoints(0, 80));
        return String.format(Locale.ROOT, "%02d - %s", index + 1, safe.isEmpty() ? "Track" : safe);
    }

    private static final class Job {
        final String id = UUID.randomUUID().toString();
        final String mode;
        final double start;
        final double end;
        final int sampleRate;
        final int bits;
        final List<Output> outputs;
        final Path tempDirectory;
        final long neededBytes;
        final AudioAnalysis.Options options;
        String status = "running";
        String message;
        List<Map<String, Object>> measurements;
        Map<String, Object> sidechain;

        Job(String mode, double start, double end, int sampleRate, int bits, List<Output> outputs, Path tempDirectory,
            long neededBytes, AudioAnalysis.Options options) {
            this.options = options;
            this.mode = mode;
            this.start = start;
            this.end = end;
            this.sampleRate = sampleRate;
            this.bits = bits;
            this.outputs = outputs;
            this.tempDirectory = tempDirectory;
            this.neededBytes = neededBytes;
        }

        void finish(boolean successful, String detail) {
            if (successful) {
                try {
                    for (Output output : outputs) {
                        if (!Files.isRegularFile(output.path()) || Files.size(output.path()) <= 44) {
                            throw new IOException("Bitwig did not write " + output.path());
                        }
                    }
                } catch (IOException failure) {
                    successful = false;
                    detail = failure.getMessage();
                }
            }
            String failure = successful ? null
                    : detail == null || detail.isBlank() ? "Bitwig did not complete the export." : detail;
            if (!successful && isAnalysis()) failure = withSpaceNote(failure);
            synchronized (JOBS) {
                if (active != this) return;
                active = null;
                if (!isAnalysis()) {
                    status = successful ? "completed" : "failed";
                    message = failure;
                    return;
                }
                // An analysis reports its final status only after its folder is gone.
                if (successful) status = "analyzing";
            }
            boolean renderCompleted = successful;
            String renderFailure = failure;
            CompletableFuture.runAsync(() -> analyzeOutputs(renderCompleted, renderFailure));
        }

        /** Names the folder and its free space when the drive could not hold the render. */
        private String withSpaceNote(String detail) {
            Path folder = tempDirectory.getParent();
            long free = usableSpace(folder);
            if (free < 0) return detail;
            // The partial render counts as available: it is removed before the status is final.
            long available = free + folderBytes(tempDirectory);
            if (available >= neededBytes && free > SPACE_RESERVE) return detail;
            return detail + " " + spaceMessage(folder, free, neededBytes);
        }

        boolean isAnalysis() {
            return tempDirectory != null;
        }

        private void analyzeOutputs(boolean renderCompleted, String renderFailure) {
            var result = new ArrayList<Map<String, Object>>();
            String error = renderCompleted ? null : renderFailure;
            try {
                if (renderCompleted) {
                    for (Output output : outputs) {
                        var levels = WaveLevels.read(output.path(), AudioAnalysis.sinks(options, output.trackId()));
                        levels.put("track_id", output.trackId());
                        levels.put("track_name", output.trackName());
                        result.add(levels);
                    }
                    if (options != null && options.sidechain() != null) {
                        var report = AudioAnalysis.sidechainReport(options.sidechain(), result);
                        synchronized (JOBS) {
                            sidechain = report;
                        }
                    }
                }
            } catch (Throwable failure) {
                error = withSpaceNote("Could not analyze Bitwig's render. " + failure.getMessage());
            } finally {
                try {
                    removeScratch(tempDirectory);
                } finally {
                    synchronized (JOBS) {
                        LIVE.remove(tempDirectory);
                        if (error == null && result.size() != outputs.size()) {
                            error = "Bitwig's render did not produce a measurement for every track.";
                        }
                        status = error == null ? "completed" : "failed";
                        message = error;
                        measurements = error == null ? List.copyOf(result) : null;
                    }
                }
            }
        }

        Object snapshot() {
            synchronized (JOBS) {
                if (isAnalysis()) {
                    var snapshot = fields("analysis_id", id, "status", status, "message", message, "mode", mode,
                            "start_beat", start, "end_beat", end, "sample_rate", sampleRate,
                            "render_dir", tempDirectory.getParent().toString(), "tracks", measurements);
                    if (sidechain != null && measurements != null) snapshot.put("sidechain", sidechain);
                    return snapshot;
                }
                return fields("export_id", id, "status", status, "message", message, "mode", mode,
                        "start_beat", start, "end_beat", end, "sample_rate", sampleRate, "bit_depth", bits,
                        "files", outputs.stream().map(output -> fields("path", output.path().toString(),
                                "track_id", output.trackId(), "track_name", output.trackName())).toList());
            }
        }
    }

    private static final class ExportJob extends lKW {
        private final Job job;

        ExportJob(CmH document, List<PiT> tracks, String[] prefixes, Job job) {
            super(document, tracks, prefixes, true, job.start, job.end);
            this.job = job;
        }

        @Override public void beI(boolean successful, String detail) {
            try {
                super.beI(successful, detail);
            } finally {
                job.finish(successful, detail);
            }
        }
    }
}

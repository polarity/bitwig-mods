package com.bitwig.mods.agentbridge;

import bitwig.obf.PiT; // native render source
import bitwig.obf.lKW; // Bitwig's Export Audio job
import bitwig.obf.rll; // native render settings
import bitwig.obf.vT; // render tap point
import bitwig.obf.yvd; // WAV bit depth
import com.bitwig.flt.document.core.master.CmH;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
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
        return launch(document, mode, start, end, sources, sampleRate, bits, depth, directory);
    }

    static Object analyze(CmH document, String mode, double start, double end, List<Source> sources) {
        return launch(document, mode, start, end, sources, WaveLevels.SAMPLE_RATE, 32, yvd.sCA, null);
    }

    private static Object launch(CmH document, String mode, double start, double end, List<Source> sources,
                                 int sampleRate, int bits, yvd depth, Path outputDirectory) {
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
            boolean analyze = outputDirectory == null;
            Path directory;
            try {
                directory = analyze ? Files.createTempDirectory("agent-bridge-mix-") : Files.createDirectory(outputDirectory);
            } catch (FileAlreadyExistsException failure) {
                throw new RequestError("path_exists", "Choose a new export directory.");
            } catch (IOException failure) {
                throw new RequestError("export_io", "Could not create the export directory. " + failure.getMessage());
            }
            var outputs = new ArrayList<Output>();
            for (int index = 0; index < sources.size(); index++) {
                Source source = sources.get(index);
                String name = mode.equals("mixdown") ? "Mixdown" : stemName(index, source.name());
                prefixes[index] = directory.resolve(name).toString();
                outputs.add(new Output(directory.resolve(name + ".wav"), source.id(), source.name()));
            }
            job = new Job(mode, start, end, sampleRate, bits, List.copyOf(outputs), analyze ? directory : null);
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
        } catch (Exception failure) {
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
        String status = "running";
        String message;
        List<Map<String, Object>> measurements;

        Job(String mode, double start, double end, int sampleRate, int bits, List<Output> outputs, Path tempDirectory) {
            this.mode = mode;
            this.start = start;
            this.end = end;
            this.sampleRate = sampleRate;
            this.bits = bits;
            this.outputs = outputs;
            this.tempDirectory = tempDirectory;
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
            synchronized (JOBS) {
                if (active != this) return;
                status = successful ? isAnalysis() ? "analyzing" : "completed" : "failed";
                message = successful ? null : detail == null || detail.isBlank() ? "Bitwig did not complete the export." : detail;
                active = null;
            }
            if (isAnalysis()) {
                boolean renderCompleted = successful;
                CompletableFuture.runAsync(() -> analyzeOutputs(renderCompleted));
            }
        }

        boolean isAnalysis() {
            return tempDirectory != null;
        }

        private void analyzeOutputs(boolean renderCompleted) {
            var result = new ArrayList<Map<String, Object>>();
            String error = null;
            try {
                if (renderCompleted) {
                    for (Output output : outputs) {
                        var levels = WaveLevels.read(output.path());
                        levels.put("track_id", output.trackId());
                        levels.put("track_name", output.trackName());
                        result.add(levels);
                    }
                }
            } catch (IOException | RuntimeException failure) {
                error = "Could not analyze Bitwig's render. " + failure.getMessage();
            } finally {
                try {
                    for (Output output : outputs) Files.deleteIfExists(output.path());
                    Files.deleteIfExists(tempDirectory);
                } catch (IOException failure) {
                    AgentBridge.MOD.log("could not remove temporary mix analysis files", failure);
                }
            }
            if (renderCompleted) {
                synchronized (JOBS) {
                    status = error == null ? "completed" : "failed";
                    message = error;
                    measurements = error == null ? List.copyOf(result) : null;
                }
            }
        }

        Object snapshot() {
            synchronized (JOBS) {
                if (isAnalysis()) {
                    return fields("analysis_id", id, "status", status, "message", message, "mode", mode,
                            "start_beat", start, "end_beat", end, "sample_rate", sampleRate, "tracks", measurements);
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

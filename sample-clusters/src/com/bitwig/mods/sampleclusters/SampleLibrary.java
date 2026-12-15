package com.bitwig.mods.sampleclusters;

import bitwig.obf.drf; // Bitwig UI thread
import bml.api.Bml;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.FutureTask;
import java.util.function.Consumer;

final class SampleLibrary {
    record Snapshot(List<Path> folders, Galaxy galaxy, long count, long invalid, long unavailable,
                    Map<Path, SampleFeedback> feedback, boolean needsNativeAnalysis, String analysisState, String analysisPhase,
                    List<Galaxy.Point> points) {
        static final Snapshot EMPTY = new Snapshot(List.of(), Galaxy.EMPTY, 0, 0, 0, Map.of(), false, "idle", "idle", List.of());

        /** The indexed points before corrections, so one correction can be re-applied without reloading the index. */
        Snapshot withFeedback(Path file, SampleFeedback correction) {
            var training = new HashMap<>(feedback);
            if (correction.equals(SampleFeedback.AUTO)) training.remove(file);
            else training.put(file, correction);
            return new Snapshot(folders, Galaxy.analyzed(points, training), count, invalid, unavailable,
                    Map.copyOf(training), needsNativeAnalysis, analysisState, analysisPhase, points);
        }

        boolean paused() { return analysisState.equals("paused"); }
        boolean resumable() { return paused() || analysisState.equals("interrupted"); }

        boolean needsAnalysis() {
            return needsNativeAnalysis || galaxy.analyzed() < count || galaxy.examined() < count || galaxy.pitchesExamined() < count;
        }
    }

    record State(Snapshot snapshot, String status, boolean busy, ScanProgress progress) {
        State(Snapshot snapshot, String status, boolean busy) {
            this(snapshot, status, busy, null);
        }
    }

    private record Result(Snapshot snapshot, String status) {}

    @FunctionalInterface
    private interface Request {
        Result run() throws Exception;
    }

    private static final HexFormat HEX = HexFormat.of();
    private final Bml.Mod mod;
    private final Path indexer;
    private final Path database;
    private final Path dialogJar;
    private final Set<Consumer<State>> listeners = new LinkedHashSet<>();
    private State state = new State(Snapshot.EMPTY, "", false);
    private boolean opened;
    private volatile Process activeAnalysis;
    private volatile Path pauseFile;
    private volatile boolean pauseRequested;

    SampleLibrary(Bml.Mod mod) {
        this.mod = mod;
        Path packaged = mod.resource("indexer");
        indexer = System.getProperty("os.name", "").startsWith("Mac")
                ? packaged.resolveSibling("sample-clusters-indexer") : packaged;
        database = mod.resource("database");
        dialogJar = mod.resource("demo").resolveSibling("helper.jar");
        Runtime.getRuntime().addShutdownHook(Thread.ofPlatform().name("sample-clusters-shutdown").unstarted(this::shutdown));
    }

    Runnable listen(Consumer<State> listener) {
        listeners.add(listener);
        listener.accept(state);
        if (!opened) {
            opened = true;
            request("Loading sample map…", () -> index("snapshot", List.of()), "Could not read the sample index", true);
        }
        return () -> listeners.remove(listener);
    }

    void rescan() {
        if (state.snapshot().folders().isEmpty()) return;
        request("Scanning…", () -> index("scan", List.of()), "Scan failed");
    }

    String scanActionCaption() {
        if (state.busy()) return pauseRequested ? "Pausing…" : activeAnalysis != null ? "Pause" : "Working…";
        if (state.snapshot().analysisState().equals("running")) return "Running…";
        return state.snapshot().resumable() ? "Resume" : "Rescan";
    }

    boolean scanActionEnabled() {
        if (state.busy()) return activeAnalysis != null && !pauseRequested;
        if (state.snapshot().analysisState().equals("running")) return false;
        return state.snapshot().resumable() || !state.snapshot().folders().isEmpty();
    }

    void scanAction() {
        if (!scanActionEnabled()) return;
        if (state.busy()) pause();
        else if (state.snapshot().resumable()) resume();
        else rescan();
    }

    void pause() {
        Path signal = pauseFile;
        if (!state.busy() || activeAnalysis == null || signal == null || pauseRequested) return;
        try {
            Files.writeString(signal, "pause", StandardCharsets.UTF_8);
            pauseRequested = true;
            var progress = state.progress();
            publish(new State(state.snapshot(), "Pausing analysis…", true,
                    progress == null ? null : new ScanProgress("Pausing analysis…", progress.fraction())));
        } catch (IOException error) { mod.log("Could not pause analysis", error); }
    }

    void resume() {
        if (state.busy()) return;
        request("Resuming saved analysis…", () -> index("resume", List.of()), "Could not resume analysis");
    }

    private void shutdown() {
        Process process = activeAnalysis;
        Path signal = pauseFile;
        if (process == null) return;
        try {
            if (signal != null) Files.writeString(signal, pauseRequested ? "pause" : "interrupt", StandardCharsets.UTF_8);
            if (process.waitFor(3, TimeUnit.SECONDS)) return;
        } catch (IOException error) { mod.log("Could not signal analysis shutdown", error); }
        catch (InterruptedException error) { Thread.currentThread().interrupt(); }
        // Fallback only for this library's owned process tree. Committed batches remain durable.
        process.descendants().forEach(child -> { if (child.isAlive()) child.destroyForcibly(); });
        if (process.isAlive()) process.destroyForcibly();
    }

    void correctSample(Path file, SampleFeedback feedback) {
        var current = state.snapshot();
        request("Updating sample feedback…", () -> {
            // Save only; the correction is applied to the loaded map instead of re-reading the whole index.
            var builder = new ProcessBuilder(indexer.toString(), database.toString(), "feedback", "none");
            if (!exchange(builder, feedback.encode(encodePath(file)), null).equals(List.of("FEEDBACK"))) {
                throw new IOException("Invalid sample feedback response");
            }
            return new Result(current.withFeedback(file, feedback), "Sample feedback saved");
        }, "Could not save sample feedback");
    }

    void editFolders() {
        var current = state.snapshot();
        String oldStatus = state.status();
        request("Choose sample folders…", () -> {
            List<String> response = dialog(current.folders());
            if (response.isEmpty()) return new Result(current, oldStatus);
            if (!response.getFirst().equals("APPLY")) throw new IOException("Invalid folder dialog response");
            drf.EO().asyncExec(() -> publish(new State(current, "Scanning…", true)));
            return index("configure", response.subList(1, response.size()));
        }, "Could not update sample folders");
    }

    private void request(String pending, Request request, String failure) {
        request(pending, request, failure, false);
    }

    private void request(String pending, Request request, String failure, boolean upgradeAfterLoad) {
        if (state.busy()) return;
        pauseRequested = false;
        var previous = state.snapshot();
        publish(new State(previous, pending, true));
        Thread.ofPlatform().daemon(true).name("sample-clusters-indexer").start(() -> {
            State next;
            try {
                var result = request.run();
                next = new State(result.snapshot(), result.status(), false);
            } catch (Exception error) {
                if (error instanceof InterruptedException) Thread.currentThread().interrupt();
                mod.log(failure + ": " + error);
                try {
                    var recovered = index("snapshot", List.of());
                    next = new State(recovered.snapshot(), failure + " · " + recovered.status(), false);
                } catch (Exception recoveryError) {
                    mod.log("Could not reload saved analysis state", recoveryError);
                    next = new State(previous, failure, false);
                }
            }
            State completed = next;
            drf.EO().asyncExec(() -> {
                publish(completed);
                var snapshot = completed.snapshot();
                if (upgradeAfterLoad && !snapshot.paused() && !snapshot.analysisState().equals("running")) {
                    if (snapshot.resumable()) resume();
                    else if (snapshot.needsAnalysis() && snapshot.unavailable() < snapshot.folders().size()) {
                        // Pending native/loop work can continue directly from the saved inventory.
                        if (snapshot.needsNativeAnalysis()) resume();
                        else rescan();
                    }
                }
            });
        });
    }

    private void publish(State next) {
        state = next;
        for (var listener : List.copyOf(listeners)) listener.accept(next);
    }

    private static void ensureExecutable(Path file) throws IOException {
        if (!Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                || (!Files.isExecutable(file) && !file.toFile().setExecutable(true, true))) {
            throw new IOException("Cannot execute " + file);
        }
    }

    private Result index(String command, List<String> input) throws Exception {
        // Patchbay's ZIP importer does not preserve Unix executable bits.
        if (System.getProperty("os.name", "").startsWith("Mac")) {
            ensureExecutable(indexer);
            ensureExecutable(mod.resource("analyzer").resolve("sample-clusters-analyzer"));
        }
        var builder = new ProcessBuilder(indexer.toString(), database.toString(), command, "map");
        boolean work = Set.of("scan", "configure", "analyze", "resume").contains(command);
        if (work) {
            builder.environment().put("SAMPLE_CLUSTERS_PAUSE_FILE",
                    database.resolveSibling("analysis-" + UUID.randomUUID() + ".pause").toString());
            builder.environment().put("SAMPLE_CLUSTERS_HOST_PID", Long.toString(ProcessHandle.current().pid()));
        }
        var tracker = new ScanProgress.Tracker();
        var points = new ArrayList<Galaxy.Point>();
        var training = new HashMap<Path, SampleFeedback>();
        var output = exchange(builder, input, line -> {
            if (line.startsWith("PROGRESS\t")) {
                var measured = tracker.update(line, System.nanoTime());
                var progress = pauseRequested ? new ScanProgress("Pausing analysis…", measured.fraction()) : measured;
                drf.EO().asyncExec(() -> publish(new State(state.snapshot(), state.status(), true, progress)));
                return true;
            }
            if (line.startsWith("POINT\t")) {
                String[] fields = line.split("\t", -1);
                double seconds = (double) Long.parseLong(fields[2]) / Long.parseLong(fields[3]);
                Path path = decodePath(fields[1]);
                var detected = fields.length > 11 && !fields[11].isEmpty() ? Galaxy.Kind.valueOf(fields[11]) : null;
                var sound = fields.length > 12 && !fields[12].isEmpty() ? Sound.decodeNative(fields[12]) : Sound.decode(fields[4]);
                points.add(Galaxy.indexed(path, seconds, sound,
                        Galaxy.Form.decode(fields[5]), Pitch.decode(fields[6]), detected)
                        .withFacts(fields.length > 13 ? SampleFacts.decode(fields[13]) : SampleFacts.EMPTY));
                var feedback = SampleFeedback.decode(fields);
                if (!feedback.equals(SampleFeedback.AUTO)) training.put(path, feedback);
                return true;
            }
            return false;
        }, work);
        var folders = new ArrayList<Path>();
        String[] index = null;
        String status = "";
        long analysisIssues = 0;
        boolean needsNativeAnalysis = false;
        String analysisState = "idle", analysisPhase = "idle";
        long pendingNative = 0;
        for (String line : output) {
            String[] fields = line.split("\t", -1);
            switch (fields[0]) {
                case "INDEX" -> index = fields;
                case "ROOT" -> folders.add(decodePath(fields[1]));
                case "FEEDBACK" -> status = "Sample feedback saved";
                case "ANALYSIS_RUN" -> { analysisState = fields[1]; analysisPhase = fields[2]; }
                case "ANALYSIS_ISSUES" -> analysisIssues = Long.parseLong(fields[1]);
                case "ENGINE" -> {
                    pendingNative = Long.parseLong(fields[2]);
                    needsNativeAnalysis = pendingNative > 0;
                    if (needsNativeAnalysis) status = "Audio analysis required";
                    else if (fields[1].equals("NONE")) status = "Analyzer unavailable · cached analysis only";
                    else status = status.isEmpty() ? "Audio classification" : "Audio · " + status;
                }
                case "SCAN" -> {
                    status = "Read " + fields[1] + " · Cached " + fields[2];
                    if (!fields[3].equals("0")) status += " · Skipped " + fields[3];
                }
                default -> throw new IOException("Invalid sample index response");
            }
        }
        if (index == null || index.length != 6) throw new IOException("Incomplete sample index response");
        if (analysisState.equals("paused") || analysisState.equals("interrupted")) {
            status = analysisState.equals("paused") ? "Analysis paused" : "Analysis interrupted";
            if (analysisPhase.equals("scan")) status += " · Folder scan will resume";
            else if (pendingNative > 0) status += " · " + pendingNative + " files remaining; saved results will be reused";
        } else if (analysisState.equals("running")) status = "Analysis running in another process";
        if (analysisIssues > 0) status += " · Analysis unavailable for " + analysisIssues + " files";
        long count = Long.parseLong(index[1]);
        if (count != points.size()) throw new IOException("Incomplete sample map response");
        return new Result(new Snapshot(List.copyOf(folders), Galaxy.analyzed(points, training),
                count, Long.parseLong(index[2]), Long.parseLong(index[3]), Map.copyOf(training), needsNativeAnalysis, analysisState, analysisPhase,
                List.copyOf(points)), status);
    }

    private List<String> dialog(List<Path> folders) throws Exception {
        Path bin = Path.of(System.getProperty("java.home"), "bin");
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        Path java = bin.resolve(windows ? "javaw.exe" : "java");
        if (windows && !Files.isRegularFile(java)) java = bin.resolve("java.exe");
        var builder = new ProcessBuilder(java.toString(), "-Djava.awt.headless=false", "-cp",
                dialogJar.toString(), SampleFolderDialog.class.getName());
        // The Patchbay startup agent belongs to Bitwig's JVM.
        builder.environment().remove("JAVA_TOOL_OPTIONS");
        return exchange(builder, folders.stream().map(SampleLibrary::encodePath).toList(), null);
    }

    private List<String> exchange(ProcessBuilder builder, List<String> input,
                                  java.util.function.Predicate<String> streamed) throws Exception {
        return exchange(builder, input, streamed, false);
    }

    private List<String> exchange(ProcessBuilder builder, List<String> input,
                                  java.util.function.Predicate<String> streamed, boolean work) throws Exception {
        Process process = builder.start();
        if (work) {
            pauseFile = Path.of(builder.environment().get("SAMPLE_CLUSTERS_PAUSE_FILE"));
            activeAnalysis = process;
        }
        var errors = new FutureTask<String>(() -> {
            try (var reader = new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8)) {
                var message = new StringBuilder();
                var buffer = new char[1024];
                for (int count; (count = reader.read(buffer)) != -1;) {
                    message.append(buffer, 0, Math.min(count, 4096 - message.length()));
                }
                return message.toString().strip();
            }
        });
        Thread.ofVirtual().start(errors);
        boolean completed = false;
        try {
            try (var writer = new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8)) {
                for (String line : input) writer.write(line + "\n");
            }
            var result = new ArrayList<String>();
            try (var reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null;) {
                    if (streamed == null || !streamed.test(line)) result.add(line);
                }
            }
            int exit = process.waitFor();
            String diagnostics = errors.get();
            if (exit != 0) throw new IOException(diagnostics.isEmpty() ? "Process exited with status " + exit : diagnostics);
            if (!diagnostics.isEmpty()) mod.log(diagnostics);
            completed = true;
            return result;
        } finally {
            if (process.isAlive()) {
                process.descendants().forEach(child -> { if (child.isAlive()) child.destroyForcibly(); });
                process.destroyForcibly();
            }
            if (work) {
                Path signal = pauseFile;
                activeAnalysis = null;
                pauseFile = null;
                if (signal != null && (completed || !pauseRequested)) try { Files.deleteIfExists(signal); }
                catch (IOException error) { mod.log("Could not remove analysis pause signal", error); }
            }
        }
    }

    private static String encodePath(Path path) {
        return HEX.formatHex(path.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static Path decodePath(String value) {
        return Path.of(new String(HEX.parseHex(value), StandardCharsets.UTF_8));
    }
}

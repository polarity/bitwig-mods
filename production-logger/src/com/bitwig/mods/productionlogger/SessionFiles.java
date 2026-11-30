package com.bitwig.mods.productionlogger;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

/** Appends the same event stream to both files on the recording worker. */
final class SessionFiles {
    record Event(String type, long at, String summary, Map<String, ?> data, List<String> details) {
        Event(String type, long at, String summary, Map<String, ?> data) {
            this(type, at, summary, data, List.of());
        }
    }

    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();
    private static final Gson SNAPSHOT_JSON = JSON.newBuilder().setPrettyPrinting().create();
    private static final String START_SNAPSHOT = "grid-start.json";
    private static final String STOP_SNAPSHOT = "grid-stop.json";
    private static final String SEQUENCE_FILE = ".sequence";
    private static final List<String> TAKE_FILES = List.of("events.jsonl", "session.md", START_SNAPSHOT, STOP_SNAPSHOT, SEQUENCE_FILE);
    private static final DateTimeFormatter FOLDER_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd_HH-mm-ss")
            .withZone(ZoneId.systemDefault());

    private final Instant startedAt = Instant.now();
    private final long startedNanos = System.nanoTime();
    private final String sessionId = UUID.randomUUID().toString();
    volatile Path directory;
    private final String project;
    private final Path projectPath;
    private volatile List<ProjectJournal.Line> latest = List.of();
    private long sequence;

    SessionFiles(Path archive, Path projectPath) {
        this.projectPath = projectPath;
        this.project = projectPath == null ? "Untitled project" : projectPath.getFileName().toString();
        Path root = ProjectJournal.root(projectPath, archive);
        directory = root.resolve(FOLDER_TIME.format(startedAt) + "_" + sessionId.substring(0, 8));
    }

    ProjectJournal.Take take() { return new ProjectJournal.Take(sessionId, startedAt, directory); }
    List<ProjectJournal.Line> latest() { return latest; }

    long now() {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
    }

    void open(List<GridSnapshot> snapshot) throws IOException {
        Files.createDirectories(directory.getParent());
        Files.createDirectory(directory);
        Files.writeString(directory.resolve("events.jsonl"), "", CREATE_NEW);
        Files.writeString(directory.resolve("session.md"), "# Production Logger\n\n- Project: " + markdown(project)
                + "\n- Started: " + startedAt + "\n- Session: `" + sessionId + "`\n\n## Activity\n\n", CREATE_NEW);
        var fields = new LinkedHashMap<String, Object>();
        fields.put("project", project);
        fields.put("project_path", projectPath == null ? null : projectPath.toString());
        fields.put("snapshot", START_SNAPSHOT);
        writeSnapshot(START_SNAPSHOT, "start", 0, snapshot);
        write(List.of(new Event("session_started", 0, "Started production logger for " + project + ".", fields)));
    }

    void close(long at, List<GridSnapshot> snapshot) throws IOException {
        writeSnapshot(STOP_SNAPSHOT, "stop", at, snapshot);
        write(List.of(new Event("session_stopped", at, "Stopped production logger.", Map.of("snapshot", STOP_SNAPSHOT))));
    }

    void adoptFirstSave(Path savedProject) throws IOException {
        if (projectPath != null || savedProject == null) return;
        Path root = ProjectJournal.root(savedProject, null);
        Files.createDirectories(root);
        Path target = root.resolve(directory.getFileName());
        try {
            Files.move(directory, target, ATOMIC_MOVE);
        } catch (IOException atomicMoveFailed) {
            target = ProjectJournal.copyToProject(take(), savedProject).directory();
        }
        directory = target;
    }

    /** Publishes a complete copy in one rename. Early logs may predate the Grid snapshots. */
    static synchronized Path copyTake(Path source, Path root) throws IOException {
        Path target = root.resolve(source.getFileName());
        if (Files.exists(target)) return target;
        Files.createDirectories(root);
        Path staging = Files.createTempDirectory(root, ".session-");
        try {
            Files.copy(source.resolve("events.jsonl"), staging.resolve("events.jsonl"));
            Files.copy(source.resolve("session.md"), staging.resolve("session.md"));
            for (String snapshot : List.of(START_SNAPSHOT, STOP_SNAPSHOT, SEQUENCE_FILE)) {
                Path file = source.resolve(snapshot);
                if (Files.isRegularFile(file)) Files.copy(file, staging.resolve(snapshot));
            }
            return Files.move(staging, target);
        } finally {
            for (String file : TAKE_FILES) Files.deleteIfExists(staging.resolve(file));
            Files.deleteIfExists(staging);
        }
    }

    void openFolder() throws IOException { reveal(directory, false); }

    static void reveal(Path target, boolean isFile) throws IOException {
        String platform = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String path = target.toAbsolutePath().toString();
        List<String> command;
        if (platform.startsWith("windows")) {
            String explorer = Path.of(System.getenv().getOrDefault("SystemRoot", "C:/Windows"), "explorer.exe").toString();
            command = isFile ? List.of(explorer, "/select,", path) : List.of(explorer, path);
        } else if (platform.startsWith("mac")) {
            command = isFile ? List.of("/usr/bin/open", "-R", path) : List.of("/usr/bin/open", path);
        } else {
            command = List.of("xdg-open", isFile ? target.toAbsolutePath().getParent().toString() : path);
        }
        new ProcessBuilder(command)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
    }

    private void writeSnapshot(String name, String phase, long at, List<GridSnapshot> grids) throws IOException {
        var data = new LinkedHashMap<String, Object>();
        data.put("schema", 1);
        data.put("session_id", sessionId);
        data.put("phase", phase);
        data.put("elapsed_ms", at);
        data.put("timestamp", startedAt.plusMillis(at).toString());
        data.put("grids", grids);
        Files.writeString(directory.resolve(name), SNAPSHOT_JSON.toJson(data) + "\n", CREATE_NEW);
    }

    void write(List<Event> events) throws IOException {
        if (events.isEmpty()) return;
        var written = append(take(), sequence, events);
        sequence = written.getLast().sequence();
        var last = new ArrayList<>(latest);
        last.addAll(written.subList(Math.max(0, written.size() - 2), written.size()));
        latest = List.copyOf(last.subList(Math.max(0, last.size() - 2), last.size()));
    }

    static void appendNote(ProjectJournal.Take take, JournalNote note) throws IOException {
        var reader = new ProjectJournal.Reader();
        reader.read(take);
        var last = reader.last();
        if (last == null) throw new IOException("Missing events for " + take.id());
        append(take, sequenceFloor(take.directory(), last.sequence()), List.of(note.event(last.elapsed(), Instant.now())));
    }

    void changeNote(long target, String text) throws IOException {
        changeNote(take(), target, text);
        var lines = new ProjectJournal.Reader().read(take());
        latest = List.copyOf(lines.subList(Math.max(0, lines.size() - 2), lines.size()));
    }

    static synchronized void changeNote(ProjectJournal.Take take, long target, String text) throws IOException {
        Path folder = take.directory();
        Path jsonPath = folder.resolve("events.jsonl");
        Path mdPath = folder.resolve("session.md");
        var rows = Files.readAllLines(jsonPath);
        var mdLines = Files.readAllLines(mdPath);
        var starts = new ArrayList<Integer>();
        for (int i = 0; i < mdLines.size(); i++) {
            if (mdLines.get(i).startsWith("- `")) starts.add(i);
        }
        if (starts.size() != rows.size() || rows.isEmpty()) throw new IOException("Log files disagree: " + folder);
        starts.add(mdLines.size());
        var jsonl = new StringBuilder();
        var md = new StringBuilder();
        appendLines(md, mdLines.subList(0, starts.getFirst()));
        boolean found = false;
        long maxSequence = 0;
        for (int i = 0; i < rows.size(); i++) {
            var row = JsonParser.parseString(rows.get(i)).getAsJsonObject();
            long seq = row.get("sequence").getAsLong();
            maxSequence = Math.max(maxSequence, seq);
            String type = row.get("type").getAsString();
            var block = mdLines.subList(starts.get(i), starts.get(i + 1));
            if ((type.equals("session_comment_edited") || type.equals("session_comment_deleted"))
                    && row.get("note_sequence").getAsLong() == target) continue;
            if (seq == target && type.equals("session_comment")) {
                found = true;
                if (text == null) continue;
                String summary = row.get("summary").getAsString();
                int separator = summary.indexOf(": ");
                String lead = separator < 0 ? "Note" : summary.substring(0, separator);
                var lines = text.lines().toList();
                String updated = lead + ": " + lines.getFirst();
                row.addProperty("summary", updated);
                row.addProperty("comment", text);
                jsonl.append(JSON.toJson(row)).append('\n');
                md.append("- `").append(timecode(row.get("elapsed_ms").getAsLong())).append("` ")
                        .append(markdown(updated)).append('\n');
                if (row.has("added_at")) {
                    md.append("  - Added after recording at ").append(markdown(row.get("added_at").getAsString())).append('\n');
                }
                for (String line : lines.subList(1, lines.size())) md.append("  - ").append(markdown(line)).append('\n');
            } else {
                jsonl.append(rows.get(i)).append('\n');
                appendLines(md, block);
            }
        }
        if (!found) throw new IOException("No note #" + target + " in " + folder);
        replace(folder.resolve(SEQUENCE_FILE), Long.toString(sequenceFloor(folder, maxSequence)));
        // Stage both files before publishing. Restore Markdown if JSONL cannot be replaced.
        Path newJson = null, newMd = null, oldMd = null;
        try {
            newJson = stage(jsonPath, jsonl);
            newMd = stage(mdPath, md);
            oldMd = stage(mdPath, Files.readString(mdPath));
            Files.move(newMd, mdPath, ATOMIC_MOVE, REPLACE_EXISTING);
            try {
                Files.move(newJson, jsonPath, ATOMIC_MOVE, REPLACE_EXISTING);
            } catch (IOException failure) {
                try { Files.move(oldMd, mdPath, ATOMIC_MOVE, REPLACE_EXISTING); }
                catch (IOException restore) { failure.addSuppressed(restore); }
                throw failure;
            }
        } finally {
            for (Path temp : new Path[]{newJson, newMd, oldMd}) if (temp != null) Files.deleteIfExists(temp);
        }
    }

    private static void appendLines(StringBuilder out, List<String> lines) {
        for (String line : lines) out.append(line).append('\n');
    }

    private static long sequenceFloor(Path directory, long last) throws IOException {
        Path file = directory.resolve(SEQUENCE_FILE);
        return Files.isRegularFile(file) ? Math.max(last, Long.parseLong(Files.readString(file).strip())) : last;
    }

    private static Path stage(Path target, CharSequence value) throws IOException {
        Path temp = Files.createTempFile(target.getParent(), ".log-", ".tmp");
        try {
            Files.writeString(temp, value);
            return temp;
        } catch (IOException failure) {
            Files.deleteIfExists(temp);
            throw failure;
        }
    }

    private static void replace(Path target, CharSequence value) throws IOException {
        Path temp = stage(target, value);
        try { Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING); }
        finally { Files.deleteIfExists(temp); }
    }

    private static List<ProjectJournal.Line> append(ProjectJournal.Take take, long sequence, List<Event> events)
            throws IOException {
        var jsonl = new StringBuilder();
        var markdown = new StringBuilder();
        var written = new ArrayList<ProjectJournal.Line>(events.size());
        for (Event event : events) {
            var row = new LinkedHashMap<String, Object>();
            row.put("schema", 1);
            row.put("session_id", take.id());
            row.put("sequence", ++sequence);
            row.put("type", event.type());
            row.put("elapsed_ms", event.at());
            row.put("timestamp", take.started().plusMillis(event.at()).toString());
            row.put("summary", event.summary());
            row.putAll(event.data());
            jsonl.append(JSON.toJson(row)).append('\n');
            markdown.append("- `").append(timecode(event.at())).append("` ").append(markdown(event.summary()));
            if (event.data().get("snapshot") instanceof String name) {
                markdown.append(" [").append(name).append("](").append(name).append(')');
            }
            markdown.append('\n');
            for (String detail : event.details()) markdown.append("  - ").append(markdown(detail)).append('\n');
            String comment = event.type().equals("session_comment") ? (String) event.data().get("comment") : null;
            written.add(new ProjectJournal.Line(sequence, event.at(), event.summary(), comment));
        }
        Files.writeString(take.directory().resolve("events.jsonl"), jsonl, APPEND);
        Files.writeString(take.directory().resolve("session.md"), markdown, APPEND);
        return written;
    }

    static String timecode(long milliseconds) {
        return String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", milliseconds / 3_600_000,
                milliseconds / 60_000 % 60, milliseconds / 1000 % 60, milliseconds % 1000);
    }

    private static String markdown(String text) {
        return text.replaceAll("[\\p{Cntrl}\\u2028\\u2029]+", " ")
                .replaceAll("([\\\\`*_{}\\[\\]<>|])", "\\\\$1");
    }
}

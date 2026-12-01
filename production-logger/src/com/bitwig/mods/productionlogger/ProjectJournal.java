package com.bitwig.mods.productionlogger;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;

/** Project-local sessions and migration from the original global archive. */
final class ProjectJournal {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    record Line(long sequence, long elapsed, String summary, String comment) {
        Line(long sequence, long elapsed, String summary) { this(sequence, elapsed, summary, null); }
    }
    record Take(String id, Instant started, Path directory) {
        String label() { return DATE.format(started); }
    }

    private ProjectJournal() {}

    static Path projectFile(String path) {
        return path == null || path.isBlank() ? null : Path.of(path).toAbsolutePath().normalize();
    }

    static Path root(Path project, Path archive) {
        if (project == null) return archive;
        String filename = project.getFileName().toString();
        int separator = filename.lastIndexOf('.');
        String name = separator > 0 ? filename.substring(0, separator) : filename;
        // Keep the original folder name so existing projects and their takes stay together.
        return project.getParent().resolve("Tutorial Logs").resolve(name);
    }

    static List<Take> takes(Path project, Path archive, Path legacyArchive) throws IOException {
        if (project == null) return List.of();
        var result = new LinkedHashMap<String, Take>();
        scan(root(project, archive), null, result);
        scan(archive, project, result);
        scan(legacyArchive, project, result);
        return result.values().stream().sorted(Comparator.comparing(Take::started).reversed().thenComparing(Take::id)).toList();
    }

    private static void scan(Path root, Path legacyProject, LinkedHashMap<String, Take> result) throws IOException {
        if (!Files.isDirectory(root)) return;
        try (var directories = Files.list(root)) {
            for (Path directory : directories.filter(Files::isDirectory).toList()) {
                if (directory.getFileName().toString().startsWith(".")) continue;
                try {
                    JsonObject row = header(directory);
                    if (row == null || !row.has("type") || !"session_started".equals(row.get("type").getAsString())) continue;
                    if (legacyProject != null && !legacyProject.equals(recordedProject(row))) continue;
                    var take = new Take(row.get("session_id").getAsString(), Instant.parse(row.get("timestamp").getAsString()), directory);
                    if (result.containsKey(take.id())) continue;
                    if (legacyProject != null) {
                        try {
                            take = copyToProject(take, legacyProject);
                        } catch (IOException | RuntimeException ignored) {
                            // Keep readable history available. Show Log can retry a failed copy.
                        }
                    }
                    result.put(take.id(), take);
                } catch (IOException | RuntimeException ignored) {
                    // A partial or unreadable session should not hide the other takes.
                }
            }
        }
    }

    static boolean inArchive(Take take, Path archive) {
        return take.directory().toAbsolutePath().normalize().getParent().equals(archive.toAbsolutePath().normalize());
    }

    static boolean inProject(Take take, Path project) {
        return project != null && take.directory().toAbsolutePath().normalize().getParent().equals(root(project, null));
    }

    static Take copyToProject(Take take, Path project) throws IOException {
        Path directory = SessionFiles.copyTake(take.directory(), root(project, null));
        JsonObject row = header(directory);
        if (row == null || !row.has("session_id") || !take.id().equals(row.get("session_id").getAsString())
                || !Files.isRegularFile(directory.resolve("session.md"))) {
            throw new IOException("Conflicting session folder: " + directory);
        }
        return new Take(take.id(), take.started(), directory);
    }

    static Path recordedProject(Path directory) throws IOException {
        return recordedProject(header(directory));
    }

    private static Path recordedProject(JsonObject row) {
        return row == null || !row.has("project_path") || row.get("project_path").isJsonNull()
                ? null : projectFile(row.get("project_path").getAsString());
    }

    private static JsonObject header(Path directory) throws IOException {
        Path log = directory.resolve("events.jsonl");
        if (!Files.isRegularFile(log)) return null;
        try (var reader = Files.newBufferedReader(log)) {
            return parse(reader.readLine());
        }
    }

    /** A selected take. Refresh reads only bytes appended since the previous request. */
    static final class Reader {
        private Take take;
        private long offset;
        private Line last;
        private final List<Line> lines = new ArrayList<>();
        private List<Line> published = List.of();

        List<Line> read(Take selected) throws IOException {
            synchronized (SessionFiles.class) {
                return readLocked(selected);
            }
        }

        private List<Line> readLocked(Take selected) throws IOException {
            if (selected == null) return List.of();
            if (!selected.equals(take)) reset(selected);
            long previousOffset = offset;
            try (var file = new RandomAccessFile(selected.directory.resolve("events.jsonl").toFile(), "r")) {
                if (offset > file.length()) reset(selected);
                file.seek(offset);
                for (String raw; (raw = file.readLine()) != null;) {
                    long next = file.getFilePointer();
                    if (next == file.length()) {
                        file.seek(next - 1);
                        if (file.read() != '\n') break; // The recording writer can still be appending this row.
                    }
                    JsonObject row = parse(new String(raw.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8));
                    try {
                        if (row != null && row.has("sequence") && row.has("elapsed_ms") && row.has("summary")) {
                            accept(row);
                        }
                    } catch (RuntimeException ignored) {
                        // Ignore an invalid row in an otherwise readable take.
                    }
                    offset = next;
                }
            }
            if (previousOffset != offset || published.isEmpty()) published = List.copyOf(lines);
            return published;
        }

        Line last() { return last; }

        private void accept(JsonObject row) {
            String type = row.has("type") ? row.get("type").getAsString() : "";
            last = new Line(row.get("sequence").getAsLong(), row.get("elapsed_ms").getAsLong(),
                    row.get("summary").getAsString());
            if (type.equals("session_comment_edited") || type.equals("session_comment_deleted")) {
                long target = row.get("note_sequence").getAsLong();
                for (int i = 0; i < lines.size(); i++) {
                    var note = lines.get(i);
                    if (note.sequence() != target || note.comment() == null) continue;
                    if (type.equals("session_comment_deleted")) lines.remove(i);
                    else {
                        String value = row.get("comment").getAsString();
                        int separator = note.summary().indexOf(": ");
                        String lead = separator < 0 ? "Note" : note.summary().substring(0, separator);
                        lines.set(i, new Line(target, note.elapsed(), lead + ": " + value.lines().findFirst().orElse(""), value));
                    }
                    break;
                }
            } else {
                lines.add(type.equals("session_comment")
                        ? new Line(last.sequence(), last.elapsed(), last.summary(), row.get("comment").getAsString())
                        : last);
            }
        }

        private void reset(Take selected) {
            take = selected;
            offset = 0;
            last = null;
            lines.clear();
            published = List.of();
        }
    }

    private static JsonObject parse(String line) {
        if (line == null || line.isBlank()) return null;
        try {
            var value = JsonParser.parseString(line);
            return value.isJsonObject() ? value.getAsJsonObject() : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }
}

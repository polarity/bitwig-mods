package com.bitwig.mods.productionlogger;

import com.bitwig.flt.document.core.master.CmH;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Display state on the UI thread. The worker owns the catalog and incremental log reader. */
final class JournalView {
    record Frame(String project, ProductionLogger.JournalStatus status, List<ProjectJournal.Take> takes,
                 ProjectJournal.Take selected, List<ProjectJournal.Line> lines, boolean loading, boolean unreadable) {}

    private record Request(CmH project, Path file, long version, ProjectJournal.Take live,
                           ProjectJournal.Take recent, String selected, List<ProjectJournal.Line> tail) {}
    private record Response(Request request, List<ProjectJournal.Take> takes, ProjectJournal.Take selected,
                            List<ProjectJournal.Line> lines, boolean unreadable) {}

    private ProjectJournal.Reader reader = new ProjectJournal.Reader();
    private Path catalogFile;
    private long catalogVersion = -1;
    private List<ProjectJournal.Take> catalog = List.of();
    private volatile Response completed;
    private Request submitted;
    private Response displayed;
    private CmH displayedProject;
    private Path displayedFile;
    private String selection;

    Frame refresh(CmH project) {
        var status = ProductionLogger.journalStatus(project);
        Path file = project == null ? null : ProjectJournal.projectFile(project.iEE());
        if (project != displayedProject || !Objects.equals(displayedFile, file)) {
            displayedProject = project;
            displayedFile = file;
            displayed = null;
            selection = null;
        }
        var live = status.recording() || !status.latest().isEmpty() ? status.take() : null;
        var recent = status.take();
        if (live == null && recent != null && !ProjectJournal.inProject(recent, file)
                && !ProjectJournal.inArchive(recent, ProductionLogger.archive())) recent = null;
        var next = new Request(project, file, ProductionLogger.journalVersion(), live, recent, selection,
                live != null ? status.latest() : List.of());
        if (completed != null) {
            var result = completed;
            if (result.request.project == project && Objects.equals(result.request.file, file)) displayed = result;
        }
        if (!next.equals(submitted) && (submitted == null || completed != null && completed.request == submitted)) {
            submitted = next;
            ProductionLogger.readJournal(() -> completed = load(next));
        }
        var result = displayed;
        var selected = selection == null && live != null ? live : result == null ? recent : result.selected;
        boolean followingLive = live != null && Objects.equals(live, selected);
        List<ProjectJournal.Line> lines = result == null || !Objects.equals(selected, result.selected) ? List.of() : result.lines;
        if (followingLive && lines.isEmpty()) lines = status.latest();
        String name = project == null ? "No project" : GridState.label(project.odI(), "Untitled project");
        return new Frame(name, status, result == null ? List.of() : result.takes, selected, lines,
                result == null || !Objects.equals(selection, result.request.selected), result != null && result.unreadable);
    }

    void select(ProjectJournal.Take take) { selection = take == null ? null : take.id(); }

    private Response load(Request request) {
        try {
            if (!Objects.equals(catalogFile, request.file) || catalogVersion != request.version) {
                reader = new ProjectJournal.Reader();
                catalog = ProjectJournal.takes(request.file, ProductionLogger.archive(), ProductionLogger.legacyArchive());
                catalogFile = request.file;
                catalogVersion = request.version;
            }
            var takes = new ArrayList<>(catalog);
            if (request.recent != null && takes.stream().noneMatch(take -> take.id().equals(request.recent.id()))) {
                var recent = request.recent;
                if (request.live == null && request.file != null && ProjectJournal.inArchive(recent, ProductionLogger.archive())) {
                    Path recorded = ProjectJournal.recordedProject(recent.directory());
                    // A take stopped before the same project tab was first saved has no path in its header.
                    if (recorded == null || request.file.equals(recorded)) {
                        try {
                            recent = ProjectJournal.copyToProject(recent, request.file);
                        } catch (IOException ignored) {
                            // Show Log can retry without hiding the original take's history.
                        }
                    } else {
                        recent = null;
                    }
                }
                if (recent != null) takes.addFirst(recent);
            }
            var selected = request.selected == null ? request.live : takes.stream()
                    .filter(take -> take.id().equals(request.selected)).findFirst().orElse(null);
            if (selected == null && !takes.isEmpty()) selected = takes.getFirst();
            var lines = List.<ProjectJournal.Line>of();
            if (selected != null && java.nio.file.Files.isRegularFile(selected.directory().resolve("events.jsonl"))) {
                lines = reader.read(selected);
            }
            return new Response(request, List.copyOf(takes), selected, lines, false);
        } catch (IOException | RuntimeException failure) {
            return new Response(request, List.of(), request.live, List.of(), true);
        }
    }
}

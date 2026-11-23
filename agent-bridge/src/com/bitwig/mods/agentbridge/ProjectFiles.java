package com.bitwig.mods.agentbridge;

import bitwig.obf.aCG; // selected project tab
import com.bitwig.base.async.PPR; // completion callback with a result
import com.bitwig.base.async.Pv; // completion callback
import com.bitwig.flt.app.Hvv; // running Studio application
import com.bitwig.flt.app.gEH; // native project lifecycle and file commands
import com.bitwig.flt.app.lfZ; // open flags used by Bitwig when activating a project tab

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Native project lifecycle operations run on the application thread and complete asynchronously. */
final class ProjectFiles {
    private static final Set<lfZ> ACTIVATE_TAB = Set.of(lfZ.beI, lfZ.Gef);
    private ProjectFiles() {}

    static boolean handles(String method) {
        return switch (method) {
            case "project_new", "project_open", "project_save_as", "project_save", "project_collect_and_save",
                 "preset_search", "preset_get", "sample_search", "project_export_status", "project_audio_analysis_status" -> true;
            default -> false;
        };
    }

    static void dispatch(aCG tab, String method, Arguments args, CompletableFuture<Object> pending) {
        if (method.equals("project_export_status") || method.equals("project_audio_analysis_status")) {
            pending.complete(NativeAudioExport.status(args, method.equals("project_audio_analysis_status")));
            return;
        }
        if (method.equals("preset_get")) {
            pending.complete(NativePresetFiles.read(args));
            return;
        }
        if (!(Hvv.mEL() instanceof gEH studio)) throw new RequestError("bitwig_busy", "Bitwig is still starting.");
        if (method.equals("preset_search") || method.equals("sample_search")) {
            AssetSearch.dispatch(studio, method.equals("preset_search"), args, pending);
            return;
        }
        if (method.equals("project_new")) {
            args.only("name");
            String name = args.string("name");
            if (name.isBlank() || name.length() > 128) throw Arguments.invalid("name must contain 1 to 128 characters.");
            studio.beI(name, 8, 0, studio, ACTIVATE_TAB,
                    callback(studio, pending, Map.of("opened", true, "name", name)));
            return;
        }
        if (method.equals("project_open")) {
            args.only("path");
            Path path = projectPath(args);
            if (!Files.isRegularFile(path)) throw Arguments.invalid("The .bwproject file does not exist.");
            studio.beI(path.toString(), studio, ACTIVATE_TAB,
                    callback(studio, pending, Map.of("opened", true, "path", path.toString())));
            return;
        }
        args.string("project_id");
        if (tab == null) throw new RequestError("no_project", "Open a project in Bitwig first.");
        if (!method.equals("project_save_as")) {
            saveExisting(studio, tab, method.equals("project_collect_and_save"), args, pending);
            return;
        }
        args.only("project_id", "path");
        Path path = projectPath(args);
        if (!Files.isDirectory(path.getParent())) throw Arguments.invalid("The parent folder must already exist.");
        String filename = path.getFileName().toString();
        String stem = filename.substring(0, filename.length() - ".bwproject".length());
        if (stem.isBlank() || stem.equals(".") || stem.equals("..")) throw Arguments.invalid("Choose a project name.");
        Path projectFolder = path.resolveSibling(stem);
        Path nested = projectFolder.resolve(filename);
        if (!Files.notExists(path) || !Files.notExists(projectFolder)) {
            throw new RequestError("path_exists", "Choose a new project filename and project folder.");
        }
        studio.beI(tab, path.toFile(), false, false, new Pv() { // normal Save As, with no dialog
            @Override public void taskCompleted() {
                Path saved = Files.isRegularFile(path) ? path : nested;
                if (Files.isRegularFile(saved)) pending.complete(Map.of("saved", true, "path", saved.toString()));
                else pending.completeExceptionally(new RequestError("save_unconfirmed",
                        "Bitwig reported completion but the target file was not found."));
            }
            @Override public void beI(Exception failure) { pending.completeExceptionally(failure); }
        });
    }

    private static void saveExisting(gEH studio, aCG tab, boolean collect, Arguments args,
                                     CompletableFuture<Object> pending) {
        if (collect) args.only("project_id", "collect_external", "collect_packaged");
        else args.only("project_id");
        boolean external = collect && (!args.has("collect_external") || args.bool("collect_external"));
        boolean packaged = collect && args.has("collect_packaged") && args.bool("collect_packaged");
        if (collect && !external && !packaged) throw Arguments.invalid("Select at least one media source to collect.");
        String current = tab.Anf().iEE();
        if (current == null || current.isBlank() || !Files.isRegularFile(Path.of(current))) {
            throw new RequestError("project_unsaved", "Save the project to a .bwproject file with project_save_as first.");
        }
        Path path = Path.of(current);
        var result = ProjectAccess.fields("saved", true, "path", current);
        if (collect) {
            result.put("collect_external", external);
            result.put("collect_packaged", packaged);
        }
        studio.beI(tab, path.toFile(), external, packaged, new Pv() {
            @Override public void taskCompleted() {
                if (Files.isRegularFile(path)) pending.complete(result);
                else pending.completeExceptionally(new RequestError("save_unconfirmed",
                        "Bitwig reported completion but the project file was not found."));
            }
            @Override public void beI(Exception failure) { pending.completeExceptionally(failure); }
        });
    }

    private static Path projectPath(Arguments args) {
        final Path path;
        try {
            path = Path.of(args.string("path")).normalize();
        } catch (InvalidPathException failure) {
            throw Arguments.invalid("Invalid project path.");
        }
        if (!path.isAbsolute() || path.getFileName() == null
                || !path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".bwproject")) {
            throw Arguments.invalid("Use an absolute .bwproject file path.");
        }
        return path;
    }

    private static PPR callback(gEH studio, CompletableFuture<Object> pending, Map<String, Object> result) {
        return new PPR() {
            @Override public void beI(Object ignored) {
                // Bitwig can signal an existing tab before switching to it in the same event.
                studio.asyncExec(() -> pending.complete(result));
            }
            @Override public void beI(Exception failure) { pending.completeExceptionally(failure); }
        };
    }
}

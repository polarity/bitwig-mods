package com.bitwig.mods.agentbridge;

import bitwig.obf.CZ3; // files embedded in a native document
import bitwig.obf.bl3; // embedded file provider
import bitwig.obf.seb; // Bitwig's plug-in state store
import com.bitwig.dawproject.DawProject;
import com.bitwig.dawproject.MetaData;
import com.bitwig.extension.api.project.ProjectMetadata;
import com.bitwig.flt.document.api.document.ApiDawProjectImporter;
import com.bitwig.flt.document.api.document.ApiProject;
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.document.core.master.OkQ; // traverses hosted plug-in processors
import com.bitwig.flt.document.core.master.Qgw;
import com.bitwig.flt.document.core.master.device.Dr; // engine state capture callback
import com.bitwig.flt.document.core.master.device.R1c; // hosted plug-in processor
import com.bitwig.flt.document.core.master.oIf;
import com.bitwig.flt.document.file.JSA;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.function.Function;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipFile;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

final class ProjectInterchange {
    private ProjectInterchange() {}

    static Path path(Arguments args, String extension) {
        try {
            var path = Path.of(args.string("path")).normalize();
            if (path.isAbsolute() && path.getParent() != null
                    && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(extension)
                    && path.getFileName().toString().length() > extension.length()) return path;
        } catch (InvalidPathException failure) {
            throw Arguments.invalid("Invalid file path.");
        }
        throw Arguments.invalid("Provide an absolute " + extension + " path.");
    }

    static void requireNewFile(Path path) {
        if (!Files.isDirectory(path.getParent())) throw Arguments.invalid("The parent directory must exist.");
        if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new RequestError("path_exists", "Choose a file that does not exist.");
        }
    }

    static Object exportDaw(ApiProject api, Arguments args) {
        args.only("project_id", "path", "embed_media");
        args.string("project_id");
        boolean embed = !args.has("embed_media") || args.bool("embed_media");
        Path target = path(args, ".dawproject");
        requireNewFile(target);
        var media = new LinkedHashMap<File, String>();
        var project = api.exportDawProject(media);
        var metadata = new MetaData();
        metadata.title = api.getMetadataText(ProjectMetadata.TITLE);
        metadata.artist = api.getMetadataText(ProjectMetadata.ARTIST);
        metadata.album = api.getMetadataText(ProjectMetadata.ALBUM);
        metadata.originalArtist = api.getMetadataText(ProjectMetadata.ORIGINAL_ARTIST);
        metadata.songwriter = api.getMetadataText(ProjectMetadata.WRITER);
        metadata.producer = api.getMetadataText(ProjectMetadata.PRODUCER);
        metadata.year = api.getMetadataText(ProjectMetadata.YEAR);
        metadata.genre = api.getMetadataText(ProjectMetadata.GENRE);
        metadata.copyright = api.getMetadataText(ProjectMetadata.COPYRIGHT);
        metadata.comment = api.getMetadataText(ProjectMetadata.COMMENT);
        return CompletableFuture.supplyAsync(() -> {
            Path stage = null;
            try {
                stage = Files.createTempDirectory(target.getParent(), ".agent-dawproject-");
                Path output = stage.resolve(target.getFileName());
                DawProject.save(project, metadata, embed ? media : java.util.Map.of(), output.toFile());
                long bytes = Files.size(output);
                Files.move(output, target);
                return fields("path", target.toString(), "bytes", bytes, "embedded_files", embed ? media.size() : 0);
            } catch (IOException failure) {
                throw failed("dawproject_export_failed", "Bitwig could not write the DAWproject archive.", failure);
            } finally {
                clean(stage);
            }
        });
    }

    static Object importDaw(ApiProject api, CmH document, Path source) {
        if (!Files.isRegularFile(source)) throw Arguments.invalid("Use an existing .dawproject archive.");
        try (var archive = new ZipFile(source.toFile())) {
            var project = DawProject.loadProject(source.toFile());
            Path directory = source.getParent().toRealPath();
            Function<String, java.io.InputStream> media = input -> {
                if (input == null) return null;
                String name = input.startsWith("/") ? input.substring(1) : input;
                try {
                    var entry = archive.getEntry(name);
                    if (entry != null && !entry.isDirectory()) return archive.getInputStream(entry);
                    Path file = directory.resolve(name).normalize();
                    if (!file.startsWith(directory) || !Files.isRegularFile(file)) return null;
                    Path real = file.toRealPath();
                    return real.startsWith(directory) ? Files.newInputStream(real) : null;
                } catch (InvalidPathException failure) {
                    return null;
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            };
            var importer = new ApiDawProjectImporter(document, project, media, directory.toFile());
            api.modify(importer::convertPhase1);
            api.modify(importer::convertPhase2);
            return fields("path", source.toString(), "imported", true);
        } catch (IOException | UncheckedIOException failure) {
            throw failed("dawproject_import_failed", "Bitwig could not read the DAWproject archive or its media.", failure);
        }
    }

    static Object saveCopy(CmH source, Arguments args) {
        args.only("project_id", "path");
        args.string("project_id");
        if (source.np2()) throw new RequestError("project_recording", "Stop recording before saving a copy.");
        Path target = path(args, ".bwproject");
        Path folder = target.getParent();
        if (folder.getParent() == null || !Files.isDirectory(folder.getParent()) || !Files.notExists(folder, LinkOption.NOFOLLOW_LINKS)) {
            throw Arguments.invalid("Choose a path inside a new project folder whose parent already exists.");
        }
        var processors = new ArrayList<R1c>();
        oIf.beI(source, (OkQ) candidate -> {
            if (candidate instanceof R1c processor) processors.add(processor);
        });
        // Ask every loaded processor for state, including before its dirty flag reaches the document.
        var captures = processors.stream().filter(processor -> NativePlugins.loadState(processor).equals("loaded"))
                .map(ProjectInterchange::captureState).toArray(CompletableFuture<?>[]::new);
        var pending = new CompletableFuture<Object>();
        CompletableFuture.allOf(captures).whenComplete((ignored, error) -> source.waj().asyncExec(() -> {
            try {
                if (error != null) pending.completeExceptionally(error);
                else pending.complete(writeCopy(source, target));
            } catch (Throwable failure) {
                pending.completeExceptionally(failure);
            }
        }));
        return pending;
    }

    private static CompletableFuture<Void> captureState(R1c processor) {
        var result = new CompletableFuture<Void>();
        processor.beI(new Dr() {
            @Override public void beI(R1c captured) { result.complete(null); }
            @Override public void Gef(R1c unchanged) { result.complete(null); }
            @Override public void beI(R1c failed, String reason) {
                result.completeExceptionally(new RequestError("project_copy_capture_failed",
                        "Bitwig could not capture a loaded plug-in: " + reason));
            }
        });
        return result;
    }

    private static Object writeCopy(CmH source, Path target) {
        Path folder = target.getParent();
        Path stage = null;
        CmH detached = null;
        try {
            stage = Files.createTempDirectory(folder.getParent(), ".agent-project-copy-");
            Files.createFile(stage.resolve(".bitwig-project"));
            Path stagedProject = stage.resolve(target.getFileName());
            var serializer = JSA.sCA();
            detached = (CmH) serializer.beI(serializer.Gef(source));
            detached.byf(source.ckt());
            detached.unz(source.iEE());
            detached.ZRB();
            var original = new HashMap<MediaKey, File>();
            for (Object item : source.SKH().beI()) {
                if (!(item instanceof Qgw file)) continue;
                var key = MediaKey.of(file);
                if (original.containsKey(key) && !java.util.Objects.equals(original.get(key), file.BBg())) {
                    throw new IOException("Ambiguous project media reference.");
                }
                original.put(key, file.BBg());
            }
            var collected = new LinkedHashMap<Path, String>();
            detached.byf(stage.toString());
            detached.unz(stagedProject.toString());
            for (Object item : detached.SKH().beI()) {
                if (!(item instanceof Qgw file)) continue;
                File local = original.get(MediaKey.of(file));
                if (local == null || !local.isFile()) {
                    if (file.MgQ() != null || !file.XUO().isEmpty()) continue;
                    throw new IOException("Missing project media: " + file.sCA());
                }
                Path real = local.toPath().toRealPath();
                String relative = collected.get(real);
                if (relative == null) {
                    relative = "Samples/" + collected.size() + "-" + local.getName();
                    Files.createDirectories(stage.resolve("Samples"));
                    Files.copy(real, stage.resolve(relative));
                    collected.put(real, relative);
                }
                file.Gef(relative);
                file.Gef((com.bitwig.flt.packaging.core.Hvv) null);
                file.Gef(stage.resolve(relative).toFile());
            }
            serializer.Gef(detached, stagedProject.toFile());
            var states = new LinkedHashSet<String>();
            source.beI(states);
            if (!states.isEmpty()) {
                var embedded = new CZ3();
                for (String state : states) {
                    File file = seb.sCA(state);
                    if (!file.isFile()) throw new IOException("Missing captured plug-in state.");
                    embedded.beI("plugin-states/" + state, file);
                }
                com.bitwig.base.serial.file.Pv.beI(stagedProject.toFile(), (bl3) embedded);
            }
            long bytes = Files.size(stagedProject);
            detached.iz_();
            detached = null;
            Files.move(stage, folder);
            return fields("path", target.toString(), "bytes", bytes, "media_files", collected.size(),
                    "plugin_states", states.size());
        } catch (IOException failure) {
            throw failed("project_copy_failed", "Bitwig could not save the project copy.", failure);
        } finally {
            try {
                if (detached != null) detached.iz_();
            } finally {
                clean(stage);
            }
        }
    }

    private record MediaKey(Object name, Object embedded, Object packageName, Object size, Object path) {
        static MediaKey of(Qgw file) {
            var location = file.fmw();
            return new MediaKey(file.sCA(), file.Bqk(), file.XUO(), file.qJX(), location == null ? null : location.MgQ());
        }
    }

    static void clean(Path stage) {
        if (stage == null || !Files.isDirectory(stage)) return;
        try (var files = Files.walk(stage)) {
            for (Path item : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(item);
        } catch (IOException failure) {
            AgentBridge.MOD.log("could not remove staged project or preset files", failure);
        }
    }

    static RequestError failed(String code, String message, Throwable cause) {
        AgentBridge.MOD.log(message, cause);
        return new RequestError(code, message);
    }
}

package com.bitwig.mods.agentbridge;

import bitwig.obf.XAe; // Studio task manager
import bitwig.obf.a3u; // native writer for presets and clips
import bitwig.obf.jTE; // detached preset snapshot
import bitwig.obf.nNB; // native preset reader
import com.bitwig.base.async.PPR;
import com.bitwig.flt.document.core.master.Qgw;
import com.bitwig.flt.document.core.master.device.sgH;

import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

final class NativePresetFiles {
    private static final String EXTENSION = ".bwpreset";

    private NativePresetFiles() {}

    static Path path(Arguments args) {
        try {
            Path path = Path.of(args.string("path")).normalize();
            if (path.isAbsolute() && path.getFileName() != null && path.getParent() != null
                    && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(EXTENSION)) return path;
        } catch (InvalidPathException failure) {
            throw Arguments.invalid("Invalid preset path.");
        }
        throw Arguments.invalid("Use an absolute .bwpreset path.");
    }

    static Object read(Arguments args) {
        args.only("path");
        Path path = path(args);
        if (!Files.isRegularFile(path)) throw Arguments.invalid("Use an existing .bwpreset file.");
        try {
            return inspect(path);
        } catch (Exception failure) {
            throw error("preset_read_failed", "Bitwig could not read the preset.", failure);
        }
    }

    static CompletableFuture<Object> save(sgH device, String projectId, Arguments args) {
        Path path = path(args);
        if (!Files.isDirectory(path.getParent())) throw Arguments.invalid("The parent folder must already exist.");
        if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) throw collision();
        String filename = path.getFileName().toString();
        String name = filename.substring(0, filename.length() - EXTENSION.length());
        if (name.isBlank() || name.length() > 128) throw Arguments.invalid("The preset filename stem must contain 1 to 128 characters.");
        String creator = args.has("creator") ? args.string("creator") : null;
        String category = args.has("category") ? args.string("category") : null;
        String tags = args.has("tags") ? args.string("tags") : null;
        String description = args.has("description") ? args.string("description") : null;
        boolean embedExternal = args.has("embed_external") && args.bool("embed_external");
        boolean embedPackaged = args.has("embed_packaged") && args.bool("embed_packaged");
        String trackId = args.string("track_id");
        String deviceId = args.string("device_id");

        var result = new CompletableFuture<Object>();
        // The same state capture as Bitwig's Save Preset action, including nested plug-ins.
        device.beI(new PPR() {
            @Override public void beI(Object snapshot) {
                if (!(snapshot instanceof jTE preset)) {
                    result.completeExceptionally(new RequestError("preset_save_failed", "Bitwig returned no preset snapshot."));
                    return;
                }
                Path staged = null;
                try {
                    var metadata = preset.BBg();
                    metadata.beI(name);
                    if (creator != null) metadata.Gef(creator);
                    if (category != null) metadata.MgQ(category);
                    if (tags != null) metadata.BBg(tags);
                    if (description != null) metadata.sCA(description);
                    staged = Files.createTempDirectory(path.getParent(), ".agent-preset-").resolve(path.getFileName());
                    new WriteTask(preset, staged, path, embedExternal, embedPackaged, projectId,
                            trackId, deviceId, result).scr();
                } catch (Throwable failure) {
                    if (staged != null) clean(staged);
                    try {
                        preset.iz_();
                    } finally {
                        result.completeExceptionally(error("preset_save_failed", "Could not start Bitwig's preset writer.", failure));
                    }
                }
            }

            @Override public void beI(Exception failure) {
                result.completeExceptionally(error("preset_capture_failed", "Bitwig could not capture the device.", failure));
            }
        });
        return result;
    }

    private static Map<String, Object> inspect(Path path) throws IOException {
        jTE preset = nNB.beI(path.toFile());
        if (preset == null) throw new IOException("The preset has no device data.");
        try {
            var metadata = preset.BBg();
            var media = new ArrayList<>();
            for (Object candidate : preset.BZt()) {
                if (candidate instanceof Qgw file) {
                    String embedded = file.Bqk();
                    media.add(fields("reference", file.sCA(), "embedded_entry", embedded.isBlank() ? null : embedded));
                }
            }
            return fields("path", path.toString(), "size_bytes", Files.size(path), "name", metadata.MgQ(),
                    "device_type", metadata.BBg(), "creator", metadata.unz(), "category", metadata.ymo(),
                    "tags", metadata.scr(), "description", metadata.Anf(), "media", media);
        } finally {
            preset.iz_();
        }
    }

    private static void clean(Path staged) {
        try {
            Files.deleteIfExists(staged);
            Files.deleteIfExists(staged.getParent());
        } catch (IOException failure) {
            AgentBridge.MOD.log("could not clean preset staging files", failure);
        }
    }

    private static RequestError collision() {
        return new RequestError("path_exists", "Choose a new .bwpreset filename.");
    }

    private static RequestError error(String code, String message, Throwable failure) {
        AgentBridge.MOD.log(message, failure);
        return new RequestError(code, failure.getMessage() == null ? message : message + " " + failure.getMessage());
    }

    private static final class WriteTask extends a3u {
        private static final VarHandle FAILURE = failureField();
        private final Path staged;
        private final Path target;
        private final String projectId;
        private final String trackId;
        private final String deviceId;
        private final CompletableFuture<Object> result;

        WriteTask(jTE preset, Path staged, Path target, boolean embedExternal, boolean embedPackaged,
                  String projectId, String trackId, String deviceId, CompletableFuture<Object> result) {
            super(XAe.Gef(), preset, staged.toFile(), embedExternal, embedPackaged);
            this.staged = staged;
            this.target = target;
            this.projectId = projectId;
            this.trackId = trackId;
            this.deviceId = deviceId;
            this.result = result;
        }

        @Override public void Gef() {
            // The native completion shows a dialog on error. Report the task's result to MCP instead.
            try {
                if (FAILURE.get(this) instanceof Exception failure) throw failure;
                var saved = inspect(staged);
                Files.move(staged, target); // the final publish must also reject an existing target
                saved.put("path", target.toString());
                saved.put("saved", true);
                saved.put("project_id", projectId);
                saved.put("track_id", trackId);
                saved.put("device_id", deviceId);
                result.complete(saved);
            } catch (FileAlreadyExistsException failure) {
                result.completeExceptionally(collision());
            } catch (Exception failure) {
                result.completeExceptionally(error("preset_save_failed", "Bitwig could not save the preset.", failure));
            } finally {
                clean(staged);
            }
        }

        private static VarHandle failureField() {
            try {
                return MethodHandles.privateLookupIn(a3u.class, MethodHandles.lookup())
                        .findVarHandle(a3u.class, "Bqk", Exception.class);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Bitwig's preset writer is incompatible.", failure);
            }
        }
    }
}

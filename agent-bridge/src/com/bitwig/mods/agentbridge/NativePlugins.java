package com.bitwig.mods.agentbridge;

import bitwig.obf.aWX; // native plug-in load state
import com.bitwig.base.async.Pv;
import com.bitwig.base.io.Lpf;
import com.bitwig.flt.device.Jpp; // VST3 device identifier
import com.bitwig.flt.device.YjF; // CLAP device identifier
import com.bitwig.flt.document.core.master.device.Mdz; // VST3 device
import com.bitwig.flt.document.core.master.device.Mv; // hosted plug-in device
import com.bitwig.flt.document.core.master.device.R1c; // hosted processor
import com.bitwig.flt.document.core.master.device.jyE; // CLAP device
import com.bitwig.flt.document.core.master.device.ogX; // hosted plug-in parameter
import com.bitwig.flt.library.metadata.master.QxI; // indexed VST3 bundle
import com.bitwig.flt.library.metadata.master.wB; // indexed plug-in descriptor
import com.bitwig.flt.library.metadata.master.uXa; // indexed CLAP descriptor
import com.bitwig.flt.library.metadata.reader.PPR; // cached metadata reader
import com.bitwig.flt.library.metadata.reader.eKb; // application metadata indexes

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;
import static com.bitwig.mods.agentbridge.ProjectAccess.missing;

/** Reads Bitwig's scanned plug-in descriptors and constructs its native hosted devices. */
final class NativePlugins {
    private NativePlugins() {}

    static Object exportVst3Preset(Mv device, Arguments args) {
        if (!(device instanceof Mdz)) throw Arguments.invalid("Choose a VST3 plug-in.");
        Path path = ProjectInterchange.path(args, ".vstpreset");
        ProjectInterchange.requireNewFile(path);
        var instance = device.dcC();
        Path stage;
        try {
            stage = Files.createTempDirectory(path.getParent(), ".agent-vst3-");
        } catch (IOException failure) {
            throw ProjectInterchange.failed("vst3_export_failed", "Could not stage the VST3 preset.", failure);
        }
        var result = new CompletableFuture<Object>();
        Path temporary = stage.resolve(path.getFileName());
        try {
            instance.beI(temporary.toFile(), new Pv() {
                @Override public void taskCompleted() {
                    try {
                        long bytes = Files.size(temporary);
                        if (bytes == 0) throw new IOException("Empty VST3 preset.");
                        Files.move(temporary, path);
                        result.complete(fields("path", path.toString(), "bytes", bytes));
                    } catch (IOException failure) {
                        beI(failure);
                    } finally {
                        ProjectInterchange.clean(stage);
                    }
                }

                @Override public void beI(Exception failure) {
                    ProjectInterchange.clean(stage);
                    result.completeExceptionally(ProjectInterchange.failed("vst3_export_failed",
                            "Bitwig could not export the VST3 preset.", failure));
                }
            });
        } catch (RuntimeException failure) {
            ProjectInterchange.clean(stage);
            throw ProjectInterchange.failed("vst3_export_failed", "Bitwig could not start the VST3 export.", failure);
        }
        return result;
    }

    private record Entry(wB metadata, Lpf file) {
        String id() { return pluginId(metadata.scr()); }
        String format() { return NativePlugins.format(metadata.scr()); }
        String name() { return metadata.rcd(); }

        Map<String, Object> info() {
            return fields("plugin_id", id(), "format", format(), "name", name());
        }
    }

    static Object catalog(Arguments args) {
        args.only("query", "format", "offset", "limit");
        String query = args.string("query", "").toLowerCase(Locale.ROOT);
        String format = args.has("format") ? requestedFormat(args) : null;
        int offset = args.integer("offset", 0, Integer.MAX_VALUE, 0);
        int limit = args.integer("limit", 1, 256, 64);
        var matches = entries(format).stream().filter(entry -> entry.name().toLowerCase(Locale.ROOT).contains(query)
                        || entry.id().toLowerCase(Locale.ROOT).contains(query))
                .sorted(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(Entry::format).thenComparing(Entry::id)).toList();
        return fields("items", matches.stream().skip(offset).limit(limit).map(Entry::info).toList(),
                "offset", offset, "total", matches.size());
    }

    static Mv create(Arguments args) {
        String format = requestedFormat(args);
        String pluginId = args.string("plugin_id");
        var entry = entries(format).stream().filter(item -> item.id().equals(pluginId)).findFirst()
                .orElseThrow(() -> missing("indexed plug-in", pluginId));
        try {
            return switch (entry.metadata()) {
                case uXa clap -> jyE.beI(entry.file(), clap);
                case com.bitwig.flt.library.metadata.master.CmH vst -> Mdz.beI(entry.file(), vst);
                default -> throw new IllegalStateException("Unexpected Bitwig plug-in descriptor.");
            };
        } catch (Exception failure) {
            AgentBridge.MOD.log("could not create indexed " + format + " plug-in " + pluginId, failure);
            throw new RequestError("plugin_unavailable", "Bitwig could not create the requested plug-in.");
        }
    }

    static String format(Object type) {
        return switch (type) {
            case YjF ignored -> "clap";
            case Jpp ignored -> "vst3";
            case null, default -> null;
        };
    }

    static String pluginId(Object type) {
        return switch (type) {
            case YjF id -> id.MgQ();
            case Jpp id -> id.Gef();
            case null, default -> null;
        };
    }

    static List<ogX> parameters(Mv plugin) {
        var processor = plugin.dcC();
        if (processor == null) return List.of();
        var result = new ArrayList<ogX>();
        for (Object item : processor.af()) {
            if (item instanceof ogX atom && atom.az_() != null && !atom.az_().isBlank()
                    && atom.Bqd() != null && !atom.Bqd().isBlank()) result.add(atom);
        }
        return result;
    }

    static String loadState(R1c processor) {
        return processor == null ? "not_loaded" : processor.LYs().name().toLowerCase(Locale.ROOT);
    }

    static void setParameter(ogX atom, double value) {
        var processor = atom.Q1();
        if (processor == null || processor.LYs() != aWX.BBg) {
            throw new RequestError("plugin_not_ready", "Plug-in state is " + loadState(processor) + ".");
        }
        if (atom.zFd()) throw Arguments.invalid("The plug-in parameter is read-only.");
        atom.BCC(value); // Bitwig's hosted-parameter edit, including the plug-in's own Undo
    }

    private static String requestedFormat(Arguments args) {
        String format = args.string("format");
        if (!format.equals("clap") && !format.equals("vst3")) {
            throw Arguments.invalid("format must be clap or vst3.");
        }
        return format;
    }

    private static List<Entry> entries(String format) {
        var entries = new LinkedHashMap<String, Entry>();
        var clap = eKb.sCA();
        var vst = eKb.Gef();
        if (clap == null || vst == null) throw new RequestError("bitwig_busy", "Bitwig is still loading the plug-in index.");
        if (format == null || format.equals("clap")) readIndex(entries, clap);
        if (format == null || format.equals("vst3")) readIndex(entries, vst);
        return List.copyOf(entries.values());
    }

    private static void readIndex(Map<String, Entry> entries, PPR reader) {
        for (Object item : reader.Gef()) {
            switch (item) {
                case com.bitwig.flt.library.metadata.master.eKb bundle -> add(entries, bundle.ij_(), bundle.mEL());
                case QxI bundle -> add(entries, bundle.ij_(), bundle.mEL());
                case null, default -> { }
            }
        }
    }

    private static void add(Map<String, Entry> entries, Lpf file, List<?> descriptors) {
        if (file == null || !file.beI().exists()) return;
        for (Object item : descriptors) {
            if (item instanceof wB metadata && NativePlugins.format(metadata.scr()) != null) {
                var entry = new Entry(metadata, file);
                if (entry.id() != null && entry.name() != null) {
                    entries.putIfAbsent(entry.format() + "/" + entry.id(), entry);
                }
            }
        }
    }
}

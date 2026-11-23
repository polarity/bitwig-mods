package com.bitwig.mods.agentbridge;

import bitwig.obf.Ff; // configured browser location
import com.bitwig.flt.app.gEH;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

final class AssetSearch {
    private static final Set<String> SAMPLE_TYPES = Set.of("wav", "wave", "aif", "aiff", "aifc", "flac",
            "ogg", "mp3", "m4a", "aac", "opus", "caf", "w64", "rex", "rx2");
    private AssetSearch() {}

    static void dispatch(gEH studio, boolean presets, Arguments args, CompletableFuture<Object> pending) {
        args.only("query", "roots", "offset", "limit");
        String query = args.string("query", "").strip().toLowerCase(Locale.ROOT);
        int offset = args.integer("offset", 0, 1_000_000, 0);
        int limit = args.integer("limit", 1, 200, 50);
        var roots = new LinkedHashSet<Path>();
        if (args.has("roots")) {
            var values = args.array("roots", 32);
            if (values.isEmpty()) throw Arguments.invalid("Provide at least one root directory.");
            for (var value : values) {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                    throw Arguments.invalid("Each root must be an absolute directory path.");
                }
                try {
                    Path path = Path.of(value.getAsString()).normalize();
                    if (!path.isAbsolute() || !Files.isDirectory(path)) {
                        throw Arguments.invalid("Each root must be an existing absolute directory.");
                    }
                    roots.add(path);
                } catch (InvalidPathException failure) {
                    throw Arguments.invalid("Invalid asset search root.");
                }
            }
        } else {
            for (Object location : studio.odI().CtA()) {
                if (location instanceof Ff source) addDirectory(roots, source.neH());
            }
            addDirectory(roots, studio.p1J());
        }
        CompletableFuture.supplyAsync(() -> search(roots, presets, query, offset, limit))
                .whenComplete((result, error) -> {
                    if (error == null) pending.complete(result);
                    else pending.completeExceptionally(error);
                });
    }

    private static void addDirectory(Set<Path> roots, File file) {
        if (file != null && file.isDirectory()) roots.add(file.toPath().toAbsolutePath().normalize());
    }

    private static Map<String, Object> search(Set<Path> roots, boolean presets, String query, int offset, int limit) {
        Set<String> types = presets ? Set.of("bwpreset") : SAMPLE_TYPES;
        Comparator<Path> order = Comparator.comparing((Path path) -> path.getFileName().toString(),
                String.CASE_INSENSITIVE_ORDER).thenComparing(Comparator.naturalOrder());
        var matches = new TreeMap<Path, String>(order);
        var unreadable = new LinkedHashSet<String>();
        for (Path root : roots) {
            try {
                Files.walkFileTree(root.toRealPath(), new SimpleFileVisitor<>() {
                    @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                        int dot = name.lastIndexOf('.');
                        if (attributes.isRegularFile() && dot > 0 && name.substring(0, dot).contains(query)) {
                            String type = name.substring(dot + 1);
                            if (types.contains(type)) matches.put(file, type);
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override public FileVisitResult visitFileFailed(Path file, IOException failure) {
                        unreadable.add(root.toString());
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException failure) {
                unreadable.add(root.toString());
            }
        }
        List<?> items = matches.entrySet().stream().skip(offset).limit(limit).map(entry -> Map.of(
                "name", entry.getKey().getFileName().toString(), "path", entry.getKey().toString(),
                "extension", entry.getValue())).toList();
        return ProjectAccess.fields("items", items, "total", matches.size(), "offset", offset, "limit", limit,
                "roots", roots.stream().map(Path::toString).toList(), "partially_read_roots", unreadable);
    }
}

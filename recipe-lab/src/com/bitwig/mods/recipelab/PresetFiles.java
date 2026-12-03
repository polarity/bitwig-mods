package com.bitwig.mods.recipelab;

import java.nio.file.*;
import java.util.Locale;

/** Local, bounded immutable input copy; shared by the picker and recipe contract. */
final class PresetFiles {
    static final long MAX_BYTES = 16 * 1024 * 1024;
    static Path path(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Choose a local FX preset first.");
        Path path = Path.of(value).normalize();
        if (!path.isAbsolute() || path.getFileName() == null || !path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".bwpreset"))
            throw new IllegalArgumentException("Use an absolute .bwpreset path.");
        return path;
    }
    static Path stage(Path input, Path directory) throws java.io.IOException {
        if (!Files.isRegularFile(input) || Files.size(input) == 0 || Files.size(input) > MAX_BYTES)
            throw new java.io.IOException("Preset is missing, empty or exceeds 16 MiB: " + input);
        Files.createDirectories(directory);
        Path copy = directory.resolve("preset-" + java.util.UUID.randomUUID() + ".bwpreset");
        try (var source = Files.newInputStream(input)) {
            copy(source,copy,path -> Files.newOutputStream(path,StandardOpenOption.CREATE_NEW));
        }
        return copy;
    }

    interface Sink { java.io.OutputStream open(Path path) throws java.io.IOException; }
    static void copy(java.io.InputStream source, Path destination, Sink sink) throws java.io.IOException {
        // Validate the bounded read before creating the destination. Never remove
        // a pre-existing path if CREATE_NEW refuses it.
        byte[] data=source.readNBytes((int)MAX_BYTES+1);
        if(data.length==0 || data.length>MAX_BYTES)throw new java.io.IOException("Preset changed size during copy.");
        boolean created=false;
        try(var target=sink.open(destination)) {
            created=true;
            target.write(data);
        } catch(java.io.IOException|RuntimeException|Error failure) {
            if(created)try{Files.deleteIfExists(destination);}catch(java.io.IOException cleanup){failure.addSuppressed(cleanup);}
            throw failure;
        }
    }
}

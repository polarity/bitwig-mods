package com.bitwig.mods.recipelab;

import bml.api.Bml;
import java.nio.file.*;
import java.time.Duration;
import java.util.List;

/** A separate chooser process keeps Swing out of the host's headless JVM. */
final class PresetPicker {
    static Path choose(Path current) throws Exception {
        Path bin = Path.of(System.getProperty("java.home"), "bin");
        boolean windows = System.getProperty("os.name", "").startsWith("Windows");
        Path executable = bin.resolve(windows ? "javaw.exe" : "java");
        if (windows && !Files.isRegularFile(executable)) executable = bin.resolve("java.exe");
        Path jar=Bml.mod("recipe-lab").resource("preset-dialog");
        return PresetProcess.choose(List.of(executable.toString(),"-Djava.awt.headless=false","-cp",jar.toString(),
                "com.bitwig.mods.recipelab.PresetDialogMain",PresetProcess.argument(current)),Duration.ofMinutes(10));
    }
}

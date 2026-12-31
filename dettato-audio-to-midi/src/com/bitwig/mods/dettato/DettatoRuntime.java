package com.bitwig.mods.dettato;

import bml.api.Bml;
import patchbay.mods.audio_analysis_runtime.Commands;
import patchbay.mods.audio_analysis_runtime.Installer;
import patchbay.mods.audio_analysis_runtime.Jobs;
import patchbay.mods.audio_analysis_runtime.Platform;
import patchbay.mods.audio_analysis_runtime.PythonBuild;
import patchbay.mods.audio_analysis_runtime.RuntimePaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class DettatoRuntime {
    private static final Bml.Mod MOD = Bml.mod("dettato-audio-to-midi");
    private static final Duration TIMEOUT = Duration.ofMinutes(45);
    private final RuntimePaths paths = new RuntimePaths(MOD.resource("runtime").resolve("dettato-2.0.1"),
        MOD.resource("engine"), Platform.current());
    private final Path ready = paths.home().resolve("ready");

    boolean ready() {
        return Files.isRegularFile(ready) && Files.isRegularFile(paths.python());
    }

    List<String> setupDescription() {
        return List.of("Downloads portable Python, CPU PyTorch, Dettato and its model weights.",
            "Install in " + paths.home(), "After setup, audio is processed locally and offline.");
    }

    void setup(Jobs.Control control) throws IOException, InterruptedException {
        if (ready()) return;
        Files.createDirectories(paths.home());
        if (!Files.isRegularFile(paths.python())) {
            if (!Files.isRegularFile(paths.basePython())) {
                var python = PythonBuild.of(paths.os(), Platform.currentArch());
                if (python == null) throw new IOException("No portable Python build is available for this platform");
                Installer.installPython(paths, python, control);
            }
            control.phase("Creating the Dettato environment");
            run(control, "venv", false, Commands.createVenv(paths.basePython(), paths.venv()));
        }
        control.phase("Installing PyTorch and Dettato");
        run(control, "pip", false, packageInstall(paths.os(), Platform.currentArch(), paths.python()));
        control.phase("Downloading Dettato model weights");
        worker(control, "setup", false);
        control.check();
        Files.writeString(ready, "ready\n");
    }

    static List<String> packageInstall(Platform.Os os, Platform.Arch arch, Path python) {
        List<String> command = new ArrayList<>(List.of(python.toString(), "-I", "-m", "pip", "install",
            "--disable-pip-version-check", "--no-input", "--only-binary=:all:",
            "--index-url", "https://pypi.org/simple", "dettato==2.0.1"));
        if (os == Platform.Os.MACOS) {
            if (arch == Platform.Arch.X86_64) {
                // This Intel wheel uses the NumPy 1.x ABI.
                command.addAll(List.of("torch==2.2.2", "numpy<2"));
            } else {
                command.add("torch==2.11.0"); // Apple silicon wheel also supports macOS 12 and 13.
            }
        } else {
            command.addAll(List.of("--extra-index-url", "https://download.pytorch.org/whl/cpu", "torch==2.15.0+cpu"));
        }
        return command;
    }

    void transcribe(Path input, Path output, Jobs.Control control) throws IOException, InterruptedException {
        worker(control, "transcribe", true, input.toString(), output.toString());
    }

    private void worker(Jobs.Control control, String operation, boolean offline, String... arguments)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(paths.python().toString(), "-I", "-u",
            paths.engine().resolve("transcribe.py").toString(), operation));
        command.addAll(List.of(arguments));
        run(control, operation, offline, command);
    }

    private void run(Jobs.Control control, String phase, boolean offline, List<String> command)
            throws IOException, InterruptedException {
        var environment = Map.of("HF_HOME", paths.huggingFace().toString(),
            "HF_HUB_OFFLINE", offline ? "1" : "0", "HF_HUB_DISABLE_XET", "1");
        var result = control.run(command, environment, paths.home(), "dettato-" + phase, TIMEOUT);
        if (result.ok()) return;
        if (result.timedOut()) throw new IOException("Dettato " + phase + " timed out");
        String detail = result.output().lines()
            .filter(line -> line.startsWith("Dettato error: ") || line.startsWith("ERROR:"))
            .reduce((first, last) -> last).orElse("Worker exited with status " + result.exitCode());
        throw new IOException(detail.substring(0, Math.min(detail.length(), 260)));
    }
}

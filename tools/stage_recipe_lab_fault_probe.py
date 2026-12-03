"""Stage a separate Recipe Lab host-test workspace; never add fault switches to a production ZIP."""

import argparse
from pathlib import Path
import shutil


def stage(destination):
    repo = Path(__file__).resolve().parent.parent
    destination.mkdir(parents=True, exist_ok=False)
    shutil.copytree(repo / "tools", destination / "tools", ignore=shutil.ignore_patterns("__pycache__"))
    shutil.copytree(repo / "recipe-lab", destination / "recipe-lab")
    source = destination / "recipe-lab/src/com/bitwig/mods/recipelab"

    def replace(name, old, new):
        path = source / name
        text = path.read_text(encoding="utf-8")
        assert text.count(old) == 1, (name, old)
        path.write_text(text.replace(old, new), encoding="utf-8", newline="\n")

    replace("NativeSweep.java", "source.project().waj().asyncExec(finish);",
            'FaultInjection.callback("prepare", () -> source.project().waj().asyncExec(finish));')
    replace("NativePrint.java", 'progress.accept("Preparing the native bounce...");',
            'FaultInjection.failPrint();\n            progress.accept("Preparing the native bounce...");')
    replace("NativePrint.java", 'p.source().track().cHZ().beI((Wg) lane, true);',
            '{ p.source().track().cHZ().beI((Wg) lane, true); FaultInjection.cleanup(); }')
    replace("NativePrint.java", 'oIf.beI(owned.device(), () -> prepared.source().project().waj().asyncExec(() ->',
            'oIf.beI(owned.device(), () -> FaultInjection.callback("capture", () -> prepared.source().project().waj().asyncExec(() ->')
    replace("NativePrint.java", '})), error -> result.completeExceptionally', '}))), error -> result.completeExceptionally')
    replace("NativePrint.java", 'lane.beI((gZu) audio, context);',
            'lane.beI((gZu) audio, context); FaultInjection.placement("in-place");')
    replace("NativePrint.java", 'track.ZNA().DYQ().beI((gZu) audio, context);',
            'track.ZNA().DYQ().beI((gZu) audio, context); FaultInjection.placement("new-track");')
    replace("NativePrint.java", 'wrapper.setIsMuted(true);',
            '{ wrapper.setIsMuted(true); FaultInjection.placement("muted"); }')
    replace("NativePrint.java", 'command -> p.source().project().waj().asyncExec(command), () -> {',
            'command -> FaultInjection.recovery(() -> p.source().project().waj().asyncExec(command)), () -> {')
    replace("NativeReverse.java", 'oIf.beI(reverb, () -> dispatch(() -> RunRecovery.ifPending(result, () -> {',
            'oIf.beI(reverb, () -> FaultInjection.callback("reverse-capture", () -> dispatch(() -> RunRecovery.ifPending(result, () -> {')
    replace("NativeReverse.java", '})), error -> result.completeExceptionally', '}))), error -> result.completeExceptionally')
    replace("NativeReverse.java", 'var analysis = ReverseAudio.analyze(wet, horizon, seconds, plan.recipe().tail());',
            'FaultInjection.reverseAnalysis();\n                        var analysis = ReverseAudio.analyze(wet, horizon, seconds, plan.recipe().tail());')
    replace("NativeReverse.java", 'owner.Gef((com.bitwig.flt.document.core.master.sJU) work);',
            'owner.Gef((com.bitwig.flt.document.core.master.sJU) work); FaultInjection.reversePlacement();')
    replace("NativeReverse.java", 'device.getEnabled().setValue(false);',
            '{ device.getEnabled().setValue(false); FaultInjection.reverseCleanup(); }')
    (source / "FaultInjection.java").write_text('''package com.bitwig.mods.recipelab;
import bml.api.Bml;
import java.nio.file.Files;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
final class FaultInjection {
    static final Bml.Mod MOD = Bml.mod("recipe-lab");
    static String mode() {
        try { return Files.readString(MOD.resource("renders").resolve("qa-case.txt")).strip(); }
        catch (Exception ignored) { return "none"; }
    }
    static void callback(String stage, Runnable callback) {
        if (stage.equals("reverse-capture") && (mode().equals("reverse-hold") || mode().equals("reverse-place") || mode().equals("reverse-cleanup"))) {
            MOD.log("QA reverse precommit ready; capture held 15 seconds");
            CompletableFuture.delayedExecutor(15, TimeUnit.SECONDS).execute(callback);
            return;
        }
        if (stage.equals("prepare") && mode().equals("edit-prepare")) {
            MOD.log("QA source-edit preparation ready; callback held 15 seconds");
            CompletableFuture.delayedExecutor(15, TimeUnit.SECONDS).execute(callback);
            return;
        }
        if (stage.equals("capture") && mode().startsWith("place-")) {
            MOD.log("QA placement precommit ready; capture held 15 seconds");
            CompletableFuture.delayedExecutor(15, TimeUnit.SECONDS).execute(callback);
            return;
        }
        if (!mode().equals(stage)) { callback.run(); return; }
        MOD.log("QA withholding " + stage + " callback for 32 seconds");
        CompletableFuture.delayedExecutor(32, TimeUnit.SECONDS).execute(() -> {
            MOD.log("QA delivering late " + stage + " callback");
            callback.run();
        });
    }
    static void failPrint() {
        if (mode().equals("cleanup")) throw new IllegalStateException("QA injected print failure; originals untouched.");
    }
    static void cleanup() {
        if (mode().equals("cleanup")) {
            MOD.log("QA failing cleanup after first owned lane removal");
            throw new AssertionError("QA injected partial cleanup failure");
        }
    }
    static void placement(String checkpoint) {
        if (mode().equals("place-" + checkpoint)) {
            MOD.log("QA throwing after audio placement checkpoint " + checkpoint);
            throw new IllegalStateException("QA injected placement failure at " + checkpoint + "; WAV retained.");
        }
    }
    static void recovery(Runnable callback) {
        if (!mode().startsWith("place-")) { callback.run(); return; }
        MOD.log("QA placement rolled back; failure cleanup held 15 seconds");
        CompletableFuture.delayedExecutor(15, TimeUnit.SECONDS).execute(callback);
    }
    static void reverseAnalysis() {
        if (!mode().equals("reverse-worker")) return;
        MOD.log("QA withholding reverse analysis worker for 32 seconds");
        try { Thread.sleep(32000); }
        catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new IllegalStateException(error); }
        MOD.log("QA delivering late reverse analysis worker");
    }
    static void reversePlacement() {
        if (!mode().equals("reverse-place") && !mode().equals("reverse-cleanup")) return;
        MOD.log("QA reverse throwing after working-track ordering removal");
        throw new IllegalStateException("QA reverse partial placement failure; WAV retained.");
    }
    static void reverseCleanup() {
        if (!mode().equals("reverse-cleanup")) return;
        MOD.log("QA reverse throwing after recovery disabled owned Reverb");
        throw new AssertionError("QA reverse recovery cleanup failure");
    }
}
''', encoding="utf-8", newline="\n")
    path = destination / "recipe-lab/mod.json"
    text = path.read_text(encoding="utf-8").replace('"version": "0.1.0-dev.18"', '"version": "0.1.0-dev.18-qa.1"')
    path.write_text(text, encoding="utf-8", newline="\n")
    print(destination)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("destination", type=Path)
    stage(parser.parse_args().destination)

package com.bitwig.mods.dettato;

import bml.actions.ActionContext;
import bml.actions.ActionProvider;
import bml.actions.Actions;
import patchbay.mods.audio_analysis_runtime.Dialogs;
import patchbay.mods.audio_analysis_runtime.Jobs;
import patchbay.mods.audio_analysis_runtime.RuntimeActions;
import patchbay.mods.audio_analysis_runtime.Ui;

import java.nio.file.Files;
import java.util.concurrent.TimeUnit;

public final class DettatoActions implements ActionProvider {
    static final String TITLE = "Audio to MIDI with Dettato";

    @Override
    public void declare(Actions actions) {
        actions.action("dettato_audio_to_midi", TITLE)
            .in(RuntimeActions.audioClipMenus())
            .menuOnly()
            .visibleWhen(context -> ClipConversion.selected(context) != null)
            .onRun(DettatoActions::run);
    }

    private static void run(ActionContext context) {
        var clip = ClipConversion.selected(context);
        if (clip == null) return;
        var conversion = new ClipConversion(clip);
        var runtime = new DettatoRuntime();
        if (runtime.ready()) {
            start(conversion, runtime);
        } else {
            Dialogs.confirm(context.widget(), "Set Up Dettato…", runtime.setupDescription(),
                () -> start(conversion, runtime));
        }
    }

    private static void start(ClipConversion clip, DettatoRuntime runtime) {
        Jobs.start(TITLE, control -> {
            runtime.setup(control);
            var work = Files.createTempDirectory("bitwig-dettato-");
            var prefix = work.resolve("clip");
            var wave = work.resolve("clip.wav");
            var notes = work.resolve("notes.tsv");
            try {
                control.phase("Rendering the Arranger clip");
                var render = control.onUi(() -> clip.render(prefix));
                render.get(10, TimeUnit.MINUTES);
                control.check();
                if (!Files.isRegularFile(wave)) throw new IllegalStateException("Bitwig did not write the rendered audio");
                control.phase("Transcribing notes with Dettato");
                runtime.transcribe(wave, notes, control);
                var tracks = NoteTracks.read(notes);
                control.phase("Adding instrument tracks");
                int count = control.onUi(() -> clip.insert(tracks));
                if (count == 0) Ui.notify("Dettato found no notes in this clip");
                else Ui.notify("Dettato added " + count + (count == 1 ? " instrument track" : " instrument tracks"));
            } finally {
                Files.deleteIfExists(notes);
                Files.deleteIfExists(wave);
                Files.deleteIfExists(work);
            }
        });
    }
}

package com.bitwig.mods.dettato;

import bitwig.obf.Arq; // Bitwig render job
import bitwig.obf.DyF; // Arranger audio clip
import bitwig.obf.OaR; // render job type
import bitwig.obf.Pb; // Arranger clip
import bitwig.obf.PiT; // mixer track
import bitwig.obf.ZSE; // selection with a list of items
import bitwig.obf.bju; // view selection
import bitwig.obf.c1N; // native instrument note
import bitwig.obf.dhb; // pending undo step
import bitwig.obf.eOj; // a selection wrapper around an Arranger clip
import bitwig.obf.fmW; // standalone Arranger audio export entry
import bitwig.obf.rll; // render options
import bitwig.obf.vT; // render tap
import bitwig.obf.yvd; // WAV encoding
import bml.actions.ActionContext;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.api.document.ApiProject;
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.document.core.master.dEy;
import com.bitwig.flt.document.core.master.sJU;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

final class ClipConversion {
    private static final VarHandle UNDO_EMPTY = undoEmptyFlag();
    private final DyF clip;
    private final PiT track;
    private final CmH document;
    private final double start;
    private final double end;
    private double[] tempo;

    ClipConversion(DyF clip) {
        this.clip = clip;
        track = clip.daO();
        document = clip.QfO();
        start = clip.ie();
        end = clip.oiY();
    }

    static DyF selected(ActionContext context) {
        if (!(context.selection() instanceof bju view) || !(view.unz().ogS() instanceof ZSE selection)) return null;
        List<?> items = selection.bK_();
        if (items == null || items.size() != 1) return null;
        Object item = items.getFirst();
        if (item instanceof eOj wrapper) item = wrapper.qVz();
        return item instanceof DyF audio && audio.daO() != null && audio.oiY() > audio.ie() ? audio : null;
    }

    CompletableFuture<Void> render(Path prefix) {
        checkSource();
        String reason = document.RiZ();
        if (reason != null) throw new IllegalStateException(reason);
        if (!document.U3g() || document.QfO() != null) throw new IllegalStateException("Bitwig cannot render audio right now");
        // Track-range export must contain only the chosen Arranger clip.
        for (Object item : track.CGR().beI()) {
            if (item instanceof Pb other && other != clip && other.ie() < end && other.oiY() > start) {
                throw new IllegalStateException("The selected clip overlaps another clip on its track");
            }
        }
        tempo = tempoSnapshot();
        var settings = rll.beI(vT.beI); // Pre FX
        var format = settings.kwH();
        format.JTf(true);
        format.beI(yvd.sCA); // 32-bit float WAV
        format.beI(48000);
        var render = new Render(document, track, prefix, start, end);
        render.Gef(settings);
        return render.done;
    }

    int insert(List<NoteTracks.Track> tracks) {
        checkSource();
        if (!java.util.Arrays.equals(tempo, tempoSnapshot())) {
            throw new IllegalStateException("Project tempo changed during transcription. Run Dettato again");
        }
        var transport = document.jPe();
        var converted = NoteTracks.toBeats(tracks, start, end, transport::BBg);
        if (converted.isEmpty()) return 0;
        var project = new ApiProject(document);
        var factory = project.getFactory();
        var parent = track.QJW();
        int position = parent.xDy().indexOf(track);
        if (position < 0) throw new IllegalStateException("The source track is no longer in the Arranger");
        var history = document.Wtv();
        if (history.Hqm().Gef()) throw new IllegalStateException("Finish the current Bitwig edit before adding the notes");
        var undo = new dEy();
        if (!undo.beI(document, DettatoActions.TITLE)) {
            throw new IllegalStateException("Finish the current Bitwig edit before adding the notes");
        }
        try {
            var pending = history.y3f();
            if (pending == null) throw new IllegalStateException("Bitwig did not open an Undo step");
            project.runAsOneModification(() -> {
                try {
                    int index = position + 1;
                    for (var output : converted) {
                        var instrument = factory.createInstrumentTrack();
                        instrument.setTitle(output.name());
                        parent.beI((sJU) ((ApiObject) instrument).getTarget(), index++);
                        var notes = factory.createNoteClip(false);
                        notes.setTitle(output.name());
                        notes.setTime(start);
                        notes.setDuration(end - start);
                        notes.setLoopStart(0);
                        notes.setLoopDuration(end - start);
                        notes.setIsLoopEnabled(false);
                        instrument.clipTimeline().addEvent(notes);

                        // An attached Arranger clip supplies the tempo context used to add notes.
                        var timeline = notes.getContent().getEventTimeline();
                        for (var note : output.notes()) {
                            var event = factory.createInstrumentNote(output.channel(), note.key(), note.start(),
                                note.end() - note.start(), 0, 0);
                            // The native setter used by Bitwig's API is mapped across platforms.
                            ((c1N) ((ApiObject) event).getTarget()).beI(note.velocity() / 127.0);
                            timeline.addEvent(event);
                        }
                    }
                } catch (RuntimeException | LinkageError | AssertionError failure) {
                    // Same inverse-change sequence as Agent Bridge's PendingUndo.
                    while (pending.LYs()) {
                        pending.BCC();
                        history.jTs();
                    }
                    UNDO_EMPTY.set(pending, true);
                    throw failure;
                }
            });
            return converted.size();
        } catch (RuntimeException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException("Bitwig could not insert the note clips", failure);
        } finally {
            undo.Gef();
        }
    }

    private static VarHandle undoEmptyFlag() {
        try {
            return MethodHandles.privateLookupIn(dhb.class, MethodHandles.lookup())
                .findVarHandle(dhb.class, "iMb", boolean.class);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Bitwig's pending Undo step is incompatible", failure);
        }
    }

    private void checkSource() {
        if (document == null || document.M_() || clip.daO() != track || track.QJW() == null
            || clip.ie() != start || clip.oiY() != end || !track.CGR().beI().contains(clip)) {
            throw new IllegalStateException("The source clip moved, changed length, or was removed");
        }
    }

    private double[] tempoSnapshot() {
        var transport = document.jPe();
        int segments = (int) Math.clamp(Math.ceil((end - start) * 4), 1, 8192);
        double[] times = new double[segments + 1];
        for (int i = 0; i <= segments; i++) {
            times[i] = transport.BBg(i == segments ? end : start + (end - start) * i / segments);
        }
        return times;
    }

    private static final class Render extends Arq {
        private final PiT track;
        private final CompletableFuture<Void> done = new CompletableFuture<>();

        Render(CmH document, PiT track, Path prefix, double start, double end) {
            super(document);
            this.track = track;
            beI(new fmW(track, start, end, document.PqZ().DYQ(), prefix.toString(), true));
        }

        @Override public String beI() { return "Rendering audio for Dettato"; }
        @Override public OaR Gef() { return OaR.beI; }
        @Override public boolean Heb() { return true; }
        @Override public void sCA() {} // export only, with no project edit
        @Override public void beI(rll options) { options.Gef(List.of(track)); }

        @Override public void beI(boolean successful, String detail) {
            try {
                super.beI(successful, detail);
                if (successful) done.complete(null);
                else done.completeExceptionally(new IllegalStateException(
                    detail == null || detail.isBlank() ? "Bitwig did not finish rendering the clip" : detail));
            } catch (RuntimeException | LinkageError | AssertionError failure) {
                done.completeExceptionally(failure);
            }
        }
    }
}

package com.bitwig.mods.productionlogger;

import bitwig.obf.Ae2; // native parameter atom
import bitwig.obf.Bsy; // Convolution resource atom.
import bitwig.obf.CHK; // Boolean base-value setter
import bitwig.obf.LrQ; // Detached file document.
import bitwig.obf.PfS; // Document-attached device component.
import bitwig.obf.QlU; // Native string value store.
import bitwig.obf.XAe; // Application file notifications.
import bitwig.obf.a3u; // Native preset and clip writer.
import bitwig.obf.cbF;
import bitwig.obf.dgR; // project Undo manager
import bitwig.obf.diF; // project Undo history
import bitwig.obf.eeC; // Native text editor focus lifecycle.
import bitwig.obf.eem; // Native multiline editor text model.
import bitwig.obf.eqS; // native string panel value
import bitwig.obf.iC2; // loop region
import bitwig.obf.jTE; // Detached device preset.
import bitwig.obf.kh; // continuous base-value setter
import bitwig.obf.lpr;
import bitwig.obf.xdh;
import bitwig.obf.xxu; // indexed base-value setter
import bitwig.obf.zD; // cue and loop timeline
import bml.api.At;
import bml.api.Arg;
import bml.api.Bml;
import bml.api.Hook;
import bml.api.This;
import bml.notifications.Notifications;
import com.bitwig.flt.app.Hvv; // main application
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.document.core.master.device.JDx; // Device-component properties.
import com.bitwig.flt.document.core.master.device.QFr; // Native modulator.
import com.bitwig.flt.document.core.master.device.ZFS;
import com.bitwig.flt.document.core.master.device.aII;
import com.bitwig.flt.document.core.master.device.eKb; // document's module collection
import com.bitwig.flt.document.core.master.device.itZ; // Device and track modulator grid.
import com.bitwig.flt.document.core.master.device.nWI;
import com.bitwig.flt.document.core.master.device.ogX; // hosted plug-in base parameter
import com.bitwig.flt.document.core.master.device.rMD; // port connection atom
import com.bitwig.flt.document.core.master.device.sgH; // native device
import com.bitwig.flt.document.core.master.device.vQq; // module position atom
import com.bitwig.flt.packaging.core.SJF;
import com.bitwig.ramona.core.Vyh; // String binding with an owning document atom.
import com.bitwig.ramona.core.ytz; // document node

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public final class ProductionLogger {
    private static final Bml.Mod MOD = Bml.mod("production-logger");
    private static final ScheduledThreadPoolExecutor WORKER = new ScheduledThreadPoolExecutor(1, task -> {
        var thread = new Thread(task, "BML-ProductionLogger");
        thread.setDaemon(true);
        return thread;
    });
    static { WORKER.setRemoveOnCancelPolicy(true); }
    private static final ExecutorService JOURNAL = Executors.newSingleThreadExecutor(task -> {
        var thread = new Thread(task, "BML-ProductionJournal");
        thread.setDaemon(true);
        return thread;
    });

    private static volatile GridRecording active;
    private static volatile GridRecording finishing;
    private static final Map<CmH, ProjectJournal.Take> RECENT = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<File, PendingPreset> PENDING_PRESETS = new WeakHashMap<>();
    private static final AtomicLong JOURNAL_VERSION = new AtomicLong();

    record JournalStatus(boolean busy, boolean recording, boolean failed, ProjectJournal.Take take,
                         List<ProjectJournal.Line> latest) {}
    private record PendingPreset(GridRecording recording, String name, String deviceType) {}

    private ProductionLogger() {}

    @Hook(target = LrQ.class, method = "beI(Ljava/io/File;ZZ)V", at = At.ENTRY, id = "device-preset-save-request")
    public static void presetSaveRequested(@This LrQ document, @Arg(0) File file) {
        var recording = active;
        if (recording == null || !(document instanceof jTE preset) || file == null
                || !file.getName().toLowerCase(Locale.ROOT).endsWith(".bwpreset")) return;
        capture(recording, () -> {
            var app = Hvv.mEL();
            var window = app == null ? null : app.LRq();
            var tab = window == null ? null : window.DYQ();
            if (tab == null || tab.Anf() != recording.project) return;
            var metadata = preset.BBg();
            String stem = file.getName().substring(0, file.getName().length() - ".bwpreset".length());
            var pending = new PendingPreset(recording, GridState.label(metadata.MgQ(), stem),
                    GridState.label(metadata.BBg(), ""));
            synchronized (PENDING_PRESETS) {
                PENDING_PRESETS.put(file, pending);
            }
        });
    }

    @Hook(target = a3u.class, method = "Gef()V", at = At.REPLACE_CALL, callOwner = XAe.class,
            call = "Gef(Ljava/io/File;)V", id = "device-preset-saved")
    public static void presetSaved(File file) {
        XAe.Gef(file);
        PendingPreset pending;
        synchronized (PENDING_PRESETS) {
            pending = PENDING_PRESETS.remove(file);
        }
        if (pending == null || pending.recording() != active) return;
        var recording = pending.recording();
        capture(recording, () -> {
            long at = recording.files.now();
            String path = file.toPath().toAbsolutePath().normalize().toString();
            var event = new SessionFiles.Event("device_preset_saved", at,
                    "Saved device preset \"" + pending.name() + "\".",
                    Map.of("preset", Map.of("name", pending.name(), "path", path, "device_type", pending.deviceType())),
                    List.of("Preset file: " + path));
            recording.project.waj().asyncExec(() -> capture(recording, () -> recording.append(event)));
        });
    }

    @Hook(target = eKb.class, method = "beI(Lcom/bitwig/flt/document/core/master/device/wh2;I)V", at = At.ENTRY, id = "module-insertion")
    public static void beforeInsert(@This eKb collection) { beforeCollectionChange(collection); }

    @Hook(target = eKb.class, method = "beI(Lcom/bitwig/flt/document/core/master/device/wh2;IZ)V", at = At.ENTRY, id = "module-removal")
    public static void beforeRemove(@This eKb collection) { beforeCollectionChange(collection); }

    @Hook(target = eKb.class, method = "ccv()V", at = At.ENTRY, id = "module-clear")
    public static void beforeClear(@This eKb collection) { beforeCollectionChange(collection); }

    private static void beforeCollectionChange(eKb collection) {
        GridRecording recording = active;
        if (recording != null && collection instanceof nWI grid) capture(recording, () -> recording.beforeChange(grid));
        else if (collection instanceof itZ) beforeProjectNode(collection);
    }

    @Hook(target = vQq.class, method = "ymo(I)V", at = At.ENTRY, id = "module-position-x")
    public static void beforePositionX(@This vQq module) { beforePositionChange(module); }

    @Hook(target = vQq.class, method = "PJ3(I)V", at = At.ENTRY, id = "module-position-y")
    public static void beforePositionY(@This vQq module) { beforePositionChange(module); }

    private static void beforePositionChange(vQq module) {
        if (module instanceof ZFS) beforeModuleChange(module);
        else if (module instanceof QFr) beforeProjectNode(module);
    }

    @Hook(target = Bsy.class, method = "Gef(LOZ2;)V", at = At.ENTRY, id = "convolution-resource")
    public static void beforeConvolutionResource(@This Bsy atom) { beforeProjectNode(atom); }

    @Hook(target = vQq.class, method = "SQL(Z)V", at = At.ENTRY, id = "modulator-activation")
    public static void beforeModulatorActivation(@This vQq atom) {
        if (atom instanceof QFr) beforeProjectNode(atom);
    }

    @Hook(target = JDx.class, method = "wGt(Ljava/lang/String;)V", at = At.ENTRY, id = "modulator-name")
    public static void beforeModulatorName(@This JDx atom) {
        if (atom instanceof QFr) beforeProjectNode(atom);
    }

    @Hook(target = JDx.class, method = "wGt(Ljava/lang/String;)V", at = At.ENTRY, id = "grid-label-text")
    public static void beforeLabelText(@This JDx node, @Arg(0) String next) {
        var recording = active;
        if (recording != null && node instanceof ZFS module && module.cd_() == recording.project && module.Yd()) {
            capture(recording, () -> {
                if (GridState.hasType(module, SJF.S1Z)) recording.beforeGridText(module, module, module.af(), next);
            });
        }
    }

    @Hook(target = QlU.class, method = "Bqk(Ljava/lang/String;)V", at = At.ENTRY, id = "grid-comment-text")
    public static void beforeCommentText(@This QlU value, @Arg(0) String next) {
        var recording = active;
        if (recording != null && value instanceof eqS atom && atom.cd_() == recording.project && atom.Yd()) {
            capture(recording, () -> {
                if (GridState.isCommentText(atom) && atom.BBg(ZFS.class) instanceof ZFS module) {
                    recording.beforeGridText(atom, module, atom.af(), next);
                }
            });
        }
    }

    @Hook(target = eeC.class, method = "jO_()V", at = At.ENTRY, id = "grid-text-editor-ended")
    public static void gridTextEditorEnded(@This eeC editor) {
        var recording = active;
        if (recording == null) return;
        capture(recording, () -> {
            ytz atom = editor.sLx() instanceof eem text && text.beI() instanceof Vyh binding ? binding.J_() : null;
            recording.project.waj().asyncExec(() -> capture(recording, () -> recording.commitGridText(atom)));
        });
    }

    private static void beforeProjectNode(ytz node) {
        GridRecording recording = active;
        if (recording == null || !recording.project.Yd()) return;
        capture(recording, () -> {
            Object project = node instanceof PfS component ? component.cd_() : node.BBg(CmH.class);
            if (project == recording.project) recording.markProjectChange();
        });
    }

    @Hook(target = rMD.class, method = "Gef(Lcom/bitwig/flt/document/core/master/device/GoC;)V", at = At.ENTRY, id = "cable-setter")
    public static void beforeCableChange(@This rMD port) {
        if (port instanceof aII) beforeModuleChange(port);
    }

    @Hook(target = kh.class, method = "tWW(D)V", at = At.ENTRY, id = "continuous-parameter")
    public static void beforeContinuousChange(@This kh parameter) {
        if (parameter instanceof xdh) beforeParameter(parameter);
    }

    @Hook(target = CHK.class, method = "Heb(Z)V", at = At.ENTRY, id = "boolean-parameter")
    public static void beforeBooleanChange(@This CHK parameter) {
        if (parameter instanceof cbF) beforeParameter(parameter);
    }

    @Hook(target = xxu.class, method = "wGt(I)V", at = At.ENTRY, id = "indexed-parameter")
    public static void beforeIndexedChange(@This xxu parameter) {
        if (parameter instanceof lpr) beforeParameter(parameter);
    }

    @Hook(target = ogX.class, method = "jTs(D)V", at = At.ENTRY, id = "hosted-parameter")
    public static void beforeHostedChange(@This ogX parameter) { beforeParameter(parameter); }

    @Hook(target = zD.class, method = "BBg(Z)V", at = At.ENTRY, id = "transport-loop-enabled")
    public static void beforeLoopToggle(@This zD timeline) {
        markTransportLoop(timeline, false);
    }

    @Hook(target = iC2.class, method = "mEL(D)V", at = At.ENTRY, id = "transport-loop-length")
    public static void beforeLoopLength(@This iC2 region) {
        markTransportLoop(region, true);
    }

    @Hook(target = iC2.class, method = "BCC(D)V", at = At.ENTRY, id = "transport-loop-position")
    public static void beforeLoopPosition(@This iC2 region) {
        markTransportLoop(region, true);
    }

    private static void markTransportLoop(Object source, boolean isRegion) {
        GridRecording recording = active;
        if (recording == null || !recording.project.Yd()) return;
        capture(recording, () -> {
            var loop = recording.project.jPe().G1p();
            if (source == (isRegion ? loop.mEL() : loop)) recording.markTransportChange();
        });
    }

    private static void beforeParameter(Ae2 atom) {
        GridRecording recording = active;
        if (recording == null || !recording.project.Yd()) return;
        capture(recording, () -> {
            if (atom.cd_() != recording.project) return;
            if (atom instanceof ogX hosted && hosted.Q1() != null && hosted.Q1().jOe() != null) {
                recording.beforeParameter(hosted, hosted.Q1().jOe(), null);
            } else if (atom.BBg(ZFS.class) instanceof ZFS module && module.L_() instanceof nWI grid) {
                recording.beforeChange(grid);
            } else if (atom.BBg(QFr.class) instanceof QFr source) {
                recording.beforeParameter(atom, null, source);
            } else if (atom.BBg(sgH.class) instanceof sgH device) {
                recording.beforeParameter(atom, device, null);
            } else {
                recording.markProjectChange();
            }
        });
    }

    // Bitwig registers a serializable document mutation before running its edit callback.
    @Hook(target = dgR.class, method = "Gef(Lcom/bitwig/ramona/core/ytz;Ldgm;Ljava/lang/Runnable;)V",
            at = At.ENTRY, id = "project-mutation")
    public static void beforeProjectMutation(@This dgR manager, @Arg(0) ytz owner) {
        markProjectMutation(manager, owner);
    }

    @Hook(target = diF.class, method = "beI(Ldfz;Lcom/bitwig/ramona/core/ytz;Ljava/lang/Object;)V",
            at = At.ENTRY, id = "history-property")
    public static void beforeHistoryProperty(@This diF history, @Arg(1) ytz owner) {
        markProjectMutation(history.beI(), owner);
    }

    @Hook(target = diF.class, method = "beI(Ldgf;Lcom/bitwig/ramona/core/ytz;Lcom/bitwig/ramona/core/ytz;IZ)V",
            at = At.ENTRY, id = "history-child-insertion")
    public static void beforeHistoryInsert(@This diF history, @Arg(1) ytz owner) {
        markProjectMutation(history.beI(), owner);
    }

    @Hook(target = diF.class, method = "Gef(Ldgf;Lcom/bitwig/ramona/core/ytz;Lcom/bitwig/ramona/core/ytz;IZ)V",
            at = At.ENTRY, id = "history-child-removal")
    public static void beforeHistoryRemove(@This diF history, @Arg(1) ytz owner) {
        markProjectMutation(history.beI(), owner);
    }

    @Hook(target = diF.class, method = "beI(Ldgg;Lcom/bitwig/ramona/core/ytz;Lcom/bitwig/ramona/core/ytz;ZZ)V",
            at = At.ENTRY, id = "history-child-replacement")
    public static void beforeHistoryReplace(@This diF history, @Arg(1) ytz owner) {
        markProjectMutation(history.beI(), owner);
    }

    private static void markProjectMutation(dgR manager, ytz owner) {
        GridRecording recording = active;
        if (recording == null || manager.BBg() != recording.project || !recording.project.Yd()) return;
        capture(recording, () -> {
            // Grid edits and device parameter gestures have their own local samples.
            if (owner instanceof nWI || owner.BBg(nWI.class) instanceof nWI) return;
            if ((owner instanceof xdh || owner instanceof cbF || owner instanceof lpr || owner instanceof ogX)
                    && owner.BBg(sgH.class) instanceof sgH) return;
            recording.markProjectChange();
        });
    }

    private static void beforeModuleChange(ytz node) {
        GridRecording recording = active;
        if (recording == null) return;
        capture(recording, () -> {
            Object owner = node instanceof ZFS ? node : node.BBg(ZFS.class);
            if (owner instanceof ZFS module && module.L_() instanceof nWI grid) recording.beforeChange(grid);
        });
    }

    @Hook(target = dgR.class, method = "mEL()V", at = At.REPLACE_CALL, id = "undo-grid-edit", callOwner = diF.class, call = "Bqk()V")
    public static void undo(diF history) {
        applyHistory(history, false);
    }

    @Hook(target = dgR.class, method = "LYs()V", at = At.REPLACE_CALL, id = "redo-grid-edit", callOwner = diF.class, call = "scr()V")
    public static void redo(diF history) {
        applyHistory(history, true);
    }

    private static void applyHistory(diF history, boolean redo) {
        GridRecording recording = active;
        boolean recordingHistory = false;
        String label = "";
        Object previous = null;
        try {
            if (recording != null && !recording.failed && recording.project.Yd() && recording.project.Wtv().Hqm() == history) {
                previous = history.wGt();
                label = redo ? history.gNZ() : history.PJ3();
                recordingHistory = recording.beginHistory();
            }
        } catch (RuntimeException | LinkageError failure) {
            captureError(recording, failure);
        }

        boolean returned = false;
        try {
            if (redo) history.scr();
            else history.Bqk();
            returned = true;
        } finally {
            if (recordingHistory) {
                try {
                    recording.endHistory(redo ? "redo" : "undo", label == null ? "" : label,
                            returned && history.wGt() != previous);
                } catch (RuntimeException | LinkageError failure) {
                    captureError(recording, failure);
                }
            }
        }
    }

    static void start() {
        var app = Hvv.mEL();
        var window = app == null ? null : app.LRq();
        var tab = window == null ? null : window.DYQ();
        if (tab == null || !(tab.Anf() instanceof CmH project)) {
            toast("Open a project to start recording.");
            return;
        }
        start(project);
    }

    static void start(CmH project) { project.waj().asyncExec(() -> begin(project)); }

    static Path archive() { return MOD.resource("recordings"); }

    static Path legacyArchive() {
        return archive().getParent().resolveSibling("grid-tutorial-log").resolve("recordings");
    }

    private static boolean isArchived(ProjectJournal.Take take) {
        return ProjectJournal.inArchive(take, archive()) || ProjectJournal.inArchive(take, legacyArchive());
    }
    static long journalVersion() { return JOURNAL_VERSION.get(); }

    static JournalStatus journalStatus(CmH project) {
        var live = active;
        var saving = finishing;
        var take = live != null && live.project == project ? live : saving != null && saving.project == project ? saving : null;
        return take == null
                ? new JournalStatus(live != null || saving != null, false, false, RECENT.get(project), List.of())
                : new JournalStatus(true, take == live, take.failed, take.files.take(), take.files.latest());
    }

    static void readJournal(Runnable read) { JOURNAL.execute(read); }

    static void addNote(CmH project, ProjectJournal.Take take, JournalNote note) {
        writeNote(project, take, note, 0, null);
    }

    static void changeNote(CmH project, ProjectJournal.Take take, long sequence, String text) {
        writeNote(project, take, null, sequence, text);
    }

    private static void writeNote(CmH project, ProjectJournal.Take take, JournalNote note, long sequence, String text) {
        Path projectFile = ProjectJournal.projectFile(project.iEE());
        project.waj().asyncExec(() -> {
            var recording = active;
            boolean live = recording != null && recording.project == project && take.id().equals(recording.files.take().id());
            if (live && note != null) {
                capture(recording, () -> recording.append(note.event(recording.files.now(), null)));
                return;
            }
            WORKER.execute(() -> {
                try {
                    var recent = RECENT.get(project);
                    var selected = recent != null && take.id().equals(recent.id()) ? recent : take;
                    if (!live && projectFile != null && isArchived(selected)) {
                        Path recorded = ProjectJournal.recordedProject(selected.directory());
                        if (!projectFile.equals(recorded) && !(recorded == null && selected == recent)) {
                            throw new IOException("Archived take does not belong to the current project");
                        }
                        selected = ProjectJournal.copyToProject(selected, projectFile);
                    }
                    if (note != null) SessionFiles.appendNote(selected, note);
                    else if (live) recording.files.changeNote(sequence, text);
                    else SessionFiles.changeNote(selected, sequence, text);
                    JOURNAL_VERSION.incrementAndGet();
                } catch (IOException | RuntimeException failure) {
                    MOD.log("could not append a journal note", failure);
                    toast("Could not save the note. See the Patchbay log.");
                }
            });
        });
    }

    static void showLog(CmH project, ProjectJournal.Take take) {
        if (take == null) return;
        Path projectFile = project == null ? null : ProjectJournal.projectFile(project.iEE());
        var status = journalStatus(project);
        boolean currentTake = status.take() != null && take.id().equals(status.take().id());
        boolean beingWritten = currentTake && (status.recording() || !status.latest().isEmpty());
        WORKER.execute(() -> {
            try {
                var selected = take;
                if (projectFile != null && isArchived(take)) {
                    if (beingWritten) {
                        toast("Stop the recording to save this log in the project folder.");
                        return;
                    }
                    Path recorded = ProjectJournal.recordedProject(take.directory());
                    if (!projectFile.equals(recorded) && !(recorded == null && currentTake)) {
                        throw new IOException("Archived take does not belong to the current project");
                    }
                    selected = ProjectJournal.copyToProject(take, projectFile);
                    JOURNAL_VERSION.incrementAndGet();
                }
                Path markdown = selected.directory().resolve("session.md");
                if (!java.nio.file.Files.isRegularFile(markdown)) throw new IOException("Missing log: " + markdown);
                SessionFiles.reveal(markdown, true);
            } catch (IOException | RuntimeException failure) {
                MOD.log("could not show the session log", failure);
                toast("Could not open the log. See the Patchbay log.");
            }
        });
    }

    private static synchronized void begin(CmH project) {
        if (active != null || finishing != null) {
            toast("A session is already recording.");
            return;
        }
        try {
            var files = new SessionFiles(archive(), ProjectJournal.projectFile(project.iEE()));
            var recording = new GridRecording(project, files);
            var snapshot = recording.snapshot();
            write(recording, () -> {
                files.open(snapshot);
                MOD.log("Production Logger started: " + files.directory);
                toast("Recording project edits.");
            });
            active = recording;
            JOURNAL_VERSION.incrementAndGet();
        } catch (RuntimeException | LinkageError failure) {
            MOD.log("could not start production logger", failure);
            toast("Could not start the production logger.");
        }
    }

    static void stop() {
        GridRecording recording = active;
        if (recording == null) {
            toast("No session is recording.");
            return;
        }
        recording.project.waj().asyncExec(() -> finish(recording));
    }

    static void stop(CmH project) {
        var recording = active;
        if (recording != null && recording.project == project) project.waj().asyncExec(() -> finish(recording));
    }

    private static synchronized void finish(GridRecording recording) {
        if (recording != active) return;
        try {
            if (recording.failed) return;
            Path savedProject = ProjectJournal.projectFile(recording.project.iEE());
            recording.finish();
            finishing = recording;
            WORKER.execute(() -> finalizeSession(recording, savedProject));
        } catch (RuntimeException | LinkageError failure) {
            captureError(recording, failure);
        } finally {
            active = null;
        }
    }

    private static void finalizeSession(GridRecording recording, Path savedProject) {
        try {
            if (recording.failed) return;
            var files = recording.files;
            try {
                files.adoptFirstSave(savedProject);
            } catch (IOException | RuntimeException failure) {
                MOD.log("could not move the completed session into the project folder", failure);
            }
            RECENT.put(recording.project, files.take());
            MOD.log("Production Logger saved: " + files.directory);
            try {
                files.openFolder();
            } catch (IOException | RuntimeException failure) {
                MOD.log("could not open the session folder", failure);
                toast("Saved to " + files.directory);
                return;
            }
            toast("Session saved.");
        } finally {
            finishing = null;
            JOURNAL_VERSION.incrementAndGet();
        }
    }

    static void marker() {
        GridRecording recording = active;
        if (recording == null) {
            toast("Start a session to add a marker.");
            return;
        }
        recording.project.waj().asyncExec(() -> capture(recording, () -> {
            recording.marker();
            toast("Marker added.");
        }));
    }

    static void capture(GridRecording recording, Runnable action) {
        if (recording != active || recording.failed) return;
        try {
            action.run();
        } catch (RuntimeException | LinkageError failure) {
            captureError(recording, failure);
        }
    }

    static void captureError(GridRecording recording, Throwable failure) {
        if (recording.reportedCaptureError) return;
        recording.reportedCaptureError = true;
        MOD.log("could not capture a project edit", failure);
        toast("An edit could not be captured. See the Patchbay log.");
    }

    @FunctionalInterface interface FileAction { void run() throws IOException; }

    static void write(GridRecording recording, FileAction action) {
        WORKER.execute(() -> {
            if (recording.failed) return;
            try {
                action.run();
            } catch (IOException | RuntimeException failure) {
                recording.failed = true;
                MOD.log("could not write production logger " + recording.files.directory, failure);
                toast("Could not write the session files. See the Patchbay log.");
            }
        });
    }

    static ScheduledFuture<?> after(long delay, Runnable action) {
        return WORKER.schedule(action, delay, TimeUnit.MILLISECONDS);
    }

    private static void toast(String text) {
        Notifications.toast("Production Logger: " + text);
    }
}

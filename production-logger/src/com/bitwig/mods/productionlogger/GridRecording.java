package com.bitwig.mods.productionlogger;

import bitwig.obf.Ae2; // parameter atom
import com.bitwig.flt.document.core.master.CmH; // live project document
import com.bitwig.flt.document.core.master.device.QFr; // Native modulator.
import com.bitwig.flt.document.core.master.device.ZFS; // Grid module
import com.bitwig.flt.document.core.master.device.nWI; // native Grid canvas
import com.bitwig.flt.document.core.master.device.sgH; // native device
import com.bitwig.ramona.core.ytz;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Comparator;
import java.util.concurrent.ScheduledFuture;

import static com.bitwig.mods.productionlogger.SessionFiles.Event;

/** Mutable capture state confined to this project's document queue. */
final class GridRecording {
    private static final long QUIET_MS = 250;
    final CmH project;
    final SessionFiles files;
    volatile boolean failed;
    boolean reportedCaptureError;

    private record Sample(GridState before, long at) {}
    private record ParameterSample(DeviceEdit.Device device, ProjectWalk.TrackRef track, ModulatorState.Modulator modulator,
                                   GridEdit.Parameter parameter, GridEdit.Value before, long at) {}
    private record TimedEdit(RecordedEdit edit, long start, long end) {
        Event event() {
            var data = edit.data();
            if (start != end) data.put("end_elapsed_ms", end);
            return new Event(edit.kind(), start, edit.summary(), data);
        }
    }

    private final Map<Object, Long> ids = new IdentityHashMap<>();
    private final Map<nWI, Sample> dirty = new LinkedHashMap<>();
    private final Map<Ae2, ParameterSample> parameters = new LinkedHashMap<>();
    private final Map<Object, TimedEdit> gestures = new LinkedHashMap<>();
    private final Map<ytz, TimedEdit> textEdits = new LinkedHashMap<>();
    private final List<Event> ready = new ArrayList<>();
    private ProjectState projectState;
    private TransportLoop.State transportLoop;
    private long projectChangedAt = -1;
    private long transportChangedAt = -1;
    private ScheduledFuture<?> quietTask;
    private boolean drainQueued;
    private boolean history;
    private long lastGestureAt;
    private int markerNumber;

    GridRecording(CmH project, SessionFiles files) {
        this.project = project;
        this.files = files;
        projectState = ProjectState.read(project, this::id);
        transportLoop = TransportLoop.read(project);
    }

    void beforeChange(nWI grid) {
        if (failed || grid.cd_() != project || !project.Yd() || dirty.containsKey(grid)) return;
        long at = files.now();
        dirty.put(grid, new Sample(read(grid), at));
        queueDrain();
    }

    void beforeParameter(Ae2 atom, sgH owner, QFr source) {
        if (parameters.containsKey(atom)) return;
        var before = DeviceEdit.value(atom);
        if (before == null) return;
        if (source == null) {
            var parameter = DeviceEdit.parameter(atom, owner, this::id);
            if (parameter == null) return;
            var device = DeviceEdit.describe(owner, this::id);
            var site = projectState.devices.get(device.id());
            parameters.put(atom, new ParameterSample(device, site == null ? null : site.track(), null, parameter, before, files.now()));
        } else {
            var modulator = ModulatorState.Modulator.describe(source, this::id);
            var site = projectState.modulators.get(modulator.id());
            String key = GridState.label(atom.az_(), GridState.label(atom.aH_(), "parameter/" + id(atom)));
            var parameter = new GridEdit.Parameter(key, GridState.label(atom.Bqd(), key));
            parameters.put(atom, new ParameterSample(site == null ? null : site.device(), site == null ? null : site.track(),
                    modulator, parameter, before, files.now()));
        }
        queueDrain();
    }

    void markProjectChange() {
        if (projectChangedAt < 0) projectChangedAt = files.now();
        queueDrain();
    }

    void beforeGridText(ytz atom, ZFS module, String before, String next) {
        if (!(module.L_() instanceof nWI grid) || !project.Yd()) return;
        var edit = new GridEdit("module_text_changed", GridState.gridLabel(grid, this::id),
                GridState.moduleLabel(module, this::id), null, null, before, next);
        long at = files.now();
        textEdits.merge(atom, new TimedEdit(edit, at, at), (first, latest) ->
                new TimedEdit(first.edit().through(latest.edit()), first.start(), latest.end()));
    }

    void commitGridText(ytz atom) {
        var closed = textEdits.keySet().stream().filter(key -> key == atom || key instanceof ZFS).toList();
        for (ytz key : closed) {
            var edit = textEdits.remove(key);
            if (edit.edit().changed()) append(edit.event());
        }
    }

    private List<TimedEdit> takeTextEdits() {
        var edits = textEdits.values().stream().filter(edit -> edit.edit().changed()).toList();
        textEdits.clear();
        return edits;
    }

    void markTransportChange() {
        if (transportChangedAt < 0) transportChangedAt = files.now();
        queueDrain();
    }

    private void queueDrain() {
        if (history || drainQueued) return;
        drainQueued = true;
        project.waj().asyncExec(() -> ProductionLogger.capture(this, () -> {
            drainQueued = false;
            drain();
            writeReady();
        }));
    }

    boolean beginHistory() {
        if (history) return false;
        if (projectChangedAt < 0) projectChangedAt = files.now();
        drain();
        flushGestures();
        takeTextEdits().forEach(edit -> ready.add(edit.event()));
        writeReady();
        history = true;
        return true;
    }

    void endHistory(String type, String label, boolean applied) {
        history = false;
        if (projectChangedAt < 0 && applied) projectChangedAt = files.now();
        var changes = collect();
        changes.addAll(takeTextEdits());
        if (!applied || changes.isEmpty()) return;
        var data = Map.of("label", label, "changes", changes.stream().map(item -> item.edit().historyEntry()).toList());
        String verb = type.equals("undo") ? "Undid" : "Redid";
        String summary = label.isBlank() ? verb + " a project edit." : label + ".";
        ready.add(new Event(type, changes.getFirst().start(), summary, data,
                changes.stream().map(item -> item.edit().summary()).toList()));
        writeReady();
    }

    void marker() {
        int number = ++markerNumber;
        append(new Event("marker", files.now(), "Marker " + number + ".", Map.of("marker", number)));
    }

    void append(Event event) {
        if (projectChangedAt < 0) projectChangedAt = files.now();
        drain();
        flushGestures();
        ready.add(event);
        writeReady();
    }

    void finish() {
        if (projectChangedAt < 0) projectChangedAt = files.now();
        drain();
        flushGestures();
        takeTextEdits().forEach(edit -> ready.add(edit.event()));
        writeReady();
        long at = files.now();
        var snapshot = snapshot();
        ProductionLogger.write(this, () -> files.close(at, snapshot));
    }

    List<GridSnapshot> snapshot() {
        return GridSnapshot.read(project, this::id);
    }

    private GridState read(nWI grid) {
        return GridState.read(grid, this::id);
    }

    private long id(Object object) {
        return ids.computeIfAbsent(object, ignored -> (long) ids.size() + 1);
    }

    private List<TimedEdit> collect() {
        var changes = new ArrayList<TimedEdit>();
        try {
            dirty.forEach((grid, sample) -> {
                try {
                    for (GridEdit edit : read(grid).changesFrom(sample.before())) {
                        changes.add(new TimedEdit(edit, sample.at(), sample.at()));
                    }
                } catch (RuntimeException | LinkageError failure) {
                    ProductionLogger.captureError(this, failure);
                }
            });
        } finally {
            dirty.clear();
        }
        try {
            parameters.forEach((atom, sample) -> {
                try {
                    var after = DeviceEdit.value(atom);
                    if (after == null) return;
                    var edit = new DeviceEdit(sample.device(), sample.track(), sample.modulator(), sample.parameter(), sample.before(), after);
                    if (edit.changed()) changes.add(new TimedEdit(edit, sample.at(), sample.at()));
                } catch (RuntimeException | LinkageError failure) {
                    ProductionLogger.captureError(this, failure);
                }
            });
        } finally {
            parameters.clear();
        }
        if (transportChangedAt >= 0 || projectChangedAt >= 0) {
            long at = transportChangedAt >= 0 ? transportChangedAt : projectChangedAt;
            transportChangedAt = -1;
            try {
                var current = TransportLoop.read(project);
                var edit = new TransportLoop(transportLoop, current);
                if (edit.changed()) changes.add(new TimedEdit(edit, at, at));
                transportLoop = current;
            } catch (RuntimeException | LinkageError failure) {
                ProductionLogger.captureError(this, failure);
            }
        }
        if (projectChangedAt >= 0) {
            long at = projectChangedAt;
            projectChangedAt = -1;
            try {
                var current = ProjectState.read(project, this::id);
                for (RecordedEdit edit : current.changesFrom(projectState)) changes.add(new TimedEdit(edit, at, at));
                projectState = current;
            } catch (RuntimeException | LinkageError failure) {
                ProductionLogger.captureError(this, failure);
            }
        }
        changes.sort(Comparator.comparingLong(TimedEdit::start));
        return changes;
    }

    private void drain() {
        for (TimedEdit change : collect()) {
            var gesture = change.edit().gesture();
            if (!gestures.isEmpty() && change.start() - lastGestureAt >= QUIET_MS) flushGestures();
            if (gesture == null) {
                flushGestures();
                ready.add(change.event());
                continue;
            }
            gestures.merge(gesture, change, (old, latest) ->
                    new TimedEdit(old.edit().through(latest.edit()), old.start(), latest.end()));
            lastGestureAt = change.end();
        }
        if (!gestures.isEmpty() && quietTask == null) scheduleFlush();
    }

    private void scheduleFlush() {
        long delay = Math.max(0, lastGestureAt + QUIET_MS - files.now());
        quietTask = ProductionLogger.after(delay, () -> project.waj().asyncExec(() ->
                ProductionLogger.capture(this, () -> {
                    quietTask = null;
                    drain();
                    if (!gestures.isEmpty() && files.now() - lastGestureAt >= QUIET_MS) flushGestures();
                    writeReady();
                })));
    }

    private void flushGestures() {
        if (quietTask != null) quietTask.cancel(false);
        quietTask = null;
        for (TimedEdit gesture : gestures.values()) {
            if (gesture.edit().changed()) ready.add(gesture.event());
        }
        gestures.clear();
    }

    private void writeReady() {
        if (ready.isEmpty()) return;
        var batch = List.copyOf(ready);
        ready.clear();
        ProductionLogger.write(this, () -> files.write(batch));
    }
}

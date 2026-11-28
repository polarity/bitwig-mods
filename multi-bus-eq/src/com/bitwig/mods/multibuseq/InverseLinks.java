package com.bitwig.mods.multibuseq;

import bitwig.obf.foz; // native value listener
import bitwig.obf.dpN; // deferred project initialization
import bitwig.obf.xtr; // native filter types, including Bell / Low-shelf / High-shelf
import com.bitwig.flt.control_surface.values.RangedValueTarget;
import com.bitwig.flt.control_surface.values.ValueAtomParameterTarget;
import com.bitwig.flt.document.core.master.g2L;
import com.bitwig.flt.document.core.master.device.AxS;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Document-owned parameter listeners: pairs keep working when their editor is closed. */
final class InverseLinks {
    private static final List<String> PARAMETERS = parameters();
    private static List<String> parameters() {
        var ids = new ArrayList<String>();
        for (int band = 1; band <= 5; band++) for (String stem : List.of("TYPE", "FREQ", "Q", "GAIN", "ENABLE")) ids.add(stem + band);
        ids.addAll(List.of("GLOBAL_AMOUNT", "GLOBAL_SHIFT", "OUTPUT_GAIN"));
        return List.copyOf(ids);
    }
    private static RangedValueTarget value(AxS device, String id) {
        var atom = device.MRY("CONTENTS/" + id); // native preset path; UI parameter IDs omit this prefix
        var target = atom == null ? null : ValueAtomParameterTarget.createForAtom(atom);
        if (target == null || target.getValueTarget() == null) throw new IllegalArgumentException("EQ parameter unavailable: " + id);
        return target.getValueTarget();
    }
    static void validate(AxS device) {
        validate(id -> value(device, id));
    }
    static boolean supports(int band, int type) {
        var filter = xtr.cfM(type);
        return filter == xtr.fJR || (band == 1 && filter == xtr.nVd) || (band == 5 && filter == xtr.ucQ);
    }
    private static void validate(java.util.function.Function<String, RangedValueTarget> values) {
        for (int band = 1; band <= 5; band++) {
            if (values.apply("ENABLE" + band).getCurrentValue() == 0) continue;
            int type = (int) Math.round(values.apply("TYPE" + band).getCurrentValue());
            if (!supports(band, type)) throw new IllegalArgumentException("Inverse Link needs bell or shelf bands. Disable cut/notch bands first.");
        }
    }
    static double mirrored(String id, double normalized) {
        return id.startsWith("GAIN") || id.equals("OUTPUT_GAIN") ? 1 - normalized : normalized;
    }
    private static void transfer(RangedValueTarget from, RangedValueTarget to, String id) {
        double normalized = mirrored(id, from.getCurrentNormalizedValue());
        if (!Double.isFinite(normalized) || normalized < -1e-9 || normalized > 1 + 1e-9) throw new IllegalStateException("EQ value is outside its native range");
        if (Math.abs(to.getCurrentNormalizedValue() - normalized) > 1e-9) {
            if (!to.isSettable()) throw new IllegalStateException("The inverse EQ parameter cannot be edited");
            to.setCurrentValue(to.normalizedValueToValue(Math.max(0, Math.min(1, normalized))));
        }
    }
    static void copy(AxS from, AxS to) {
        validate(from);
        for (String id : PARAMETERS) if (!value(to, id).isSettable()) throw new IllegalStateException("The inverse EQ cannot be edited: " + id);
        for (String id : PARAMETERS) transfer(value(from, id), value(to, id), id);
    }
    static void changed(g2L project) {
        Runtime runtime = ProjectStorage.runtime(project);
        if (runtime.queued) return;
        runtime.queued = true;
        dpN.TVZ().runAtEndOfCurrentEvent(() -> {
            runtime.queued = false;
            try { refresh(project); }
            catch (RuntimeException | LinkageError failure) { runtime.fail(failure); }
        });
    }
    static void refresh(g2L project) { ProjectStorage.runtime(project).refresh(); }
    static String error(g2L project) { return ProjectStorage.runtime(project).error; }
    static void suspended(g2L project, Runnable work) {
        Runtime runtime = ProjectStorage.runtime(project); boolean previous = runtime.updating; runtime.updating = true;
        try { work.run(); } finally { runtime.updating = previous; }
    }
    static final class Runtime {
        private final g2L project;
        private final List<Subscription> subscriptions = new ArrayList<>();
        private List<Connections.Link> links = List.of();
        private final HashMap<UUID, AxS> devices = new HashMap<>();
        private String error;
        private boolean updating, queued;
        Runtime(g2L project) { this.project = project; }
        void refresh() {
            // Deserialization precedes track construction and manager attachment.
            // The project attachment hook schedules a refresh once both exist.
            if (project.spd() == null || project.ULc() == null) return;
            var connections = Connections.decode(ProjectStorage.read(project));
            var wanted = connections.links();
            if (links.equals(wanted) && devices.size() == wanted.size() * 2 && devices.values().stream().allMatch(this::attached)) return;
            var found = new HashMap<UUID, AxS>();
            if (!wanted.isEmpty()) try (var model = new NativeModel(project)) {
                var paired = connections.entries().stream().filter(e -> connections.partner(e.device()) != null).toList();
                model.restore(model.buses(), paired, (bus, eqs) -> {
                    for (var eq : eqs) if (connections.partner(eq.id()) != null) found.put(eq.id(), eq.model());
                });
            }
            bind(wanted, found);
        }
        void bind(List<Connections.Link> wanted, Map<UUID, AxS> available) {
            var found = new HashMap<UUID, AxS>();
            for (var pair : wanted) {
                for (var id : List.of(pair.first(), pair.second())) if (available.containsKey(id)) found.put(id, available.get(id));
            }
            if (links.equals(wanted) && devices.equals(found)) return;
            subscriptions.forEach(Subscription::close); subscriptions.clear(); links = List.copyOf(wanted);
            devices.clear(); devices.putAll(found); error = null;
            try {
                for (var link : links) {
                    AxS first = found.get(link.first()), second = found.get(link.second());
                    if (first == null || second == null) { error = "Inverse Link paused: an EQ is missing."; continue; }
                    subscribe(first, second); subscribe(second, first);
                }
            } catch (RuntimeException | LinkageError failure) {
                subscriptions.forEach(Subscription::close); subscriptions.clear(); links = List.of(); devices.clear();
                throw failure;
            }
        }
        private void subscribe(AxS from, AxS to) {
            var values = new HashMap<String, RangedValueTarget>();
            var destinations = new HashMap<String, RangedValueTarget>();
            for (String id : PARAMETERS) { values.put(id, value(from, id)); destinations.put(id, value(to, id)); }
            foz listener = ignored -> {
                // Native history already restores both sides. Mirroring its intermediate
                // values would overwrite the source while replaying the partner's edits.
                if (updating || project.KiO().iCS() || !attached(from) || !attached(to)) return;
                updating = true;
                try {
                    // Use the native source edit context instead of starting polling writes
                    // or a separate Undo transaction for each drag update.
                    validate(values::get);
                    // Copy the whole pair, including changes made while an unsupported
                    // filter paused it. Cached targets avoid allocations during a drag.
                    for (String id : PARAMETERS) transfer(values.get(id), destinations.get(id), id);
                    error = null;
                } catch (RuntimeException | LinkageError failure) { fail(failure); }
                finally { updating = false; }
            };
            for (var source : values.values()) {
                source.getValueChangedEventSource().addListener(listener);
                subscriptions.add(new Subscription(source, listener));
            }
        }
        private boolean attached(AxS device) {
            for (com.bitwig.ramona.core.oDc current = device; current != null; current = current.K_()) if (current == project) return true;
            return false;
        }
        void fail(Throwable failure) {
            String next = "Inverse Link paused: " + failure.getMessage();
            if (!next.equals(error)) MultiBusEq.MOD.log(next, failure);
            error = next;
        }
    }
    private record Subscription(RangedValueTarget value, foz listener) {
        void close() { value.getValueChangedEventSource().removeListener(listener); }
    }
}

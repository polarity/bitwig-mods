package com.bitwig.mods.productionlogger;

import bitwig.obf.aG; // Continuous parameter range.
import com.bitwig.flt.document.core.master.device.QFr; // Native modulator.
import com.bitwig.flt.document.core.master.device.aoy; // Modulator output.
import com.bitwig.flt.document.core.master.device.dr2; // Native modulation route.
import com.bitwig.flt.document.core.master.device.sgH; // Device or track modulator host.

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.ToLongFunction;

import static com.bitwig.mods.productionlogger.GridState.label;
import static com.bitwig.mods.productionlogger.ProjectState.difference;

/** Modulator instances and their saved outgoing mappings. */
record ModulatorState(Modulator modulator, DeviceEdit.Device device, ProjectWalk.TrackRef track,
                      GridEdit.Position position, boolean active, Map<Long, Route> mappings) {
    record Modulator(long id, String name, String user_name, String modulator_uuid) {
        static Modulator describe(QFr source, ToLongFunction<Object> id) {
            var type = source.ZRB();
            return new Modulator(id.applyAsLong(source), label(source.qVz(), "Modulator"),
                    label(source.af(), null), type == null ? null : type.beI());
        }

        String displayName() { return label(user_name, name); }
    }

    record Route(long output_id, String output, Long target_device_id, Long target_modulator_id,
                 String target_parameter_id, String target_parameter, double amount, Double depth, Long via_output_id) {
        String destination() { return "“" + target_parameter + "”"; }
    }

    static void read(sgH host, DeviceEdit.Device device, ProjectWalk.TrackRef track, ToLongFunction<Object> id,
                     Map<Long, ModulatorState> target) {
        if (host == null || host.LdK() == null) return;
        for (Object item : host.LdK().dvk()) {
            if (!(item instanceof QFr nativeModulator)) continue;
            var modulator = Modulator.describe(nativeModulator, id);
            var mappings = new LinkedHashMap<Long, Route>();
            for (Object component : nativeModulator.vUU().toList()) {
                if (!(component instanceof aoy output)) continue;
                for (Object mapping : output.jTT()) {
                    if (mapping instanceof dr2 route) {
                        Route value = readRoute(output, route, id);
                        if (value != null) mappings.put(id.applyAsLong(route), value);
                    }
                }
            }
            target.put(modulator.id(), new ModulatorState(modulator, device, track,
                    new GridEdit.Position(nativeModulator.MgQ(), nativeModulator.unz()), nativeModulator.JrT(), mappings));
        }
    }

    private static Route readRoute(aoy output, dr2 route, ToLongFunction<Object> id) {
        var target = route.cCV();
        double amount = route.byf();
        if (target == null || target.neH() == null || !Double.isFinite(amount)) return null;
        var atom = target.neH();
        Long device = atom.BBg(sgH.class) instanceof sgH owner ? ProjectWalk.deviceId(owner, id) : null;
        Long modulator = atom.BBg(QFr.class) instanceof QFr source ? id.applyAsLong(source) : null;
        var via = route.ogS();
        Double depth = target.LYs() instanceof aG range && Double.isFinite(range.UIe()) && range.UIe() > 0
                ? amount / range.UIe() : null;
        if (depth != null && !Double.isFinite(depth)) depth = null;
        return new Route(id.applyAsLong(output), output.az_(), device, modulator, atom.az_(),
                label(atom.Bqd(), label(atom.aH_(), "parameter")), amount, depth,
                via == null || via.BBg() == null ? null : id.applyAsLong(via.BBg()));
    }

    String location() { return track.name() + (device == null ? "" : " › " + device.name()); }

    void describeChanges(ModulatorState before, List<String> details) {
        difference(details, "name", before.modulator.displayName(), modulator.displayName());
        difference(details, "host", before.location(), location());
        difference(details, "slot", before.position, position);
        difference(details, "active", before.active, active);
        var routes = new LinkedHashSet<>(before.mappings.keySet());
        routes.addAll(mappings.keySet());
        for (Long key : routes) {
            Route old = before.mappings.get(key);
            Route current = mappings.get(key);
            if (Objects.equals(old, current)) continue;
            if (old == null) details.add("mapped to " + current.destination());
            else if (current == null) details.add("removed mapping to " + old.destination());
            else {
                var change = new ArrayList<String>();
                difference(change, "depth", old.depth == null ? old.amount : old.depth, current.depth == null ? current.amount : current.depth);
                details.add("edited mapping to " + current.destination() + (change.isEmpty() ? "" : " (" + String.join(", ", change) + ")"));
            }
        }
    }
}

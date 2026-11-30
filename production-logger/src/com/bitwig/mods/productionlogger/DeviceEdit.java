package com.bitwig.mods.productionlogger;

import bitwig.obf.Ae2; // native parameter atom
import bitwig.obf.aWX; // hosted processor load state
import com.bitwig.flt.device.Jpp; // VST3 type identifier
import com.bitwig.flt.device.YjF; // CLAP type identifier
import com.bitwig.flt.document.core.master.device.Mv; // hosted plug-in device
import com.bitwig.flt.document.core.master.device.ogX; // hosted base parameter
import com.bitwig.flt.document.core.master.device.sgH; // native device
import com.bitwig.flt.document.core.master.device.utt; // Bitwig device

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.ToLongFunction;

import static com.bitwig.mods.productionlogger.GridEdit.Parameter;
import static com.bitwig.mods.productionlogger.GridEdit.Value;
import static com.bitwig.mods.productionlogger.GridState.label;

record DeviceEdit(Device device, ProjectWalk.TrackRef track, ModulatorState.Modulator modulator,
                  Parameter parameter, Value before, Value after)
        implements RecordedEdit {
    record Device(long id, String name, String format, UUID device_uuid, String plugin_id) {}
    private record Gesture(long owner, String parameter) {}

    static Device describe(sgH owner, ToLongFunction<Object> id) {
        long number = ProjectWalk.deviceId(owner, id);
        String name = label(owner.jao(), label(owner.af(), "Device"));
        if (owner instanceof Mv plugin) {
            return switch (plugin.egT()) {
                case Jpp vst -> new Device(number, name, "VST3", null, vst.Gef());
                case YjF clap -> new Device(number, name, "CLAP", null, clap.MgQ());
                case null, default -> new Device(number, name, "plug-in", null, null);
            };
        }
        return new Device(number, name, "Bitwig", owner instanceof utt device ? device.beI() : null, null);
    }

    static Parameter parameter(Ae2 atom, sgH owner, ToLongFunction<Object> id) {
        String key = atom.az_();
        if (atom instanceof ogX hosted) {
            var processor = hosted.Q1();
            if (processor == null || processor.LYs() != aWX.BBg) return null;
        } else if (owner instanceof utt nativeDevice) {
            String prefix = "CONTENTS/";
            var name = atom.aH_();
            if (name != null && nativeDevice.Gef(prefix + name) == atom) key = name;
            else {
                String localKey = label(key, name);
                key = localKey == null || localKey.isBlank() ? null : "component/" + id.applyAsLong(atom) + "/" + localKey;
                for (String path : nativeDevice.iqe()) {
                    if (path.startsWith(prefix) && nativeDevice.Gef(path) == atom) {
                        key = path.substring(prefix.length());
                        break;
                    }
                }
            }
        } else return null;
        return key == null || key.isBlank() ? null : new Parameter(key, label(atom.Bqd(), key));
    }

    static Value value(Ae2 atom) {
        if (!(atom instanceof ogX parameter)) return GridState.value(atom);
        double normalized = parameter.Anf(); // plug-in base value exposed by Bitwig's project API
        if (!Double.isFinite(normalized)) return null;
        return new Value(normalized, String.format(Locale.ROOT, "%.2f %% (normalized)", normalized * 100), normalized);
    }

    @Override public String kind() { return modulator == null ? "device_parameter_changed" : "modulator_parameter_changed"; }

    @Override public String summary() {
        String prefix = track == null ? "" : track.name() + " › ";
        String host = device == null ? "" : device.name();
        String owner = modulator == null ? host
                : (host.isEmpty() ? "" : host + " › ") + "Modulator “" + modulator.displayName() + "”";
        return prefix + owner + " — Changed " + parameter.name() + " from " + before + " to " + after + ".";
    }

    @Override public Map<String, Object> data() {
        var data = new LinkedHashMap<String, Object>();
        if (device != null) data.put("device", device);
        if (track != null) data.put("track", track);
        if (modulator != null) data.put("modulator", modulator);
        data.put("parameter", parameter);
        data.put("before", before);
        data.put("after", after);
        return data;
    }

    @Override public Object gesture() { return new Gesture(modulator == null ? device.id() : modulator.id(), parameter.id()); }

    @Override public DeviceEdit through(RecordedEdit next) {
        var latest = (DeviceEdit) next;
        return new DeviceEdit(latest.device, latest.track, latest.modulator, latest.parameter, before, latest.after);
    }

    @Override public boolean changed() { return !Objects.equals(before.value(), after.value()); }
}

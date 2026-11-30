package com.bitwig.mods.agentbridge;

import bitwig.obf.Bsy; // Convolution resource slot
import bitwig.obf.DKS; // Sampler resource slot
import bitwig.obf.KUZ; // single-sample resource
import bitwig.obf.VGK; // impulse resource
import bitwig.obf.aIt; // Drum Machine pad bank
import bitwig.obf.kte; // Sample Player descriptor
import bitwig.obf.pte; // multisample zone
import bitwig.obf.trg; // multisample resource
import com.bitwig.extension.api.project.file.SampleReference;
import com.bitwig.flt.document.api.document.ApiMultisampleZone;
import com.bitwig.flt.document.api.document.ApiObject;
import com.bitwig.flt.document.api.document.ApiProject;
import com.bitwig.flt.document.api.document.ApiSamplerResourceComponent;
import com.bitwig.flt.document.core.master.device.SRR;
import com.bitwig.flt.document.core.master.device.YVC;
import com.bitwig.flt.document.core.master.device.beU;
import com.bitwig.flt.document.core.master.device.dZe;
import com.bitwig.flt.document.core.master.device.utt;
import com.bitwig.flt.document.core.master.fOU;
import com.bitwig.flt.packaging.core.Hvv;
import com.bitwig.flt.packaging.core.rPO;
import com.bitwig.flt.packaging.core.vQq;
import com.bitwig.ramona.core.WG;
import com.bitwig.ramona.core.ytz;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;
import static com.bitwig.mods.agentbridge.ProjectAccess.missing;

final class DeviceResources {
    private record Zone(Path path, Integer rootKey, int lowKey, int highKey, int lowVelocity, int highVelocity) {}

    private DeviceResources() {}

    static Map<String, Object> read(utt device, Function<Object, String> id) {
        var slots = components(device);
        var player = samplerPlayer(slots);
        var sampler = new ArrayList<Object>();
        var convolution = new ArrayList<Object>();
        for (Object slot : slots) {
            if (slot instanceof DKS content) sampler.add(samplerState(content, player, id));
            if (slot instanceof Bsy impulse) convolution.add(fields("resource_id", id.apply(impulse),
                    "impulse", impulseState(impulse.cCV())));
        }
        return fields("samplers", sampler, "convolution", convolution);
    }

    static Map<String, Object> setSample(ApiProject project, utt device, Arguments args, Function<Object, String> id) {
        DKS slot = resolve(device, args, id, DKS.class);
        boolean single = args.has("path");
        if (single == args.has("zones")) throw Arguments.invalid("Provide either path or zones.");
        if (!single && args.has("root_key")) throw Arguments.invalid("Set root_key inside each multisample zone.");
        var component = new ApiSamplerResourceComponent(slot);
        if (single) {
            var reference = reference(project, samplePath(args));
            Integer rootKey = args.has("root_key") ? args.integer("root_key", 0, 127) : null;
            var sample = component.loadSample(reference, false);
            if (sample == null) throw new RequestError("sample_unconfirmed", "Bitwig could not load the sample.");
            if (rootKey != null) sample.setRootKey(rootKey);
        } else {
            var zones = args.array("zones", 128);
            if (zones.isEmpty()) throw Arguments.invalid("Provide at least one multisample zone.");
            var requests = new ArrayList<Zone>();
            var references = new ArrayList<SampleReference>();
            for (var item : zones) {
                if (!item.isJsonObject()) throw Arguments.invalid("Each zone must be an object.");
                var zone = new Arguments(item.getAsJsonObject());
                zone.only("path", "root_key", "low_key", "high_key", "low_velocity", "high_velocity");
                int low = zone.integer("low_key", 0, 127, 0);
                int velocity = zone.integer("low_velocity", 0, 127, 0);
                var request = new Zone(samplePath(zone), zone.has("root_key") ? zone.integer("root_key", 0, 127) : null,
                        low, zone.integer("high_key", low, 127, 127),
                        velocity, zone.integer("high_velocity", velocity, 127, 127));
                requests.add(request);
                references.add(reference(project, request.path));
            }
            var multisample = component.createMultisample();
            for (int index = 0; index < requests.size(); index++) {
                Zone request = requests.get(index);
                var zone = multisample.addZone(references.get(index));
                zone.setLowKey(request.lowKey);
                zone.setHighKey(request.highKey);
                zone.setLowVelocity(request.lowVelocity);
                zone.setHighVelocity(request.highVelocity);
                if (request.rootKey != null) zone.getResource().setRootKey(request.rootKey);
            }
        }
        return samplerState(slot, samplerPlayer(components(device)), id);
    }

    static Map<String, Object> updateSampler(utt device, Arguments args, Function<Object, String> id) {
        var slot = resolve(device, args, id, DKS.class);
        var player = samplerPlayer(components(device));
        if (!args.has("settings") && !args.has("playback_mode")) {
            throw Arguments.invalid("Provide sample settings or playback_mode.");
        }
        if (args.has("zone_index") && !args.has("settings")) {
            throw Arguments.invalid("zone_index selects a sample to edit with settings.");
        }
        WG mode = null;
        if (args.has("playback_mode")) {
            if (player == null) throw Arguments.invalid("This device has no uniquely addressable Sampler playback mode.");
            mode = player.modeFor(args.string("playback_mode"));
        }
        if (args.has("settings")) {
            var settings = new Arguments(args.object("settings"));
            settings.only("root_key", "sample_start_seconds", "sample_end_seconds", "loop_start_seconds",
                    "loop_end_seconds", "loop_crossfade_seconds", "gain_db", "detune_semitones", "loop_mode");
            if (settings.json().size() == 0) throw Arguments.invalid("Provide at least one sample setting.");
            SamplerSettings.edit(sampleForEdit(slot, args), settings);
        }
        if (mode != null) player.set(mode);
        return samplerState(slot, player, id);
    }

    private static KUZ sampleForEdit(DKS slot, Arguments args) {
        if (slot.ccv() instanceof KUZ sample && !args.has("zone_index")) return sample;
        if (slot.ccv() instanceof trg multisample) {
            var zones = multisample.unz();
            int index = args.integer("zone_index", 0, zones.size() - 1);
            if (zones.get(index) instanceof pte zone
                    && new ApiMultisampleZone(zone).getResource() instanceof ApiObject wrapper
                    && wrapper.getTarget() instanceof KUZ sample) return sample;
        }
        throw Arguments.invalid("Choose a loaded single sample or a multisample zone.");
    }

    static Map<String, Object> setImpulse(utt device, Arguments args, Function<Object, String> id) {
        var slot = resolve(device, args, id, Bsy.class);
        var vendor = args.string("vendor");
        var name = args.string("package");
        var path = args.string("path");
        int version = args.integer("version", 1, Integer.MAX_VALUE);
        if (vendor.isBlank() || name.isBlank() || path.isBlank()) throw Arguments.invalid("Specify a packaged impulse.");
        rPO type = null;
        for (rPO candidate : rPO.class.getEnumConstants()) {
            if ("impulses".equals(String.valueOf(candidate.beI()))) type = candidate;
        }
        if (type == null) throw new RequestError("impulse_unavailable", "Bitwig has no impulse package resource type.");
        var reference = new Hvv(new vQq(vendor, name, version), type, path);
        slot.MgQ(VGK.beI(fOU.beI(reference)));
        var result = impulseState(slot.cCV());
        if (result == null) throw new RequestError("impulse_unconfirmed", "Bitwig did not attach the impulse.");
        return fields("resource_id", id.apply(slot), "impulse", result);
    }

    private static Map<String, Object> samplerState(DKS slot, SamplerSettings.Player player,
                                                    Function<Object, String> id) {
        var resource = slot.ccv();
        var result = fields("resource_id", id.apply(slot));
        if (player != null) {
            result.put("playback_mode", player.mode());
            result.put("playback_mode_choices", player.choices());
        }
        if (resource instanceof KUZ sample) {
            result.put("mode", "single");
            result.put("sample", sampleState(sample));
        } else if (resource instanceof trg multisample) {
            var zones = new ArrayList<Object>();
            for (Object item : multisample.unz()) {
                if (!(item instanceof pte nativeZone)) continue;
                var zone = new ApiMultisampleZone(nativeZone);
                var resourceApi = zone.getResource();
                Object sample = resourceApi instanceof com.bitwig.flt.document.api.document.ApiObject object
                        && object.getTarget() instanceof KUZ single ? sampleState(single) : null;
                zones.add(fields("low_key", zone.getLowKey(), "high_key", zone.getHighKey(),
                        "low_velocity", zone.getLowVelocity(), "high_velocity", zone.getHighVelocity(),
                        "zone_index", zones.size(), "sample", sample));
            }
            result.put("mode", "multisample");
            result.put("zones", zones);
        } else {
            result.put("mode", resource == null ? "empty" : "other");
        }
        return result;
    }

    private static Map<String, Object> sampleState(KUZ sample) {
        var source = sample.IKw();
        var file = source == null ? null : source.tWW();
        var result = fields("name", sample.bN_(), "path", file == null ? null : file.getAbsolutePath(),
                "duration_seconds", source == null ? null : source.Bqk());
        result.putAll(SamplerSettings.read(sample));
        return result;
    }

    private static Map<String, Object> impulseState(VGK impulse) {
        if (impulse == null || impulse.BBg() == null) return null;
        var file = impulse.BBg().sCA();
        if (file == null) return null;
        var location = file.ZRB();
        if (location == null && file instanceof com.bitwig.flt.document.core.master.oeQ resource) location = resource.y3f();
        if (location == null) return fields("resolved", false);
        var local = location.BBg();
        var packaged = location.MgQ();
        if (packaged == null) return fields("file", local == null ? null : local.getAbsolutePath());
        var identity = packaged.beI();
        return fields("vendor", identity.beI(), "package", identity.Gef(), "version", identity.sCA(),
                "path", packaged.Gef().Gef(), "file", local == null ? null : local.getAbsolutePath());
    }

    private static SampleReference reference(ApiProject project, Path path) {
        var sample = project.getFactory().createSampleReferenceForLocalFile(path.toFile());
        if (sample == null || sample.getDurationInSeconds() <= 0) {
            throw new RequestError("sample_unreadable", "Bitwig could not read " + path.getFileName() + ".");
        }
        return sample;
    }

    private static Path samplePath(Arguments args) {
        try {
            Path path = Path.of(args.string("path"));
            if (path.isAbsolute() && Files.isRegularFile(path)) return path;
        } catch (InvalidPathException failure) {
            throw Arguments.invalid("Invalid sample path.");
        }
        throw Arguments.invalid("Use an absolute path to an existing audio file.");
    }

    private static List<Object> components(utt device) {
        var result = new ArrayList<Object>();
        var seen = Collections.newSetFromMap(new IdentityHashMap<>());
        var pending = new ArrayList<Object>();
        pending.add(device.edx());
        for (int index = 0; index < pending.size(); index++) {
            var item = pending.get(index);
            if (item == null || !seen.add(item)) continue;
            if (item instanceof DKS || item instanceof Bsy || item instanceof aIt) result.add(item);
            if (item instanceof ytz node && node.ni_() instanceof kte) result.add(node);
            if (item instanceof dZe container && !(item instanceof SRR || item instanceof beU || item instanceof YVC)) {
                pending.addAll(container.ogS());
            }
        }
        return result;
    }

    static aIt drumPadBank(utt device) {
        return components(device).stream().filter(aIt.class::isInstance).map(aIt.class::cast)
                .findFirst().orElse(null);
    }

    private static SamplerSettings.Player samplerPlayer(List<Object> components) {
        if (components.stream().filter(DKS.class::isInstance).count() != 1) return null;
        var players = components.stream().filter(node -> node instanceof ytz model && model.ni_() instanceof kte).toList();
        return players.size() == 1 ? SamplerSettings.Player.of((ytz) players.getFirst()) : null;
    }

    private static <T> T resolve(utt device, Arguments args, Function<Object, String> id, Class<T> type) {
        String resourceId = args.string("resource_id");
        return components(device).stream().filter(type::isInstance)
                .filter(resource -> id.apply(resource).equals(resourceId)).map(type::cast)
                .findFirst().orElseThrow(() -> missing("resource", resourceId));
    }
}

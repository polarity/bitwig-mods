package com.bitwig.mods.agentbridge;

import bitwig.obf.DKS; // native Sampler resource component
import bitwig.obf.DTR; // assignable resource
import bitwig.obf.KUZ; // single-sample resource
import bitwig.obf.MMW; // multisample resource
import bitwig.obf.djc; // native new-sample options
import bitwig.obf.iI1; // single-sample resource factory
import com.bitwig.base.io.Lpf;
import com.bitwig.flt.document.core.master.device.ZFS;
import com.bitwig.flt.document.core.master.fRJ;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

final class GridSamples {
    private GridSamples() {}

    static Map<String, Object> read(ZFS module) {
        List<DKS> slots = samplers(module);
        if (slots.isEmpty()) return null;
        if (slots.size() > 1) return fields("mode", "multiple_slots", "slot_count", slots.size());
        DKS sampler = slots.getFirst();
        var resource = sampler.ccv();
        if (resource == null) return fields("mode", "empty");
        if (resource instanceof KUZ single) {
            var sample = single.IKw();
            var file = sample == null ? null : sample.tWW();
            return fields("mode", "single", "name", resource.bN_(),
                    "path", file == null ? null : file.getAbsolutePath(),
                    "sample_rate", sample == null ? null : sample.byf(),
                    "channels", sample == null ? null : sample.ymo(),
                    "duration_seconds", sample == null ? null : sample.Bqk());
        }
        return fields("mode", resource instanceof MMW ? "multisample" : "other", "name", resource.bN_());
    }

    static void set(ZFS module, String location) {
        var sampler = onlySlot(samplers(module));
        Path path;
        try {
            path = Path.of(location).normalize();
        } catch (InvalidPathException failure) {
            throw Arguments.invalid("Invalid audio path.");
        }
        if (!path.isAbsolute() || !Files.isRegularFile(path)) {
            throw Arguments.invalid("Use an absolute path to an existing audio file.");
        }
        fRJ sample;
        try {
            sample = fRJ.beI(new Lpf(path.toFile()));
        } catch (Exception failure) {
            AgentBridge.MOD.log("could not open Grid sample", failure);
            throw new RequestError("grid_sample_unreadable", "Bitwig could not read this audio file.");
        }
        if (sample == null || !Double.isFinite(sample.Bqk()) || sample.Bqk() <= 0) {
            throw new RequestError("grid_sample_unreadable", "Bitwig could not read this audio file.");
        }
        // The native resource setter participates in the surrounding Grid Undo transaction.
        sampler.Gef((DTR) iI1.beI(sample, djc.beI(false)));
        if (!(sampler.ccv() instanceof KUZ attached) || attached.IKw() == null) throw unconfirmed();
    }

    static void clear(ZFS module) {
        var sampler = onlySlot(samplers(module));
        sampler.Gef((DTR) null);
        if (sampler.ccv() != null) throw unconfirmed();
    }

    private static List<DKS> samplers(ZFS module) {
        return module.vUU().filter(DKS.class::isInstance).map(DKS.class::cast).toList();
    }

    private static DKS onlySlot(List<DKS> slots) {
        if (slots.size() != 1) {
            throw new RequestError("grid_sampler_required", "Choose a Grid module with one Sampler resource.");
        }
        return slots.getFirst();
    }

    private static RequestError unconfirmed() {
        return new RequestError("grid_sample_unconfirmed", "Bitwig did not apply the Sampler resource change.");
    }
}

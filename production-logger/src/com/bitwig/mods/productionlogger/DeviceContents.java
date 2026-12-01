package com.bitwig.mods.productionlogger;

import bitwig.obf.DKS; // Sampler atom.
import bitwig.obf.KUZ; // Single-sample resource.
import bitwig.obf.MMW; // Multisample resource.
import bitwig.obf.YaR; // Convolution atom.
import com.bitwig.flt.document.core.master.device.utt; // Native device.

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.bitwig.mods.productionlogger.GridState.label;

/** Committed file-backed content exposed by a Bitwig device. */
final class DeviceContents {
    record Resource(String kind, String name, String path, String library_reference) {}

    private DeviceContents() {}

    static Map<String, Resource> read(utt device) {
        var contents = new LinkedHashMap<String, Resource>();
        int slot = 0;
        for (Object item : device.vUU().toList()) {
            slot++;
            if (item instanceof YaR convolution) {
                var impulse = convolution.cCV();
                var reference = impulse == null || impulse.Bqk() == null ? null : impulse.Bqk().ymo();
                if (reference == null) continue;
                var file = reference.tWW();
                var handle = reference.y3f();
                var library = handle == null ? null : handle.MgQ();
                String name = label(reference.sCA(), file == null ? null : file.getName());
                if (name == null && library != null) name = library.unz();
                contents.put("impulse_response/" + slot,
                        new Resource("impulse_response", label(name, "Impulse response").strip(),
                                file == null ? null : file.getAbsolutePath(), library == null ? null : library.toString()));
            } else if (item instanceof DKS sampler) {
                var resource = sampler.ccv();
                if (resource == null) continue;
                var sample = resource instanceof KUZ single ? single.IKw() : null;
                var file = sample == null ? null : sample.tWW();
                contents.put("sample/" + slot, new Resource(resource instanceof MMW ? "multisample" : "sample",
                        label(resource.bN_(), file == null ? "Sample" : file.getName()),
                        file == null ? null : file.getAbsolutePath(), null));
            }
        }
        return contents;
    }

    static void changes(List<RecordedEdit> edits, ProjectState.DeviceState before, ProjectState.DeviceState after) {
        var slots = new LinkedHashSet<>(before.contents().keySet());
        slots.addAll(after.contents().keySet());
        for (String slot : slots) {
            Resource previous = before.contents().get(slot);
            Resource current = after.contents().get(slot);
            if (!Objects.equals(previous, current)) edits.add(new ContentEdit(after, slot, previous, current));
        }
    }

    private record ContentEdit(ProjectState.DeviceState site, String slot, Resource before, Resource after)
            implements RecordedEdit {
        @Override public String kind() { return "device_content_changed"; }

        @Override public String summary() {
            String content = (after == null ? before : after).kind().replace('_', ' ');
            String action = before == null ? "Loaded " + content + " " + title(after)
                    : after == null ? "Removed " + content + " " + title(before)
                    : "Changed " + content + " from " + title(before) + " to " + title(after);
            return site.track().name() + " › " + site.device().name() + " — " + action + ".";
        }

        private static String title(Resource resource) { return "“" + resource.name() + "”"; }

        @Override public Map<String, Object> data() {
            var data = new LinkedHashMap<String, Object>();
            data.put("device", site.device());
            data.put("track", site.track());
            data.put("slot", slot);
            data.put("before", before);
            data.put("after", after);
            return data;
        }
    }
}

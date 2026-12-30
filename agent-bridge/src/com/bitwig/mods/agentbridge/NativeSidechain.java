package com.bitwig.mods.agentbridge;

import bitwig.obf.DpH; // routing component that declares its accepted source types
import bitwig.obf.nnO; // native sidechain component
import bitwig.obf.u3W; // source types offered by the native routing menu
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.ramona.core.m1k; // document descendant search
import com.bitwig.ramona.core.ytz;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;
import static com.bitwig.mods.agentbridge.ProjectAccess.missing;

/** Audio and note source selectors embedded in native device and modulator contents. */
final class NativeSidechain {
    private final List<nnO> ports;
    private final Function<Object, String> id;

    NativeSidechain(ytz contents, ytz owner, Function<Object, String> id) {
        this.id = id;
        List<?> components = contents == null ? List.of() : m1k.beI(contents, nnO.class, null).toList();
        ports = components.stream().map(nnO.class::cast).filter(port ->
                port.DIi() != null && port.BBg(owner.getClass()) == owner).toList();
    }

    List<Map<String, Object>> read(CmH document, List<TrackRouting.Channel> channels) {
        return ports.stream().map(port -> fields(
                "input_id", id.apply(port),
                "name", port.az_(),
                "signal", notes(port) ? "notes" : "audio",
                "routing", notes(port) ? TrackRouting.noteSidechain(port.DIi(), channels)
                        : TrackRouting.sidechain(document, port.DIi(), channels))).toList();
    }

    private static boolean notes(nnO port) {
        return ((DpH) port).beI().contains(u3W.MgQ); // track note sources
    }

    void set(CmH document, List<TrackRouting.Channel> channels, Arguments args) {
        nnO port;
        if (args.has("input_id")) {
            String inputId = args.string("input_id");
            port = ports.stream().filter(candidate -> id.apply(candidate).equals(inputId)).findFirst()
                    .orElseThrow(() -> missing("sidechain input", inputId));
        } else {
            if (ports.isEmpty()) throw Arguments.invalid("The selected device or modulator has no native sidechain input.");
            if (ports.size() != 1) throw Arguments.invalid("Choose an input_id from native_sidechain_get.");
            port = ports.getFirst();
        }
        if (port.zFd()) throw Arguments.invalid("This sidechain input is read-only.");
        if (notes(port)) TrackRouting.setNoteSidechain(port.DIi(), channels, args.string("route_id"));
        else TrackRouting.setSidechain(document, port.DIi(), channels, args.string("route_id"));
    }
}

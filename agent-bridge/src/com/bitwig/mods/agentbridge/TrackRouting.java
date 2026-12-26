package com.bitwig.mods.agentbridge;

import bitwig.obf.PiT; // native mixer track and its routing endpoints
import bitwig.obf.CQk; // persistent device output source
import bitwig.obf.jN; // input selector
import bitwig.obf.uZU; // output selector
import bitwig.obf.fV; // native track type
import bitwig.obf.lji; // selectable routing endpoint
import bitwig.obf.vwE; // selectable input source
import bitwig.obf.wtA; // native audio source and persistent source reference
import bitwig.obf.spx; // selectable output destination
import bitwig.obf.ZBG; // hardware port reference
import com.bitwig.flt.document.core.iface.bMt;
import com.bitwig.flt.document.core.master.CmH;
import com.bitwig.flt.prefs.BDG;
import com.bitwig.flt.prefs.Dds;
import com.bitwig.flt.prefs.GJy; // mono audio port
import com.bitwig.flt.prefs.PYO;
import com.bitwig.flt.prefs.Ruz; // stereo port with mono channels
import com.bitwig.flt.prefs.mIR; // native hardware port selection

import java.util.ArrayList;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

final class TrackRouting {
    private TrackRouting() {}

    record PluginTap(String routeId, String name, CQk endpoint) {}
    record NoteTap(String routeId, String name, vwE endpoint) {}
    record Channel(String id, String name, PiT track, List<PluginTap> pluginTaps, Supplier<List<NoteTap>> noteTaps) {}

    private record Route(String id, String name, String kind, String trackId, Object endpoint, Runnable apply) {
        Map<String, Object> info() {
            return fields("route_id", id, "name", name, "kind", kind, "track_id", trackId);
        }
    }

    static Map<String, Object> get(CmH document, PiT track, List<Channel> channels) {
        var inputs = inputs(document, track.kT(), track, channels);
        var outputs = outputs(document, track, channels);
        return fields("input", current(inputs, track.kT().LYs()), "output", current(outputs, track.kWU().mEL()),
                "inputs", inputs.values().stream().map(Route::info).toList(),
                "outputs", outputs.values().stream().map(Route::info).toList());
    }

    static Runnable change(CmH document, PiT track, List<Channel> channels, String direction, String id) {
        Map<String, Route> routes = switch (direction) {
            case "input" -> inputs(document, track.kT(), track, channels);
            case "output" -> outputs(document, track, channels);
            default -> throw Arguments.invalid("direction must be input or output.");
        };
        Route route = routes.get(id);
        if (route == null) {
            throw new RequestError("route_unavailable", "This route is unavailable or would create feedback. Refresh track_routing_get.");
        }
        return route.apply();
    }

    static Map<String, Object> sidechain(CmH document, jN selector, List<Channel> channels) {
        return sidechain(selector, inputs(document, selector, null, channels));
    }

    static Map<String, Object> noteSidechain(jN selector, List<Channel> channels) {
        return sidechain(selector, noteInputs(selector, channels));
    }

    private static Map<String, Object> sidechain(jN selector, Map<String, Route> routes) {
        return fields("input", current(routes, selector.LYs()),
                "inputs", routes.values().stream().map(Route::info).toList());
    }

    static void setSidechain(CmH document, jN selector, List<Channel> channels, String id) {
        setSidechain(selector, inputs(document, selector, null, channels), id);
    }

    static void setNoteSidechain(jN selector, List<Channel> channels, String id) {
        setSidechain(selector, noteInputs(selector, channels), id);
    }

    private static void setSidechain(jN selector, Map<String, Route> routes, String id) {
        var route = routes.get(id);
        if (route == null) {
            throw new RequestError("route_unavailable", "This source is unavailable or would create feedback. Refresh the sidechain source list.");
        }
        route.apply().run();
        if (!id.equals(current(routes, selector.LYs()).get("route_id"))) {
            throw new RequestError("route_unconfirmed", "Bitwig did not select the requested sidechain source.");
        }
    }

    private static Map<String, Object> current(Map<String, Route> routes, Object active) {
        if (active == null) return routes.get("none").info();
        Object resolved = active instanceof wtA source ? source.fp_() : active;
        for (Route route : routes.values()) {
            if (route.endpoint() == active || (resolved != null && route.endpoint() == resolved)) return route.info();
        }
        String name = active.toString();
        var matching = routes.values().stream().filter(route -> route.kind().equals("hardware")
                && route.name().equals(name)).toList();
        if (matching.size() == 1) return matching.getFirst().info();
        return fields("route_id", null, "name", name, "kind", "other", "track_id", null);
    }

    private static Map<String, Route> inputs(CmH document, jN input, PiT track, List<Channel> channels) {
        var routes = new LinkedHashMap<String, Route>();
        add(routes, new Route("none", "No input", "none", null, null, input::scr));
        if (track == null || track.jTT() != fV.beI) { // sidechains, audio and hybrid tracks expose audio inputs
            hardware(document, input, null, routes);
            for (Channel channel : channels) {
                if (channel.track == track) continue;
                inputRoute(routes, input, channel, "pre_fader", "Pre Fader", channel.track.JVj());
                inputRoute(routes, input, channel, "post_fader", "Post Fader", channel.track.t1i());
                for (PluginTap tap : channel.pluginTaps()) {
                    if (input.Gef((Object) tap.endpoint())) {
                        add(routes, new Route(tap.routeId(), channel.name() + " · " + tap.name(),
                                "plugin_output", channel.id(), tap.endpoint(), () -> tap.endpoint().beI(input)));
                    }
                }
            }
        }
        return routes;
    }

    /** The sources in Bitwig's menu for a note sidechain: each track's notes, then its devices' note outputs. */
    private static Map<String, Route> noteInputs(jN input, List<Channel> channels) {
        var routes = new LinkedHashMap<String, Route>();
        add(routes, new Route("none", "No input", "none", null, null, input::scr));
        for (Channel channel : channels) {
            inputRoute(routes, input, channel, "notes", "Notes", channel.track.oRH());
            for (NoteTap tap : channel.noteTaps().get()) {
                if (input.Gef((Object) tap.endpoint())) {
                    add(routes, new Route(tap.routeId(), channel.name() + " · " + tap.name(),
                            "device_output", channel.id(), tap.endpoint(), () -> tap.endpoint().beI(input)));
                }
            }
        }
        return routes;
    }

    private static void inputRoute(Map<String, Route> routes, jN selector, Channel channel,
                                   String tap, String label, vwE endpoint) {
        if (selector.Gef(endpoint)) {
            add(routes, new Route(channel.id + "/" + tap, channel.name + " · " + label,
                    "track", channel.id, endpoint, () -> endpoint.beI(selector)));
        }
    }

    private static Map<String, Route> outputs(CmH document, PiT track, List<Channel> channels) {
        uZU output = track.kWU();
        var routes = new LinkedHashMap<String, Route>();
        add(routes, new Route("none", "No output", "none", null, null, output::scr));
        var defaultOutput = ((bMt) document).Iba().beI();
        if (defaultOutput != null && output.Gef((Object) defaultOutput)) {
            add(routes, new Route("default", "Default output", "default", null, defaultOutput,
                    () -> defaultOutput.beI(output)));
        }
        hardware(document, null, output, routes);
        for (Channel channel : channels) {
            if (channel.track == track) continue;
            spx endpoint = channel.track.xx();
            if (output.Gef(endpoint)) {
                add(routes, new Route(channel.id, channel.name, "track", channel.id, endpoint,
                        () -> endpoint.beI(output)));
            }
        }
        return routes;
    }

    private static void hardware(CmH document, jN input, uZU output, Map<String, Route> routes) {
        boolean isInput = input != null;
        var project = (bMt) document;
        if (project.XnJ()) {
            List<?> ports = isInput ? project.hdB().beI() : project.hdB().MgQ();
            for (Object candidate : ports) {
                if (!(candidate instanceof lji endpoint)) continue;
                if (isInput && (!(endpoint instanceof vwE) || !input.Gef(endpoint))) continue;
                if (!isInput && (!(endpoint instanceof spx) || !output.Gef(endpoint))) continue;
                add(routes, new Route("project_port/" + routes.size(), endpoint.toString(), "hardware", null,
                        endpoint, () -> endpoint.beI(isInput ? input : output)));
            }
            return;
        }
        var system = Dds.byf();
        if (system == null) return;
        var configuration = system.Bqk();
        var driver = system.BBg();
        if (driver != null) {
            for (Object candidate : driver.y3f().toList()) {
                if (!(candidate instanceof BDG device)) continue;
                var connector = isInput ? device.lIt() : device.yy();
                var ports = new ArrayList<mIR>();
                for (Object entry : connector.BCC()) {
                    if (!(entry instanceof Ruz pair)) continue;
                    var stereo = pair.ymo();
                    if (stereo != null && !stereo.XUO()) ports.add(stereo);
                    for (Object mono : pair.byf().toList()) {
                        if (mono instanceof GJy port && !port.XUO()) ports.add(port);
                    }
                }
                for (mIR port : ports) {
                    String name = port.iMb(false); // the label shown by the native routing menu
                    String key = "device_port/" + device.CKj() + "/" + (port.byf() ? "stereo/" : "mono/") + name;
                    add(routes, new Route(key, name, "hardware", null, null,
                            () -> port.beI(isInput ? input : output, driver)));
                }
            }
        }
        var ports = configuration.LRq();
        if (ports == null) return;
        var direction = isInput ? ports.BZt() : ports.qJX();
        if (direction == null) return;
        for (Object candidate : direction.mEL()) {
            if (!(candidate instanceof PYO port)) continue;
            add(routes, new Route("hardware/" + port.PJ3(), port.LYs(), "hardware", null, null, () -> {
                var endpoint = port.beI(configuration);
                if (isInput) input.beI(endpoint);
                else output.beI((ZBG) endpoint, false);
            }));
        }
    }

    private static void add(Map<String, Route> routes, Route route) {
        routes.put(route.id, route);
    }
}

package com.bitwig.mods.multibuseq;

import bitwig.obf.aOV; // native combined EQ curve painter and sampler
import bitwig.obf.aQl; // binds a native device panel to its live model
import bitwig.obf.aSs; // native draggable EQ band point
import bitwig.obf.aTs; // native spectrum view and frequency/level sampler
import bitwig.obf.WIj; // live native spectrum readout
import bitwig.obf.IQo; // native spectrum graph styles
import bitwig.obf.dve; // native widget
import bitwig.obf.iok; // native color
import com.bitwig.flt.document.core.master.device.AxS; // EQ-5 instance
import com.bitwig.graphics.SYo;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Uses Bitwig's original band points and combined response sampler; contains no copied DSP. */
final class NativeCurves {
    private static final Map<aOV, Overlay> ACTIVE = new WeakHashMap<>();
    private static final Map<aOV, String> FAILED = new WeakHashMap<>();
    private static final Map<aTs, Boolean> OWNED_SPECTRA = new WeakHashMap<>();
    static final class Source implements AutoCloseable {
        private final Map<WIj, TracePath> paths = new IdentityHashMap<>();
        private final TracePath response = new TracePath();
        private final aQl panel;
        private final aOV plot;
        private final AxS device;
        private final List<aTs> spectra;
        private final List<WIj> requested = new ArrayList<>();
        private final List<WIj> inputs = new ArrayList<>(), outputs = new ArrayList<>();
        private boolean analyzing;
        private iok color;
        Source(aQl panel, aOV plot, AxS device, iok color, List<aTs> spectra) {
            this.panel = panel; this.plot = plot; this.device = device; this.color = color; this.spectra = spectra;
            spectra.forEach(s -> OWNED_SPECTRA.put(s, true));
        }
        aQl panel() { return panel; }
        aOV plot() { return plot; }
        AxS device() { return device; }
        iok color() { return color; }
        void color(iok value) { color = value; }
        void analyze(boolean enabled) {
            analyzing = enabled;
            if (enabled) refreshReadouts(); else release();
        }
        void refreshReadouts() {
            if (!analyzing) return;
            // A panel can rebind its readouts when it is attached again or the engine restarts.
            inputs.clear(); outputs.clear();
            try {
                for (var spectrum : spectra) {
                    WIj readout = spectrum.zpW();
                    if (readout == null) continue;
                    // Stock EQ-5 assigns FILL to its input analyzer and LINE to its output.
                    var style = IQo.cfM(spectrum.luv());
                    if (style != IQo.IwV && style != IQo.MRY) continue;
                    var traces = style == IQo.IwV ? inputs : outputs;
                    if (!traces.contains(readout)) traces.add(readout);
                    if (!requested.contains(readout)) {
                        readout.iCS().cfM(); // own balanced request; offscreen views must keep receiving FFT data
                        requested.add(readout);
                        paths.put(readout, new TracePath());
                    }
                }
                requested.removeIf(readout -> {
                    if (inputs.contains(readout) || outputs.contains(readout)) return false;
                    readout.iCS().FzB();
                    paths.remove(readout);
                    return true;
                });
            } catch (RuntimeException | LinkageError failure) { release(); throw failure; }
        }
        private void release() {
            for (var readout : requested) readout.iCS().FzB();
            requested.clear(); paths.clear();
            inputs.clear(); outputs.clear();
        }
        @Override public void close() {
            unbind(this); release(); spectra.forEach(OWNED_SPECTRA::remove);
        }
    }
    // Leave headroom for timer jitter at the 16 ms paint cadence.
    static final long ACTIVE_INTERVAL = 15_000_000L, BACKGROUND_INTERVAL = 30_000_000L;
    private static final long RESPONSE_INTERVAL = 100_000_000L;
    private record Layer(Source source, boolean curve, boolean spectrum) { }
    private static final class Overlay {
        final Source active;
        final List<Source> curves, spectra;
        final List<Layer> background;
        float backgroundLevel;
        int cursor;
        Overlay(Source active, List<Source> curves, List<Source> spectra, float backgroundLevel) {
            this.active = active; this.curves = List.copyOf(curves); this.spectra = List.copyOf(spectra);
            this.backgroundLevel = backgroundLevel;
            var other = new LinkedHashSet<>(curves);
            other.addAll(spectra); other.remove(active);
            background = other.stream().map(s -> new Layer(s, curves.contains(s), spectra.contains(s))).toList();
        }
        void sample(aOV plot, aTs viewport, long now) {
            if (viewport != null && active.analyzing) sampleSpectrum(active, viewport, now, ACTIVE_INTERVAL);
            // Finish one source at a time. Resume at the next source on the next paint during heavy frames.
            long start = System.nanoTime();
            for (int i = 0; i < background.size(); i++) {
                var layer = background.get(cursor);
                cursor = (cursor + 1) % background.size();
                var source = layer.source();
                if (source.device().Pgx()) {
                    if (layer.spectrum() && backgroundLevel > 0 && viewport != null) sampleSpectrum(source, viewport, now, BACKGROUND_INTERVAL);
                    if (layer.curve() && source.device().sgy().Grk() && source.plot().Sxo() == plot.Sxo()
                            && source.plot().yiX() == plot.yiX() && source.response.begin(plot, plot.Sxo(), plot.yiX(), now, RESPONSE_INTERVAL))
                        source.plot().cfM(false, source.response, 0, plot.Sxo());
                }
                if (System.nanoTime() - start >= 2_000_000L) break;
            }
        }
    }
    static Source create(AxS device, iok color) {
        if (device.puu() == null || device.puu().vpw() == null) throw new IllegalArgumentException("EQ-5 has no native Main panel");
        aQl panel = aQl.hUR(device.puu().vpw()); // a fresh view, never detach a widget from Bitwig's own device panel
        try {
            var plots = new ArrayList<aOV>();
            panel.lYc(aOV.class).forEach(candidate -> {
                if (candidate instanceof aOV plot && plot.jm_().stream().filter(aSs.class::isInstance).count() == 5) plots.add(plot);
            });
            if (plots.size() != 1) throw new IllegalStateException("Cannot identify EQ-5's combined five-band response; no approximation was substituted");
            aOV plot = plots.getFirst();
            // Only change newly constructed views owned by this mod. Every ancestor on the graph
            // path must allow growth; the stock device panel otherwise fixes its natural dimensions.
            for (dve widget = plot; widget != null; widget = widget.RbC()) {
                widget.a_(GraphSize.FILL); widget.MRY(GraphSize.FILL);
                if (widget == panel) break;
            }
            var spectra = new ArrayList<aTs>();
            panel.lYc(aTs.class).forEach(candidate -> { if (candidate instanceof aTs spectrum) spectra.add(spectrum); });
            if (spectra.isEmpty()) {
                MultiBusEq.MOD.log("Native EQ view classes: " + panel.lYc(dve.class).map(w -> w.getClass().getName()).distinct().toList());
                throw new IllegalStateException("Cannot identify EQ-5's native spectrum view");
            }
            for (var spectrum : spectra) for (dve widget = spectrum; widget != null; widget = widget.RbC()) {
                widget.a_(GraphSize.FILL); widget.MRY(GraphSize.FILL);
                if (widget == panel) break;
            }
            return new Source(panel, plot, device, color, List.copyOf(spectra));
        } catch (RuntimeException | LinkageError failure) { panel.iy_(); throw failure; }
    }
    static void bind(Source active, List<Source> curves, List<Source> spectra, float backgroundLevel) {
        if ((!curves.isEmpty() || !spectra.isEmpty()) && !FAILED.containsKey(active.plot()))
            ACTIVE.put(active.plot(), new Overlay(active, curves, spectra, backgroundLevel));
    }
    static void backgroundLevel(Source source, float level) {
        if (source == null) return;
        var overlay = ACTIVE.get(source.plot());
        if (overlay != null) { overlay.backgroundLevel = level; source.plot().jbi(); }
    }
    static void unbind(Source source) { ACTIVE.remove(source.plot()); }
    static boolean hasOverlays(Source source) {
        return ACTIVE.containsKey(source.plot());
    }
    static void retry(Source source) { FAILED.remove(source.plot()); }
    static String failure(Source source) { return source == null ? null : FAILED.get(source.plot()); }
    static boolean owns(aTs spectrum) { return OWNED_SPECTRA.containsKey(spectrum); }
    static void paint(aOV plot, SYo graphics) {
        Overlay overlay = ACTIVE.get(plot);
        if (overlay == null || plot.Sxo() < 2) return;
        try {
            Source active = overlay.active;
            long now = System.nanoTime();
            // Only the visible panel is guaranteed to have current layout and axis transforms.
            // Read FFT bins from each device but project every trace into the same viewport.
            aTs viewport = null;
            for (var candidate : active.spectra) {
                WIj axis = candidate.zpW();
                if (axis != null && axis.FzB() > 0 && candidate.Sxo() >= 2 && candidate.yiX() >= 2) { viewport = candidate; break; }
            }
            overlay.sample(plot, viewport, now);
            if (viewport != null) {
                long dx = relativePosition(viewport, active.panel(), true) - relativePosition(plot, active.panel(), true);
                long dy = relativePosition(viewport, active.panel(), false) - relativePosition(plot, active.panel(), false);
                // Paint every input under every output so a later track cannot cover another's line.
                for (Source source : overlay.spectra) paintSpectrum(source, source == active ? 1 : overlay.backgroundLevel, true, viewport, dx, dy, graphics);
                for (Source source : overlay.spectra) paintSpectrum(source, source == active ? 1 : overlay.backgroundLevel, false, viewport, dx, dy, graphics);
            }
            for (Source source : overlay.curves) {
                if (source.plot().Sxo() != plot.Sxo() || source.plot().yiX() != plot.yiX()) continue;
                if (!source.device().Pgx() || !source.device().sgy().Grk()) continue; // native active and enabled states
                graphics.Hnt(source.color().FzB(0.45f)); // subdued background response
                graphics.IwV(Math.max(1.0, plot.mvz()));
                if (source.response.fits(plot, plot.Sxo(), plot.yiX())) source.response.paint(graphics, 0, 0, false);
            }
        } catch (RuntimeException | LinkageError failure) {
            ACTIVE.remove(plot); // fail once, never throw into Bitwig's paint loop
            FAILED.put(plot, "EQ overlays unavailable; reopen Multi Bus EQ to retry");
            MultiBusEq.MOD.log("EQ curve overlay disabled", failure);
        }
    }
    private static void sampleSpectrum(Source source, aTs viewport, long now, long interval) {
        for (var readout : source.requested) {
            var path = source.paths.get(readout);
            if (!path.begin(viewport, viewport.Sxo(), viewport.yiX(), now, interval)) continue;
            float[] samples = readout.cfM();
            if (samples != null && samples.length != 0) viewport.cfM(samples, path);
        }
    }
    private static void paintSpectrum(Source source, float level, boolean fill, aTs viewport, long xOffset, long yOffset, SYo graphics) {
        if (!source.device().Pgx() || level <= 0) return;
        float opacity = (fill ? 0.22f : 0.95f) * level;
        graphics.Hnt(source.color().FzB(opacity));
        if (!fill) graphics.IwV(Math.max(1.0, viewport.mvz()));
        for (var readout : fill ? source.inputs : source.outputs) {
            var path = source.paths.get(readout);
            if (path.fits(viewport, viewport.Sxo(), viewport.yiX())) path.paint(graphics, xOffset, yOffset, fill);
        }
    }
    private static long relativePosition(dve widget, dve ancestor, boolean horizontal) {
        long position = 0;
        while (widget != ancestor) {
            if (widget == null) throw new IllegalStateException("Native spectrum left its device view");
            position += horizontal ? widget.zab() : widget.qTC(); widget = widget.RbC();
        }
        return position;
    }
}

package com.bitwig.mods.multibuseq;

import bitwig.obf.aOV; // native combined EQ curve painter and sampler
import bitwig.obf.aQl; // binds a native device panel to its live model
import bitwig.obf.aSs; // native draggable EQ band point
import bitwig.obf.aTs; // native spectrum view and frequency/level sampler
import bitwig.obf.WIj; // live native spectrum readout
import bitwig.obf.dve; // native widget
import bitwig.obf.iok; // native color
import com.bitwig.flt.document.core.master.device.AxS; // EQ-5 instance
import com.bitwig.graphics.SYo;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Uses Bitwig's original band points and combined response sampler; contains no copied DSP. */
final class NativeCurves {
    private static final Map<aOV, Overlay> ACTIVE = new WeakHashMap<>();
    private static final Map<aOV, String> FAILED = new WeakHashMap<>();
    private static final Map<aTs, Boolean> OWNED_SPECTRA = new WeakHashMap<>();
    static final class Source implements AutoCloseable {
        private final aQl panel;
        private final aOV plot;
        private final AxS device;
        private final List<aTs> spectra;
        private final List<WIj> requested = new ArrayList<>();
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
            if (!enabled) { release(); return; }
            // A panel can rebind its readouts when it is attached again or the engine restarts.
            var current = new ArrayList<WIj>(spectra.size());
            try {
                for (var spectrum : spectra) {
                    WIj readout = spectrum.zpW();
                    if (readout == null || current.contains(readout)) continue;
                    current.add(readout);
                    if (!requested.contains(readout)) {
                        readout.iCS().cfM(); // own balanced request; offscreen views must keep receiving FFT data
                        requested.add(readout);
                    }
                }
                requested.removeIf(readout -> {
                    if (current.contains(readout)) return false;
                    readout.iCS().FzB();
                    return true;
                });
            } catch (RuntimeException | LinkageError failure) { release(); throw failure; }
        }
        private void release() {
            for (var readout : requested) readout.iCS().FzB();
            requested.clear();
        }
        @Override public void close() {
            unbind(this); release(); spectra.forEach(OWNED_SPECTRA::remove);
        }
    }
    record Overlay(Source active, List<Source> curves, List<Source> spectra) { }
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
    static void bind(Source active, List<Source> curves, List<Source> spectra) {
        if (!FAILED.containsKey(active.plot())) ACTIVE.put(active.plot(), new Overlay(active, List.copyOf(curves), List.copyOf(spectra)));
    }
    static void unbind(Source source) { ACTIVE.remove(source.plot()); }
    static void retry(Source source) { FAILED.remove(source.plot()); }
    static String failure(Source source) { return source == null ? null : FAILED.get(source.plot()); }
    static boolean owns(aTs spectrum) { return OWNED_SPECTRA.containsKey(spectrum); }
    static void paint(aOV plot, SYo graphics) {
        Overlay overlay = ACTIVE.get(plot);
        if (overlay == null || plot.Sxo() < 2) return;
        try {
            Source active = overlay.active();
            // Only the visible panel is guaranteed to have current layout and axis transforms.
            // Read FFT bins from each device but project every trace into the same viewport.
            for (var viewport : active.spectra) {
                WIj axis = viewport.zpW();
                if (axis == null || axis.FzB() <= 0 || viewport.Sxo() < 2 || viewport.yiX() < 2) continue;
                long dx = relativePosition(viewport, active.panel(), true) - relativePosition(plot, active.panel(), true);
                long dy = relativePosition(viewport, active.panel(), false) - relativePosition(plot, active.panel(), false);
                for (Source source : overlay.spectra()) {
                    paintSpectrum(source, source == active, viewport, dx, dy, graphics);
                }
                break;
            }
            for (Source source : overlay.curves()) {
                if (source.plot().Sxo() != plot.Sxo() || source.plot().yiX() != plot.yiX()) continue;
                if (!source.device().Pgx() || !source.device().sgy().Grk()) continue; // native active and enabled states
                graphics.Hnt(source.color().FzB(0.45f)); // subdued background response
                graphics.IwV(Math.max(1.0, plot.mvz()));
                graphics.nVd(); // begin one independent native path
                source.plot().cfM(false, (x, y, kind) -> graphics.cfM(x, y), 0, source.plot().Sxo());
                graphics.hbP(); // stroke; the active native curve and handles are painted next
            }
        } catch (RuntimeException | LinkageError failure) {
            ACTIVE.remove(plot); // fail once, never throw into Bitwig's paint loop
            FAILED.put(plot, "EQ overlays unavailable; use Refresh to retry");
            MultiBusEq.MOD.log("EQ curve overlay disabled", failure);
        }
    }
    private static void paintSpectrum(Source source, boolean foreground, aTs viewport, long xOffset, long yOffset, SYo graphics) {
        if (!source.device().Pgx()) return;
        graphics.Hnt(source.color().FzB(foreground ? 0.85f : 0.55f));
        graphics.IwV(Math.max(1.0, viewport.mvz()));
        for (var readout : source.requested) {
            float[] samples = readout.cfM();
            if (samples == null || samples.length == 0) continue;
            boolean[] first = {true};
            graphics.nVd();
            viewport.cfM(samples, (x, y, kind) -> {
                if (!Double.isFinite(x) || !Double.isFinite(y)) { first[0] = true; return; }
                // The native sampler owns FFT interpolation, tilt and frequency/level mapping.
                if (first[0]) { graphics.MRY(x + xOffset, y + yOffset); first[0] = false; }
                else graphics.cfM(x + xOffset, y + yOffset);
            });
            graphics.hbP();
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

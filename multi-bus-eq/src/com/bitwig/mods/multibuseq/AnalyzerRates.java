package com.bitwig.mods.multibuseq;

import bitwig.obf.JfX; // native spectrum analyzer component
import bitwig.obf.Lt; // native analyzer speed choices
import com.bitwig.flt.document.core.master.device.SaG;
import com.bitwig.flt.document.core.master.device.AxS;
import com.bitwig.flt.document.core.master.g2L;
import com.bitwig.flt.packaging.core.Wkj;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.WeakHashMap;

/** Per-document speed overrides at the native dB/s to FFT-coefficient conversion. */
final class AnalyzerRates {
    private final Map<JfX, UUID> components = new WeakHashMap<>();
    private Map<UUID, Double> rates = Map.of();
    private Map<UUID, Double> preview = Map.of();

    static double nativeRate(Lt speed) { return JfX.cfM(speed); }
    static Lt preset(double rate) {
        if (rate == 0) return Lt.IwV; // reserve Freeze for a true peak hold
        Lt nearest = Lt.FzB;
        for (Lt candidate : Lt.values())
            if (candidate != Lt.IwV && Math.abs(nativeRate(candidate) - rate) < Math.abs(nativeRate(nearest) - rate)) nearest = candidate;
        return nearest;
    }
    static double effective(Double custom, Lt nativeSpeed) {
        return custom != null && preset(custom) == nativeSpeed ? custom : nativeRate(nativeSpeed);
    }
    static float rate(JfX analyzer) {
        float stock = analyzer.LEd();
        if (!(analyzer.IwV(SaG.class) instanceof SaG contents) || !(contents.K_() instanceof AxS eq)
                || !Wkj.OzW.equals(eq.cfM()) || !(eq.IwV(g2L.class) instanceof g2L project)) return stock;
        var state = ProjectStorage.analyzerRates(project);
        UUID id = eq.kFU();
        state.components.put(analyzer, id);
        Double transientRate = state.preview.get(id);
        if (transientRate != null) return transientRate.floatValue();
        Double custom = state.rates.get(id);
        return custom != null && nativeRate(preset(custom)) == stock ? custom.floatValue() : stock;
    }
    double read(AxS eq) { return effective(rates.get(eq.kFU()), eq.puu().wuu()); }
    void preview(Map<UUID, Double> next) {
        if (next.equals(preview)) return;
        var previous = preview; preview = next;
        recalculate(previous, next);
    }
    void restore(String data) {
        if (rates.isEmpty() && !data.contains("\"fallRate\"")) return;
        var next = new HashMap<UUID, Double>();
        try {
            for (var e : Connections.decode(data).entries()) if (e.fallRate() != null) next.put(e.device(), e.fallRate());
        } catch (IllegalArgumentException invalid) {
            // The editor reports invalid stored connections. Keep native analyzers usable on project load.
            MultiBusEq.MOD.log("Could not restore analyzer speeds", invalid);
        }
        if (next.equals(rates)) return;
        var previous = rates;
        rates = next;
        recalculate(previous, next);
    }
    private void recalculate(Map<UUID, Double> previous, Map<UUID, Double> next) {
        // QNk also runs on native preset, FFT order and engine configuration changes.
        // Snapshot since the native recalculation calls rate() again.
        for (var component : new HashMap<>(components).entrySet())
            if (!Objects.equals(previous.get(component.getValue()), next.get(component.getValue()))) component.getKey().QNk();
    }
}

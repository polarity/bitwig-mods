package com.bitwig.mods.multibuseq;

import bitwig.obf.Lt;
import bitwig.obf.Sxr;
import bitwig.obf.dKW;
import bitwig.obf.dNv;
import bitwig.obf.dOZ;
import bitwig.obf.dPi;
import bitwig.obf.dWb;
import bitwig.obf.wjD;
import com.bitwig.flt.document.core.master.device.AxS;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** Project toolbar controls, applied to connected EQs including hidden spectra. */
final class AnalyzerControls {
    private final NativeModel model;
    private final AnalyzerRates rates;
    private final Consumer<Runnable> safe;
    private final FlatButton resolution, speed;
    private final dNv dial = dNv.LzO();
    private List<AxS> devices = List.of();
    private boolean syncing, dragging;
    private double pending = Double.NaN, previewed = Double.NaN;
    private double shownRate = Double.NEGATIVE_INFINITY;

    AnalyzerControls(NativeModel model, dWb toolbar, Consumer<Runnable> safe) {
        this.model = model; this.safe = safe; rates = ProjectStorage.analyzerRates(model.project);
        resolution = new FlatButton("Resolution", () -> safe.accept(this::resolutionMenu));
        speed = new FlatButton("Speed", () -> safe.accept(this::speedMenu));
        resolution.dropdown(); speed.dropdown();
        resolution.a_(new Sxr(140)); speed.a_(new Sxr(132));
        dial.a_(new Sxr(28)); dial.MRY(new Sxr(28));
        dial.E3(0.5f);
        dial.z3I("Analyzer fall speed for connected EQs");
        dial.Vr(event -> { dragging = true; pending = previewed = Double.NaN; });
        dial.dEI(event -> {
            if (syncing) return;
            double value = dial.iSl();
            pending = 24 * value * value;
            speed.caption("Speed  " + rateLabel(pending));
            if (!dragging) finish();
        });
        dial.SQN(event -> finish());
        toolbar.HL(resolution); toolbar.HL(dial); toolbar.HL(speed);
    }
    void targets(List<AxS> next) {
        if (!next.equals(devices)) cancel();
        devices = List.copyOf(next); sync();
    }
    private List<AxS> connected() {
        return devices.stream().filter(model::attached).filter(eq -> eq.puu() != null).toList();
    }
    void sync() {
        if (dragging) return;
        wjD order = null;
        double rate = Double.NaN;
        boolean mixedOrder = false, mixedRate = false, any = false;
        for (var eq : devices) {
            if (!model.attached(eq) || eq.puu() == null) continue;
            var next = eq.puu().Mb2();
            double nextRate = rates.read(eq);
            if (any) { mixedOrder |= order != next; mixedRate |= rate != nextRate; }
            else { order = next; rate = nextRate; any = true; }
        }
        resolution.nOs().setBoolValue(any); speed.nOs().setBoolValue(any); dial.nOs().setBoolValue(any);
        resolution.caption("Resolution  " + (!any ? "—" : mixedOrder ? "Mixed" : label(order.MRY())));
        double display = !any ? -1 : mixedRate ? -2 : rate;
        if (shownRate == display) return;
        shownRate = display;
        speed.caption("Speed  " + (!any ? "—" : mixedRate ? "Mixed" : rateLabel(rate)));
        syncing = true;
        try { dial.hbP(Math.sqrt((any ? rate : 0) / 24)); }
        finally { syncing = false; }
    }
    void preview() {
        if (!dragging || !Double.isFinite(pending) || pending == previewed) return;
        var next = new HashMap<UUID, Double>();
        for (var eq : connected()) next.put(eq.kFU(), pending);
        rates.preview(next); previewed = pending;
    }
    void cancel() {
        dragging = false; pending = previewed = Double.NaN; shownRate = Double.NEGATIVE_INFINITY;
        rates.preview(Map.of());
    }
    private void finish() {
        double rate = pending;
        safe.accept(() -> {
            try { if (Double.isFinite(rate)) applySpeed(rate); }
            finally { cancel(); sync(); }
        });
    }
    private static String label(String key) {
        String text = key.replace('_', ' ');
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
    static String rateLabel(double rate) {
        Lt preset = AnalyzerRates.preset(rate);
        return rate == AnalyzerRates.nativeRate(preset) ? label(preset.MRY()) : String.format(Locale.ROOT, "%.2f dB/s", rate);
    }
    private void resolutionMenu() {
        var menu = dKW.FzB(resolution);
        for (var order : wjD.values()) {
            menu.cfM(label(order.MRY()) + "  (" + (1 << order.cfM()) + ")", () -> safe.accept(() -> {
                var changed = connected().stream().filter(eq -> eq.puu().Mb2() != order).toList();
                if (!changed.isEmpty()) model.transaction("Set Multi Bus EQ analyzer resolution",
                        () -> changed.forEach(eq -> eq.puu().MRY(order)));
                sync();
            }));
        }
        menu.cfM(new dPi(resolution, dOZ.MRY, dOZ.IwV), true);
    }
    private void speedMenu() {
        var menu = dKW.FzB(speed);
        for (var preset : Lt.values()) menu.cfM(label(preset.MRY()), () -> safe.accept(() -> {
            applySpeed(AnalyzerRates.nativeRate(preset)); sync();
        }));
        menu.cfM(new dPi(speed, dOZ.MRY, dOZ.IwV), true);
    }
    private void applySpeed(double rate) {
        var targets = connected();
        if (targets.isEmpty()) return;
        var preset = AnalyzerRates.preset(rate);
        var ids = new java.util.HashSet<UUID>();
        for (var eq : targets) ids.add(eq.kFU());
        var before = model.connections();
        var after = before.rates(ids, rate == AnalyzerRates.nativeRate(preset) ? null : Double.valueOf(rate));
        boolean store = !before.entries().equals(after.entries());
        if (!store && targets.stream().allMatch(eq -> eq.puu().wuu() == preset)) return;
        model.transaction("Set Multi Bus EQ analyzer speed", () -> {
            for (var eq : targets) if (eq.puu().wuu() != preset) eq.puu().MRY(preset);
            if (store) ProjectStorage.write(model.project, after);
        });
    }
}

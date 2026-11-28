package com.bitwig.mods.multibuseq;

import bitwig.obf.aob; // native EQ response kernel, not a reimplementation
import bitwig.obf.deO; // native type registry
import bitwig.obf.dfg; // native serialized string descriptor
import bitwig.obf.ruA; // native size provider
import bitwig.obf.xtr; // native filter identifiers
import bitwig.obf.iok; // native track colors
import com.bitwig.flt.document.core.master.Ljp; // actual project schema
import com.bitwig.flt.document.core.master.NcW; // core schema registration without the DAW
import com.bitwig.flt.document.core.master.g2L; // actual project class, inspected without constructing an application

/** Uses loader-prepared classes, not mock document schemas or estimated filter formulas. */
public final class NativeContractTests {
    private static int checks;
    public static void main(String[] args) {
        try { run(); System.exit(0); }
        catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }
    private static void run() throws Exception {
        NcW.cfM(new deO());
        var field = (dfg) Ljp.cfM.Hnt(ProjectStorage.KEY);
        check(field != null && field.E3() == ProjectStorage.ID, "actual project schema registers the mod-owned field");
        check(field.UNj("not_engine"), "connections are not audio-engine parameters");
        check(field.UNj("dont_send_to_slave"), "connection data is excluded from engine/slave synchronization");
        var storage = g2L.class.getDeclaredField("multi_bus_eq$data"); // our own added field, not an obfuscated lookup
        check(storage.getType() == Object.class, "prepared project class contains the exact added-field type");
        check(!java.lang.reflect.Modifier.isStatic(storage.getModifiers()), "project connections use independent instance storage");
        var unity = new aob(1, 0, 0, 1, 0, 0);
        for (double hz : new double[]{20, 40, 80, 1000, 5000, 10000, 20000}) {
            check(Math.abs(unity.cfM(hz / 1000000.0) - 1) < 1e-10, "native neutral response at " + hz + " Hz");
        }
        ruA fixedNativePanel = new ruA() {
            public long cfM() { return 400; }
            public long MRY() { return 500; }
            public long Hnt() { return 600; }
            public long FzB() { return 500; }
            public long cfM(long value) { return Math.max(400, Math.min(600, value)); }
        };
        check(GraphSize.FILL.cfM(fixedNativePanel) == 0, "graph can shrink below stock panel minimum");
        check(GraphSize.FILL.MRY(fixedNativePanel) == 500, "natural size remains available for initial layout");
        check(GraphSize.FILL.Hnt(fixedNativePanel) == Long.MAX_VALUE, "graph can grow beyond stock panel maximum");
        var purple = iok.cfM(155, 110, 212);
        check(NativeModel.displayColor(purple).equals(purple), "preserve the resolved purple track color");
        check(NativeModel.displayColor(null).equals(NativeModel.NEUTRAL), "missing track color uses gray");
        check(NativeModel.displayColor(purple.FzB(0)).equals(NativeModel.NEUTRAL), "transparent track color uses gray");
        check(NativeModel.displayColor(iok.cfM(0, 0, 0)).equals(NativeModel.NEUTRAL), "black track remains visible on the black graph");
        checkTracePaths();
        var speedRates = java.util.Map.of("freeze", 0.0, "slow", 3.0, "medium", 6.0, "fast", 12.0, "very_fast", 24.0);
        for (var speed : bitwig.obf.Lt.values()) {
            check(speedRates.get(speed.MRY()) == AnalyzerRates.nativeRate(speed), "native analyzer decay for " + speed.MRY());
            check(AnalyzerRates.preset(AnalyzerRates.nativeRate(speed)) == speed, "speed preset round trips");
        }
        var slow = AnalyzerRates.preset(0.18);
        check(slow.MRY().equals("slow") && AnalyzerRates.effective(0.18, slow) == 0.18, "a rate below Slow remains continuous");
        check(AnalyzerRates.effective(0.18, AnalyzerRates.preset(12)) == 12, "changing the native preset takes precedence");
        var orders = java.util.Map.of("small", 1024, "medium", 2048, "large", 4096, "huge", 8192);
        for (var order : bitwig.obf.wjD.values())
            check(orders.get(order.MRY()) == (1 << order.cfM()), "native FFT size for " + order.MRY());
        check(InverseLinks.mirrored("GAIN3", 0.625) == 0.375, "+6 dB maps to -6 dB on EQ-5's symmetric gain range");
        check(InverseLinks.mirrored("GAIN1", 0) == 1 && InverseLinks.mirrored("GAIN5", 1) == 0, "inverse gain preserves both native limits");
        check(InverseLinks.mirrored("OUTPUT_GAIN", 0.75) == 0.25, "output gain is inverted too");
        for (String id : new String[]{"FREQ3", "Q3", "TYPE3", "ENABLE3", "GLOBAL_AMOUNT", "GLOBAL_SHIFT"})
            check(InverseLinks.mirrored(id, 0.625) == 0.625, "inverse pair preserves " + id);
        check(InverseLinks.mirrored("GAIN3", InverseLinks.mirrored("GAIN3", 0.7)) == 0.7, "editing either partner uses the same involution");
        check(InverseLinks.supports(3, xtr.fJR.cfM()), "native Bell supports inverse pairing");
        check(InverseLinks.supports(1, xtr.nVd.cfM()), "native Low-shelf supports inverse pairing");
        check(InverseLinks.supports(5, xtr.ucQ.cfM()), "native High-shelf supports inverse pairing");
        check(!InverseLinks.supports(3, xtr.iHb.cfM()), "native Notch cannot be inverted");
        check(!InverseLinks.supports(1, xtr.ucQ.cfM()), "a shelf type cannot be assigned to the wrong band");
        check(!InverseLinks.supports(1, xtr.cfM.cfM()), "native cut/bypass types are not substituted for a finite inverse");
        System.out.println("MULTI_BUS_EQ_NATIVE_CONTRACTS_OK checks=" + checks);
    }
    private static void checkTracePaths() {
        var viewport = new Object();
        int projections = 0;
        for (int eq = 0; eq < 16; eq++) for (int trace = 0; trace < 2; trace++) {
            var path = new TracePath();
            long interval = eq == 0 ? NativeCurves.ACTIVE_INTERVAL : NativeCurves.BACKGROUND_INTERVAL;
            for (int frame = 0; frame < 100; frame++) {
                if (path.begin(viewport, 900, 400, frame * 10_000_000L, interval)) projections++;
            }
        }
        check(projections == 1120, "16 Pre/Post pairs at 100 paints/s reuse 2080 of 3200 projections");
        var path = new TracePath();
        check(path.begin(viewport, 900, 400, 0, 100), "first frame samples immediately");
        check(path.begin(viewport, 901, 400, 1, 100), "resize invalidates the cached projection immediately");
        check(path.begin(new Object(), 901, 400, 2, 100), "switching viewport invalidates matching dimensions");
        for (int x = 0; x <= 100; x++) path.accept(x, 30, 0);
        path.accept(101, 0, 0); path.accept(102, 30, 0);
        path.accept(Double.NaN, Double.NaN, 0); path.accept(120, 10, 0);
        var calls = new java.util.ArrayList<String>();
        var graphics = (com.bitwig.graphics.SYo) java.lang.reflect.Proxy.newProxyInstance(
                TracePath.class.getClassLoader(), new Class<?>[]{com.bitwig.graphics.SYo.class},
                (proxy, method, args) -> { calls.add(method.getName() + java.util.Arrays.toString(args)); return null; });
        path.paint(graphics, 0, 0, false);
        check(calls.equals(java.util.List.of("nVdnull", "MRY[0.0, 30.0]", "cfM[100.0, 30.0]", "cfM[101.0, 0.0]",
                "cfM[102.0, 30.0]", "MRY[120.0, 10.0]", "hbPnull")), "simplified outline preserves peaks and gaps");
        calls.clear();
        path.paint(graphics, 0, 0, true);
        check(calls.contains("cfM[102.0, 400.0]") && calls.contains("MRY[120.0, 400.0]") && calls.getLast().equals("wGcnull"),
                "input fill closes both segments against the baseline");
    }
    private static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }
}

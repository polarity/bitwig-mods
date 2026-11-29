package com.bitwig.mods.shapeamounts;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import bitwig.obf.NVD; // native property listener
import bitwig.obf.Wrh; // destination value atom
import bitwig.obf.dOC; // default number formatter
import bitwig.obf.dPX; // Inspector number format
import bitwig.obf.pZK; // native mapping shown by the Inspector
import bitwig.obf.ssE; // native modulation source
import com.bitwig.flt.widget.core.device.SRR; // specialized Inspector amount formatter
import com.bitwig.ramona.core.qAF; // property bound to the Inspector's amount field

/** A snapshot of the exact primary mapping list consumed by the native source row. */
final class MappingAmounts {
    private final ssE source;
    private final List<Target> targets;

    private record Target(pZK route, Wrh atom, qAF amount, double limit, dPX format) {
        double fraction() { return amount.getDoubleValue() / limit; }
    }

    private MappingAmounts(ssE source, List<Target> targets) {
        this.source = source;
        this.targets = List.copyOf(targets);
    }

    static MappingAmounts capture(ssE source) {
        var mappings = source.cCV(); // pls.Anf(ssE) feeds this array directly to its row repeater.
        var targets = new ArrayList<Target>(mappings.Gef());
        for (int i = 0; i < mappings.Gef(); i++) {
            if (!(mappings.beI(i) instanceof pZK route) || route.unz() != source) return null;
            var destination = route.Anf();
            if (destination == null || destination.unz() == null || destination.bT_() == null) return null;
            double limit = destination.bT_().y3f(); // RTM.MgQ(pZK) sets the numeric field to +/- this value.
            qAF amount = route.Bqk();
            if (!Double.isFinite(limit) || limit <= 0 || !Double.isFinite(amount.getDoubleValue())
                    || !amount.isSettable()) return null;
            Wrh atom = destination.unz();
            targets.add(new Target(route, atom, amount, limit, destination.PJ3() ? new SRR(atom) : new dOC()));
        }
        return new MappingAmounts(source, targets);
    }

    int size() { return targets.size(); }

    boolean stillCurrent() {
        var mappings = source.cCV();
        if (mappings.Gef() != size()) return false;
        for (int i = 0; i < size(); i++) {
            Target target = targets.get(i);
            if (mappings.beI(i) != target.route() || target.route().unz() != source) return false;
            var destination = target.route().Anf();
            if (destination == null || destination.unz() != target.atom()
                    || destination.bT_() == null || destination.bT_().y3f() != target.limit()
                    || !target.amount().isSettable()) return false;
        }
        return true;
    }

    double[] read() {
        var values = new double[size()];
        for (int i = 0; i < size(); i++) values[i] = targets.get(i).fraction();
        return values;
    }

    boolean matches(AmountCurve curve) {
        for (int i = 0; i < size(); i++) {
            if (!same(targets.get(i).fraction(), curve.at(AmountCurve.position(i, size())))) return false;
        }
        return true;
    }

    void watch(NVD listener) {
        for (Target target : targets) target.amount().addListener(listener);
    }

    void unwatch(NVD listener) {
        for (Target target : targets) target.amount().removeListener(listener);
    }

    String label(int index) {
        Target target = targets.get(index);
        return (index + 1) + ". " + target.route().Anf().beI(false).getValue() + "  "
                + target.format().beI(target.amount().getDoubleValue(), true, false);
    }

    boolean apply(AmountCurve curve, BooleanSupplier begin) {
        if (!stillCurrent()) throw new IllegalStateException("The modulation targets changed.");
        var before = read();
        var after = new double[size()];
        boolean changed = false;
        for (int i = 0; i < size(); i++) {
            double sample = curve.at(AmountCurve.position(i, size()));
            after[i] = same(before[i], sample) ? before[i] : Math.clamp(sample, -1, 1);
            changed |= !same(before[i], after[i]);
        }
        if (!changed) return true;
        if (!begin.getAsBoolean()) return false;
        int index = 0;
        try {
            for (; index < size(); index++) {
                if (!same(before[index], after[index])) write(index, after[index]);
            }
        } catch (RuntimeException | LinkageError | AssertionError failure) {
            if (stillCurrent()) {
                for (int i = index; i >= 0; i--) {
                    if (same(before[i], targets.get(i).fraction())) continue;
                    try {
                        write(i, before[i]);
                    } catch (RuntimeException | LinkageError | AssertionError restore) {
                        failure.addSuppressed(restore);
                    }
                }
            }
            throw failure;
        }
        return true;
    }

    private void write(int index, double fraction) {
        Target target = targets.get(index);
        target.amount().setDoubleValue(fraction * target.limit());
    }

    private static boolean same(double a, double b) {
        double scale = Math.max(1, Math.max(Math.abs(a), Math.abs(b)));
        return Math.abs(a - b) <= 8 * Math.ulp(scale);
    }
}

package com.bitwig.mods.agentbridge;

import bitwig.obf.UgB; // modulation transfer function
import bitwig.obf.aG; // continuous native value range
import bitwig.obf.qRt; // Macro value atom
import bitwig.obf.xdh; // continuous parameter atom
import com.bitwig.flt.document.core.master.IQP; // auxiliary modulation source reference
import com.bitwig.flt.document.core.master.PES;
import com.bitwig.flt.document.core.master.device.QFr; // native modulator
import com.bitwig.flt.document.core.master.device.aoy; // modulator output
import com.bitwig.flt.document.core.master.device.dr2; // native modulation routing
import com.bitwig.flt.document.core.master.device.itZ; // modulator grid

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static com.bitwig.mods.agentbridge.RelativeAutomation.Mode.ADDITIVE;
import static com.bitwig.mods.agentbridge.RelativeAutomation.Mode.MULTIPLICATIVE;

/** Creates the same Macro and Via topology that Bitwig uses for migrated relative automation. */
final class RelativeRouting {
    private final xdh parameter;
    private final itZ grid;
    private final RelativeAutomation.Mode mode;
    private final BaseScale scale;
    private final double halfRange;
    private final dr2 viaRoute;
    private final dr2 additiveRoute;

    RelativeRouting(PES address, itZ grid, RelativeAutomation.Mode mode) {
        if (!(address.neH() instanceof xdh atom) || !(address.LYs() instanceof aG range)
                || !Double.isFinite(range.UIe()) || range.UIe() <= 0) {
            throw Arguments.invalid("Relative automation requires a continuous Bitwig-native parameter.");
        }
        if (grid == null) throw Arguments.invalid("This parameter has no native modulator grid.");
        parameter = atom;
        this.grid = grid;
        this.mode = mode;
        scale = BaseScale.of(range);
        halfRange = range.UIe() / 2;
        dr2 base = null;
        dr2 add = null;
        for (Object item : parameter.vlg()) {
            if (!(item instanceof dr2 route)) continue;
            if (route.BBg(QFr.class) instanceof QFr macro) {
                qRt knob = RelativeAutomation.macroKnob(macro);
                if (knob == null) continue;
                var relative = RelativeAutomation.resolve(PES.beI(knob));
                if (relative != null && relative.mode() == ADDITIVE) {
                    if (add != null) throw Arguments.invalid("Several additive routes target this parameter.");
                    add = route;
                }
                if (RelativeAutomation.isBase(knob) && route.ogS() != null) {
                    if (base != null) throw Arguments.invalid("Several base routes target this parameter.");
                    base = route;
                }
            }
        }
        viaRoute = base;
        additiveRoute = add;
        if (mode == MULTIPLICATIVE && (base != null || (add != null && add.ogS() != null))) {
            throw Arguments.invalid("This parameter already has auxiliary routing. Select its existing lane.");
        }
    }

    record BaseScale(double origin, double span) {
        static BaseScale of(aG range) {
            double origin = Math.clamp(range.cCV(), range.jTT(), range.CtA());
            return new BaseScale(origin, Math.max(origin - range.jTT(), range.CtA() - origin));
        }

        double raw(double parameterValue) { return (parameterValue - origin) / span; }
        double normalized(double parameterValue) { return (1 + raw(parameterValue)) / 2; }
    }

    BaseScale scale() { return scale; }

    record Created(PES address, PES baseAddress) {}

    Object create(Function<Created, Object> finish) {
        var inserted = new ArrayList<QFr>();
        double before = parameter.GwM();
        try {
            String name = parameter.aH_();
            if (mode == ADDITIVE) {
                qRt add = macro(name + "/Add", true, 0.5, inserted);
                var via = viaRoute == null ? null : viaRoute.ogS().BBg();
                if (via != null && !(via instanceof aoy)) {
                    throw Arguments.invalid("Bitwig could not resolve the existing Via source.");
                }
                connect(add, halfRange, (aoy) via);
                return finish.apply(new Created(PES.beI(add), null));
            }

            qRt base = macro(name + "/Abs", true, scale.normalized(before), inserted);
            qRt via = macro(name + "/Via", false, 1, inserted);
            connect(base, scale.span(), via.cr_());
            if (additiveRoute != null) {
                additiveRoute.Gef(IQP.beI(via.cr_()));
                if (additiveRoute.ogS() == null || additiveRoute.ogS().BBg() != via.cr_()) {
                    throw new RequestError("relative_route_failed", "Bitwig could not link the additive lane to the Via source.");
                }
            }
            if (RelativeAutomation.resolve(PES.beI(via)) == null) {
                throw new RequestError("relative_route_failed", "Bitwig did not attach the Via modulation route.");
            }
            parameter.d_(scale.origin());
            return finish.apply(new Created(PES.beI(via), PES.beI(base)));
        } catch (RuntimeException | LinkageError | AssertionError failure) {
            try {
                if (additiveRoute != null && mode == MULTIPLICATIVE && additiveRoute.ogS() != null) {
                    additiveRoute.Gef((IQP) null);
                }
                if (parameter.GwM() != before) parameter.d_(before);
                for (QFr macro : inserted.reversed()) if (grid.dvk().contains(macro)) grid.beI(macro);
            } catch (RuntimeException | LinkageError | AssertionError rollback) {
                failure.addSuppressed(rollback);
            }
            throw failure;
        }
    }

    private qRt macro(String name, boolean bipolar, double normalized, List<QFr> inserted) {
        QFr macro = QFr.Bqk(RelativeAutomation.MACRO_TYPE);
        if (macro == null) throw new RequestError("relative_route_failed", "Bitwig could not load its native Macro modulator.");
        macro.PJ3(name);
        var slot = grid.cS_(); // first vacant native grid position
        macro.sCA(slot.sCA());
        macro.Heb(slot.MgQ());
        inserted.add(macro);
        grid.MgQ(macro);
        qRt knob = RelativeAutomation.macroKnob(macro);
        if (knob == null || knob.cr_() == null || knob.XUO() == null || knob.nhI() == null) {
            throw new RequestError("relative_route_failed", "Bitwig did not initialize the Macro control.");
        }
        knob.XUO().Anf(name);
        // The serialized panel switch drives the Macro value's derived range.
        knob.nhI().Gef(bipolar);
        if (knob.af() != bipolar) throw new RequestError("relative_route_failed", "Bitwig did not apply the Macro polarity.");
        knob.d_(knob.XdI().Gef(normalized));
        return knob;
    }

    private void connect(qRt knob, double depth, aoy via) {
        knob.cr_().Gef(parameter, depth, true, UgB.beI, via);
        if (knob.cr_().jTT().stream().noneMatch(item -> item instanceof dr2 route
                && route.cCV().neH() == parameter && (via == null ? route.ogS() == null
                : route.ogS() != null && route.ogS().BBg() == via))) {
            throw new RequestError("relative_route_failed", "Bitwig did not attach the requested modulation route.");
        }
    }
}

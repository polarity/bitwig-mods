package com.bitwig.mods.agentbridge;

import bitwig.obf.aG; // continuous value range
import bitwig.obf.qRt; // Macro value
import com.bitwig.flt.document.core.master.PES;
import com.bitwig.flt.document.core.master.device.QFr; // native modulator
import com.bitwig.flt.document.core.master.device.dr2; // modulation routing
import java.util.UUID;

/** Bitwig 6 stores migrated relative automation as curves on routed Macro controls. */
record RelativeAutomation(Mode mode, PES parameter, PES base) {
    static final UUID MACRO_TYPE = UUID.fromString("fe2f9584-cc26-4aef-bb4c-c52299b5b77e");

    enum Mode {
        ABSOLUTE("absolute", 0), ADDITIVE("additive", 0.5), MULTIPLICATIVE("multiplicative", 0);

        final String label;
        final double offset;

        Mode(String label, double offset) {
            this.label = label;
            this.offset = offset;
        }

        static Mode requested(Arguments args) {
            if (!args.has("mode")) return null;
            return switch (args.string("mode")) {
                case "absolute" -> ABSOLUTE;
                case "additive" -> ADDITIVE;
                case "multiplicative" -> MULTIPLICATIVE;
                default -> throw Arguments.invalid("mode must be absolute, additive or multiplicative.");
            };
        }

        double value(Arguments args) {
            if (!args.has("relative_value")) return args.number("value", 0, 1);
            if (this == ABSOLUTE) throw Arguments.invalid("relative_value requires a relative automation lane.");
            if (args.has("value")) throw Arguments.invalid("Choose value or relative_value.");
            return args.number("relative_value", -offset, 1 - offset) + offset;
        }
    }

    static Mode mode(RelativeAutomation route) {
        return route == null ? Mode.ABSOLUTE : route.mode();
    }

    static RelativeAutomation resolve(PES address) {
        if (!(address.neH() instanceof qRt knob)
                || !(knob.BBg(QFr.class) instanceof QFr macro)
                || !isMacro(macro) || knob.cr_() == null) return null;
        if (knob.af()) {
            // The compatibility converter also creates a bipolar /Abs control for
            // the base curve. Its routing can have the same depth on centered parameters.
            if (isBase(knob) || knob.cr_().jTT().size() != 1) return null;
            if (!(knob.cr_().jTT().getFirst() instanceof dr2 route)) return null;
            PES target = route.cCV();
            if (target != null && target.neH() != null && target.LYs() instanceof aG range
                    && Math.abs(route.byf() - range.UIe() / 2) < range.UIe() * 1e-9) {
                return new RelativeAutomation(Mode.ADDITIVE, target, null);
            }
            return null;
        }

        // The unipolar Via Macro is the auxiliary source of the target's
        // bipolar routes. Follow references rather than the Macro's display name.
        var grid = macro.vlg();
        if (grid == null) return null;
        PES parameter = null;
        PES base = null;
        for (Object item : grid.dvk()) {
            if (!(item instanceof QFr source) || !isMacro(source)) continue;
            for (Object component : source.vUU().toList()) {
                if (!(component instanceof qRt bipolar) || !bipolar.af() || bipolar.cr_() == null) continue;
                for (Object entry : bipolar.cr_().jTT()) {
                    if (!(entry instanceof dr2 route) || route.ogS() == null
                            || route.ogS().BBg() != knob.cr_()) continue;
                    PES target = route.cCV();
                    if (target == null || target.neH() == null) continue;
                    if (parameter != null && parameter.neH() != target.neH()) return null;
                    parameter = target;
                    if (isBase(bipolar)) base = PES.beI(bipolar);
                }
            }
        }
        return parameter == null ? null : new RelativeAutomation(Mode.MULTIPLICATIVE, parameter, base);
    }

    static boolean isBase(qRt knob) {
        return knob.af() && knob.aH_().endsWith("/Abs");
    }

    private static boolean isMacro(QFr modulator) {
        var type = modulator.ZRB();
        return type != null && MACRO_TYPE.toString().equals(type.beI());
    }

    static qRt macroKnob(QFr macro) {
        if (!isMacro(macro)) return null;
        for (Object component : macro.vUU().toList()) if (component instanceof qRt knob) return knob;
        return null;
    }
}

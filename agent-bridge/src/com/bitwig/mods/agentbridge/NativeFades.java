package com.bitwig.mods.agentbridge;

import bitwig.obf.Nur; // Bitwig's default automatic fade shape
import bitwig.obf.Sia; // native clip and event fade interface
import bitwig.obf.XAe; // application preferences
import bitwig.obf.aoP; // Bitwig beat rounding
import bitwig.obf.ee; // timeline and tempo conversion
import bitwig.obf.fta; // fade shape

import java.util.List;
import java.util.Map;

import static com.bitwig.mods.agentbridge.ProjectAccess.MAX_BEAT;
import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

/** Shared fade properties and selection commands for clips and audio events. */
final class NativeFades {
    private NativeFades() {}

    static Map<String, Object> state(Sia target) {
        return fields("fade_in_beats", target.dM_(), "fade_out_beats", target.unz(),
                "pre_fade_beats", target.dM_() < 0 ? -target.dM_() : 0,
                "fade_in_curve", target.Bqk(), "fade_out_curve", target.ymo(),
                "fade_in_shape", shape(target.Anf()), "fade_out_shape", shape(target.bD_()));
    }

    static void edit(Sia target, Arguments args, double length) {
        if (args.has("fade_in_beats") && args.has("pre_fade_beats")) {
            throw Arguments.invalid("Choose fade_in_beats or pre_fade_beats.");
        }
        if (args.has("fade_in_beats")) target.beI(aoP.beI(args.number("fade_in_beats", 0, length)));
        if (args.has("pre_fade_beats")) target.beI(aoP.beI(-args.number("pre_fade_beats", 0, MAX_BEAT)));
        if (args.has("fade_out_beats")) target.Gef(aoP.beI(args.number("fade_out_beats", 0, length)));
        if (args.has("fade_in_curve")) target.sCA(args.number("fade_in_curve", 0, 2));
        if (args.has("fade_out_curve")) target.MgQ(args.number("fade_out_curve", 0, 2));
        if (args.has("fade_in_shape")) target.beI(shape(args.string("fade_in_shape")));
        if (args.has("fade_out_shape")) target.Gef(shape(args.string("fade_out_shape")));
    }

    static void apply(List<? extends Sia> targets, String mode, ee context) {
        if (targets.isEmpty()) throw Arguments.invalid("Select at least one audio item.");
        if (mode.equals("reset")) {
            targets.forEach(target -> {
                target.beI(0.0);
                target.Gef(0.0);
            });
            return;
        }
        boolean crossfade = switch (mode) {
            case "auto_fade" -> false;
            case "auto_crossfade" -> true;
            default -> throw Arguments.invalid("Choose reset, auto_fade or auto_crossfade as the fade mode.");
        };
        if (context == null) throw new RequestError("fade_context_unavailable", "Bitwig did not provide a fade edit context.");
        automatic(targets, crossfade, XAe.beI().KPz(), context);
    }

    private static void automatic(List<? extends Sia> targets, boolean crossfade, double seconds, ee context) {
        // Apply the same native setters as Auto-Fade/Crossfade inside the Bridge's Undo transaction.
        for (Sia target : targets) {
            target.b_(seconds, context);
            Sia previous = target.beI(false);
            target.a_(crossfade ? -seconds : seconds, context);
            target.sCA(1.0);
            target.beI(Nur.Gef);
            if (previous != null && targets.contains(previous)) {
                previous.b_(seconds, context);
                previous.MgQ(1.0);
                previous.Gef(Nur.Gef);
            }
        }
    }

    private static String shape(fta shape) { return shape == fta.Gef ? "s_curve" : "slope"; }

    private static fta shape(String shape) {
        return switch (shape) {
            case "slope" -> fta.beI;
            case "s_curve" -> fta.Gef;
            default -> throw Arguments.invalid("Choose slope or s_curve as the fade shape.");
        };
    }
}

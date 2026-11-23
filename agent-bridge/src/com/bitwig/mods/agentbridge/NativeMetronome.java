package com.bitwig.mods.agentbridge;

import bitwig.obf.niU; // project metronome
import com.bitwig.flt.prefs.AAN; // count-in length options
import com.bitwig.flt.prefs.IpP; // global editing preferences

import java.util.Map;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

final class NativeMetronome {
    private static final double MIN_LEVEL_DB = -48;
    private static final double MAX_LEVEL_DB = 0;

    private NativeMetronome() {}

    static boolean handlesCountIn(String method) {
        return method.equals("count_in_get") || method.equals("count_in_set");
    }

    static Map<String, Object> project(niU metronome, String projectId, String method, Arguments args) {
        switch (method) {
            case "metronome_get" -> args.only("project_id");
            case "metronome_set" -> {
                args.only("project_id", "enabled", "level_db", "play_ticks");
                args.string("project_id");
                if (args.json().size() == 1) throw Arguments.invalid("Provide at least one metronome setting.");
                boolean enabled = args.has("enabled") ? args.bool("enabled") : metronome.LYs();
                double level = args.has("level_db") ? args.number("level_db", MIN_LEVEL_DB, MAX_LEVEL_DB) : metronome.SQL();
                boolean ticks = args.has("play_ticks") ? args.bool("play_ticks") : metronome.af();

                metronome.beI(level);
                metronome.unz(ticks);
                metronome.beI(enabled);
            }
            default -> throw new IllegalArgumentException(method);
        }
        return fields("project_id", projectId, "enabled", metronome.LYs(), "level_db", metronome.SQL(),
                "play_ticks", metronome.af());
    }

    static Map<String, Object> countIn(IpP preferences, String method, Arguments args) {
        switch (method) {
            case "count_in_get" -> args.only();
            case "count_in_set" -> {
                args.only("bars", "play_metronome");
                if (args.json().isEmpty()) throw Arguments.invalid("Provide bars or play_metronome.");
                AAN length = args.has("bars") ? duration(args.integer("bars", 0, 4)) : preferences.oiY();
                boolean audible = args.has("play_metronome") ? args.bool("play_metronome") : preferences.fpX();

                preferences.beI(length);
                preferences.vlg(audible);
            }
            default -> throw new IllegalArgumentException(method);
        }
        return fields("bars", bars(preferences.oiY()), "play_metronome", preferences.fpX());
    }

    private static AAN duration(int bars) {
        return switch (bars) {
            case 0 -> AAN.beI;
            case 1 -> AAN.Gef;
            case 2 -> AAN.sCA;
            case 4 -> AAN.MgQ;
            default -> throw Arguments.invalid("bars must be 0, 1, 2 or 4.");
        };
    }

    private static int bars(AAN length) {
        // The native enum's ordinal is a preference ID. Four Bars has ID 3.
        if (length == AAN.beI) return 0;
        if (length == AAN.Gef) return 1;
        if (length == AAN.sCA) return 2;
        if (length == AAN.MgQ) return 4;
        throw new RequestError("unsupported_count_in", "Bitwig returned an unrecognized count-in duration.");
    }
}

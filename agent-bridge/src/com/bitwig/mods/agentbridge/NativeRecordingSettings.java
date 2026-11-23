package com.bitwig.mods.agentbridge;

import bitwig.obf.yrG; // project transport document

import java.util.Map;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

final class NativeRecordingSettings {
    private static final double MIN_TAKE_BEATS = 1;
    private static final double MAX_TAKE_BEATS = 4000;

    private NativeRecordingSettings() {}

    static Map<String, Object> call(yrG transport, String projectId, String method, Arguments args) {
        switch (method) {
            case "recording_settings_get" -> args.only("project_id");
            case "recording_settings_set" -> change(transport, args);
            default -> throw new IllegalArgumentException(method);
        }
        return fields("project_id", projectId, "launcher_record_as_takes", transport.hzH(),
                "take_length_beats", transport.dAe(), "punch_in", transport.WYl(), "punch_out", transport.cdX(),
                "arranger_overdub", transport.ENe(), "launcher_overdub", transport.Zii());
    }

    private static void change(yrG transport, Arguments args) {
        args.only("project_id", "launcher_record_as_takes", "take_length_beats", "punch_in", "punch_out",
                "arranger_overdub", "launcher_overdub");
        args.string("project_id");
        if (args.json().size() == 1) throw Arguments.invalid("Provide at least one recording setting.");

        boolean asTakes = args.has("launcher_record_as_takes")
                ? args.bool("launcher_record_as_takes") : transport.hzH();
        double takeLength = args.has("take_length_beats")
                ? args.number("take_length_beats", MIN_TAKE_BEATS, MAX_TAKE_BEATS) : transport.dAe();
        boolean punchIn = args.has("punch_in") ? args.bool("punch_in") : transport.WYl();
        boolean punchOut = args.has("punch_out") ? args.bool("punch_out") : transport.cdX();
        boolean arrangerOverdub = args.has("arranger_overdub") ? args.bool("arranger_overdub") : transport.ENe();
        boolean launcherOverdub = args.has("launcher_overdub") ? args.bool("launcher_overdub") : transport.Zii();

        if (takeLength != transport.dAe()) transport.qaW(takeLength); // Launcher take length
        if (asTakes != transport.hzH()) transport.YfP(asTakes); // Launcher Record as Takes
        if (punchIn != transport.WYl()) transport.dYz(punchIn);
        if (punchOut != transport.cdX()) transport.FOm(punchOut);
        if (arrangerOverdub != transport.ENe()) transport.VsA(arrangerOverdub);
        if (launcherOverdub != transport.Zii()) transport.daO(launcherOverdub);
    }
}

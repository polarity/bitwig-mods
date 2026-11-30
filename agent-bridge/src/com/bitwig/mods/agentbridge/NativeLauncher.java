package com.bitwig.mods.agentbridge;

import bitwig.obf.MpD; // launch mode
import bitwig.obf.PiT; // track playback model
import bitwig.obf.bX; // Next Action
import bitwig.obf.lhA; // launch quantization
import bitwig.obf.ogn; // clip launch settings
import com.bitwig.extension.api.project.timeline.Clip;
import com.bitwig.flt.document.api.document.ApiObject;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

record NativeLauncher(lhA quantization, MpD mode, bX nextAction, Double nextActionBeats, Boolean quantizeToLoop) {
    static Map<String, Object> settings(Clip clip) {
        var model = model(clip);
        return fields("launch_quantization", label(model.sLx()), "launch_mode", label(model.jKl()),
                "next_action", label(model.EzB()), "next_action_beats", model.xw3(),
                "quantize_to_loop", clip.useLoopStartAsQuantizationReference(),
                "launch_quantization_choices", choices(lhA.class), "launch_mode_choices", choices(MpD.class),
                "next_action_choices", choices(bX.class));
    }

    static NativeLauncher parse(Arguments args) {
        var settings = new NativeLauncher(choice(args, "launch_quantization", lhA.class),
                choice(args, "launch_mode", MpD.class), choice(args, "next_action", bX.class),
                args.has("next_action_beats") ? args.number("next_action_beats", 0, 1_000_000) : null,
                args.has("quantize_to_loop") ? args.bool("quantize_to_loop") : null);
        if (settings.quantization == null && settings.mode == null && settings.nextAction == null
                && settings.nextActionBeats == null && settings.quantizeToLoop == null) {
            throw Arguments.invalid("Provide at least one launch setting.");
        }
        return settings;
    }

    void apply(Clip clip) {
        var model = model(clip);
        if (quantization != null) model.beI(quantization);
        if (mode != null) model.Gef(mode);
        if (nextAction != null) model.beI(nextAction);
        if (nextActionBeats != null) model.Ml2(nextActionBeats);
        if (quantizeToLoop != null) clip.setUseLoopStartAsQuantizationReference(quantizeToLoop);
    }

    static void stop(PiT track, boolean immediate) {
        track.beI(find(lhA.class, immediate ? "off" : "default"), false, -1);
    }

    private static ogn model(Clip clip) {
        if (clip instanceof ApiObject wrapper && wrapper.getTarget() instanceof ogn model) return model;
        throw new RequestError("clip_unavailable", "Bitwig did not return an editable Launcher clip.");
    }

    private static String label(Object value) {
        return ((Enum<?>) value).name().toLowerCase(Locale.ROOT);
    }

    private static String[] choices(Class<?> type) {
        return Arrays.stream(type.getEnumConstants()).map(NativeLauncher::label).toArray(String[]::new);
    }

    private static <T> T choice(Arguments args, String key, Class<T> type) {
        if (!args.has(key)) return null;
        return find(type, args.string(key));
    }

    private static <T> T find(Class<T> type, String requested) {
        for (T value : type.getEnumConstants()) {
            if (label(value).equals(requested)) return value;
        }
        throw Arguments.invalid("Choose one of " + String.join(", ", choices(type)) + ".");
    }
}

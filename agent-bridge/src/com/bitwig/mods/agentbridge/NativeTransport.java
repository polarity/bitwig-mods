package com.bitwig.mods.agentbridge;

import bitwig.obf.MNJ; // project audio-engine connection state
import bitwig.obf.aoP; // Bitwig's beat rounding
import com.bitwig.flt.document.core.master.CmH;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static com.bitwig.mods.agentbridge.ProjectAccess.MAX_BEAT;
import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

final class NativeTransport {
    private static final double MIN_LOOP_BEATS = 0.25;

    private NativeTransport() {}

    static Object call(CmH document, String projectId, String method, Arguments args) {
        var transport = document.jPe();
        switch (method) {
            case "transport_get" -> args.only("project_id");
            case "audio_engine_status" -> {
                args.only("project_id");
                return fields("project_id", projectId, "state", engineState(document),
                        "connected", document.UnB() == MNJ.sCA);
            }
            case "transport_play" -> {
                args.only("project_id", "position_beat");
                args.string("project_id");
                requireEngine(document);
                if (args.has("position_beat")) transport.beI(beat(args, "position_beat"), false, true);
                else if (!transport.QDQ()) transport.Gtm();
                return awaitPlayback(document, projectId, true);
            }
            case "transport_record" -> {
                args.only("project_id", "action");
                args.string("project_id");
                switch (args.string("action")) {
                    case "arm" -> transport.WYl(true); // Arranger record enable
                    case "start" -> {
                        requireEngine(document);
                        if (transport.QDQ()) transport.WYl(true);
                        else transport.L31(); // native Start Recording, including count-in
                        return awaitState(document, projectId,
                                () -> transport.p1J() && transport.QDQ() && transport.sBA(), "record-ready playback");
                    }
                    case "stop" -> transport.WYl(false);
                    default -> throw Arguments.invalid("action must be arm, start or stop.");
                }
            }
            case "transport_stop" -> {
                args.only("project_id");
                args.string("project_id");
                // A second native Stop would reset the playback position.
                if (transport.QDQ() || document.np2()) transport.ed_();
                return awaitPlayback(document, projectId, false);
            }
            case "transport_seek" -> {
                args.only("project_id", "position_beat");
                args.string("project_id");
                double position = beat(args, "position_beat");
                if (transport.QDQ()) transport.beI(position, false, false); // jump without launch quantization
                else transport.byf(position);
            }
            default -> throw new IllegalArgumentException(method);
        }
        return snapshot(document, projectId);
    }

    private static CompletableFuture<Object> awaitPlayback(CmH document, String projectId, boolean playing) {
        var transport = document.jPe();
        return awaitState(document, projectId,
                () -> transport.QDQ() == playing && transport.sBA() == playing, "playback state");
    }

    static Map<String, Object> cue(CmH document, String projectId, double beat, boolean launch) {
        var transport = document.jPe();
        if (launch || transport.QDQ()) requireEngine(document);
        // The native cue buttons pass both flags for Launch and neither for Jump.
        transport.beI(beat, launch, launch);
        return snapshot(document, projectId);
    }

    private static CompletableFuture<Object> awaitState(CmH document, String projectId,
                                                        BooleanSupplier confirmed, String state) {
        var result = new CompletableFuture<Object>();
        var queue = document.waj();
        // Transport commands pass through Bitwig's engine before the model confirms them.
        var retry = CompletableFuture.delayedExecutor(25, TimeUnit.MILLISECONDS);
        Runnable check = new Runnable() {
            @Override public void run() {
                if (result.isDone()) return;
                try {
                    if (confirmed.getAsBoolean()) {
                        result.complete(snapshot(document, projectId));
                    } else {
                        retry.execute(() -> {
                            if (!result.isDone()) queue.asyncExec(this);
                        });
                    }
                } catch (Throwable failure) {
                    result.completeExceptionally(failure);
                }
            }
        };
        check.run();
        if (!result.isDone()) {
            CompletableFuture.delayedExecutor(4, TimeUnit.SECONDS).execute(() -> result.completeExceptionally(
                    new RequestError("transport_unconfirmed", "The engine has not confirmed " + state + ". Call transport_get.")));
        }
        return result;
    }

    static Map<String, Object> snapshot(CmH document, String projectId) {
        var transport = document.jPe();
        var loop = transport.G1p();
        var region = loop.mEL();
        double pendingJump = transport.PSW();
        return fields("project_id", projectId, "playing", transport.QDQ(), "playing_on_engine", transport.sBA(),
                "record_enabled", transport.p1J(),
                "recording", document.np2(),
                "position_beat", transport.np2(), "play_start_beat", transport.ckt(),
                "pending_jump_beat", pendingJump < 0 ? null : pendingJump,
                "engine_state", engineState(document), "loop", fields("enabled", loop.ZRB(),
                        "start_beat", region == null ? null : region.ie(),
                        "end_beat", region == null ? null : region.ie() + region.ckt(),
                        "length_beats", region == null ? null : region.ckt()));
    }

    static void requireEngine(CmH document) {
        if (document.UnB() != MNJ.sCA) {
            throw new RequestError("engine_not_connected", "Activate the audio engine for the selected project in Bitwig.");
        }
    }

    static String engineState(CmH document) {
        return document.UnB().name().toLowerCase(Locale.ROOT);
    }

    static Runnable loopChange(CmH document, Arguments args) {
        args.only("project_id", "enabled", "start_beat", "end_beat");
        boolean hasRange = args.has("start_beat") || args.has("end_beat");
        Boolean enabled = args.has("enabled") ? args.bool("enabled") : null;
        if (!hasRange && enabled == null) throw Arguments.invalid("Provide a loop range or enabled state.");
        var loop = document.jPe().G1p();
        var region = loop.mEL();
        double start = args.has("start_beat") ? beat(args, "start_beat") : region == null ? 0 : region.ie();
        double end = args.has("end_beat") ? beat(args, "end_beat") : start + (region == null ? 4 : region.ckt());
        double length = end - start;
        if (hasRange && (end > MAX_BEAT || length < MIN_LOOP_BEATS)) {
            throw Arguments.invalid("The Arranger loop must be at least 0.25 beats long and within the supported timeline.");
        }
        return () -> {
            if (hasRange) {
                if (region == null) loop.beI(start, length); // create the native Arranger loop region
                else loop.Gef(start, length);
            }
            if (enabled != null && loop.ZRB() != enabled) loop.beI(enabled);
        };
    }

    private static double beat(Arguments args, String key) {
        return aoP.beI(args.number(key, 0, MAX_BEAT));
    }
}

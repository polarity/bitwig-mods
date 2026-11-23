package com.bitwig.mods.agentbridge;

import bitwig.obf.aCo; // Dashboard overlay
import bitwig.obf.aDs; // project window
import bitwig.obf.dpW; // native dialog content
import bitwig.obf.dqc; // detached Bitwig dialog window
import bitwig.obf.dqZ; // window focus state
import bitwig.obf.drf; // Bitwig application event queue
import bitwig.obf.dud; // blocking in-window dialog layer
import bitwig.obf.dwF; // native widget
import bitwig.obf.dwe; // native top-level window
import bitwig.obf.dxG; // titled native window

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

/** Keeps immutable window snapshots across calls, with a bounded wait for Bitwig's UI thread. */
final class NativeUiStatus {
    private static final long FRESHNESS_MS = 1_500;
    private static final int WAIT_MS = 250;
    private static Snapshot last;
    private static CompletableFuture<Snapshot> queued;
    private static boolean reportedFailure;

    private record Surface(String id, String kind, String title, String parentId,
                           String dashboardPage, boolean focused, boolean modal, long handle) {
        Map<String, Object> describe() {
            return fields("id", id, "kind", kind, "title", title, "parent_id", parentId,
                    "dashboard_page", dashboardPage, "focused", focused, "modal", modal);
        }
    }

    private record Snapshot(long elapsedNanos, Instant capturedAt, List<Surface> surfaces) {}

    private NativeUiStatus() {}

    static void start() {
        new Timer("BML-AgentBridge-UI", true).schedule(new TimerTask() {
            @Override public void run() { requestSnapshot(); }
        }, 500, 750);
    }

    static Object read(Arguments args, boolean bridgeBusy) throws Exception {
        args.only();
        var refresh = requestSnapshot();
        Snapshot snapshot;
        try {
            snapshot = refresh.get(WAIT_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException ignored) {
            snapshot = cached();
        }

        long age = snapshot == null ? Long.MAX_VALUE
                : TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - snapshot.elapsedNanos());
        boolean fresh = snapshot != null && age <= FRESHNESS_MS;
        var surfaces = new LinkedHashMap<String, Surface>();
        if (snapshot != null) {
            for (var surface : snapshot.surfaces()) surfaces.put(surface.id(), surface);
        }
        var nativeWindows = WindowsUi.visibleWindows();
        if (nativeWindows != null) mergeWindows(surfaces, nativeWindows);
        var visible = List.copyOf(surfaces.values());
        var dialog = visible.stream().filter(Surface::modal).reduce((first, second) ->
                first.focused() ? first : second).orElse(null);
        var focused = visible.stream().filter(surface -> surface.focused() && surface.parentId() == null)
                .findFirst().orElse(null);
        if (focused == null) focused = visible.stream().filter(Surface::focused).findFirst().orElse(null);
        return fields("windows", visible.stream().map(Surface::describe).toList(),
                "focused_window_id", focused == null ? null : focused.id(),
                "blocked_by_dialog", dialog != null ? Boolean.TRUE : (fresh ? Boolean.FALSE : null),
                "blocking_dialog", dialog == null ? null : dialog.describe(),
                "ui_snapshot", fresh ? "fresh" : (snapshot == null ? "unavailable" : "stale"),
                "snapshot_at", snapshot == null ? null : snapshot.capturedAt().toString(),
                "snapshot_age_ms", snapshot == null ? null : age,
                "native_windows_available", nativeWindows != null, "bridge_busy", bridgeBusy);
    }

    private static synchronized CompletableFuture<Snapshot> requestSnapshot() {
        if (queued != null) return queued;
        var refresh = new CompletableFuture<Snapshot>();
        queued = refresh;
        try {
            drf.EO().asyncExec(() -> {
                Snapshot snapshot = null;
                try {
                    snapshot = capture();
                } catch (RuntimeException | AssertionError | LinkageError failure) {
                    logFailure(failure);
                } finally {
                    finish(refresh, snapshot);
                }
            });
        } catch (RuntimeException | AssertionError | LinkageError failure) {
            logFailure(failure);
            finish(refresh, null);
        }
        return refresh;
    }

    private static synchronized Snapshot cached() { return last; }

    private static synchronized void logFailure(Throwable failure) {
        if (reportedFailure) return;
        reportedFailure = true;
        AgentBridge.MOD.log("could not inspect Bitwig windows", failure);
    }

    private static synchronized void finish(CompletableFuture<Snapshot> refresh, Snapshot snapshot) {
        if (snapshot != null) last = snapshot;
        queued = null;
        refresh.complete(last);
    }

    private static Snapshot capture() {
        var surfaces = new ArrayList<Surface>();
        for (Object item : drf.EO().t1i()) {
            if (!(item instanceof dwe window) || !window.KrW()) continue;
            var handle = window.CnT();
            long nativeHandle = handle == null ? 0 : handle.sCA();
            String id = nativeHandle == 0 ? widgetId(window) : WindowsUi.id(nativeHandle);
            boolean focused = window.jtI() == dqZ.sCA; // FOCUSED
            String title = window instanceof dxG titled ? titled.yn() : null;
            String kind = switch (window) {
                case aDs ignored -> "project_window";
                case dqc ignored -> "dialog";
                default -> "bitwig_window";
            };
            surfaces.add(new Surface(id, kind, title, null, null, focused, false, nativeHandle));
            for (Object widget : window.Gef(aCo.class, true)) {
                if (widget instanceof aCo dashboard && dashboard.kWU()) {
                    surfaces.add(new Surface(widgetId(dashboard), "dashboard", "Dashboard", id,
                            dashboardPage(), focused, false, 0));
                }
            }
            for (Object widget : window.Gef(dud.class, true)) {
                if (!(widget instanceof dud blocker) || !blocker.kWU()) continue;
                var content = blocker.Gef(dpW.class, true);
                String dialogTitle = content.isEmpty() ? null : ((dpW) content.getFirst()).VCp();
                surfaces.add(new Surface(widgetId(blocker), "dialog", dialogTitle, id, null, focused, true, 0));
            }
        }
        return new Snapshot(System.nanoTime(), Instant.now(), List.copyOf(surfaces));
    }

    private static String dashboardPage() {
        return switch (aCo.Gef.getIntegerValue()) { // selected Dashboard tab
            case 0 -> "projects";
            case 1 -> "settings";
            case 2 -> "packages";
            case 3 -> "help";
            default -> "other";
        };
    }

    private static void mergeWindows(Map<String, Surface> surfaces, List<WindowsUi.Window> nativeWindows) {
        var handles = new LinkedHashMap<Long, WindowsUi.Window>();
        for (var window : nativeWindows) handles.put(window.handle(), window);
        surfaces.values().removeIf(surface ->
                surface.handle() != 0 && !handles.containsKey(surface.handle()));
        surfaces.values().removeIf(surface ->
                surface.parentId() != null && !surfaces.containsKey(surface.parentId()));
        for (var window : nativeWindows) {
            String id = WindowsUi.id(window.handle());
            var previous = surfaces.get(id);
            String title = window.title().isBlank() && previous != null ? previous.title() : window.title();
            var owner = handles.get(window.owner());
            boolean modal = owner != null && !owner.enabled() && window.enabled();
            String kind = previous == null ? (window.dialog() || modal ? "native_dialog" : "native_window") : previous.kind();
            if (modal && !kind.equals("native_dialog")) kind = "dialog";
            surfaces.put(id, new Surface(id, kind, title, owner == null ? null : WindowsUi.id(owner.handle()),
                    null, window.focused(), modal, window.handle()));
        }
        // In-window overlays share the operating-system focus of their parent.
        for (var surface : List.copyOf(surfaces.values())) {
            if (surface.handle() != 0 || surface.parentId() == null) continue;
            var parent = surfaces.get(surface.parentId());
            if (parent != null) surfaces.put(surface.id(), new Surface(surface.id(), surface.kind(), surface.title(),
                    surface.parentId(), surface.dashboardPage(), parent.focused(), surface.modal(), 0));
        }
    }

    private static String widgetId(dwF widget) {
        return "surface-" + Integer.toUnsignedString(System.identityHashCode(widget), 16);
    }
}

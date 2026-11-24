package com.bitwig.mods.agentbridge;

import bitwig.obf.aCG; // selected project tab
import bitwig.obf.drf; // Bitwig application and UI event queue
import bml.api.At;
import bml.api.Bml;
import bml.api.Hook;
import com.bitwig.flt.app.Hvv; // Bitwig application preferences
import com.bitwig.flt.document.core.master.CmH; // live project document
import com.google.gson.JsonObject;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

public final class AgentBridge {
    static final Bml.Mod MOD = Bml.mod("agent-bridge");
    private static final ProjectAccess PROJECT = new ProjectAccess();
    private static final AtomicBoolean BUSY = new AtomicBoolean();
    private static boolean started;

    private AgentBridge() {}

    // The application registers its actions during startup, before the first project opens.
    @Hook(target = drf.class, method = "fmw()V", at = At.ENTRY)
    public static synchronized void start() {
        if (started) return;
        started = true;
        try {
            Thread listener = new Thread(() -> new LocalServer().listen(), "BML-AgentBridge");
            listener.setDaemon(true);
            listener.start();
            NativeUiStatus.start();
            Thread sweep = new Thread(NativeAudioExport::sweepSystemTemp, "BML-AgentBridge-Sweep");
            sweep.setDaemon(true);
            sweep.start();
        } catch (Throwable failure) {
            MOD.log("could not start agent bridge", failure);
        }
    }

    static Object dispatch(String method, JsonObject params) throws Exception {
        if (method.equals("ui_status")) return NativeUiStatus.read(new Arguments(params), BUSY.get());
        if (!BUSY.compareAndSet(false, true)) throw new RequestError("bitwig_busy", "Bitwig is finishing a request.");
        AtomicBoolean claimed = new AtomicBoolean();
        var pending = new CompletableFuture<Object>();
        pending.whenComplete((value, failure) -> BUSY.set(false));
        try {
            // Resolve the selected tab on the UI thread; access the model on that document's thread.
            drf.EO().asyncExec(() -> {
                try {
                    var args = new Arguments(params);
                    if (NativeMetronome.handlesCountIn(method)) {
                        if (claimed.compareAndSet(false, true)) {
                            Hvv app = Hvv.mEL();
                            if (app == null) throw new RequestError("bitwig_busy", "Bitwig is still starting up.");
                            pending.complete(NativeMetronome.countIn(app.oHY().QDQ(), method, args));
                        }
                        return;
                    }
                    aCG tab = ProjectAccess.activeTab();
                    CmH document = tab != null && tab.Anf() instanceof CmH master ? master : null;
                    boolean tabs = ProjectTabs.handles(method);
                    if (tabs || ProjectFiles.handles(method)) {
                        if (claimed.compareAndSet(false, true)) {
                            PROJECT.bind(document);
                            PROJECT.verifyProject(args);
                            if (tabs) ProjectTabs.dispatch(PROJECT, tab, method, args, pending);
                            else ProjectFiles.dispatch(PROJECT, tab, method, args, pending);
                        }
                        return;
                    }
                    Runnable request = () -> {
                        if (!claimed.compareAndSet(false, true)) return;
                        try {
                            Object result = PROJECT.call(document, method, args);
                            if (result instanceof CompletableFuture<?> nativeTask) {
                                nativeTask.whenComplete((value, error) -> {
                                    if (error == null) pending.complete(value);
                                    else pending.completeExceptionally(error);
                                });
                            } else {
                                pending.complete(result);
                            }
                        } catch (Throwable failure) {
                            pending.completeExceptionally(failure);
                        }
                    };
                    if (document == null) request.run();
                    else document.waj().asyncExec(request); // that document's event queue
                } catch (Throwable failure) {
                    pending.completeExceptionally(failure);
                }
            });
        } catch (Throwable failure) {
            pending.completeExceptionally(failure);
        }
        try {
            return pending.get(10, TimeUnit.SECONDS);
        } catch (TimeoutException timeout) {
            // Cancel only while queued. An edit already in progress must run to completion.
            if (claimed.compareAndSet(false, true)) {
                pending.cancel(false);
                throw new RequestError("bitwig_busy", "Bitwig did not start this request in time.");
            }
            try {
                return pending.get(45, TimeUnit.SECONDS);
            } catch (TimeoutException stillRunning) {
                throw new RequestError("bitwig_pending", "Bitwig has not confirmed the operation. Re-read the project before retrying.");
            }
        }
    }
}

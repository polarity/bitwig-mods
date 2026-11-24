package com.bitwig.mods.agentbridge;

import bitwig.obf.MNJ; // audio-engine connection state
import bitwig.obf.aCG; // project tab
import com.bitwig.flt.app.Hvv;
import com.bitwig.flt.document.core.master.CmH;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static com.bitwig.mods.agentbridge.ProjectAccess.fields;

/** Lists and selects tabs on Bitwig's application event queue. */
final class ProjectTabs {
    private static final Map<aCG, String> IDS = new WeakHashMap<>();

    private ProjectTabs() {}

    static boolean handles(String method) {
        return method.equals("project_list_tabs") || method.equals("project_select_tab");
    }

    static void dispatch(ProjectAccess project, aCG active, String method, Arguments args,
                         CompletableFuture<Object> pending) {
        Hvv studio = Hvv.mEL();
        if (studio == null) throw new RequestError("bitwig_busy", "Bitwig is still starting.");
        List<aCG> tabs = tabs(studio);
        if (method.equals("project_list_tabs")) {
            args.only("project_id");
            List<?> items = tabs.stream().map(tab -> info(tab, active)).toList();
            pending.complete(fields("tabs", items, "active_tab_id", active == null ? null : id(active)));
            return;
        }

        args.only("project_id", "tab_id", "activate_engine");
        String wanted = args.string("tab_id");
        boolean activate = args.has("activate_engine") && args.bool("activate_engine");
        aCG tab = tabs.stream().filter(item -> wanted.equals(id(item))).findFirst()
                .orElseThrow(() -> ProjectAccess.missing("tab", wanted));
        CmH document = (CmH) tab.Anf();
        boolean changed = tab != active;
        if (!changed && (!activate || document.UnB() == MNJ.sCA)) {
            pending.complete(selection(project, tab, false));
            return;
        }
        var window = studio.LRq();
        if (window == null) throw new RequestError("bitwig_busy", "Bitwig has no active project window.");
        if (changed || document.UnB() == MNJ.beI) {
            window.SKU().beI(tab, activate && document.UnB() == MNJ.beI); // native Select Project (and Activate Audio Engine)
        }
        var retry = CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
        studio.asyncExec(new Runnable() {
            @Override public void run() {
                try {
                    if (ProjectAccess.activeTab() != tab || tab.Anf() != document) {
                        throw new RequestError("selection_unconfirmed",
                                "Bitwig did not keep that tab selected. Refresh project_list_tabs.");
                    }
                    if (!activate || document.UnB() == MNJ.sCA) {
                        pending.complete(selection(project, tab, changed));
                    } else if (System.nanoTime() >= deadline) {
                        throw new RequestError("engine_unconfirmed",
                                "Bitwig did not confirm engine activation. Check audio_engine_status and ui_status.");
                    } else {
                        retry.execute(() -> {
                            try {
                                studio.asyncExec(this);
                            } catch (Throwable failure) {
                                pending.completeExceptionally(failure);
                            }
                        });
                    }
                } catch (Throwable failure) {
                    pending.completeExceptionally(failure);
                }
            }
        });
    }

    private static List<aCG> tabs(Hvv studio) {
        var open = studio.UIe(); // the tabs used by Bitwig's Select Project shortcuts
        var tabs = new ArrayList<aCG>();
        for (int index = 0; index < open.Gef(); index++) {
            if (open.Gef(index) instanceof aCG tab && tab.Anf() instanceof CmH) tabs.add(tab);
        }
        return tabs;
    }

    private static Map<String, Object> info(aCG tab, aCG active) {
        CmH document = (CmH) tab.Anf();
        String path = document.iEE();
        return fields("tab_id", id(tab), "name", document.odI(), "active", tab == active,
                "path", path == null || path.isBlank() ? null : path, "engine_state", NativeTransport.engineState(document));
    }

    private static Map<String, Object> selection(ProjectAccess project, aCG tab, boolean changed) {
        var result = info(tab, tab);
        result.put("project_id", project.bind((CmH) tab.Anf()));
        result.put("changed", changed);
        return result;
    }

    static String id(aCG tab) {
        return IDS.computeIfAbsent(tab, ignored -> UUID.randomUUID().toString());
    }
}
